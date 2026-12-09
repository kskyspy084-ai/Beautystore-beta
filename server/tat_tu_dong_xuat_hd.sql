-- Tắt việc đơn chuyển khoản tự vào mục Xuất HĐ khi thanh toán.
-- Sau khi chạy: chỉ hóa đơn được bấm "Tạo bản sao lưu" mới vào Xuất HĐ. Bản sao đã có vẫn giữ nguyên.
-- Cách chạy: Supabase -> SQL Editor -> dán toàn bộ file -> Run. Chạy lại nhiều lần không sao.
do $$
declare
  v_def text := pg_get_functiondef('public.checkout(jsonb)'::regprocedure);
begin
  if position('save_kiotviet_transfer_copy' in v_def) = 0 then
    raise notice 'Đã tắt từ trước, không cần làm gì thêm.';
    return;
  end if;
  v_def := regexp_replace(v_def,
    '(--[^\n]*Sao lưu đơn chuyển khoản[^\n]*\n\s*)?if v_method = ''Chuyển khoản'' and nullif\(p->>''code'', ''''\) is null then\s+perform public\.save_kiotviet_transfer_copy\(v_order_id\);\s+end if;',
    '');
  if position('save_kiotviet_transfer_copy' in v_def) > 0 then
    raise exception 'Không nhận diện được đoạn cần tắt trong public.checkout(jsonb), chưa thay đổi gì';
  end if;
  execute v_def;
end $$;

-- Kết quả phải là: da_tat = true
select position('save_kiotviet_transfer_copy' in pg_get_functiondef('public.checkout(jsonb)'::regprocedure)) = 0 as da_tat;
