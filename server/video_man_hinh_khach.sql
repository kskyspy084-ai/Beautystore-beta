-- ============================================================
--  VIDEO QUẢNG CÁO cho MÀN HÌNH KHÁCH: kho lưu video (Supabase Storage "display-media").
--  Admin tải video lên từ web quản lý (mục "Màn hình khách"); màn hình khách tải về lưu trong máy và phát lặp khi chưa có khách.
--  Danh sách phát lưu ở store_settings (key = 'customer_display'), chỉ admin sửa được (theo phân quyền sẵn có).
--  Chạy trong Supabase › SQL Editor. Chạy lại được.
-- ============================================================
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('display-media', 'display-media', true, 52428800, array['video/mp4', 'video/webm', 'video/quicktime'])
on conflict (id) do update set public = true, file_size_limit = 52428800, allowed_mime_types = array['video/mp4', 'video/webm', 'video/quicktime'];

-- Ai cũng xem được (màn hình khách phát video); chỉ QUẢN TRỊ VIÊN tải lên / sửa / xóa
drop policy if exists "display_media_read" on storage.objects;
create policy "display_media_read" on storage.objects for select
  using (bucket_id = 'display-media');
drop policy if exists "display_media_insert" on storage.objects;
create policy "display_media_insert" on storage.objects for insert to authenticated
  with check (bucket_id = 'display-media' and public.is_admin());
drop policy if exists "display_media_update" on storage.objects;
create policy "display_media_update" on storage.objects for update to authenticated
  using (bucket_id = 'display-media' and public.is_admin());
drop policy if exists "display_media_delete" on storage.objects;
create policy "display_media_delete" on storage.objects for delete to authenticated
  using (bucket_id = 'display-media' and public.is_admin());
