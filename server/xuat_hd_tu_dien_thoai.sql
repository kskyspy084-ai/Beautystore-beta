-- Xuất HĐ từ điện thoại: điện thoại "gửi yêu cầu", máy tính ở shop (có tiện ích Chrome) tự chuyển sang KiotViet.
-- Trạng thái kiotviet_status: READY (chưa chuyển) -> REQUESTED (điện thoại yêu cầu, chờ máy tính) -> QUEUED (máy tính đang tạo)
--   -> DONE (đã chuyển). Lỗi khi máy tính tạo hóa đơn ghi vào kiotviet_error để điện thoại xem được lý do.
-- Cách chạy: Supabase › SQL Editor › New query › dán toàn bộ file này › Run. Chạy lại nhiều lần được, không mất dữ liệu.
-- (Nội dung này cũng đã có trong schema.sql.)

alter table public.kiotviet_transfer_copies
  add column if not exists kiotviet_error text not null default '',
  add column if not exists kiotviet_requested_at bigint;

-- BEGIN xuat-hd-functions
-- Điện thoại: gửi yêu cầu xuất HĐ (máy tính ở shop sẽ tự chuyển sang KiotViet)
create or replace function public.request_kiotviet_transfer_copies(p_source_order_ids bigint[]) returns integer
language plpgsql security definer set search_path = public as $$
declare v_count integer;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền chuyển hóa đơn'; end if;
  update public.kiotviet_transfer_copies
    set kiotviet_status = 'REQUESTED', kiotviet_requested_at = public.now_ms(), kiotviet_error = '',
        kiotviet_transfer_log = coalesce(kiotviet_transfer_log, '[]'::jsonb) || jsonb_build_array(jsonb_build_object('at', public.now_ms(), 'result', 'REQUESTED'))
    where source_order_id = any(coalesce(p_source_order_ids, '{}'::bigint[]))
      and status = 'COMPLETED' and kiotviet_status = 'READY';
  get diagnostics v_count = row_count;
  return v_count;
end $$;
revoke all on function public.request_kiotviet_transfer_copies(bigint[]) from public, anon;
grant execute on function public.request_kiotviet_transfer_copies(bigint[]) to authenticated;

-- Máy tính (có tiện ích) nhận hóa đơn để tạo trên KiotViet: từ "chưa chuyển" hoặc "điện thoại yêu cầu"
create or replace function public.queue_kiotviet_transfer_copies(p_source_order_ids bigint[]) returns integer
language plpgsql security definer set search_path = public as $$
declare v_count integer;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền chuyển hóa đơn'; end if;
  update public.kiotviet_transfer_copies set kiotviet_status = 'QUEUED', kiotviet_error = ''
    where source_order_id = any(coalesce(p_source_order_ids, '{}'::bigint[]))
      and status = 'COMPLETED' and kiotviet_status in ('READY', 'REQUESTED');   -- hóa đơn đã chuyển (DONE) không được chuyển lại
  get diagnostics v_count = row_count;
  return v_count;
end $$;
revoke all on function public.queue_kiotviet_transfer_copies(bigint[]) from public, anon;
grant execute on function public.queue_kiotviet_transfer_copies(bigint[]) to authenticated;

-- Đưa hóa đơn đang "chờ chuyển" / "chờ máy tính xuất" về "chưa chuyển" (phiên bị hủy / kẹt, hoặc hủy yêu cầu) để chọn chuyển lại
create or replace function public.unqueue_kiotviet_transfer_copies(p_source_order_ids bigint[]) returns integer
language plpgsql security definer set search_path = public as $$
declare v_count integer;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền chuyển hóa đơn'; end if;
  update public.kiotviet_transfer_copies
    set kiotviet_status = 'READY', kiotviet_error = '',
        kiotviet_transfer_log = coalesce(kiotviet_transfer_log, '[]'::jsonb) || jsonb_build_array(jsonb_build_object('at', public.now_ms(), 'result', 'UNQUEUED'))
    where source_order_id = any(coalesce(p_source_order_ids, '{}'::bigint[])) and kiotviet_status in ('QUEUED', 'REQUESTED');
  get diagnostics v_count = row_count;
  return v_count;
end $$;
revoke all on function public.unqueue_kiotviet_transfer_copies(bigint[]) from public, anon;
grant execute on function public.unqueue_kiotviet_transfer_copies(bigint[]) to authenticated;

create or replace function public.record_kiotviet_transfer_result(p_source_order_id bigint, p_invoice_code text default '') returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền ghi nhật ký KiotViet'; end if;
  update public.kiotviet_transfer_copies
    set kiotviet_status = 'DONE', kiotviet_error = '',
        kiotviet_invoice_code = coalesce(nullif(btrim(p_invoice_code), ''), kiotviet_invoice_code),
        kiotviet_transferred_at = public.now_ms(),
        kiotviet_transfer_log = coalesce(kiotviet_transfer_log, '[]'::jsonb) || jsonb_build_array(jsonb_build_object(
          'at', public.now_ms(), 'result', 'DONE', 'invoice_code', coalesce(nullif(btrim(p_invoice_code), ''), '')
        ))
    where source_order_id = p_source_order_id and kiotviet_status in ('QUEUED', 'READY', 'REQUESTED');
  if not found then
    -- Ghi nhận lặp lại (tiện ích gửi lại kết quả) -> bỏ qua, không báo lỗi
    if exists (select 1 from public.kiotviet_transfer_copies where source_order_id = p_source_order_id and kiotviet_status = 'DONE') then return; end if;
    raise exception 'Không tìm thấy bản sao hóa đơn cần ghi nhận';
  end if;
end $$;
revoke all on function public.record_kiotviet_transfer_result(bigint, text) from public, anon;
grant execute on function public.record_kiotviet_transfer_result(bigint, text) to authenticated;

-- Máy tính báo lỗi khi tạo hóa đơn trên KiotViet (tiện ích dừng): ghi lý do để điện thoại xem; trạng thái giữ nguyên
create or replace function public.note_kiotviet_transfer_error(p_source_order_id bigint, p_error text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền ghi nhật ký KiotViet'; end if;
  update public.kiotviet_transfer_copies
    set kiotviet_error = left(coalesce(p_error, ''), 1000),
        kiotviet_transfer_log = coalesce(kiotviet_transfer_log, '[]'::jsonb) || jsonb_build_array(jsonb_build_object('at', public.now_ms(), 'result', 'ERROR', 'error', left(coalesce(p_error, ''), 1000)))
    where source_order_id = p_source_order_id and kiotviet_status <> 'DONE';
end $$;
revoke all on function public.note_kiotviet_transfer_error(bigint, text) from public, anon;
grant execute on function public.note_kiotviet_transfer_error(bigint, text) to authenticated;
-- END xuat-hd-functions

-- Realtime: máy trạm (máy tính ở shop) nhận lệnh xuất HĐ từ điện thoại ngay lập tức, điện thoại thấy trạng thái đổi ngay
do $$ begin
  if exists (select 1 from pg_publication where pubname = 'supabase_realtime')
     and not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'kiotviet_transfer_copies') then
    alter publication supabase_realtime add table public.kiotviet_transfer_copies;
  end if;
end $$;


notify pgrst, 'reload schema';
