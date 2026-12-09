import { html, useState, useMemo, useAsync, rpc, q, sb, vnd, num, fmtDate, fmtDateTime, toInputDate, fromInputDate, displayName, dayStart, attempt, toast,
  Modal, Field, MoneyInput, Loading, rangeOf, RANGES, Chips } from '../lib.js'

/** Đọc hết theo trang 1.000 dòng (máy chủ giới hạn 1.000 dòng mỗi lần đọc) */
async function pagesOf(page) {
  const out = []
  for (let from = 0; ; from += 1000) {
    const rows = await q(page(from, from + 999))
    out.push(...rows)
    if (rows.length < 1000) return out
  }
}

export function Receipts() {
  const [range, setRange] = useState('month')
  const [creating, setCreating] = useState(false)
  const [openId, setOpenId] = useState(null)
  const { data, loading, reload } = useAsync(async () => {
    const [from, to] = rangeOf(range)
    return q(sb.from('purchase_receipts').select('*').gte('created_at', from).lte('created_at', to).order('created_at', { ascending: false }).limit(300))
  }, [range])
  return html`<div class="col">
    <div class="row"><h1 class="grow" style="margin:0">Nhập kho</h1><button onClick=${() => setCreating(true)}>+ Tạo phiếu nhập</button></div>
    <${Chips} items=${RANGES} value=${range} onChange=${setRange} />
    ${loading && !data ? html`<${Loading} />` : html`<div class="card table-wrap"><table>
      <thead><tr><th>Mã phiếu</th><th>Ngày</th><th>Nhà cung cấp</th><th>Người nhập</th><th class="right">Tổng tiền</th></tr></thead>
      <tbody>${data.map((r) => html`<tr class="click" onClick=${() => setOpenId(r.id)}><td><b>${r.code}</b></td><td>${fmtDateTime(r.created_at)}</td>
        <td>${r.supplier_name}</td><td class="small">${r.user_name}</td><td class="right bold">${vnd(r.total)}</td></tr>`)}</tbody></table></div>`}
    ${creating && html`<${NewReceipt} onClose=${() => setCreating(false)} onSaved=${() => { setCreating(false); reload() }} />`}
    ${openId && html`<${ReceiptDetail} id=${openId} onClose=${() => setOpenId(null)} />`}
  </div>`
}

