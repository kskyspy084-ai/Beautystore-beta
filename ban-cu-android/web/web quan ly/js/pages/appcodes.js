import { html, useState, useRef, rpc, q, sb, num, toast } from '../lib.js'

/**
 * Mã từ app khách hàng: quét bằng máy quét USB (máy quét "gõ" mã + Enter) hoặc gõ tay.
 * BSK:xxxxxx = xác minh tài khoản; QT-xxxx-xx = giao quà; BSC:<SĐT> = thẻ thành viên; GH-xxxx-xx = đơn giữ hàng
 */
export function AppCodes() {
  const [code, setCode] = useState('')
  const [busy, setBusy] = useState(false)
  const [result, setResult] = useState(null)
  const ref = useRef()
  async function handle() {
    const c = code.trim()
    if (!c) return
    setBusy(true)
    try {
      if (/^BSK:/i.test(c) || /^[A-Z2-9]{6}$/.test(c.toUpperCase())) {
        const r = await rpc('link_customer_account', { p_code: c })
        setResult({ ok: true, title: 'Xác minh tài khoản thành công', lines: [`Khách: ${r.name}`, `SĐT: ${r.phone}`, `Điểm hiện có: ${num(r.points)}`,
          r.created ? 'Khách mới: đã tạo hồ sơ theo số điện thoại.' : 'Đã gắn với hồ sơ khách sẵn có.', 'Khách đã xem được điểm và đổi quà trên app.'] })
      } else if (/^QT-/i.test(c)) {
        const r = await rpc('confirm_redemption', { p_code: c })
        setResult({ ok: true, title: 'Giao quà', lines: [`${r.quantity} × ${r.gift_name}`, `Khách: ${r.customer_name} • ${r.customer_phone}`, `Mã phiếu: ${r.code}`, 'Đã ghi nhận khách nhận quà. Hãy đưa quà cho khách.'] })
      } else if (/^BSC:/i.test(c)) {
        const phone = c.slice(4).replace(/\D/g, '')
        const rows = await q(sb.from('customers').select('*').eq('phone', phone).limit(1))
        if (!rows[0]) throw new Error('Không tìm thấy khách có số ' + phone)
        setResult({ ok: true, title: 'Thẻ thành viên', lines: [`Khách: ${rows[0].name}`, `SĐT: ${rows[0].phone}`, `Điểm hiện có: ${num(rows[0].points)}`], customerId: rows[0].id })
      } else if (/^GH-/i.test(c)) {
        location.hash = '#/reservations/' + c.toUpperCase()
        return
      } else {
        throw new Error('Mã không phải của app khách hàng: ' + c)
      }
    } catch (e) {
      setResult({ ok: false, title: 'Không xử lý được mã', lines: [e.message] })
    } finally {
      setBusy(false)
      setCode('')
      ref.current?.focus()
    }
  }
  return html`<div class="col" style="max-width:640px">
    <h1 style="margin:0">Mã app khách</h1>
    <div class="row"><input ref=${ref} autofocus class="grow" placeholder="Quét hoặc nhập mã (VD: QT-4821-07, BSK:K7M2QX)" value=${code}
      onInput=${(e) => setCode(e.target.value)} onKeyDown=${(e) => e.key === 'Enter' && handle()} />
      <button disabled=${busy || !code.trim()} onClick=${handle}>${busy ? 'Đang xử lý...' : 'Xử lý'}</button></div>
    ${result && html`<div class=${'card col ' + (result.ok ? '' : 'bad')}><h2 style=${'margin:0;color:' + (result.ok ? '#15803d' : '#b42318')}>${result.title}</h2>
      ${result.lines.map((l) => html`<div>${l}</div>`)}
      ${result.customerId && html`<div><a href=${'#/customers/' + result.customerId}>Mở hồ sơ khách →</a></div>`}</div>`}
    <div class="card small col">
      <b>Các loại mã trên app khách</b>
      <div>• <b>Mã xác minh</b> (khách mới đăng ký): gắn tài khoản app với hồ sơ khách theo số điện thoại. Mã hiệu lực 15 phút.</div>
      <div>• <b>Phiếu quà QT-…</b>: khách đổi quà trên app, quét để giao quà.</div>
      <div>• <b>Thẻ thành viên</b>: chọn nhanh khách khi bán (quét ngay ở ô tìm kiếm trang Bán hàng cũng được).</div>
      <div>• <b>Đơn giữ hàng GH-…</b>: mở đơn để xác nhận thanh toán.</div>
    </div>
  </div>`
}
