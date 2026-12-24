-- ============================================================
--  Đơn hàng: tìm theo cả TÊN SẢN PHẨM (đếm tổng / doanh thu khớp với danh sách)
--  Chạy trong Supabase › SQL Editor. Chạy lại được. Chạy SAU don_hang_theo_kho.sql.
-- ============================================================
create index if not exists idx_order_items_order on public.order_items (order_id);

drop function if exists public.orders_summary(bigint, bigint, text, text, text);
create or replace function public.orders_summary(
  p_from bigint, p_to bigint,
  p_search text default null, p_payment text default 'all', p_bank text default 'all', p_warehouse bigint default null)
returns table(total_count bigint, completed_count bigint, completed_total bigint)
language plpgsql stable security definer set search_path = public as $$
begin
  if not public.is_member() then raise exception 'Không có quyền'; end if;
  return query
    select count(*)::bigint,
           count(*) filter (where o.status = 'COMPLETED')::bigint,
           coalesce(sum(o.total) filter (where o.status = 'COMPLETED'), 0)::bigint
    from public.orders o
    where o.created_at >= p_from and o.created_at <= p_to
      and (coalesce(p_search, '') = ''
           or o.code ilike '%' || p_search || '%'
           or o.customer_name ilike '%' || p_search || '%'
           or o.customer_phone ilike '%' || p_search || '%'
           or exists (select 1 from public.order_items i where i.order_id = o.id and i.product_name ilike '%' || p_search || '%'))   -- tìm theo tên sản phẩm
      and (p_payment = 'all' or o.payment_method = p_payment)
      and (p_bank = 'all' or o.bank_account->>'number' = p_bank)
      and (p_warehouse is null or o.warehouse_id = p_warehouse)
      and (public.is_admin() or o.warehouse_id = public.my_warehouse_id());   -- nhân viên: chỉ đơn kho mình
end $$;
revoke all on function public.orders_summary(bigint, bigint, text, text, text, bigint) from public, anon;
grant execute on function public.orders_summary(bigint, bigint, text, text, text, bigint) to authenticated;

notify pgrst, 'reload schema';
