-- ĐÃ GỘP VÀO server/schema.sql: chỉ cần chạy schema.sql. File này giữ lại để tham khảo.
-- =====================================================================
-- THÔNG BÁO ĐẨY (WEB PUSH) CHO TRANG KHÁCH - BeautyStore
-- Khi một bài đăng (Bài đăng & banner, phiếu quà giải game...) BẮT ĐẦU hiển thị cho khách,
-- máy chủ đẩy thông báo lên điện thoại các khách đã bật "Nhận thông báo" trên trang khách:
--   bài cho tất cả khách -> mọi điện thoại đã bật; bài gửi riêng -> chỉ điện thoại của các khách đó.
-- Mỗi bài chỉ gửi 1 lần (cột pushed_at). Bài hẹn giờ: gửi khi tới giờ bắt đầu (kiểm tra mỗi 5 phút).
-- Việc gửi do Edge Function "send-push" làm (xem server/send-push/index.ts).
-- Chạy lại nhiều lần được.
-- =====================================================================
create extension if not exists pg_net;
create extension if not exists pg_cron;

-- Điện thoại / trình duyệt đã bật nhận thông báo (mỗi máy một dòng)
create table if not exists public.push_subscriptions (
  endpoint text primary key,
  auth_id uuid not null,
  p256dh text not null,
  auth text not null,
  ua text not null default '',
  created_at bigint not null default public.now_ms(),
  last_ok_at bigint
);
create index if not exists idx_push_auth on public.push_subscriptions (auth_id);
alter table public.push_subscriptions enable row level security;   -- không ai đọc trực tiếp, chỉ qua hàm

-- Khóa VAPID của máy chủ gửi (Edge Function tự tạo lần đầu; khóa bí mật không lộ ra API)
create table if not exists public.push_keys (
  id int primary key default 1 check (id = 1),
  public_key text not null,
  private_key text not null,
  created_at bigint not null default public.now_ms()
);
alter table public.push_keys enable row level security;

-- Bài đăng: có gửi thông báo không, đã gửi lúc nào, kết quả
alter table public.posts add column if not exists push boolean not null default true;
alter table public.posts add column if not exists pushed_at bigint;
alter table public.posts add column if not exists push_result jsonb;
-- Bài cũ hơn 7 ngày được coi như đã gửi; giữ bài mới để cron có thể thử gửi lại sau khi sửa cấu hình.
update public.posts set pushed_at = public.now_ms()
where pushed_at is null and created_at < public.now_ms() - 7 * 86400000::bigint;

-- Khóa công khai cho trang khách
create or replace function public.push_public_key() returns text
language sql stable security definer set search_path = public as $$
  select public_key from public.push_keys where id = 1
$$;

-- Trang khách lưu / xóa đăng ký nhận thông báo của máy đang dùng
create or replace function public.push_subscribe(p_endpoint text, p_p256dh text, p_auth text, p_ua text default '') returns void
language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'Vui lòng đăng nhập'; end if;
  if coalesce(p_endpoint, '') !~ '^https://' or coalesce(p_p256dh, '') = '' or coalesce(p_auth, '') = '' then
    raise exception 'Đăng ký thông báo không hợp lệ';
  end if;
  insert into public.push_subscriptions (endpoint, auth_id, p256dh, auth, ua)
  values (p_endpoint, auth.uid(), p_p256dh, p_auth, left(coalesce(p_ua, ''), 300))
  on conflict (endpoint) do update set auth_id = excluded.auth_id, p256dh = excluded.p256dh, auth = excluded.auth, ua = excluded.ua;
end $$;

create or replace function public.push_unsubscribe(p_endpoint text) returns void
language sql security definer set search_path = public as $$
  delete from public.push_subscriptions where endpoint = p_endpoint and auth_id = auth.uid()
$$;

grant execute on function public.push_public_key() to anon, authenticated;
grant execute on function public.push_subscribe(text, text, text, text) to authenticated;
grant execute on function public.push_unsubscribe(text) to authenticated;
revoke all on public.push_subscriptions, public.push_keys from anon, authenticated;

-- Số máy đang nhận thông báo (hiện trên trang quản lý)
create or replace function public.push_stats() returns jsonb
language sql stable security definer set search_path = public as $$
  select case when not public.is_member() then null else jsonb_build_object(
    'devices', (select count(*) from public.push_subscriptions),
    'customers', (select count(distinct a.customer_id) from public.push_subscriptions s join public.customer_accounts a on a.auth_id = s.auth_id where a.customer_id is not null)) end
$$;
grant execute on function public.push_stats() to authenticated;

-- Gọi Edge Function gửi thông báo cho 1 bài (Edge Function tự kiểm tra và chỉ gửi 1 lần)
create or replace function public.push_dispatch(p_post bigint) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform net.http_post(
    url := 'https://ystqiqkcyiwonkajkgfm.supabase.co/functions/v1/send-push',
    body := jsonb_build_object('post_id', p_post),
    headers := jsonb_build_object(
      'Content-Type', 'application/json',
      'Authorization', 'Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InlzdHFpcWtjeWl3b25rYWprZ2ZtIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTE5MzY2MDIsImV4cCI6MjEwNzUxMjYwMn0.JEO_XQbOqxUxiGhosplnyfddHYdPchgRecEJX1yrXc4',
      'apikey', 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InlzdHFpcWtjeWl3b25rYWprZ2ZtIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTE5MzY2MDIsImV4cCI6MjEwNzUxMjYwMn0.JEO_XQbOqxUxiGhosplnyfddHYdPchgRecEJX1yrXc4'
    ),
    timeout_milliseconds := 20000);
end $$;
revoke all on function public.push_dispatch(bigint) from public, anon, authenticated;

-- Bài đang hiển thị và cần gửi?
create or replace function public.post_push_due(p public.posts) returns boolean
language sql stable as $$
  select p.push and p.published and p.pushed_at is null
     and (p.start_at is null or p.start_at <= public.now_ms())
     and (p.end_at is null or p.end_at >= public.now_ms())
$$;

create or replace function public.posts_push_trigger() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if public.post_push_due(new) then perform public.push_dispatch(new.id); end if;
  return null;
end $$;
drop trigger if exists trg_posts_push on public.posts;
create trigger trg_posts_push after insert or update of push, published, start_at, end_at, title, body on public.posts
  for each row execute function public.posts_push_trigger();

-- Bài hẹn giờ / lần gửi trước lỗi: kiểm tra mỗi 5 phút (chỉ bài tạo trong 7 ngày gần đây)
select cron.unschedule(jobid) from cron.job where jobname = 'bs_push_posts';
select cron.schedule('bs_push_posts', '*/5 * * * *', $$
  select public.push_dispatch(p.id) from public.posts p
  where public.post_push_due(p) and p.created_at >= public.now_ms() - 7 * 86400000::bigint
$$);

-- Kiểm tra
select (select count(*) from public.push_subscriptions) as may_nhan_thong_bao,
       (select count(*) from public.posts where pushed_at is null) as bai_chua_gui,
       (select count(*) from cron.job where jobname = 'bs_push_posts') as lich_kiem_tra;
