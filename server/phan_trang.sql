-- ============================================================
--  Tóm tắt đơn hàng cho phân trang từ máy chủ
--  Mục Đơn hàng không còn tải HẾT đơn về trình duyệt; nó chỉ tải
--  từng trang. Hàm này tính tổng số đơn + doanh thu NGAY TRÊN MÁY CHỦ
--  nên dù có vài trăm nghìn đơn vẫn nhẹ.
--  Chạy một lần trong Supabase › SQL Editor.
-- ============================================================
create or replace function public.orders_summary(
  p_from bigint, p_to bigint,
  p_search text default null, p_payment text default 'all', p_bank text default 'all')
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
           or o.customer_phone ilike '%' || p_search || '%')
      and (p_payment = 'all' or o.payment_method = p_payment)
      and (p_bank = 'all' or o.bank_account->>'number' = p_bank);
end $$;
revoke all on function public.orders_summary(bigint, bigint, text, text, text) from public, anon;
grant execute on function public.orders_summary(bigint, bigint, text, text, text) to authenticated;
