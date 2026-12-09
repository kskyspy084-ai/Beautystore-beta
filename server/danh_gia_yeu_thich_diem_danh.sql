-- Web khách: đánh giá sản phẩm, flash sale, kho mã giảm giá, yêu thích + báo khi có hàng, điểm danh nhận điểm.
-- Cách chạy: Supabase -> SQL Editor -> dán toàn bộ file -> Run. Chạy lại nhiều lần không sao.
-- Cấu hình điểm (web quản lý > Cài đặt) lưu ở store_settings key 'engage':
--   {"checkin_enabled": true, "checkin_points": 1, "checkin_bonus7": 5, "review_points": 5}

create or replace function public.engage_cfg() returns jsonb
language sql stable security definer set search_path = public as $$
  select '{"checkin_enabled": true, "checkin_points": 1, "checkin_bonus7": 5, "review_points": 5}'::jsonb
         || coalesce((select value::jsonb from public.store_settings where key = 'engage' and value <> ''), '{}'::jsonb)
$$;

-- ======================================================================
-- 1. ĐÁNH GIÁ SẢN PHẨM (chỉ khách đã mua, đã xác minh tài khoản)
-- ======================================================================
create table if not exists public.product_reviews (
  id bigint generated always as identity primary key,
  product_id bigint not null,
  auth_id uuid not null,
  customer_id bigint not null,
  display_name text not null default '',
  rating int not null check (rating between 1 and 5),
  body text not null default '',
  images text[] not null default '{}',
  hidden boolean not null default false,
  reply text not null default '',
  reply_at bigint,
  rewarded int not null default 0,
  created_at bigint not null default public.now_ms(),
  updated_at bigint,
  unique (product_id, auth_id)
);
create index if not exists idx_reviews_product on public.product_reviews (product_id, created_at desc);
alter table public.product_reviews enable row level security;
drop policy if exists p_staff_read on public.product_reviews;
create policy p_staff_read on public.product_reviews for select to authenticated using (public.is_member());
grant select on public.product_reviews to authenticated;

-- Tên hiển thị: "Lan N." (tên + chữ cái đầu của họ), không lộ họ tên đầy đủ
create or replace function public.review_name(p text) returns text
language sql immutable as $$
  select case when coalesce(trim(p), '') = '' then 'Khách hàng'
    when array_length(regexp_split_to_array(trim(p), '\s+'), 1) = 1 then trim(p)
    else (regexp_split_to_array(trim(p), '\s+'))[array_length(regexp_split_to_array(trim(p), '\s+'), 1)]
         || ' ' || upper(left(trim(p), 1)) || '.' end
$$;

-- Điểm trung bình + số đánh giá mỗi sản phẩm (thẻ sản phẩm, trang chi tiết)
create or replace view public.v_review_stats as
  select product_id, round(avg(rating)::numeric, 1)::float as avg_rating, count(*)::int as review_count,
         count(*) filter (where rating = 5)::int as r5, count(*) filter (where rating = 4)::int as r4,
         count(*) filter (where rating = 3)::int as r3, count(*) filter (where rating = 2)::int as r2,
         count(*) filter (where rating = 1)::int as r1
  from public.product_reviews where not hidden
  group by product_id;
grant select on public.v_review_stats to anon, authenticated;

-- Danh sách đánh giá của một sản phẩm (ai cũng xem được)
create or replace function public.product_reviews_list(p_product_id bigint, p_limit int default 20, p_offset int default 0)
returns table (id bigint, display_name text, rating int, body text, images text[], created_at bigint, reply text, reply_at bigint, mine boolean)
language sql stable security definer set search_path = public as $$
  select r.id, r.display_name, r.rating, r.body, r.images, r.created_at, r.reply, r.reply_at, r.auth_id = auth.uid()
  from public.product_reviews r
  where r.product_id = p_product_id and (not r.hidden or r.auth_id = auth.uid())
  order by (r.auth_id = auth.uid()) desc, (cardinality(r.images) > 0) desc, r.created_at desc
  limit least(greatest(p_limit, 1), 50) offset greatest(p_offset, 0)
$$;
grant execute on function public.product_reviews_list(bigint, int, int) to anon, authenticated;

-- Khách đã mua sản phẩm này chưa (đơn đã hoàn tất)
create or replace function public.has_bought(p_customer_id bigint, p_product_id bigint) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.order_items i join public.orders o on o.id = i.order_id
                 where o.customer_id = p_customer_id and o.status = 'COMPLETED' and i.product_id = p_product_id)
$$;
revoke all on function public.has_bought(bigint, bigint) from public, anon, authenticated;

