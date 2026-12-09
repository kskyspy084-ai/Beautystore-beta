-- Báo mọi máy cài app quản lý (1.17.2+) xóa bản sao dữ liệu trong máy và tải lại toàn bộ từ máy chủ.
-- Dùng sau khi đã xóa / làm sạch dữ liệu trên Supabase. Chạy trong Supabase > SQL Editor.
insert into public.store_settings (key, value) values ('data_epoch', public.now_ms()::text)
on conflict (key) do update set value = excluded.value;
