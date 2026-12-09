-- Tắt máy tính ở quầy từ điện thoại (web quản lý › Cài đặt › Tắt máy quầy từ xa).
-- Máy quầy chạy chương trình nhỏ (tải ở web quản lý) cứ 15 giây hỏi pc_poll: có lệnh thì tắt máy / hủy tắt máy.
-- Mỗi máy có mã bí mật riêng (chỉ lưu bản băm SHA-256), người ngoài không ra lệnh hay giả máy được.
-- Chạy 1 lần trong Supabase › SQL Editor. Chạy lại nhiều lần không sao.
begin;

create table if not exists public.pc_devices (
  id uuid primary key default gen_random_uuid(),
  name text not null,
  secret_hash text not null,
  created_at bigint not null default public.now_ms(),
  last_seen bigint,                 -- lần cuối máy hỏi lệnh (đang bật nếu trong ~1 phút)
  pending text,                     -- 'shutdown' | 'cancel' | null
  pending_at bigint,
  pending_by text,
  done_at bigint,                   -- lúc máy nhận lệnh gần nhất
  done_cmd text
);
alter table public.pc_devices enable row level security;     -- không ai đọc / sửa trực tiếp, chỉ qua các hàm dưới
revoke all on public.pc_devices from anon, authenticated;

-- Quản trị viên: thêm máy (mã bí mật do web quản lý tạo ngẫu nhiên, chỉ hiện trong file cài)
create or replace function public.pc_register(p_name text, p_secret text)
returns uuid language plpgsql security definer set search_path = public as $$
declare v uuid;
begin
  if not public.is_admin() then raise exception 'Chỉ quản trị viên được thêm máy'; end if;
  if length(coalesce(p_secret, '')) < 32 then raise exception 'Mã bí mật không hợp lệ'; end if;
  insert into public.pc_devices (name, secret_hash)
    values (coalesce(nullif(trim(p_name), ''), 'Máy quầy'), encode(sha256(convert_to(p_secret, 'UTF8')), 'hex'))
    returning id into v;
  return v;
end $$;

-- Quản trị viên: danh sách máy + trạng thái
create or replace function public.pc_list()
returns table (id uuid, name text, last_seen bigint, pending text, pending_at bigint, done_at bigint, done_cmd text, now_ms bigint)
language plpgsql stable security definer set search_path = public as $$
begin
  if not public.is_admin() then raise exception 'Chỉ quản trị viên'; end if;
  return query select d.id, d.name, d.last_seen, d.pending, d.pending_at, d.done_at, d.done_cmd, public.now_ms()
    from public.pc_devices d order by d.created_at;
end $$;

-- Quản trị viên: ra lệnh ('shutdown' | 'cancel' | 'none' = bỏ lệnh chưa gửi) hoặc xóa máy ('delete')
create or replace function public.pc_command(p_id uuid, p_cmd text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not public.is_admin() then raise exception 'Chỉ quản trị viên'; end if;
  if p_cmd = 'delete' then delete from public.pc_devices where id = p_id; return; end if;
  if p_cmd not in ('shutdown', 'cancel', 'none') then raise exception 'Lệnh không hợp lệ'; end if;
  update public.pc_devices
     set pending = nullif(p_cmd, 'none'), pending_at = public.now_ms(),
         pending_by = (select coalesce(nullif(u.full_name, ''), u.username) from public.users u where u.auth_id = auth.uid())
   where id = p_id;
  if not found then raise exception 'Không tìm thấy máy'; end if;
end $$;

-- Máy quầy hỏi lệnh (không cần đăng nhập, cần đúng mã bí mật). Lệnh cũ hơn 3 phút bỏ qua:
-- tránh trường hợp máy đang tắt, sáng hôm sau bật lên lại nhận lệnh tắt cũ.
create or replace function public.pc_poll(p_id uuid, p_secret text)
returns text language plpgsql security definer set search_path = public as $$
declare d public.pc_devices; v_now bigint := public.now_ms(); v_cmd text;
begin
  select * into d from public.pc_devices where id = p_id and secret_hash = encode(sha256(convert_to(coalesce(p_secret, ''), 'UTF8')), 'hex');
  if not found then return 'unknown'; end if;
  v_cmd := case when d.pending is not null and v_now - coalesce(d.pending_at, 0) <= 180000 then d.pending end;
  update public.pc_devices
     set last_seen = v_now, pending = null,
         done_at = case when v_cmd is not null then v_now else done_at end,
         done_cmd = coalesce(v_cmd, done_cmd)
   where id = d.id;
  return coalesce(v_cmd, 'none');
end $$;

revoke all on function public.pc_register(text, text), public.pc_list(), public.pc_command(uuid, text) from public, anon;
grant execute on function public.pc_register(text, text), public.pc_list(), public.pc_command(uuid, text) to authenticated;
revoke all on function public.pc_poll(uuid, text) from public;
grant execute on function public.pc_poll(uuid, text) to anon, authenticated;

commit;

-- Kiểm tra: các máy đã thêm
select id, name, last_seen from public.pc_devices order by created_at;
