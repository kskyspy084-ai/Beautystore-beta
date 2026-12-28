-- ============================================================
--  ĐIỀU KHIỂN MÀN HÌNH KHÁCH từ web quản lý: phát / dừng / chuyển video, và xem máy ở quầy đang làm gì.
--  Mỗi kho một dòng: command = lệnh từ web (chỉ admin), status = máy ở quầy báo về (video đang phát, đã tải xong chưa…).
--  Chạy trong Supabase › SQL Editor. Chạy lại được. Chạy SAU man_hinh_khach.sql.
-- ============================================================
create table if not exists public.display_state (
  warehouse_id bigint primary key,
  command jsonb,                 -- { action: 'play' | 'pause' | 'next' | 'prev' | 'goto' | 'mute' | 'unmute' | 'reload', index, at }
  command_at bigint,
  status jsonb,                  -- { playing, paused, index, name, muted, videos: [{ id, name, state, pct }], at }
  status_at bigint
);
alter table public.display_state enable row level security;
drop policy if exists p_read on public.display_state;
create policy p_read on public.display_state for select to authenticated using ((select public.is_member()));

-- Web quản lý gửi lệnh (chỉ quản trị viên)
create or replace function public.display_command(p_warehouse_id bigint, p jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.is_admin() then raise exception 'Chỉ quản trị viên điều khiển màn hình khách'; end if;
  if p_warehouse_id is null then raise exception 'Thiếu kho'; end if;
  insert into public.display_state (warehouse_id, command, command_at) values (p_warehouse_id, p, public.now_ms())
  on conflict (warehouse_id) do update set command = excluded.command, command_at = excluded.command_at;
end $$;
revoke all on function public.display_command(bigint, jsonb) from public, anon;
grant execute on function public.display_command(bigint, jsonb) to authenticated;

-- Máy ở quầy báo tình trạng (tài khoản của kho đó)
create or replace function public.display_report(p_warehouse_id bigint, p jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.is_member() then raise exception 'Không có quyền'; end if;
  if p_warehouse_id is null or not public.wh_allowed(p_warehouse_id) then raise exception 'Không đúng kho'; end if;
  insert into public.display_state (warehouse_id, status, status_at) values (p_warehouse_id, p, public.now_ms())
  on conflict (warehouse_id) do update set status = excluded.status, status_at = excluded.status_at;
end $$;
revoke all on function public.display_report(bigint, jsonb) from public, anon;
grant execute on function public.display_report(bigint, jsonb) to authenticated;

do $$ begin
  alter publication supabase_realtime add table public.display_state;
exception when duplicate_object then null; end $$;

notify pgrst, 'reload schema';
