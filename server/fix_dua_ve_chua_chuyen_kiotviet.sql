-- Sửa lỗi "Could not find the function public.unqueue_kiotviet_transfer_copies(p_source_order_ids) in the schema cache"
-- khi bấm "Đưa về chưa chuyển" trên trang Hóa đơn chuyển KiotViet.
-- Nguyên nhân: máy chủ Supabase chưa được cập nhật hàm này (có trong schema.sql bản mới).
-- Cách chạy: Supabase › SQL Editor › New query › dán toàn bộ file này › Run. Chạy lại nhiều lần được, không mất dữ liệu.

-- Đưa hóa đơn đang "chờ chuyển" về "chưa chuyển" (phiên trong tiện ích bị hủy / kẹt) để chọn chuyển lại
create or replace function public.unqueue_kiotviet_transfer_copies(p_source_order_ids bigint[]) returns integer
language plpgsql security definer set search_path = public as $$
declare v_count integer;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền chuyển hóa đơn'; end if;
  update public.kiotviet_transfer_copies
    set kiotviet_status = 'READY',
        kiotviet_transfer_log = coalesce(kiotviet_transfer_log, '[]'::jsonb) || jsonb_build_array(jsonb_build_object('at', public.now_ms(), 'result', 'UNQUEUED'))
    where source_order_id = any(coalesce(p_source_order_ids, '{}'::bigint[])) and kiotviet_status = 'QUEUED';
  get diagnostics v_count = row_count;
  return v_count;
end $$;
revoke all on function public.unqueue_kiotviet_transfer_copies(bigint[]) from public, anon;
grant execute on function public.unqueue_kiotviet_transfer_copies(bigint[]) to authenticated;

-- Báo máy chủ API nạp lại danh sách hàm ngay (không phải chờ)
notify pgrst, 'reload schema';
