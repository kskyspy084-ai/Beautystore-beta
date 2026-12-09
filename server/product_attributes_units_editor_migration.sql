-- Enable the product editor's attributes and transactional unit-code editor.
-- Run once in Supabase SQL Editor for an existing store.
begin;

alter table public.products
  add column if not exists attributes jsonb not null default '[]'::jsonb;

create or replace function public.save_product_units(p_product_id bigint, p_units jsonb)
returns int
language plpgsql security definer set search_path = public as $$
declare
  v jsonb;
  v_id bigint;
  v_count int := 0;
  v_base_count int;
  v_keep bigint[] := array[]::bigint[];
begin
  if not public.is_admin() then raise exception 'Chỉ quản trị viên được sửa đơn vị sản phẩm'; end if;
  if not exists (select 1 from public.products where id = p_product_id) then raise exception 'Không tìm thấy sản phẩm'; end if;
  if jsonb_typeof(p_units) <> 'array' then raise exception 'Danh sách đơn vị không hợp lệ'; end if;
  select count(*) into v_base_count from jsonb_array_elements(p_units) x where coalesce((x->>'is_base')::boolean, false);
  if v_base_count <> 1 then raise exception 'Cần đúng một đơn vị gốc'; end if;

  for v in select * from jsonb_array_elements(p_units) loop
    if coalesce(nullif(trim(v->>'unit_name'), ''), '') = '' then raise exception 'Tên đơn vị không được để trống'; end if;
    if coalesce((v->>'conversion_factor')::int, 0) < 1 then raise exception 'Tỷ lệ quy đổi phải là số nguyên dương'; end if;
    if coalesce((v->>'is_base')::boolean, false) and (v->>'conversion_factor')::int <> 1 then raise exception 'Đơn vị gốc phải có tỷ lệ 1'; end if;
    v_id := nullif(v->>'id', '')::bigint;
    if v_id is null then
      insert into public.product_units(product_id, unit_name, sku, barcode, conversion_factor, active, sale_price, cost_price, is_base, source_code)
      values(p_product_id, trim(v->>'unit_name'), trim(coalesce(v->>'sku','')), trim(coalesce(v->>'barcode','')),
        (v->>'conversion_factor')::int, coalesce((v->>'active')::boolean,true), greatest(0,coalesce((v->>'sale_price')::bigint,0)),
        greatest(0,coalesce((v->>'cost_price')::bigint,0)), coalesce((v->>'is_base')::boolean,false), coalesce(nullif(v->>'source_code',''),'MANUAL')) returning id into v_id;
    else
      update public.product_units set unit_name=trim(v->>'unit_name'), sku=trim(coalesce(v->>'sku','')), barcode=trim(coalesce(v->>'barcode','')),
        conversion_factor=(v->>'conversion_factor')::int, active=coalesce((v->>'active')::boolean,true),
        sale_price=greatest(0,coalesce((v->>'sale_price')::bigint,0)), cost_price=greatest(0,coalesce((v->>'cost_price')::bigint,0)),
        is_base=coalesce((v->>'is_base')::boolean,false), source_code=coalesce(nullif(v->>'source_code',''),'MANUAL'), updated_at=public.now_ms()
      where id=v_id and product_id=p_product_id;
      if not found then raise exception 'Đơn vị % không thuộc sản phẩm này', v_id; end if;
    end if;
    v_keep := array_append(v_keep, v_id);
    v_count := v_count + 1;
  end loop;

  -- Keep removed unit rows inactive so old invoices can still resolve their unit labels.
  update public.product_units set active=false, updated_at=public.now_ms()
  where product_id=p_product_id and active and not (id = any(v_keep));
  return v_count;
end $$;

revoke all on function public.save_product_units(bigint, jsonb) from public;
grant execute on function public.save_product_units(bigint, jsonb) to authenticated;

commit;
