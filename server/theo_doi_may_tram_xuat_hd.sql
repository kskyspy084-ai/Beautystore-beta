-- =====================================================================
-- THEO DÕI MÁY TRẠM XUẤT HĐ TỪ WEB QUẢN LÝ (tiện ích Chrome "Hỗ trợ chuyển KiotViet" bản 1.18.0+)
-- - Máy trạm (Chrome có tiện ích, đăng nhập máy trạm) mỗi phút báo tình hình: đang chờ / đang xuất x/y,
--   hóa đơn đang làm, lỗi, phiên đứng quá lâu, cửa sổ KiotViet ngầm bị đóng...
-- - Web Xuất HĐ xem được, bấm "Hủy phiên" -> máy trạm nhận lệnh ở lần báo kế tiếp (≤ 1 phút), đóng phiên.
-- - Hóa đơn lỗi / kẹt: "Thử lại" đưa về "Chờ máy tính xuất" để máy trạm làm lại.
-- Cách chạy: Supabase › SQL Editor › New query › dán toàn bộ file này › Run. Chạy lại nhiều lần được, không mất dữ liệu.
-- Cần có trước: xuat_hd_tu_dien_thoai.sql (cột kiotviet_error, kiotviet_requested_at).
-- =====================================================================
create table if not exists public.kiotviet_stations (
  auth_id uuid primary key,                         -- tài khoản máy trạm (đăng nhập trong khung tiện ích)
  name text not null default '',
  ext_version text not null default '',
  enabled boolean not null default false,           -- "Máy này tự xuất HĐ"
  info text not null default '',                    -- dòng tình trạng tiện ích đang hiện
  busy boolean not null default false,              -- đang có phiên chưa xong
  total int not null default 0,
  done int not null default 0,
  current_id bigint,                                -- hóa đơn đang xuất
  current_code text not null default '',
  order_ids jsonb not null default '[]'::jsonb,     -- các hóa đơn trong phiên
  stuck_error text not null default '',             -- lỗi làm phiên dừng
  worker_open boolean not null default false,       -- cửa sổ KiotViet ngầm đang mở
  started_at bigint,
  progress_at bigint,                               -- lần cuối phiên tiến lên
  reported_at bigint,                               -- lần cuối máy trạm báo về (nhịp tim)
  cancel_requested_at bigint,                       -- web bấm "Hủy phiên"
  cancel_requested_by text not null default '',
  cancel_done_at bigint,                            -- máy trạm đã hủy xong
  cancel_note text not null default ''
);
alter table public.kiotviet_stations enable row level security;
drop policy if exists p_read on public.kiotviet_stations;
create policy p_read on public.kiotviet_stations for select to authenticated using (public.is_member());
grant select on public.kiotviet_stations to authenticated;

-- Máy trạm báo tình hình. Trả về lệnh đang chờ (hủy phiên) để máy trạm làm.
create or replace function public.report_kiotviet_station(p jsonb) returns jsonb
language plpgsql security definer set search_path = public as $$
declare r public.kiotviet_stations;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền chuyển hóa đơn'; end if;
  insert into public.kiotviet_stations as s (auth_id, name, ext_version, enabled, info, busy, total, done, current_id, current_code,
      order_ids, stuck_error, worker_open, started_at, progress_at, reported_at)
  values (auth.uid(),
    coalesce((select full_name from public.users where auth_id = auth.uid()), ''),
    left(coalesce(p->>'version', ''), 20), coalesce((p->>'enabled')::boolean, false), left(coalesce(p->>'info', ''), 500),
    coalesce((p->>'busy')::boolean, false), coalesce((p->>'total')::int, 0), coalesce((p->>'done')::int, 0),
    nullif(p->>'current_id', '')::bigint, left(coalesce(p->>'current_code', ''), 50),
    case when jsonb_typeof(p->'order_ids') = 'array' then p->'order_ids' else '[]'::jsonb end,
    left(coalesce(p->>'stuck_error', ''), 500), coalesce((p->>'worker_open')::boolean, false),
    nullif(p->>'started_at', '')::bigint, nullif(p->>'progress_at', '')::bigint, public.now_ms())
  on conflict (auth_id) do update set name = excluded.name, ext_version = excluded.ext_version, enabled = excluded.enabled,
    info = excluded.info, busy = excluded.busy, total = excluded.total, done = excluded.done, current_id = excluded.current_id,
    current_code = excluded.current_code, order_ids = excluded.order_ids, stuck_error = excluded.stuck_error,
    worker_open = excluded.worker_open, started_at = excluded.started_at, progress_at = excluded.progress_at,
    reported_at = excluded.reported_at
  returning * into r;
  return jsonb_build_object('cancel_requested_at', r.cancel_requested_at, 'cancel_done_at', r.cancel_done_at);
