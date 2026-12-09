-- =====================================================================
-- TRỢ LÝ ẢO TRONG "HỎI SHOP" (web khách)
-- Khách nhắn -> Worker Cloudflare (/ai-reply) hỏi Claude Haiku 5.5 -> trả lời ngay trong khung chat.
-- Trợ lý chỉ ĐỌC dữ liệu (sản phẩm, giá, tồn, ưu đãi, điểm của chính khách đó). Không sửa đơn, điểm, giá.
-- Nhân viên trả lời một cuộc trò chuyện -> trợ lý tự tạm dừng ở cuộc đó (mặc định 12 giờ).
-- Cần chạy sau server/chat_khach.sql. Chạy lại nhiều lần được.
-- Sau khi chạy: lấy KHÓA TRỢ LÝ ở câu cuối file, dán vào Worker (biến bí mật AI_BOT_KEY).
-- =====================================================================

alter table public.chat_messages add column if not exists bot boolean not null default false;
alter table public.chat_threads add column if not exists bot_paused_until bigint;

-- Khóa bí mật chung giữa Worker và Supabase (chỉ đọc được trong SQL Editor, trang web không đọc được)
create table if not exists public.ai_bot_secret (id int primary key default 1 check (id = 1), key text not null);
insert into public.ai_bot_secret (id, key) values (1, replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', ''))
  on conflict (id) do nothing;
alter table public.ai_bot_secret enable row level security;
revoke all on public.ai_bot_secret from public, anon, authenticated;

-- Số lần trả lời + token mỗi ngày (để xem chi phí trong Cài đặt)
create table if not exists public.ai_bot_usage (
  day date primary key,
  replies int not null default 0,
  input_tokens bigint not null default 0,
  output_tokens bigint not null default 0
);
alter table public.ai_bot_usage add column if not exists cost_micro bigint not null default 0;   -- chi phí thật (phần triệu USD)
alter table public.ai_bot_usage enable row level security;
drop policy if exists p_read on public.ai_bot_usage;
create policy p_read on public.ai_bot_usage for select to authenticated using (public.is_member());
grant select on public.ai_bot_usage to authenticated;

-- Cấu hình (store_settings key 'ai_bot', sửa ở web quản lý > Cài đặt)
create or replace function public.ai_bot_cfg() returns jsonb
language sql stable security definer set search_path = public as $$
  select '{"enabled":false,"name":"Trợ lý ảo","model":"claude-haiku-5-5","guide":"","pause_hours":12,"per_customer_day":30,"total_day":1000}'::jsonb
         || coalesce((select case when jsonb_typeof(value::jsonb) = 'object' then value::jsonb end
                        from public.store_settings where key = 'ai_bot'), '{}'::jsonb)
$$;
revoke all on function public.ai_bot_cfg() from public, anon, authenticated;

create or replace function public.ai_vn_now() returns timestamp
language sql stable as $$ select (now() at time zone 'Asia/Ho_Chi_Minh') $$;

-- Trang khách hỏi: có bật trợ lý không (không lộ hướng dẫn nội bộ)
create or replace function public.ai_bot_status() returns jsonb
language sql stable security definer set search_path = public as $$
  select jsonb_build_object('enabled', coalesce((c->>'enabled')::boolean, false), 'name', c->>'name')
    from (select public.ai_bot_cfg() c) x
$$;
grant execute on function public.ai_bot_status() to anon, authenticated;

create or replace function public.ai_check_key(p_key text) returns void
language plpgsql stable security definer set search_path = public as $$
begin
  if p_key is null or length(p_key) < 32 or not exists (select 1 from public.ai_bot_secret where key = p_key) then
    raise exception 'Sai khóa trợ lý (AI_BOT_KEY)';
  end if;
end $$;
revoke all on function public.ai_check_key(text) from public, anon, authenticated;

-- Worker lấy ngữ cảnh để trả lời 1 khách (auth id đã được Worker xác minh qua token đăng nhập)
create or replace function public.ai_context(p_key text, p_auth uuid) returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare cfg jsonb := public.ai_bot_cfg(); t public.chat_threads; v_last bigint; v_msgs jsonb; v_cus jsonb;
        v_store jsonb; v_bill jsonb; v_today bigint := (extract(epoch from date_trunc('day', public.ai_vn_now()) at time zone 'Asia/Ho_Chi_Minh') * 1000)::bigint;
        v_mine int; v_all int;
begin
  perform public.ai_check_key(p_key);
  if not coalesce((cfg->>'enabled')::boolean, false) then return jsonb_build_object('skip', 'off'); end if;
  select * into t from public.chat_threads where auth_id = p_auth;
  if not found then return jsonb_build_object('skip', 'no_thread'); end if;
  if t.bot_paused_until is not null and t.bot_paused_until > public.now_ms() then return jsonb_build_object('skip', 'paused'); end if;
  select max(id) into v_last from public.chat_messages where thread_id = t.id and sender = 'customer';
  if v_last is null then return jsonb_build_object('skip', 'empty'); end if;
  if exists (select 1 from public.chat_messages where thread_id = t.id and sender = 'shop' and id > v_last) then
    return jsonb_build_object('skip', 'answered');
  end if;
  select count(*) filter (where thread_id = t.id), count(*) into v_mine, v_all
    from public.chat_messages where bot and created_at >= v_today and body <> '';
  if v_mine >= coalesce((cfg->>'per_customer_day')::int, 30) or v_all >= coalesce((cfg->>'total_day')::int, 1000) then
    return jsonb_build_object('skip', 'limit');
  end if;

  select coalesce(jsonb_agg(jsonb_build_object('id', m.id, 'from', m.sender, 'bot', m.bot, 'staff', m.staff_name, 'text', m.body,
           'product', m.product, 'image', m.image_url, 'at', m.created_at) order by m.id), '[]'::jsonb)
    into v_msgs
    from (select * from public.chat_messages where thread_id = t.id order by id desc limit 24) m;

  if t.customer_id is not null then
    select jsonb_build_object('name', c.name, 'points', c.points, 'verified', true) into v_cus from public.customers c where c.id = t.customer_id;
  end if;
  v_cus := coalesce(v_cus, jsonb_build_object('name', t.name, 'verified', false));

  select case when jsonb_typeof(value::jsonb) = 'object' then value::jsonb end into v_store from public.store_settings where key = 'store_info';
  select case when jsonb_typeof(value::jsonb) = 'object' then value::jsonb end into v_bill from public.store_settings where key = 'bill';

  return jsonb_build_object(
    'thread_id', t.id, 'last_customer_id', v_last, 'messages', v_msgs, 'customer', v_cus,
    'bot_name', coalesce(nullif(cfg->>'name', ''), 'Trợ lý ảo'), 'guide', coalesce(cfg->>'guide', ''),
    'model', coalesce(cfg->>'model', 'claude-haiku-5-5'),
    'store', jsonb_build_object('name', coalesce(v_store->>'name', ''), 'address', coalesce(v_store->>'address', ''),
                                'phone', coalesce(v_bill->>'phone', v_store->>'phone', '')),
    'now', to_char(public.ai_vn_now(), 'HH24:MI "ngày" DD/MM/YYYY (Dy)'));
end $$;
revoke all on function public.ai_context(text, uuid) from public;
grant execute on function public.ai_context(text, uuid) to anon, authenticated;

-- Worker đăng câu trả lời (kèm tối đa 3 thẻ sản phẩm). Chỉ đăng nếu chưa có ai trả lời sau tin p_after của khách.
-- p_handoff = true: trợ lý chuyển cho nhân viên và tạm dừng ở cuộc này.
drop function if exists public.ai_post_reply(text, bigint, bigint, text, bigint[], boolean, int, int);
create or replace function public.ai_post_reply(p_key text, p_thread bigint, p_after bigint, p_body text,
  p_product_ids bigint[] default '{}', p_handoff boolean default false, p_in int default 0, p_out int default 0, p_cost bigint default 0)
returns setof public.chat_messages
language plpgsql security definer set search_path = public as $$
declare cfg jsonb := public.ai_bot_cfg(); v_name text := coalesce(nullif(cfg->>'name', ''), 'Trợ lý ảo');
        v_body text := left(trim(coalesce(p_body, '')), 2000); m public.chat_messages; v_pid bigint; v_prod jsonb; n int := 0;
begin
  perform public.ai_check_key(p_key);
  insert into public.ai_bot_usage as u (day, replies, input_tokens, output_tokens, cost_micro)
    values (public.ai_vn_now()::date, 0, greatest(0, coalesce(p_in, 0)), greatest(0, coalesce(p_out, 0)), greatest(0, coalesce(p_cost, 0)))
    on conflict (day) do update set input_tokens = u.input_tokens + excluded.input_tokens, output_tokens = u.output_tokens + excluded.output_tokens,
      cost_micro = u.cost_micro + excluded.cost_micro;
  perform pg_advisory_xact_lock(hashtext('ai-reply:' || p_thread));
  if exists (select 1 from public.chat_messages where thread_id = p_thread and sender = 'shop' and id > p_after) then return; end if;
  if v_body = '' then return; end if;

  insert into public.chat_messages (thread_id, sender, staff_name, body, bot) values (p_thread, 'shop', v_name, v_body, true) returning * into m;
  return next m;
  foreach v_pid in array coalesce(p_product_ids, '{}') loop
    exit when n >= 3;
    select jsonb_build_object('id', p.id, 'name', p.name || case when coalesce(p.variant, '') <> '' then ' (' || p.variant || ')' else '' end,
                              'image_url', p.image_url, 'price', p.sale_price)
      into v_prod from public.products p where p.id = v_pid and p.active;
    continue when v_prod is null;
    insert into public.chat_messages (thread_id, sender, staff_name, body, product, bot) values (p_thread, 'shop', v_name, '', v_prod, true) returning * into m;
    n := n + 1;
    return next m;
  end loop;

  update public.ai_bot_usage set replies = replies + 1 where day = public.ai_vn_now()::date;
  update public.chat_threads set last_text = v_body, last_from = 'shop', last_at = m.created_at,
         unread_customer = unread_customer + 1,
         bot_paused_until = case when p_handoff then public.now_ms() + greatest(1, coalesce((cfg->>'pause_hours')::int, 12))::bigint * 3600000 else bot_paused_until end
   where id = p_thread;
end $$;
revoke all on function public.ai_post_reply(text, bigint, bigint, text, bigint[], boolean, int, int, bigint) from public;
grant execute on function public.ai_post_reply(text, bigint, bigint, text, bigint[], boolean, int, int, bigint) to anon, authenticated;

-- Nhân viên trả lời -> trợ lý tạm dừng ở cuộc trò chuyện đó
create or replace function public.trg_ai_pause_on_staff() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if new.sender = 'shop' and not new.bot then
    update public.chat_threads
       set bot_paused_until = public.now_ms() + greatest(1, coalesce((public.ai_bot_cfg()->>'pause_hours')::int, 12))::bigint * 3600000
     where id = new.thread_id;
  end if;
  return new;
exception when others then return new;
end $$;
drop trigger if exists trg_ai_pause_on_staff on public.chat_messages;
create trigger trg_ai_pause_on_staff after insert on public.chat_messages for each row execute function public.trg_ai_pause_on_staff();

-- Nhân viên bật lại / tạm dừng trợ lý ở một cuộc trò chuyện (p_hours = 0: bật lại ngay)
create or replace function public.ai_thread_pause(p_thread bigint, p_hours int) returns bigint
language plpgsql security definer set search_path = public as $$
declare v bigint;
begin
  if not public.is_member() then raise exception 'Chỉ nhân viên shop'; end if;
  v := case when coalesce(p_hours, 0) <= 0 then null else public.now_ms() + least(p_hours, 24 * 365)::bigint * 3600000 end;
  update public.chat_threads set bot_paused_until = v where id = p_thread;
  return v;
end $$;
revoke all on function public.ai_thread_pause(bigint, int) from public, anon;
grant execute on function public.ai_thread_pause(bigint, int) to authenticated;

-- Bản đầu có lỗi: trợ lý trả lời trống rồi tự chuyển nhân viên và dừng 12 giờ. Bật lại các cuộc bị dừng vì lỗi đó.
update public.chat_threads t set bot_paused_until = null
 where bot_paused_until is not null
   and exists (select 1 from (select m.bot, m.body from public.chat_messages m where m.thread_id = t.id and m.sender = 'shop' and m.body <> ''
                               order by m.id desc limit 1) x
                where x.bot and x.body like 'Mình chưa trả lời được câu này%');

-- KHÓA TRỢ LÝ: chép giá trị này vào Worker > Settings > Variables and Secrets > AI_BOT_KEY (loại Secret)
select key as "AI_BOT_KEY" from public.ai_bot_secret;