-- Trạng thái của tôi với sản phẩm: có được đánh giá không, đã đánh giá chưa, yêu thích, báo có hàng
create or replace function public.my_product_state(p_product_id bigint) returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare v_cus bigint := public.my_customer_id(); r public.product_reviews; v_fav boolean := false; v_notify boolean := false;
begin
  if auth.uid() is null then return jsonb_build_object('login', false); end if;
  select * into r from public.product_reviews where product_id = p_product_id and auth_id = auth.uid();
  select true, notify into v_fav, v_notify from public.product_favorites where product_id = p_product_id and auth_id = auth.uid();
  return jsonb_build_object('login', true, 'linked', v_cus is not null,
    'can_review', v_cus is not null and public.has_bought(v_cus, p_product_id),
    'review', case when r.id is null then null else jsonb_build_object('rating', r.rating, 'body', r.body, 'images', to_jsonb(r.images), 'hidden', r.hidden) end,
    'favorite', coalesce(v_fav, false), 'notify', coalesce(v_notify, false),
    'review_points', (public.engage_cfg()->>'review_points')::int);
end $$;

-- Gửi / sửa đánh giá. Lần đầu đánh giá một sản phẩm được cộng điểm (theo cấu hình)
create or replace function public.submit_review(p_product_id bigint, p_rating int, p_body text, p_images text[] default '{}') returns jsonb
language plpgsql security definer set search_path = public as $$
declare v_cus bigint := public.my_customer_id(); c public.customers; r public.product_reviews; v_pts int; v_imgs text[]; v_name text;
begin
  if auth.uid() is null then raise exception 'Vui lòng đăng nhập để đánh giá'; end if;
  if v_cus is null then raise exception 'Hãy xác minh tài khoản tại shop để đánh giá'; end if;
  if p_rating is null or p_rating not between 1 and 5 then raise exception 'Hãy chọn số sao từ 1 đến 5'; end if;
  if not public.has_bought(v_cus, p_product_id) then raise exception 'Chỉ khách đã mua sản phẩm này mới đánh giá được'; end if;
  select array_agg(x) into v_imgs from (select x from unnest(coalesce(p_images, '{}')) x where x ~ '^https://' and length(x) < 500 limit 4) s;
  select * into c from public.customers where id = v_cus;
  v_name := public.review_name(coalesce(nullif(c.name, ''), (select full_name from public.customer_accounts where auth_id = auth.uid())));
  insert into public.product_reviews (product_id, auth_id, customer_id, display_name, rating, body, images)
  values (p_product_id, auth.uid(), v_cus, v_name, p_rating, left(trim(coalesce(p_body, '')), 1000), coalesce(v_imgs, '{}'))
  on conflict (product_id, auth_id) do update
    set rating = excluded.rating, body = excluded.body, images = excluded.images, display_name = excluded.display_name, updated_at = public.now_ms()
  returning * into r;
  v_pts := 0;
  if r.rewarded = 0 and coalesce((public.engage_cfg()->>'review_points')::int, 0) > 0 then
    v_pts := (public.engage_cfg()->>'review_points')::int;
    update public.customers set points = points + v_pts, updated_at = public.now_ms() where id = v_cus;
    perform public.log_points(v_cus, 'REVIEW', v_pts,
      'Đánh giá ' || coalesce((select name from public.products where id = p_product_id), 'sản phẩm'), 'Web khách');
    update public.product_reviews set rewarded = v_pts where id = r.id;
  end if;
  return jsonb_build_object('id', r.id, 'points', v_pts);
end $$;

create or replace function public.delete_my_review(p_product_id bigint) returns void
language sql security definer set search_path = public as $$
  delete from public.product_reviews where product_id = p_product_id and auth_id = auth.uid()
$$;

-- Món đã mua (1 năm gần đây) chưa đánh giá: trang "Đánh giá sản phẩm đã mua"
create or replace function public.my_review_todo() returns table (product_id bigint, name text, image_url text, bought_at bigint)
language sql stable security definer set search_path = public as $$
  select p.id, p.name, p.image_url, max(o.created_at)
  from public.order_items i
  join public.orders o on o.id = i.order_id and o.status = 'COMPLETED' and o.customer_id = public.my_customer_id()
  join public.products p on p.id = i.product_id and p.active
  where o.created_at >= public.now_ms() - 365::bigint * 86400000
    and not exists (select 1 from public.product_reviews r where r.product_id = p.id and r.auth_id = auth.uid())
  group by p.id, p.name, p.image_url
  order by max(o.created_at) desc
  limit 60
$$;

