-- =====================================================================
-- THÔNG BÁO TIN NHẮN LÊN ĐIỆN THOẠI (WEB PUSH)
-- Khách nhắn -> điện thoại / máy tính của nhân viên đã bật thông báo trên web quản lý.
-- Shop trả lời -> điện thoại của khách đã bật thông báo trên trang khách.
-- Cần chạy trước: thông báo đẩy (thong_bao_day.sql) và chat (chat_khach.sql). Việc gửi do Edge Function "send-chat-push" làm
-- (mã ở supabase/functions/send-chat-push/index.ts). Chạy lại nhiều lần được. (Đã gộp vào cuối schema.sql.)
-- =====================================================================
create extension if not exists pg_net;

-- Máy của nhân viên: để bảng riêng vì bài đăng / khuyến mãi được gửi tới MỌI máy trong push_subscriptions
create table if not exists public.staff_push_subscriptions (
  endpoint text primary key,
  auth_id uuid not null,
  p256dh text not null,
  auth text not null,
  ua text not null default '',
  created_at bigint not null default public.now_ms(),
  last_ok_at bigint
);
alter table public.staff_push_subscriptions enable row level security;   -- không ai đọc trực tiếp, chỉ qua hàm
revoke all on public.staff_push_subscriptions from anon, authenticated;
grant select, insert, update, delete on public.staff_push_subscriptions to service_role;

create or replace function public.staff_push_subscribe(p_endpoint text, p_p256dh text, p_auth text, p_ua text default '') returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.is_member() then raise exception 'Chỉ nhân viên shop được bật thông báo này'; end if;
  if coalesce(p_endpoint, '') !~ '^https://' or coalesce(p_p256dh, '') = '' or coalesce(p_auth, '') = '' then
    raise exception 'Đăng ký thông báo không hợp lệ';
  end if;
  insert into public.staff_push_subscriptions (endpoint, auth_id, p256dh, auth, ua)
  values (p_endpoint, auth.uid(), p_p256dh, p_auth, left(coalesce(p_ua, ''), 300))
  on conflict (endpoint) do update set auth_id = excluded.auth_id, p256dh = excluded.p256dh, auth = excluded.auth, ua = excluded.ua;
end $$;
revoke all on function public.staff_push_subscribe(text, text, text, text) from public, anon;
grant execute on function public.staff_push_subscribe(text, text, text, text) to authenticated;

-- Mỗi tin chỉ báo 1 lần (Edge Function ghi thời điểm trước khi gửi)
alter table public.chat_messages add column if not exists pushed_at bigint;
grant select, update on public.chat_messages to service_role;
grant select on public.chat_threads, public.users to service_role;

-- Có tin mới -> gọi Edge Function. Lỗi thông báo không bao giờ được làm hỏng việc gửi tin.
create or replace function public.chat_push_trigger() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  begin
    perform net.http_post(
      url := 'https://ystqiqkcyiwonkajkgfm.supabase.co/functions/v1/send-chat-push',
      body := jsonb_build_object('message_id', new.id),
      headers := jsonb_build_object(
        'Content-Type', 'application/json',
        'Authorization', 'Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InlzdHFpcWtjeWl3b25rYWprZ2ZtIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTE5MzY2MDIsImV4cCI6MjEwNzUxMjYwMn0.JEO_XQbOqxUxiGhosplnyfddHYdPchgRecEJX1yrXc4',
        'apikey', 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InlzdHFpcWtjeWl3b25rYWprZ2ZtIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTE5MzY2MDIsImV4cCI6MjEwNzUxMjYwMn0.JEO_XQbOqxUxiGhosplnyfddHYdPchgRecEJX1yrXc4'
      ),
      timeout_milliseconds := 20000);
  exception when others then
    raise warning 'Không gọi được thông báo tin nhắn: %', sqlerrm;
  end;
  return null;
end $$;
revoke all on function public.chat_push_trigger() from public, anon, authenticated;
drop trigger if exists trg_chat_push on public.chat_messages;
create trigger trg_chat_push after insert on public.chat_messages
  for each row execute function public.chat_push_trigger();
