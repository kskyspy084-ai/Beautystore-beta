-- ============================================================
--  ĐƠN HÀNG THEO KHO: mỗi đơn ghi kho đã bán (và chi nhánh của kho đó)
--  Chạy MỘT LẦN sau chi_nhanh_kho.sql. Chạy lại được.
--  Nhân viên chỉ xem đơn của kho mình (admin xem tất cả). Đơn cũ dồn về Kho chính. checkout chỉ thêm 1 dòng ghi nhớ kho đang bán;
--  phần tính tiền / trừ kho giữ nguyên.
-- ============================================================

-- 1) Cột kho của đơn + dồn đơn cũ về kho mặc định
alter table public.orders add column if not exists warehouse_id bigint references public.warehouses(id);
update public.orders set warehouse_id = (select id from public.warehouses where is_default order by id limit 1)
 where warehouse_id is null;
create index if not exists idx_orders_warehouse on public.orders (warehouse_id, created_at);

-- 2) Trigger: kho của đơn = kho đang bán (checkout đặt app.wh), chi nhánh = chi nhánh của kho đó
create or replace function public.default_order_branch() returns trigger
language plpgsql security definer set search_path = public as $fn$
declare v_wh bigint;
begin
  if new.warehouse_id is null then
    v_wh := nullif(current_setting('app.wh', true), '')::bigint;
    new.warehouse_id := coalesce(v_wh, (select id from public.warehouses where is_default order by id limit 1));
  end if;
  if new.branch_id is null then
    new.branch_id := coalesce((select branch_id from public.warehouses where id = new.warehouse_id),
                              (select id from public.branches where is_default order by id limit 1));
  end if;
  return new;
end $fn$;
drop trigger if exists trg_default_order_branch on public.orders;
create trigger trg_default_order_branch before insert on public.orders
  for each row execute function public.default_order_branch();

-- 3) Tóm tắt đơn hàng: thêm lọc theo kho (p_warehouse, bỏ trống = mọi kho)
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
           or o.customer_phone ilike '%' || p_search || '%')
      and (p_payment = 'all' or o.payment_method = p_payment)
      and (p_bank = 'all' or o.bank_account->>'number' = p_bank)
      and (p_warehouse is null or o.warehouse_id = p_warehouse)
      and (public.is_admin() or o.warehouse_id = public.my_warehouse_id());   -- nhân viên: chỉ đơn kho mình
end $$;
revoke all on function public.orders_summary(bigint, bigint, text, text, text, bigint) from public, anon;
grant execute on function public.orders_summary(bigint, bigint, text, text, text, bigint) to authenticated;

-- 4) Bán hàng (checkout): giữ nguyên, chỉ thêm dòng set_config('app.wh', ...)
create or replace function public.checkout(p jsonb) returns bigint
language plpgsql security definer set search_path = public as $$
declare
  v_user public.users;
  v_created bigint := coalesce((p->>'created_at')::bigint, public.now_ms());
  v_today bigint;
  v_deduct boolean := coalesce((p->>'deduct_stock')::boolean, true);
  v_award boolean := coalesce((p->>'award_points')::boolean, coalesce((p->>'deduct_stock')::boolean, true));
  v_discount bigint := coalesce((p->>'discount')::bigint, 0);
  v_points int := coalesce((p->>'points_used')::int, 0);
  v_method text := coalesce(nullif(p->>'payment_method', ''), 'Tiền mặt');
  v_paid bigint := coalesce((p->>'amount_paid')::bigint, 0);
  v_note text := coalesce(p->>'note', '');
  v_code text := nullif(p->>'code', '');
  v_cus public.customers;
  v_has_cus boolean := false;
  v_line jsonb;
  v_prod public.products;
  v_b public.batches;
  v_qty int; v_stock_qty int; v_factor int := 1; v_unit public.product_units; v_price bigint; v_rem int; v_take int; v_avail int;
  v_sub bigint := 0; v_cost bigint := 0; v_total bigint; v_earned int := 0;
  v_items jsonb := '[]'::jsonb;
  v_reduction bigint; v_used bigint := 0; v_largest int := 0; v_largest_amt bigint := -1; v_amt bigint; v_share bigint; i int;
  v_order_id bigint;
  -- tích điểm
  v_cfg jsonb; v_enabled boolean; v_point_value bigint; v_earn_step bigint; v_point_money bigint := 0;
  v_tier public.loyalty_tiers; v_promo_mult double precision := 1; v_bonus bigint := 0; v_detail text := '';
  v_deal bigint;
  v_deal_id bigint; v_from_res boolean; v_dl public.product_deals; v_deal_updates jsonb := '[]'::jsonb; v_du jsonb;
  -- chọn lô: lô nhân viên chỉ định cho dòng; số đã lấy từ mỗi lô trong đơn (nhiều dòng cùng sản phẩm)
  v_batch_id bigint; v_taken jsonb := '{}'::jsonb; v_eff int;
  -- kho đang bán: nhân viên luôn bán từ kho của mình; admin theo kho gửi lên (null = mọi kho)
  v_wh bigint := case when public.is_admin() then (p->>'warehouse_id')::bigint else public.my_warehouse_id() end;
