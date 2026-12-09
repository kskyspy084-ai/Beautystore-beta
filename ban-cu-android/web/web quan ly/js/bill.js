// Hóa đơn: xem, in khổ 80mm (máy in nhiệt / Lưu PDF), gửi nội dung
import { html, useAsync, q, sb, vnd, num, fmtDateTime, app, Modal, Loading, pointMoney, toast } from './lib.js'

function mergeLines(items) {
  const map = new Map()
  for (const it of items) {
    const k = it.product_id + ':' + it.unit_price
    const cur = map.get(k)
    if (cur) cur.quantity += it.quantity
    else map.set(k, { name: it.product_name, quantity: it.quantity, price: it.unit_price })
  }
  return [...map.values()]
}

export function billText(o, items) {
  const s = app.settings
  const lines = mergeLines(items).map((l) => `${l.name}\n  ${l.quantity} x ${vnd(l.price)} = ${vnd(l.quantity * l.price)}`).join('\n')
  return [
    `${(s.store_info?.name || 'BeautyStore').toUpperCase()} - HÓA ĐƠN BÁN HÀNG`,
    `Mã HĐ: ${o.code}`, `Ngày: ${fmtDateTime(o.created_at)}`, '--------------------------------', lines, '--------------------------------',
    o.discount > 0 ? `Giảm giá: -${vnd(o.discount)}` : null,
    o.points_used > 0 ? `Dùng điểm: -${vnd(pointMoney(o))}` : null,
    `TỔNG THANH TOÁN: ${vnd(o.total)}`, `Hình thức: ${o.payment_method}`,
    o.points_earned > 0 ? `Điểm tích lũy: +${o.points_earned}` : null,
    o.status === 'CANCELLED' ? '*** ĐƠN HÀNG ĐÃ HỦY ***' : null,
    s.bill?.footer || 'Cảm ơn quý khách và hẹn gặp lại!'
  ].filter(Boolean).join('\n')
}

export function Bill({ order: o, items }) {
  const s = app.settings
  const info = s.store_info || {}
  return html`<div class="bill print-area">
    <div class="c b" style="font-size:16px">${info.name || 'BeautyStore'}</div>
    ${info.address && html`<div class="c">${info.address}</div>`}
    ${s.bill?.phone && html`<div class="c">ĐT: ${s.bill.phone}</div>`}
    ${info.taxCode && html`<div class="c">MST: ${info.taxCode}</div>`}
    <hr />
    <div class="c b" style="font-size:14px">HÓA ĐƠN BÁN HÀNG</div>
    <div class="r"><span>Số: ${o.code}</span><span>${fmtDateTime(o.created_at)}</span></div>
    <div>Thu ngân: ${o.user_name}</div>
    <div>Khách hàng: ${o.customer_phone ? `${o.customer_name} - ${o.customer_phone}` : o.customer_name}</div>
    <hr />
    ${mergeLines(items).map((l) => html`<div><div class="b">${l.name}</div>
      <div class="r"><span>  ${l.quantity} x ${num(l.price)}</span><span>${num(l.quantity * l.price)}</span></div></div>`)}
    <hr />
    <div class="r"><span>Tạm tính</span><span>${num(o.subtotal)}</span></div>
    ${o.discount > 0 && html`<div class="r"><span>Giảm giá</span><span>-${num(o.discount)}</span></div>`}
    ${o.points_used > 0 && html`<div class="r"><span>Dùng ${o.points_used} điểm</span><span>-${num(pointMoney(o))}</span></div>`}
    <div class="r b" style="font-size:15px"><span>TỔNG CỘNG</span><span>${vnd(o.total)}</span></div>
    <div class="r"><span>Thanh toán</span><span>${o.payment_method}</span></div>
    ${o.payment_method === 'Tiền mặt' && o.amount_paid > o.total && html`
      <div class="r"><span>Khách đưa</span><span>${num(o.amount_paid)}</span></div>
      <div class="r"><span>Tiền thừa</span><span>${num(o.amount_paid - o.total)}</span></div>`}
    ${o.points_earned > 0 && html`<div class="r"><span>Điểm tích lũy</span><span>+${o.points_earned}</span></div>`}
    ${o.status === 'CANCELLED' && html`<div class="c b" style="margin-top:6px">*** HÓA ĐƠN ĐÃ HỦY ***</div>`}
    <hr />
    <div class="c"><i>${s.bill?.footer || 'Cảm ơn quý khách và hẹn gặp lại!'}</i></div>
  </div>`
}

/** Hộp thoại hóa đơn: in, sao chép nội dung, chia sẻ (điện thoại / máy tính bảng) */
export function BillModal({ orderId, justPaid, onClose }) {
  const { data, loading } = useAsync(async () => {
    const [orders, items] = await Promise.all([
      q(sb.from('orders').select('*').eq('id', orderId)),
      q(sb.from('order_items').select('*').eq('order_id', orderId).order('id'))
    ])
    return { order: orders[0], items }
  }, [orderId])

  async function share() {
    const text = billText(data.order, data.items)
    if (navigator.share) {
      try { await navigator.share({ title: 'Hóa đơn ' + data.order.code, text }) } catch { /* người dùng hủy */ }
    } else {
      await navigator.clipboard.writeText(text)
      toast('Đã sao chép nội dung hóa đơn, dán vào Zalo / Messenger để gửi khách')
    }
  }

  return html`<${Modal} title=${justPaid ? '✅ Thanh toán thành công' : 'Hóa đơn'} onClose=${onClose}>
    ${loading || !data?.order ? html`<${Loading} />` : html`
      ${justPaid && html`<div class="center" style="margin-bottom:10px"><div class="total">${vnd(data.order.total)}</div>
        ${data.order.payment_method === 'Tiền mặt' && data.order.amount_paid > data.order.total &&
          html`<div class="bold">Tiền thừa trả khách: ${vnd(data.order.amount_paid - data.order.total)}</div>`}</div>`}
      <div style="background:#f3f3f3;padding:12px;border-radius:12px;max-height:50vh;overflow:auto"><${Bill} order=${data.order} items=${data.items} /></div>
      <div class="row" style="margin-top:14px">
        <button onClick=${() => window.print()}>🖨️ In hóa đơn</button>
        <button class="soft" onClick=${share}>📤 Gửi cho khách</button>
        <div class="grow"></div>
        <button class="ghost" onClick=${onClose}>${justPaid ? 'Xong, bán đơn tiếp' : 'Đóng'}</button>
      </div>
      <div class="muted small" style="margin-top:8px">In: chọn máy in nhiệt 80mm hoặc "Lưu dưới dạng PDF" để gửi file cho khách.</div>`}
  <//>`
}