function NewReceipt({ onClose, onSaved }) {
  const { data } = useAsync(async () => {
    const [products, suppliers] = await Promise.all([pagesOf((from, to) => sb.from('products').select('*').eq('active', true).order('name').order('id').range(from, to)), q(sb.from('suppliers').select('*').order('name'))])
    return { products, suppliers }
  })
  const [supplierId, setSupplierId] = useState('')
  const [note, setNote] = useState('')
  const [lines, setLines] = useState([])
  const [term, setTerm] = useState('')
  const [busy, setBusy] = useState(false)
  const matches = useMemo(() => {
    const s = term.trim().toLowerCase()
    if (!data || s.length < 2) return []
    return data.products.filter((p) => [p.name, p.sku, p.barcode].some((v) => (v || '').toLowerCase().includes(s))).slice(0, 8)
  }, [term, data])
  const addLine = (p) => { setLines([...lines, { p, quantity: 1, unit_cost: p.cost_price, lot_number: '', expiry: '', mfg: '' }]); setTerm('') }
  const upd = (i, k, v) => setLines(lines.map((l, j) => (j === i ? { ...l, [k]: v } : l)))
  const total = lines.reduce((s, l) => s + (Number(l.quantity) || 0) * (l.unit_cost || 0), 0)

  async function save() {
    if (!lines.length) return toast('Phiếu nhập chưa có sản phẩm', true)
    for (const l of lines) {
      if (!(Number(l.quantity) > 0)) return toast(`Số lượng của ${l.p.name} không hợp lệ`, true)
      if (l.p.track_expiry && !l.expiry) return toast(`Chưa nhập hạn sử dụng cho ${l.p.name}`, true)
      if (l.p.track_expiry && fromInputDate(l.expiry) < dayStart()) return toast(`Lô của ${l.p.name} đã hết hạn`, true)
    }
    setBusy(true)
    const id = await attempt(() => rpc('receive_goods', { p: {
      supplier_id: supplierId ? Number(supplierId) : null, note,
      lines: lines.map((l) => ({ product_id: l.p.id, quantity: Number(l.quantity), unit_cost: l.unit_cost || 0, lot_number: l.lot_number.trim().toUpperCase(),
        expiry_date: l.p.track_expiry ? fromInputDate(l.expiry) : null, manufacture_date: fromInputDate(l.mfg) }))
    } }), 'Đã nhập kho')
    setBusy(false)
    if (id) onSaved()
  }

  return html`<${Modal} title="Tạo phiếu nhập" wide onClose=${onClose}>
    ${!data ? html`<${Loading} />` : html`<div class="col">
      <div class="grid g2">
        <${Field} label="Nhà cung cấp"><select value=${supplierId} onChange=${(e) => setSupplierId(e.target.value)}><option value="">Không xác định</option>
          ${data.suppliers.map((s) => html`<option value=${s.id}>${s.name}</option>`)}</select><//>
        <${Field} label="Ghi chú"><input value=${note} onInput=${(e) => setNote(e.target.value)} /><//>
      </div>
      <div style="position:relative"><input placeholder="🔍 Thêm sản phẩm: gõ tên / SKU / quét mã vạch" value=${term} onInput=${(e) => setTerm(e.target.value)}
        onKeyDown=${(e) => { if (e.key === 'Enter') { const ex = data.products.find((p) => p.barcode === term.trim() || p.sku.toLowerCase() === term.trim().toLowerCase()); if (ex) addLine(ex) } }} />
        ${matches.length > 0 && html`<div class="card" style="position:absolute;z-index:5;left:0;right:0;padding:6px">${matches.map((p) => html`
          <div class="row" style="padding:6px;cursor:pointer" onClick=${() => addLine(p)}><span class="grow">${displayName(p)}</span><span class="muted small">${p.sku}</span></div>`)}</div>`}</div>
      <div class="table-wrap"><table><thead><tr><th>Sản phẩm</th><th>SL</th><th>Giá nhập</th><th>Số lô</th><th>HSD</th><th>NSX</th><th></th></tr></thead>
        <tbody>${lines.map((l, i) => html`<tr>
          <td class="small"><b>${displayName(l.p)}</b><div class="muted">${l.p.track_expiry ? 'Có HSD' : 'Không HSD'}</div></td>
          <td style="width:80px"><input type="number" min="1" value=${l.quantity} onInput=${(e) => upd(i, 'quantity', e.target.value)} /></td>
          <td style="width:130px"><${MoneyInput} value=${l.unit_cost} onChange=${(v) => upd(i, 'unit_cost', v)} /></td>
          <td style="width:100px"><input value=${l.lot_number} onInput=${(e) => upd(i, 'lot_number', e.target.value)} /></td>
          <td style="width:150px">${l.p.track_expiry ? html`<input type="date" value=${l.expiry} onInput=${(e) => upd(i, 'expiry', e.target.value)} />` : '-'}</td>
          <td style="width:150px"><input type="date" value=${l.mfg} onInput=${(e) => upd(i, 'mfg', e.target.value)} /></td>
          <td><button class="ghost sm" onClick=${() => setLines(lines.filter((_, j) => j !== i))}>✕</button></td></tr>`)}</tbody></table></div>
      <div class="row"><div class="grow">Tổng tiền: <b class="pri">${vnd(total)}</b></div><button class="ghost" onClick=${onClose}>Hủy</button>
        <button disabled=${busy} onClick=${save}>${busy ? 'Đang lưu...' : 'Lưu phiếu nhập'}</button></div>
    </div>`}
  <//>`
}

function ReceiptDetail({ id, onClose }) {
  const { data } = useAsync(async () => {
    const [r, items] = await Promise.all([q(sb.from('purchase_receipts').select('*').eq('id', id)), q(sb.from('purchase_items').select('*').eq('receipt_id', id).order('id'))])
    return { r: r[0], items }
  }, [id])
  return html`<${Modal} title=${data?.r ? 'Phiếu ' + data.r.code : 'Phiếu nhập'} wide onClose=${onClose}>
    ${!data?.r ? html`<${Loading} />` : html`<div class="col">
      <div class="muted">${fmtDateTime(data.r.created_at)} • ${data.r.supplier_name} • ${data.r.user_name}${data.r.note ? ' • ' + data.r.note : ''}</div>
      <table><thead><tr><th>Sản phẩm</th><th>Lô</th><th>HSD</th><th class="right">SL</th><th class="right">Giá nhập</th><th class="right">Thành tiền</th></tr></thead>
        <tbody>${data.items.map((it) => html`<tr><td>${it.product_name}</td><td>${it.lot_number || '-'}</td><td>${fmtDate(it.expiry_date) || '-'}</td>
          <td class="right">${it.quantity}</td><td class="right">${vnd(it.unit_cost)}</td><td class="right">${vnd(it.quantity * it.unit_cost)}</td></tr>`)}</tbody></table>
      <div class="right total">${vnd(data.r.total)}</div></div>`}
  <//>`
}
