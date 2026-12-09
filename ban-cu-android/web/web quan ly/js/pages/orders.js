import { html, useState, useEffect, useAsync, rpc, q, sb, vnd, fmtDateTime, fmtDate, rangeOf, RANGES, Chips, Loading, isAdmin, can, attempt, Modal, pointMoney } from '../lib.js'
import { BillModal } from '../bill.js'

const PAGE = 100

export function Orders({ params }) {
  const [range, setRange] = useState('today')
  const [term, setTerm] = useState('')
  const [search, setSearch] = useState('')
  const [limit, setLimit] = useState(PAGE)
  const [openId, setOpenId] = useState(params[0] ? Number(params[0]) : null)
  useEffect(() => { const h = setTimeout(() => { setSearch(term.trim()); setLimit(PAGE) }, 350); return () => clearTimeout(h) }, [term])

  const { data, loading, reload } = useAsync(async () => {
    const [from, to] = rangeOf(range)
    let query = sb.from('orders').select('*').gte('created_at', from).lte('created_at', to).order('created_at', { ascending: false }).limit(limit)
    if (search) query = query.or(`code.ilike.%${search}%,customer_name.ilike.%${search}%,customer_phone.ilike.%${search}%`)
    const [rows, sum] = await Promise.all([q(query), rpc('order_list_summary', { p_from: from, p_to: to, p_q: search })])
    return { rows, sum: sum[0] }
  }, [range, search, limit])

  return html`<div class="col">
    <h1>Đơn hàng</h1>
    <div class="row"><${Chips} items=${RANGES} value=${range} onChange=${(r) => { setRange(r); setLimit(PAGE) }} />
      <input class="grow" style="max-width:340px" placeholder="Tìm mã đơn, tên, SĐT khách" value=${term} onInput=${(e) => setTerm(e.target.value)} /></div>
    ${loading && !data ? html`<${Loading} />` : html`
      <div class="row muted small">${data.sum.total_count} đơn • ${data.sum.completed_count} hoàn thành • Doanh thu <b class="pri">${vnd(data.sum.completed_total)}</b></div>
      <div class="card table-wrap"><table>
        <thead><tr><th>Mã đơn</th><th>Thời gian</th><th>Khách hàng</th><th>Thanh toán</th><th>NV</th><th class="right">Tổng</th></tr></thead>
        <tbody>${data.rows.map((o) => html`<tr class="click" onClick=${() => setOpenId(o.id)}>
          <td><b>${o.code}</b> ${o.status === 'CANCELLED' && html`<span class="tag bad">Đã hủy</span>`}</td>
          <td class="nowrap">${fmtDateTime(o.created_at)}</td><td>${o.customer_name}<div class="muted small">${o.customer_phone}</div></td>
          <td>${o.payment_method}</td><td class="small">${o.user_name}</td><td class="right bold">${vnd(o.total)}</td></tr>`)}</tbody>
      </table>
      ${data.rows.length < data.sum.total_count && html`<div class="center" style="margin-top:10px"><button class="ghost" onClick=${() => setLimit(limit + PAGE)}>Tải thêm</button></div>`}
      </div>`}
    ${openId && html`<${OrderDetail} id=${openId} onClose=${() => { setOpenId(null); if (location.hash !== '#/orders') history.replaceState(null, '', '#/orders') }} onChanged=${reload} />`}
  </div>`
}

function OrderDetail({ id, onClose, onChanged }) {
  const [showBill, setShowBill] = useState(false)
  const { data, loading, reload } = useAsync(async () => {
    const [o, items] = await Promise.all([q(sb.from('orders').select('*').eq('id', id)), q(sb.from('order_items').select('*').eq('order_id', id).order('id'))])
    return { o: o[0], items }
  }, [id])

  async function cancel() {
    const reason = prompt('Lý do hủy đơn (hàng sẽ được trả về đúng lô):')
    if (reason === null) return
    const ok = await attempt(() => rpc('cancel_order', { p_order_id: id, p_reason: reason }), 'Đã hủy đơn')
    if (ok !== undefined) { reload(); onChanged() }
  }

  if (showBill) return html`<${BillModal} orderId=${id} onClose=${() => setShowBill(false)} />`
  return html`<${Modal} title=${data?.o ? 'Đơn ' + data.o.code : 'Đơn hàng'} wide onClose=${onClose}>
    ${loading || !data?.o ? html`<${Loading} />` : html`<div class="col">
      <div class="grid g3">
        <div><div class="muted small">Thời gian</div>${fmtDateTime(data.o.created_at)}</div>
        <div><div class="muted small">Khách hàng</div>${data.o.customer_name} ${data.o.customer_phone}</div>
        <div><div class="muted small">Nhân viên • Thanh toán</div>${data.o.user_name} • ${data.o.payment_method}</div>
      </div>
      ${data.o.status === 'CANCELLED' && html`<div class="tag bad">Đã hủy ${data.o.note}</div>`}
      <div class="table-wrap"><table>
        <thead><tr><th>Sản phẩm</th><th>Lô / NCC</th><th class="right">SL</th><th class="right">Đơn giá</th><th class="right">Thành tiền</th>${can('cost') && html`<th class="right">Giá vốn</th><th class="right">Lãi</th>`}</tr></thead>
        <tbody>${data.items.map((it) => {
          const profit = it.unit_price * it.quantity - it.discount_share - it.unit_cost * it.quantity
          return html`<tr><td>${it.product_name}</td>
            <td class="small">${it.lot_number || '-'}${it.expiry_date ? ` • HSD ${fmtDate(it.expiry_date)}` : ''}<div class="muted">${it.supplier_name}</div></td>
            <td class="right">${it.quantity}</td><td class="right">${vnd(it.unit_price)}</td><td class="right">${vnd(it.unit_price * it.quantity)}</td>
            ${can('cost') && html`<td class="right small">${vnd(it.unit_cost)}</td><td class=${'right small ' + (profit >= 0 ? 'ok' : 'bad')}>${vnd(profit)}</td>`}</tr>`
        })}</tbody></table></div>
      <div class="col" style="align-items:flex-end;gap:4px">
        <div>Tạm tính: <b>${vnd(data.o.subtotal)}</b></div>
        ${data.o.discount > 0 && html`<div>Giảm giá: -${vnd(data.o.discount)}</div>`}
        ${data.o.points_used > 0 && html`<div>Dùng ${data.o.points_used} điểm: -${vnd(pointMoney(data.o))}</div>`}
        <div class="total">${vnd(data.o.total)}</div>
        ${can('cost') && html`<div class="small muted">Giá vốn ${vnd(data.o.total_cost)} • Lãi <b class="ok">${vnd(data.o.total - data.o.total_cost)}</b></div>`}
      </div>
      <div class="row"><button onClick=${() => setShowBill(true)}>🧾 Hóa đơn / In / Gửi khách</button><div class="grow"></div>
        ${can('orders_cancel') && data.o.status === 'COMPLETED' && html`<button class="danger" onClick=${cancel}>Hủy đơn</button>`}</div>
    </div>`}
  <//>`
}
