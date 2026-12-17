-- ============================================================
--  GẮN KHO VÀO TÀI KHOẢN (admin phân kho cho nhân viên / quản lý)
--  Chạy MỘT LẦN sau chi_nhanh_kho.sql.
-- ============================================================

-- Mỗi tài khoản gắn 1 kho làm việc mặc định (null = chưa gán -> dùng kho mặc định)
alter table public.users add column if not exists warehouse_id bigint references public.warehouses(id);

-- Lưu vai trò, quyền, trạng thái, họ tên, KHO. p: {id, role, permissions[], active, full_name, warehouse_id}
create or replace function public.admin_save_staff(p jsonb) returns void
language plpgsql security definer set search_path = public as $$
declare u public.users; v_role text := upper(coalesce(p->>'role', 'STAFF')); v_active boolean := coalesce((p->>'active')::boolean, true); v_perms text[];
begin
  if not public.is_admin() then raise exception 'Chỉ quản trị viên được quản lý nhân viên'; end if;
  select * into u from public.users where id = (p->>'id')::bigint for update;
  if not found or u.auth_id is null then raise exception 'Không tìm thấy nhân viên'; end if;
  if v_role not in ('ADMIN', 'STAFF') then raise exception 'Vai trò không hợp lệ'; end if;
  if u.auth_id = auth.uid() and (v_role <> 'ADMIN' or not v_active) then
    raise exception 'Không thể tự hạ quyền hoặc tự khóa tài khoản của chính mình';
  end if;
  select coalesce(array_agg(distinct x), '{}') into v_perms
  from jsonb_array_elements_text(coalesce(p->'permissions', '[]'::jsonb)) x where x = any (public.all_permissions());
  update public.users set role = v_role, active = v_active, permissions = v_perms,
         full_name = coalesce(nullif(trim(p->>'full_name'), ''), full_name),
         warehouse_id = case when p ? 'warehouse_id' then nullif(p->>'warehouse_id','')::bigint else warehouse_id end
  where id = u.id;
  if not exists (select 1 from public.users where role = 'ADMIN' and active and auth_id is not null) then
    raise exception 'Phải còn ít nhất một quản trị viên đang hoạt động';
  end if;
end $$;