-- Nhân viên: ẩn/hiện, trả lời đánh giá
create or replace function public.review_moderate(p_id bigint, p_hidden boolean, p_reply text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.is_member() then raise exception 'Tài khoản không có quyền'; end if;
  update public.product_reviews
     set hidden = coalesce(p_hidden, hidden),
         reply = coalesce(left(trim(p_reply), 1000), reply),
         reply_at = case when p_reply is null then reply_at when trim(p_reply) = '' then null else public.now_ms() end,
         updated_at = public.now_ms()
   where id = p_id;
end $$;

grant execute on function public.my_product_state(bigint), public.submit_review(bigint, int, text, text[]),
  public.delete_my_review(bigint), public.my_review_todo(), public.review_moderate(bigint, boolean, text) to authenticated;
revoke all on function public.my_product_state(bigint), public.submit_review(bigint, int, text, text[]),
  public.delete_my_review(bigint), public.my_review_todo(), public.review_moderate(bigint, boolean, text) from public, anon;

-- ======================================================================
-- 2. FLASH SALE (đánh dấu ưu đãi là flash sale, trang khách đếm ngược) + KHO MÃ GIẢM GIÁ
-- ======================================================================
alter table public.product_deals add column if not exists flash boolean not null default false;

create or replace view public.v_deals as
  select d.id, d.product_id, d.kind, d.deal_price, d.title, d.note, d.start_at, d.end_at,
         c.name, c.brand, c.variant, c.unit, c.category_name, c.sale_price, c.in_stock, c.stock_hint, c.nearest_expiry,
         round(100.0 * (c.sale_price - d.deal_price) / nullif(c.sale_price, 0))::int as percent_off,
         d.quantity_limit,
         case when d.quantity_limit is null then null else greatest(0, d.quantity_limit - d.sold_qty - d.reserved_qty) end as remaining,
         c.image_url,
         d.flash
  from public.product_deals d
  join public.v_catalog c on c.id = d.product_id
  where d.active and public.now_ms() between d.start_at and d.end_at and d.deal_price < c.sale_price
    and (d.quantity_limit is null or d.quantity_limit - d.sold_qty - d.reserved_qty > 0);
grant select on public.v_deals to anon, authenticated;

-- Bài đăng cho tất cả khách: thêm thông tin voucher để trang khách làm "kho mã giảm giá" (cả khi chưa đăng nhập)
create or replace view public.v_posts as
  select id, kind, title, body, image_url, link, created_at,
         voucher_enabled, voucher_discount_type, voucher_discount_value, voucher_min_order, voucher_max_discount, voucher_days, voucher_mode
  from public.posts
  where published and (start_at is null or start_at <= public.now_ms()) and (end_at is null or end_at >= public.now_ms())
    and cardinality(customer_ids) = 0;
grant select on public.v_posts to anon, authenticated;

-- ======================================================================
-- 3. YÊU THÍCH + BÁO KHI CÓ HÀNG
-- ======================================================================
create table if not exists public.product_favorites (
  auth_id uuid not null default auth.uid(),
  product_id bigint not null,
  notify boolean not null default false,
  created_at bigint not null default public.now_ms(),
  primary key (auth_id, product_id)
);
alter table public.product_favorites enable row level security;
drop policy if exists p_own on public.product_favorites;
create policy p_own on public.product_favorites for all to authenticated using (auth_id = auth.uid()) with check (auth_id = auth.uid());
grant select, insert, update, delete on public.product_favorites to authenticated;

-- Danh sách yêu thích của tôi, kèm giá/tồn hiện tại
create or replace function public.my_favorites() returns setof public.v_catalog
language sql stable security definer set search_path = public as $$
  select c.* from public.v_catalog c join public.product_favorites f on f.product_id = c.id and f.auth_id = auth.uid()
  order by f.created_at desc
$$;
grant execute on function public.my_favorites() to authenticated;
revoke all on function public.my_favorites() from public, anon;

-- Hàng về lại (tồn từ 0 lên > 0): gửi tin riêng + thông báo đẩy cho khách đã bấm "Báo khi có hàng" (mỗi lần bấm báo 1 lần)
create or replace function public.restock_notify_trigger() returns trigger
language plpgsql security definer set search_path = public as $$
declare v_ids bigint[];
begin
  if coalesce(old.stock, 0) > 0 or coalesce(new.stock, 0) <= 0 or not new.active then return new; end if;
  select array_agg(distinct a.customer_id) into v_ids
  from public.product_favorites f join public.customer_accounts a on a.auth_id = f.auth_id
  where f.product_id = new.id and f.notify and a.customer_id is not null;
  update public.product_favorites set notify = false where product_id = new.id and notify;
  if v_ids is null or cardinality(v_ids) = 0 then return new; end if;
  insert into public.posts (kind, title, body, link, published, start_at, end_at, customer_ids)
  values ('NEWS', 'Đã có hàng: ' || left(new.name, 80),
          'Sản phẩm bạn chờ đã về hàng tại shop. Ghé shop hoặc thêm vào giỏ giữ hàng trước khi hết nhé!',
          '#/product/' || new.id, true, public.now_ms(), public.now_ms() + 7::bigint * 86400000, v_ids);
  return new;
exception when others then
  return new;      -- không bao giờ làm hỏng việc bán hàng / nhập hàng vì lỗi gửi tin
end $$;
drop trigger if exists trg_restock_notify on public.products;
create trigger trg_restock_notify after update of stock on public.products
  for each row when (coalesce(old.stock, 0) <= 0 and coalesce(new.stock, 0) > 0) execute function public.restock_notify_trigger();

-- ======================================================================
-- 4. ĐIỂM DANH NHẬN ĐIỂM (mỗi ngày 1 lần, ngày thứ 7 liên tiếp được thưởng thêm)
-- ======================================================================
create table if not exists public.customer_checkins (
  auth_id uuid not null,
  day date not null,
  customer_id bigint not null,
  points int not null,
  streak int not null,
  created_at bigint not null default public.now_ms(),
  primary key (auth_id, day)
);
alter table public.customer_checkins enable row level security;
drop policy if exists p_staff_read on public.customer_checkins;
create policy p_staff_read on public.customer_checkins for select to authenticated using (public.is_member());
grant select on public.customer_checkins to authenticated;

create or replace function public.vn_today() returns date
language sql stable as $$ select (now() at time zone 'Asia/Ho_Chi_Minh')::date $$;

-- Trạng thái điểm danh: chuỗi hiện tại, hôm nay đã điểm danh chưa, điểm mỗi ngày
create or replace function public.checkin_status() returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare cfg jsonb := public.engage_cfg(); t date := public.vn_today(); last public.customer_checkins; v_streak int := 0; v_done boolean := false;
begin
  if auth.uid() is null then return jsonb_build_object('enabled', (cfg->>'checkin_enabled')::boolean, 'login', false,
    'points', (cfg->>'checkin_points')::int, 'bonus7', (cfg->>'checkin_bonus7')::int); end if;
  select * into last from public.customer_checkins where auth_id = auth.uid() order by day desc limit 1;
  if found and last.day >= t - 1 then v_streak := last.streak; v_done := last.day = t; end if;
  return jsonb_build_object('enabled', (cfg->>'checkin_enabled')::boolean, 'login', true, 'linked', public.my_customer_id() is not null,
    'done', v_done, 'streak', v_streak, 'points', (cfg->>'checkin_points')::int, 'bonus7', (cfg->>'checkin_bonus7')::int);
end $$;

create or replace function public.do_checkin() returns jsonb
language plpgsql security definer set search_path = public as $$
declare cfg jsonb := public.engage_cfg(); t date := public.vn_today(); v_cus bigint := public.my_customer_id();
        last public.customer_checkins; v_streak int; v_pts int;
begin
  if auth.uid() is null then raise exception 'Vui lòng đăng nhập để điểm danh'; end if;
  if not coalesce((cfg->>'checkin_enabled')::boolean, true) then raise exception 'Shop đang tạm dừng điểm danh'; end if;
  if v_cus is null then raise exception 'Hãy xác minh tài khoản tại shop để nhận điểm'; end if;
  perform pg_advisory_xact_lock(hashtext('checkin:' || auth.uid()::text));
  if exists (select 1 from public.customer_checkins where auth_id = auth.uid() and day = t) then raise exception 'Hôm nay bạn đã điểm danh rồi'; end if;
  select * into last from public.customer_checkins where auth_id = auth.uid() order by day desc limit 1;
  v_streak := case when found and last.day = t - 1 then last.streak % 7 + 1 else 1 end;
  v_pts := greatest(0, coalesce((cfg->>'checkin_points')::int, 1)) + case when v_streak = 7 then greatest(0, coalesce((cfg->>'checkin_bonus7')::int, 0)) else 0 end;
  insert into public.customer_checkins (auth_id, day, customer_id, points, streak) values (auth.uid(), t, v_cus, v_pts, v_streak);
  if v_pts > 0 then
    update public.customers set points = points + v_pts, updated_at = public.now_ms() where id = v_cus;
    perform public.log_points(v_cus, 'CHECKIN', v_pts, 'Điểm danh ngày ' || to_char(t, 'DD/MM') || ' (chuỗi ' || v_streak || '/7)', 'Web khách');
  end if;
  return jsonb_build_object('points', v_pts, 'streak', v_streak);
end $$;

grant execute on function public.checkin_status() to anon, authenticated;
grant execute on function public.do_checkin() to authenticated;
revoke all on function public.do_checkin() from public, anon;

-- Kiểm tra: phải ra 3 dòng
select tablename from pg_tables where schemaname = 'public' and tablename in ('product_reviews', 'product_favorites', 'customer_checkins') order by 1;
