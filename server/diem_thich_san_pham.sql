-- Tích điểm khi khách bấm "Yêu thích" (trái tim) sản phẩm đã mua.
-- Chạy SAU danh_gia_yeu_thich_diem_danh.sql. Cách chạy: Supabase -> SQL Editor -> dán toàn bộ file -> Run. Chạy lại nhiều lần không sao.
-- Cấu hình (web quản lý > Tích điểm > Điểm thưởng trên web khách) lưu ở store_settings key 'engage':
--   {"checkin_enabled": true, "checkin_points": 1, "checkin_bonus7": 5, "review_points": 5, "like_points": 1}
-- Mỗi sản phẩm chỉ được cộng 1 lần cho mỗi khách (bỏ thích rồi thích lại không được cộng thêm).

create or replace function public.engage_cfg() returns jsonb
language sql stable security definer set search_path = public as $$
  select '{"checkin_enabled": true, "checkin_points": 1, "checkin_bonus7": 5, "review_points": 5, "like_points": 1}'::jsonb
         || coalesce((select value::jsonb from public.store_settings where key = 'engage' and value <> ''), '{}'::jsonb)
$$;

-- Sổ ghi những sản phẩm đã được cộng điểm yêu thích (không xóa khi khách bỏ thích)
create table if not exists public.favorite_rewards (
  auth_id uuid not null,
  product_id bigint not null,
  customer_id bigint not null,
  points int not null,
  created_at bigint not null default public.now_ms(),
  primary key (auth_id, product_id)
);
alter table public.favorite_rewards enable row level security;
drop policy if exists p_staff_read on public.favorite_rewards;
create policy p_staff_read on public.favorite_rewards for select to authenticated using ((select public.is_member()));
grant select on public.favorite_rewards to authenticated;

-- Bấm thích: lưu yêu thích, nếu đã mua và chưa từng được cộng thì cộng điểm. Trả về {points}
create or replace function public.like_product(p_product_id bigint, p_notify boolean default false) returns jsonb
language plpgsql security definer set search_path = public as $$
declare v_cus bigint := public.my_customer_id(); v_pts int := 0;
begin
  if auth.uid() is null then raise exception 'Vui lòng đăng nhập để lưu yêu thích'; end if;
  if not exists (select 1 from public.products where id = p_product_id) then raise exception 'Không tìm thấy sản phẩm'; end if;
  insert into public.product_favorites (auth_id, product_id, notify) values (auth.uid(), p_product_id, coalesce(p_notify, false))
  on conflict (auth_id, product_id) do update set notify = excluded.notify;
  if v_cus is null or not public.has_bought(v_cus, p_product_id) then return jsonb_build_object('points', 0); end if;
  v_pts := greatest(0, coalesce((public.engage_cfg()->>'like_points')::int, 0));
  if v_pts = 0 then return jsonb_build_object('points', 0); end if;
  insert into public.favorite_rewards (auth_id, product_id, customer_id, points) values (auth.uid(), p_product_id, v_cus, v_pts)
  on conflict (auth_id, product_id) do nothing;
  if not found then return jsonb_build_object('points', 0); end if;      -- sản phẩm này đã được cộng điểm trước đây
  update public.customers set points = points + v_pts, updated_at = public.now_ms() where id = v_cus;
  perform public.log_points(v_cus, 'LIKE', v_pts,
    'Yêu thích ' || coalesce((select name from public.products where id = p_product_id), 'sản phẩm'), 'Web khách');
  return jsonb_build_object('points', v_pts);
end $$;
grant execute on function public.like_product(bigint, boolean) to authenticated;
revoke all on function public.like_product(bigint, boolean) from public, anon;

-- Trạng thái của tôi với sản phẩm: thêm số điểm khi thích và đã được cộng chưa
create or replace function public.my_product_state(p_product_id bigint) returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare v_cus bigint := public.my_customer_id(); r public.product_reviews; v_fav boolean := false; v_notify boolean := false; v_bought boolean := false;
begin
  if auth.uid() is null then return jsonb_build_object('login', false); end if;
  select * into r from public.product_reviews where product_id = p_product_id and auth_id = auth.uid();
  select true, notify into v_fav, v_notify from public.product_favorites where product_id = p_product_id and auth_id = auth.uid();
  v_bought := v_cus is not null and public.has_bought(v_cus, p_product_id);
  return jsonb_build_object('login', true, 'linked', v_cus is not null,
    'can_review', v_bought,
    'review', case when r.id is null then null else jsonb_build_object('rating', r.rating, 'body', r.body, 'images', to_jsonb(r.images), 'hidden', r.hidden) end,
    'favorite', coalesce(v_fav, false), 'notify', coalesce(v_notify, false),
    'review_points', (public.engage_cfg()->>'review_points')::int,
    'like_points', case when v_bought and not exists (select 1 from public.favorite_rewards where auth_id = auth.uid() and product_id = p_product_id)
                        then greatest(0, coalesce((public.engage_cfg()->>'like_points')::int, 0)) else 0 end);
end $$;

-- Kiểm tra: phải ra 1 dòng favorite_rewards
select tablename from pg_tables where schemaname = 'public' and tablename = 'favorite_rewards';