end $$;
revoke all on function public.report_kiotviet_station(jsonb) from public, anon;
grant execute on function public.report_kiotviet_station(jsonb) to authenticated;

-- Máy trạm báo đã hủy phiên theo lệnh
create or replace function public.ack_kiotviet_station_cancel(p_note text default '') returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền chuyển hóa đơn'; end if;
  update public.kiotviet_stations set cancel_done_at = public.now_ms(), cancel_note = left(coalesce(p_note, ''), 500),
    busy = false, total = 0, done = 0, current_id = null, current_code = '', order_ids = '[]'::jsonb, stuck_error = ''
  where auth_id = auth.uid();
end $$;
revoke all on function public.ack_kiotviet_station_cancel(text) from public, anon;
grant execute on function public.ack_kiotviet_station_cancel(text) to authenticated;

-- Web: ra lệnh hủy phiên đang chạy / đang kẹt trên máy trạm
create or replace function public.request_kiotviet_station_cancel(p_auth_id uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền chuyển hóa đơn'; end if;
  update public.kiotviet_stations set cancel_requested_at = public.now_ms(), cancel_done_at = null, cancel_note = '',
    cancel_requested_by = coalesce((select full_name from public.users where auth_id = auth.uid()), '')
  where auth_id = p_auth_id;
  if not found then raise exception 'Không thấy máy trạm này'; end if;
end $$;
revoke all on function public.request_kiotviet_station_cancel(uuid) from public, anon;
grant execute on function public.request_kiotviet_station_cancel(uuid) to authenticated;

-- Web: làm lại hóa đơn lỗi / kẹt -> "Chờ máy tính xuất" (máy trạm tự nhận). Hóa đơn đã chuyển (DONE) không đụng tới.
create or replace function public.retry_kiotviet_transfer_copies(p_source_order_ids bigint[]) returns integer
language plpgsql security definer set search_path = public as $$
declare v_count integer;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền chuyển hóa đơn'; end if;
  update public.kiotviet_transfer_copies
    set kiotviet_status = 'REQUESTED', kiotviet_requested_at = public.now_ms(), kiotviet_error = '',
        kiotviet_transfer_log = coalesce(kiotviet_transfer_log, '[]'::jsonb) || jsonb_build_array(jsonb_build_object('at', public.now_ms(), 'result', 'RETRY'))
    where source_order_id = any(coalesce(p_source_order_ids, '{}'::bigint[]))
      and status = 'COMPLETED' and kiotviet_status in ('READY', 'REQUESTED', 'QUEUED');
  get diagnostics v_count = row_count;
  return v_count;
end $$;
revoke all on function public.retry_kiotviet_transfer_copies(bigint[]) from public, anon;
grant execute on function public.retry_kiotviet_transfer_copies(bigint[]) to authenticated;

-- Realtime: web thấy tình hình máy trạm đổi ngay
do $$ begin
  if exists (select 1 from pg_publication where pubname = 'supabase_realtime')
     and not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'kiotviet_stations') then
    alter publication supabase_realtime add table public.kiotviet_stations;
  end if;
end $$;

notify pgrst, 'reload schema';
