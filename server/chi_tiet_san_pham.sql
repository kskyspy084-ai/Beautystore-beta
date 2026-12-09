-- "Chi tiết sản phẩm" trên web khách (giới thiệu, công dụng, thành phần, cách dùng, phù hợp, quy cách, xuất xứ, lưu ý).
-- Nội dung do Claude viết (web quản lý › Sản phẩm › "Chi tiết sản phẩm bằng AI") hoặc nhân viên tự sửa.
-- Chạy 1 lần trong Supabase › SQL Editor. Chạy lại nhiều lần không sao.
begin;

alter table public.products add column if not exists details jsonb;          -- null = chưa có chi tiết
alter table public.products add column if not exists details_src text;       -- 'ai' | 'ai-web' | 'staff'
alter table public.products add column if not exists details_at bigint;

-- Web khách đọc chi tiết riêng (không nhét vào v_catalog để danh sách sản phẩm vẫn nhẹ)
create or replace view public.v_product_details as
  select p.id, p.details, p.details_at
  from public.products p
  where p.active and p.details is not null;
grant select on public.v_product_details to anon, authenticated;

-- Lưu chi tiết: nhân viên có quyền "Sản phẩm". Không đụng các cột khác của sản phẩm.
-- p_details = null: xóa chi tiết (để tạo lại)
create or replace function public.save_product_details(p_id bigint, p_details jsonb, p_src text default 'staff')
returns void language plpgsql security definer set search_path = public as $$
begin
  if not public.has_perm('products') then raise exception 'Không có quyền sửa sản phẩm'; end if;
  if p_details is not null and jsonb_typeof(p_details) <> 'object' then raise exception 'Chi tiết không hợp lệ'; end if;
  update public.products
     set details = p_details,
         details_src = case when p_details is null then null else coalesce(nullif(p_src, ''), 'staff') end,
         details_at = case when p_details is null then null else public.now_ms() end
   where id = p_id;
end $$;
revoke all on function public.save_product_details(bigint, jsonb, text) from public, anon;
grant execute on function public.save_product_details(bigint, jsonb, text) to authenticated;

commit;

-- Kiểm tra: số sản phẩm đã có / chưa có chi tiết
select count(*) filter (where details is not null) as da_co, count(*) filter (where details is null) as chua_co
from public.products where active;