begin
  -- Giảm giá hóa đơn: chỉ nhân viên có quyền 'discount' (dùng điểm không tính là giảm giá)
  if coalesce((p->>'discount')::bigint, 0) > 0 and not public.has_perm('discount') and coalesce(current_setting('app.voucher_checkout', true), '') <> '1' then
    raise exception 'Tài khoản không có quyền giảm giá khi bán';
  end if;
  select * into v_user from public.users where auth_id = auth.uid() and active;
  if not found then raise exception 'Tài khoản chưa được kích hoạt hoặc không có quyền'; end if;
  if jsonb_array_length(coalesce(p->'lines', '[]'::jsonb)) = 0 then raise exception 'Giỏ hàng đang trống'; end if;
  if v_discount < 0 then raise exception 'Giảm giá không hợp lệ'; end if;
  perform set_config('app.rpc', '1', true);
  perform set_config('app.wh', coalesce(v_wh::text, ''), true);   -- trigger đơn hàng đọc để ghi kho/chi nhánh bán
  v_today := public.day_start(v_created);
  if v_code is not null and exists (select 1 from public.orders where code = v_code) then
    raise exception 'Mã hóa đơn % đã tồn tại', v_code;
  end if;
  if (p->>'customer_id') is not null then
    select * into v_cus from public.customers where id = (p->>'customer_id')::bigint for update;
    v_has_cus := found;
  end if;

  for v_line in select * from jsonb_array_elements(p->'lines') loop
    select * into v_prod from public.products where id = (v_line->>'product_id')::bigint;
    if not found then raise exception 'Sản phẩm không tồn tại'; end if;
    v_qty := (v_line->>'quantity')::int;
    if v_qty is null or v_qty <= 0 then raise exception 'Số lượng không hợp lệ'; end if;
    v_factor := 1; v_unit := null;
    if (v_line->>'unit_id') is not null then
      select * into v_unit from public.product_units where id = (v_line->>'unit_id')::bigint and product_id = v_prod.id and active;
      if not found then raise exception 'Đơn vị bán không hợp lệ cho %', v_prod.name; end if;
      v_factor := v_unit.conversion_factor;
    end if;
    v_stock_qty := v_qty * v_factor;
    -- Đơn giá + ưu đãi:
    --   deal_id gửi kèm: bán theo ưu đãi đó (kiểm tra còn chạy, còn suất; đơn giữ hàng thì suất đã được giữ trước)
    --   không gửi đơn giá: tự lấy ưu đãi đang chạy còn đủ suất (giá thấp nhất), không có thì giá bán
    v_deal_id := (v_line->>'deal_id')::bigint;
    v_from_res := coalesce((v_line->>'from_reservation')::boolean, false);
    v_deal := null;
    if v_deal_id is not null then
      select * into v_dl from public.product_deals where id = v_deal_id and product_id = v_prod.id for update;
      if not found then raise exception 'Ưu đãi của % không còn tồn tại', v_prod.name; end if;
      if not v_from_res then
        if not (v_dl.active and v_created between v_dl.start_at and v_dl.end_at) then
          raise exception 'Ưu đãi của % đã kết thúc, hãy bán theo giá thường', v_prod.name;
        end if;
        if v_dl.quantity_limit is not null and v_dl.quantity_limit - v_dl.sold_qty - v_dl.reserved_qty < v_qty then
          raise exception 'Ưu đãi của % chỉ còn % suất', v_prod.name, greatest(0, v_dl.quantity_limit - v_dl.sold_qty - v_dl.reserved_qty);
        end if;
      end if;
      v_deal := v_dl.deal_price;
    elsif (v_line->>'unit_price') is null then
      select * into v_dl from public.product_deals d
        where d.product_id = v_prod.id and d.active and v_created between d.start_at and d.end_at
          and (d.quantity_limit is null or d.quantity_limit - d.sold_qty - d.reserved_qty >= v_qty)
        order by d.deal_price limit 1 for update;
      if found then v_deal_id := v_dl.id; v_deal := v_dl.deal_price; end if;
    end if;
    v_price := case
      when v_unit.id is not null and v_deal_id is null then v_unit.sale_price
      else coalesce((v_line->>'unit_price')::bigint, v_deal, case when v_unit.id is not null then v_unit.sale_price end, v_prod.sale_price)
    end;
    if v_deal_id is not null and v_deduct then
      v_deal_updates := v_deal_updates || jsonb_build_object('id', v_deal_id, 'qty', v_qty, 'res', v_from_res);
    end if;
    if v_price < 0 then raise exception 'Đơn giá không hợp lệ'; end if;

    if not v_deduct then
      -- Chỉ lưu lịch sử: không đụng kho, giá vốn theo giá vốn hiện tại
      -- Nhập lịch sử: dòng có thể kèm giá vốn và nhà cung cấp (file đơn hàng cũ); không có thì giá vốn hiện tại
      v_items := v_items || jsonb_build_object(
        'product_id', v_prod.id, 'product_name', public.display_name(v_prod.name, v_prod.variant),
        'quantity', v_qty, 'stock_quantity', 0, 'unit_id', v_unit.id, 'unit_name', coalesce(v_unit.unit_name, v_prod.unit), 'unit_price', v_price,
        'unit_cost', coalesce((v_line->>'unit_cost')::bigint, v_prod.cost_price),
        'batch_id', null, 'lot_number', '', 'expiry_date', null,
        'supplier_id', (v_line->>'supplier_id')::bigint,
        'supplier_name', coalesce((select name from public.suppliers where id = (v_line->>'supplier_id')::bigint), ''));
      v_sub := v_sub + v_price * v_qty;
      v_cost := v_cost + coalesce((v_line->>'unit_cost')::bigint, v_prod.cost_price) * v_qty;
      continue;
    end if;

    perform 1 from public.batches
      where product_id = v_prod.id and quantity > 0 and (expiry_date is null or expiry_date >= v_today) and (v_wh is null or warehouse_id = v_wh) for update;

    -- Đơn vị quy đổi lớn hơn đơn vị gốc phải lấy từ một lô đủ lượng; không chia một hộp giữa nhiều lô.
    if v_factor > 1 then
      select * into v_b from public.batches b
        where product_id = v_prod.id and quantity - coalesce((v_taken->>b.id::text)::int, 0) >= v_stock_qty
          and (expiry_date is null or expiry_date >= v_today) and (v_wh is null or warehouse_id = v_wh)
        order by (expiry_date is null), expiry_date, created_at, id limit 1 for update;
      if not found then raise exception 'Không có lô riêng đủ % % để bán % %', v_stock_qty, v_prod.unit, v_qty, v_unit.unit_name; end if;
      v_items := v_items || jsonb_build_object(
        'product_id', v_prod.id, 'product_name', public.display_name(v_prod.name, v_prod.variant),
        'quantity', v_qty, 'stock_quantity', v_stock_qty, 'unit_id', v_unit.id, 'unit_name', v_unit.unit_name,
        'unit_price', v_price, 'unit_cost', v_b.cost_price * v_factor,
        'batch_id', v_b.id, 'lot_number', v_b.lot_number, 'expiry_date', v_b.expiry_date,
        'supplier_id', v_b.supplier_id, 'supplier_name', v_b.supplier_name);
      v_sub := v_sub + v_price * v_qty;
      v_cost := v_cost + v_b.cost_price * v_stock_qty;
      v_taken := jsonb_set(v_taken, array[v_b.id::text], to_jsonb(coalesce((v_taken->>v_b.id::text)::int, 0) + v_stock_qty));
      continue;
    end if;

    -- Lô do nhân viên chọn (theo HSD in trên hộp khách mua): lấy đúng lô đó
    v_batch_id := (v_line->>'batch_id')::bigint;
    if v_batch_id is not null then
      select * into v_b from public.batches
        where id = v_batch_id and product_id = v_prod.id and quantity > 0 and (expiry_date is null or expiry_date >= v_today) and (v_wh is null or warehouse_id = v_wh);
      if not found then
        raise exception 'Lô đã chọn của % không còn bán được (hết hàng hoặc hết hạn)', v_prod.name;
      end if;
      v_eff := v_b.quantity - coalesce((v_taken->>v_b.id::text)::int, 0);
      if v_eff < v_qty then
        raise exception 'Lô HSD % của % chỉ còn % sản phẩm',
          coalesce(to_char(to_timestamp(v_b.expiry_date / 1000.0) at time zone 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY'), '-'),
          v_prod.name, greatest(v_eff, 0);
      end if;
      v_items := v_items || jsonb_build_object(
        'product_id', v_prod.id, 'product_name', public.display_name(v_prod.name, v_prod.variant),
        'quantity', v_qty, 'stock_quantity', v_stock_qty, 'unit_id', v_unit.id, 'unit_name', coalesce(v_unit.unit_name, v_prod.unit), 'unit_price', v_price, 'unit_cost', v_b.cost_price * v_factor,
        'batch_id', v_b.id, 'lot_number', v_b.lot_number, 'expiry_date', v_b.expiry_date,
        'supplier_id', v_b.supplier_id, 'supplier_name', v_b.supplier_name);
      v_sub := v_sub + v_price * v_qty;
      v_cost := v_cost + v_b.cost_price * v_qty;
      v_taken := jsonb_set(v_taken, array[v_b.id::text], to_jsonb(coalesce((v_taken->>v_b.id::text)::int, 0) + v_qty));
      continue;
    end if;

    -- Tự động: hạn gần nhất trước, trừ phần các dòng trước trong đơn đã lấy
    select coalesce(sum(b.quantity - coalesce((v_taken->>b.id::text)::int, 0)), 0) into v_avail from public.batches b
      where b.product_id = v_prod.id and b.quantity > 0 and (b.expiry_date is null or b.expiry_date >= v_today) and (v_wh is null or b.warehouse_id = v_wh);
    if v_avail < v_qty then
      if v_prod.track_expiry then raise exception '% chỉ còn % sản phẩm còn hạn', v_prod.name, v_avail;
      else raise exception '% chỉ còn % sản phẩm', v_prod.name, v_avail; end if;
    end if;

    v_rem := v_qty;
    for v_b in select * from public.batches
               where product_id = v_prod.id and quantity > 0 and (expiry_date is null or expiry_date >= v_today) and (v_wh is null or warehouse_id = v_wh)
               order by (expiry_date is null), expiry_date, created_at, id loop
      exit when v_rem <= 0;
      v_eff := v_b.quantity - coalesce((v_taken->>v_b.id::text)::int, 0);
      continue when v_eff <= 0;
      v_take := least(v_rem, v_eff);
      v_items := v_items || jsonb_build_object(
        'product_id', v_prod.id, 'product_name', public.display_name(v_prod.name, v_prod.variant),
        'quantity', v_take, 'stock_quantity', v_take, 'unit_id', v_unit.id, 'unit_name', coalesce(v_unit.unit_name, v_prod.unit), 'unit_price', v_price, 'unit_cost', v_b.cost_price,
        'batch_id', v_b.id, 'lot_number', v_b.lot_number, 'expiry_date', v_b.expiry_date,
        'supplier_id', v_b.supplier_id, 'supplier_name', v_b.supplier_name);
      v_sub := v_sub + v_price * v_take;
      v_cost := v_cost + v_b.cost_price * v_take;
      v_taken := jsonb_set(v_taken, array[v_b.id::text], to_jsonb(coalesce((v_taken->>v_b.id::text)::int, 0) + v_take));
      v_rem := v_rem - v_take;
    end loop;
  end loop;

  -- ----- Điểm theo cấu hình tích điểm (giống ứng dụng Android) -----
  v_cfg := public.loyalty_cfg();
  v_enabled := coalesce((v_cfg->>'enabled')::boolean, true);
  v_point_value := coalesce((v_cfg->>'pointValue')::bigint, 1000);
  v_earn_step := coalesce((v_cfg->>'earnStep')::bigint, 100000);
  if not v_has_cus or not v_award or not v_enabled then v_points := 0; end if;
  v_point_money := v_points::bigint * v_point_value;
  if v_points > 0 then
    if v_cus.points < v_points then raise exception 'Khách hàng không đủ điểm'; end if;
    if v_points < coalesce((v_cfg->>'minRedeemPoints')::int, 0) then
      raise exception 'Cần dùng tối thiểu % điểm', (v_cfg->>'minRedeemPoints')::int;
    end if;
    if v_point_money > greatest(0, v_sub - v_discount) * coalesce((v_cfg->>'maxRedeemPercent')::int, 100) / 100 then
      raise exception 'Chỉ được dùng điểm cho tối đa % phần trăm giá trị đơn', coalesce((v_cfg->>'maxRedeemPercent')::int, 100);
    end if;
  end if;
  v_total := greatest(0, v_sub - v_discount - v_point_money);
  if v_has_cus and v_award and v_enabled and v_total > 0 and v_earn_step > 0 then
    v_tier := public.tier_for_spend(public.customer_spend(v_cus.id, v_created));
    select coalesce(max(pr.multiplier), 1), coalesce(sum(pr.bonus_points), 0) into v_promo_mult, v_bonus
      from public.promotions pr
      where pr.active and v_created between pr.start_at and pr.end_at and v_total >= pr.min_order;
    v_promo_mult := greatest(v_promo_mult, 1);
    v_earned := (floor(v_total::numeric * coalesce(v_tier.multiplier, 1)::numeric * v_promo_mult::numeric / v_earn_step) + v_bonus)::int;
    if coalesce(v_tier.multiplier, 1) <> 1 then v_detail := 'hạng ' || v_tier.name || ' x' || v_tier.multiplier::text; end if;
    if v_promo_mult > 1 then v_detail := v_detail || case when v_detail = '' then '' else ', ' end || 'khuyến mại x' || v_promo_mult::text; end if;
    if v_bonus > 0 then v_detail := v_detail || case when v_detail = '' then '' else ', ' end || 'thưởng +' || v_bonus::text; end if;
  end if;

  -- Chia phần giảm trừ (giảm giá + điểm) cho từng dòng theo tỷ lệ tiền hàng, phần lẻ dồn vào dòng lớn nhất
  v_reduction := v_sub - v_total;
  if v_reduction > 0 and v_sub > 0 then
    for i in 0 .. jsonb_array_length(v_items) - 1 loop
      v_amt := (v_items->i->>'unit_price')::bigint * (v_items->i->>'quantity')::int;
      v_share := floor(v_amt::numeric * v_reduction / v_sub)::bigint;
      v_used := v_used + v_share;
      v_items := jsonb_set(v_items, array[i::text, 'discount_share'], to_jsonb(v_share));
      if v_amt > v_largest_amt then v_largest_amt := v_amt; v_largest := i; end if;
    end loop;
    v_items := jsonb_set(v_items, array[v_largest::text, 'discount_share'],
      to_jsonb((v_items->v_largest->>'discount_share')::bigint + v_reduction - v_used));
  end if;

  if v_code is null then v_code := public.next_code('HD', v_created); end if;

  insert into public.orders (code, customer_id, customer_name, customer_phone, user_id, user_name, subtotal, discount,
                             points_used, points_earned, total, total_cost, payment_method, amount_paid, status, note,
                             created_at, stock_deducted, point_discount)
  values (v_code,
          case when v_has_cus then v_cus.id end,
          case when v_has_cus then v_cus.name else 'Khách lẻ' end,
          case when v_has_cus then v_cus.phone else '' end,
          v_user.id, v_user.full_name, v_sub, v_discount, v_points, v_earned, v_total, v_cost, v_method,
          case when v_paid <= 0 then v_total else v_paid end, 'COMPLETED', v_note, v_created, v_deduct, v_point_money)
  returning id into v_order_id;

  insert into public.order_items (order_id, product_id, product_name, quantity, unit_price, unit_cost, batch_id,
                                  lot_number, expiry_date, discount_share, supplier_id, supplier_name, unit_id, unit_name, stock_quantity)
  select v_order_id, x.product_id, x.product_name, x.quantity, x.unit_price, x.unit_cost, x.batch_id,
         coalesce(x.lot_number, ''), x.expiry_date, coalesce(x.discount_share, 0), x.supplier_id, coalesce(x.supplier_name, ''),
         x.unit_id, coalesce(x.unit_name, ''), coalesce(x.stock_quantity, x.quantity)
  from jsonb_to_recordset(v_items) as x (product_id bigint, product_name text, quantity int, unit_price bigint,
       unit_cost bigint, batch_id bigint, lot_number text, expiry_date bigint, discount_share bigint,
       supplier_id bigint, supplier_name text, unit_id bigint, unit_name text, stock_quantity int);

  -- Cập nhật số suất ưu đãi đã bán; vừa hết suất -> đánh dấu để báo quản trị
  for v_du in select * from jsonb_array_elements(v_deal_updates) loop
    update public.product_deals set
      sold_qty = sold_qty + (v_du->>'qty')::int,
      reserved_qty = case when (v_du->>'res')::boolean then greatest(0, reserved_qty - (v_du->>'qty')::int) else reserved_qty end,
      sold_out_at = case when quantity_limit is not null and sold_qty + (v_du->>'qty')::int >= quantity_limit and sold_out_at is null
                         then public.now_ms() else sold_out_at end
    where id = (v_du->>'id')::bigint;
  end loop;

  if v_deduct then
    update public.batches b set quantity = b.quantity - x.qty
    from (select y.batch_id, sum(coalesce(y.stock_quantity, y.quantity)) as qty
          from jsonb_to_recordset(v_items) as y (batch_id bigint, quantity int, stock_quantity int)
          where y.batch_id is not null group by y.batch_id) x
    where b.id = x.batch_id;
    update public.products pr set stock = pr.stock - x.qty
    from (select y.product_id, sum(coalesce(y.stock_quantity, y.quantity)) as qty
          from jsonb_to_recordset(v_items) as y (product_id bigint, quantity int, stock_quantity int) group by y.product_id) x
    where pr.id = x.product_id;
  end if;

  if v_has_cus and (v_earned <> 0 or v_points <> 0) then
    update public.customers set points = greatest(0, points + v_earned - v_points) where id = v_cus.id;
    -- Nhật ký điểm
    if v_points > 0 then
      insert into public.point_transactions (customer_id, customer_name, type, points, balance_after, order_id, note, user_name, created_at)
      values (v_cus.id, v_cus.name, 'REDEEM_ORDER', -v_points, v_cus.points - v_points, v_order_id,
              'Hóa đơn ' || v_code || ': trừ ' || public.money_text(v_point_money), v_user.full_name, v_created);
    end if;
    if v_earned > 0 then
      insert into public.point_transactions (customer_id, customer_name, type, points, balance_after, order_id, note, user_name, created_at)
      values (v_cus.id, v_cus.name, 'EARN', v_earned, v_cus.points - v_points + v_earned, v_order_id,
              'Hóa đơn ' || v_code || ' (' || public.money_text(v_total) || ')' || case when v_detail = '' then '' else ': ' || v_detail end,
              v_user.full_name, v_created);
    end if;
  end if;
  return v_order_id;
end $$;

-- ===== Nhân viên chỉ xem đơn bán của kho mình (admin xem tất cả) =====
-- Kho làm việc của người đang đăng nhập: kho admin gán (nếu còn hoạt động), không có thì kho mặc định
create or replace function public.my_warehouse_id() returns bigint
language sql stable security definer set search_path = public as $$
  select coalesce(
    (select u.warehouse_id from public.users u
      where u.auth_id = auth.uid() and u.active
        and exists (select 1 from public.warehouses w where w.id = u.warehouse_id and w.active)),
    (select id from public.warehouses where is_default order by id limit 1))
$$;
revoke all on function public.my_warehouse_id() from public, anon;
grant execute on function public.my_warehouse_id() to authenticated;

drop policy if exists p_read on public.orders;
create policy p_read on public.orders for select to authenticated
  using ((select public.is_member()) and ((select public.is_admin()) or warehouse_id = (select public.my_warehouse_id())));
drop policy if exists p_read on public.order_items;
create policy p_read on public.order_items for select to authenticated
  using ((select public.is_member()) and ((select public.is_admin())
         or exists (select 1 from public.orders o where o.id = order_items.order_id)));


notify pgrst, 'reload schema';
