-- =====================================================================
-- CẢNH BÁO KIOTVIET ĐỔI GIAO DIỆN (tiện ích Chrome "Hỗ trợ chuyển KiotViet" bản 1.9.0+)
-- Tiện ích tự kiểm tra trang bán hàng KiotViet; thấy nút / ô / dữ liệu nó dựa vào bị mất (hoặc lỗi lúc chạy kiểu
-- "không thấy nút…") thì báo về trang Xuất HĐ -> ghi vào đây để mọi máy (kể cả điện thoại) thấy cảnh báo.
-- Chạy lại nhiều lần được. (Đã gộp vào cuối schema.sql.)
-- =====================================================================
create table if not exists public.kiotviet_ui_health (
  id int primary key default 1 check (id = 1),     -- chỉ 1 dòng
  level text not null default 'ok',                -- 'ok' | 'warn' | 'broken'
  problems jsonb not null default '[]'::jsonb,     -- mục hỏng quan trọng / lỗi lúc chạy
  minor jsonb not null default '[]'::jsonb,        -- mục phụ không thấy (có thể chỉ do trạng thái trang)
  notice text not null default '',                 -- VD "KiotViet vừa cập nhật phiên bản"
  ext_version text not null default '',
  checked_at bigint,
  updated_at bigint not null default public.now_ms(),
  updated_by text not null default ''
);
alter table public.kiotviet_ui_health enable row level security;
drop policy if exists p_read on public.kiotviet_ui_health;
create policy p_read on public.kiotviet_ui_health for select to authenticated using (public.is_member());
grant select on public.kiotviet_ui_health to authenticated;

create or replace function public.note_kiotviet_ui_health(p jsonb) returns void
language plpgsql security definer set search_path = public as $$
declare v_level text := coalesce(p->>'level', 'ok');
begin
  if not public.is_member() then raise exception 'Không có quyền'; end if;
  if v_level not in ('ok', 'warn', 'broken') then v_level := 'warn'; end if;
  insert into public.kiotviet_ui_health (id, level, problems, minor, notice, ext_version, checked_at, updated_at, updated_by)
  values (1, v_level,
          case when jsonb_typeof(p->'problems') = 'array' then p->'problems' else '[]'::jsonb end,
          case when jsonb_typeof(p->'minor') = 'array' then p->'minor' else '[]'::jsonb end,
          left(coalesce(p->>'notice', ''), 500), left(coalesce(p->>'version', ''), 20),
          nullif(p->>'at', '')::bigint, public.now_ms(),
          coalesce((select full_name from public.users where auth_id = auth.uid()), ''))
  on conflict (id) do update set level = excluded.level, problems = excluded.problems, minor = excluded.minor,
    notice = excluded.notice, ext_version = excluded.ext_version, checked_at = excluded.checked_at,
    updated_at = excluded.updated_at, updated_by = excluded.updated_by;
end $$;
revoke all on function public.note_kiotviet_ui_health(jsonb) from public, anon;
grant execute on function public.note_kiotviet_ui_health(jsonb) to authenticated;
