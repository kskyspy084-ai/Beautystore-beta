-- ============================================================
--  MÀN HÌNH KHÁCH: hiện mã QR chuyển khoản (đúng số tiền, nội dung) trên một máy riêng đặt trước quầy.
--  Trang Bán hàng bấm "Mã QR chuyển khoản" -> ghi vào bảng này (mỗi kho một dòng) -> màn hình khách của kho đó tự hiện.
--  Chạy trong Supabase › SQL Editor. Chạy lại được. Cần chạy SAU phan_quyen_theo_kho.sql (dùng wh_allowed).
-- ============================================================
create table if not exists public.qr_display (
  warehouse_id bigint primary key,
  payload jsonb,                                   -- { kind: 'qr' | 'paid' | 'idle', bank:{bank,number,name}, amount, content, at }
  updated_at bigint not null default public.now_ms(),
  updated_by text not null default ''
);
alter table public.qr_display enable row level security;
drop policy if exists p_read on public.qr_display;
create policy p_read on public.qr_display for select to authenticated using ((select public.is_member()));
-- Không có quyền ghi trực tiếp: chỉ ghi qua hàm dưới (nhân viên chỉ ghi được màn hình khách của kho mình)

create or replace function public.qr_display_set(p_warehouse_id bigint, p jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.is_member() then raise exception 'Không có quyền'; end if;
  if p_warehouse_id is null then raise exception 'Thiếu kho'; end if;
  if not public.wh_allowed(p_warehouse_id) then raise exception 'Chỉ được hiện mã trên màn hình khách của kho mình'; end if;
  insert into public.qr_display (warehouse_id, payload, updated_at, updated_by)
  values (p_warehouse_id, p, public.now_ms(), coalesce((select full_name from public.users where auth_id = auth.uid()), ''))
  on conflict (warehouse_id) do update set payload = excluded.payload, updated_at = excluded.updated_at, updated_by = excluded.updated_by;
end $$;
revoke all on function public.qr_display_set(bigint, jsonb) from public, anon;
grant execute on function public.qr_display_set(bigint, jsonb) to authenticated;

-- Màn hình khách nhận thay đổi ngay (realtime)
do $$ begin
  alter publication supabase_realtime add table public.qr_display;
exception when duplicate_object then null; end $$;

notify pgrst, 'reload schema';
