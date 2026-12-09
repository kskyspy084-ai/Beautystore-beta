import { html, useState, useEffect, useMemo, useRef, rpc, q, sb, vnd, num, dayStart, displayName, initials, toast, attempt, catTree, matchCat, CategoryChips,
  PAYMENT_METHODS, MoneyInput, Modal, Field, Loading, fmtDate, loyalty, dealApplicable, dealRemaining, dealKindLabel, DAY, app,
  parseBirthday, formatBirthday, maskBirthday, isBirthdayToday, GENDERS, Chips, ProductImg, can, fmtDateTime } from '../lib.js'
import { BillModal } from '../bill.js'

/** Đọc HẾT dữ liệu theo trang 1.000 dòng (máy chủ giới hạn 1.000 dòng mỗi lần đọc; cửa hàng có hơn 3.000 sản phẩm) */
async function allPages(page) {
  const out = []
  for (let from = 0; ; from += 1000) {
    const rows = await q(page(from, from + 999))
    out.push(...rows)
    if (rows.length < 1000) return out
  }
}

// ---------- Chọn lô: mô phỏng xuất lô giống hệt máy chủ (dòng đã chọn lô trước, rồi hạn gần nhất) ----------
function lotPlan(cart, lots) {
  const used = {}
  const plan = {}
  const order = [...cart].sort((a, b) => (a.batchId ? 0 : 1) - (b.batchId ? 0 : 1))
  for (const l of order) {
    const list = lots[l.p.id] || []
    const takes = []
    let need = l.qty
    const pool = l.batchId ? list.filter((b) => b.id === l.batchId) : list
    for (const b of pool) {
      if (need <= 0) break
      const eff = b.quantity - (used[b.id] || 0)
      if (eff <= 0) continue
      const take = Math.min(need, eff)
      takes.push({ b, qty: take })
      used[b.id] = (used[b.id] || 0) + take
      need -= take
    }
    plan[l.key] = { takes, missing: need }
  }
  return plan
}
const lineKey = (pid, dealId, batchId) => `${pid}-${dealId || 'r'}-${batchId || 'auto'}`

export function Pos() {
  const [products, setProducts] = useState(null)
  const [cats, setCats] = useState([])
  const [catF, setCatF] = useState({ group: 'all', child: null })
  const [stock, setStock] = useState({})
  const [deals, setDeals] = useState([])
  const [search, setSearch] = useState('')
  const [cart, setCart] = useState([])           // { key, p, qty, price, dealId, batchId }
  const [customer, setCustomer] = useState(null)
  const [discount, setDiscount] = useState(0)
  const [points, setPoints] = useState(0)
  const [method, setMethod] = useState('Tiền mặt')
  const [given, setGiven] = useState(0)
  const [busy, setBusy] = useState(false)
  const [paidId, setPaidId] = useState(null)
  const [lots, setLots] = useState({})
  const [picking, setPicking] = useState(null)   // key dòng đang chọn lô
  const [inStockOnly, setInStockOnly] = useState(true)   // ẩn hàng đã hết (mặc định)
  const [stockLoaded, setStockLoaded] = useState(false)
  const [draft, setDraft] = useState(null)       // đơn tạm đang tiếp tục { id, code, user_name, mine }
  const [drafts, setDrafts] = useState([])
  const [showDrafts, setShowDrafts] = useState(false)
  const searchRef = useRef()
  const cfg = loyalty()
  const loadDrafts = () => rpc('pos_draft_list').then((r) => { setDrafts(r || []); return r || [] }).catch(() => [])

  async function loadLive() {
    const [rows, dl] = await Promise.all([
      allPages((from, to) => sb.rpc('sellable_stock', { p_today: dayStart() }).range(from, to)),
      q(sb.from('product_deals').select('*').eq('active', true))
    ])
    const m = {}
    rows.forEach((r) => { m[r.product_id] = { qty: Number(r.qty), exp: r.nearest_expiry } })
    setStock(m)
    setStockLoaded(true)
    setDeals(dl)
  }
  useEffect(() => {
    allPages((from, to) => sb.from('products').select('*').eq('active', true).order('name').order('id').range(from, to)).then(setProducts).catch((e) => toast(e.message, true))
    q(sb.from('categories').select('*').order('sort_order').order('name')).then(setCats).catch(() => {})
    loadLive().catch((e) => toast(e.message, true))
    loadDrafts()
    const t = setInterval(() => loadLive().catch(() => {}), 15000)   // tồn kho / suất ưu đãi thay đổi do máy khác bán
    return () => clearInterval(t)
  }, [])

  // Lô bán được của các sản phẩm có HSD trong giỏ
  const lotIds = [...new Set(cart.filter((l) => l.p.track_expiry).map((l) => l.p.id))].sort().join(',')
  useEffect(() => {
    if (!lotIds) { setLots({}); return }
    const ids = lotIds.split(',').map(Number)
    q(sb.from('batches').select('id,product_id,lot_number,expiry_date,quantity,created_at,supplier_name')
      .in('product_id', ids).gt('quantity', 0).or(`expiry_date.is.null,expiry_date.gte.${dayStart()}`)
      .order('expiry_date', { ascending: true, nullsFirst: false }).order('created_at').order('id'))
      .then((rows) => { const m = {}; rows.forEach((b) => { (m[b.product_id] = m[b.product_id] || []).push(b) }); setLots(m) })
      .catch(() => {})
  }, [lotIds])

  const avail = (p) => stock[p.id]?.qty || 0
  const inCart = (id) => cart.filter((l) => l.p.id === id).reduce((s, l) => s + l.qty, 0)
  const dealQtyInCart = (dealId) => cart.filter((l) => l.dealId === dealId).reduce((s, l) => s + l.qty, 0)
  /** Ưu đãi đang chạy, còn suất, giá thấp nhất của sản phẩm */
  const dealFor = (p) => deals.filter((d) => d.product_id === p.id && d.deal_price < p.sale_price && dealApplicable(d))
    .sort((a, b) => a.deal_price - b.deal_price)[0]

  function addLine(line) {
    setCart((c) => {
      const i = c.findIndex((l) => l.key === line.key)
      if (i < 0) return [...c, line]
      const n = [...c]; n[i] = { ...n[i], qty: n[i].qty + line.qty }; return n
    })
  }
  function add(p) {
    if (inCart(p.id) + 1 > avail(p)) { toast(`${p.name} chỉ còn ${avail(p)} sản phẩm còn hạn`, true); return }
    const d = dealFor(p)
    const rem = d ? dealRemaining(d) : null
    if (d && (rem == null || rem - dealQtyInCart(d.id) > 0)) {
      addLine({ key: lineKey(p.id, d.id, null), p, qty: 1, price: d.deal_price, dealId: d.id, batchId: null })
    } else {
      if (d) toast('Đã hết suất ưu đãi, tính giá thường')
      addLine({ key: lineKey(p.id, null, null), p, qty: 1, price: p.sale_price, dealId: null, batchId: null })
    }
  }
  function setQty(key, qty) {
    setCart((c) => c.map((l) => {
      if (l.key !== key) return l
      const others = inCart(l.p.id) - l.qty
      return { ...l, qty: Math.max(0, Math.min(qty, avail(l.p) - others)) }
    }).filter((l) => l.qty > 0))
  }
  /** Chọn lô cho qty sản phẩm của dòng (batchId null = tự động); chọn ít hơn số lượng dòng thì tách dòng */
  function assignLot(key, batchId, qty) {
    setCart((c) => {
      const l = c.find((x) => x.key === key)
      if (!l) return c
      const q2 = Math.max(1, Math.min(qty, l.qty))
      let n = c.filter((x) => x.key !== key)
      if (q2 < l.qty) n = [...n, { ...l, qty: l.qty - q2 }]
      const nk = lineKey(l.p.id, l.dealId, batchId)
      const j = n.findIndex((x) => x.key === nk)
      if (j >= 0) { n[j] = { ...n[j], qty: n[j].qty + q2 } } else n.push({ ...l, key: nk, qty: q2, batchId })
      return n
    })
    setPicking(null)
  }

  const filtered = useMemo(() => {
    if (!products) return []
    const s = search.trim().toLowerCase()
    // Có chữ tìm kiếm: tìm trên toàn bộ sản phẩm; không có: lọc theo danh mục đang chọn
    const tree = catTree(cats)
    const has = (p) => (stock[p.id]?.qty || 0) > 0
    // Tìm kiếm: tìm cả hàng đã hết (để biết là hết), hàng còn xếp trước; không tìm: ẩn hàng hết nếu bật "Chỉ hàng còn"
    const list = s ? products.filter((p) => [p.name, p.sku, p.barcode, p.brand, p.variant].some((v) => (v || '').toLowerCase().includes(s)))
      : products.filter((p) => matchCat(tree, catF, p.category_id) && (!inStockOnly || !stockLoaded || has(p)))
    if (stockLoaded) list.sort((a, b) => (has(b) ? 1 : 0) - (has(a) ? 1 : 0))
    return list.slice(0, 120)
  }, [products, search, cats, catF, stock, stockLoaded, inStockOnly])
  /** Sản phẩm dùng để đếm số trên chip danh mục (theo bộ lọc còn hàng) */
  const chipItems = useMemo(() => (!products ? [] : inStockOnly && stockLoaded ? products.filter((p) => (stock[p.id]?.qty || 0) > 0) : products),
    [products, stock, stockLoaded, inStockOnly])
  const outCount = products && stockLoaded ? products.filter((p) => !((stock[p.id]?.qty || 0) > 0)).length : 0

  /** Máy quét mã vạch gõ mã rồi Enter: sản phẩm, hoặc mã từ app khách */
  async function onSearchKey(e) {
    if (e.key !== 'Enter') return
    const s = search.trim()
    if (!s) return
    setSearch('')
    if (/^BSC:/i.test(s)) {          // thẻ thành viên app khách -> chọn khách
      const phone = s.slice(4).replace(/\D/g, '')
      const rows = await attempt(() => q(sb.from('customers').select('*').eq('phone', phone).limit(1)))
      if (rows?.[0]) { setCustomer(rows[0]); setPoints(0); toast(`Đã chọn khách ${rows[0].name} (${rows[0].points} điểm)`) }
      else if (rows) toast('Không tìm thấy khách có số ' + phone, true)
      return
    }
    if (/^QT-/i.test(s)) {           // phiếu quà -> giao quà
      const r = await attempt(() => rpc('confirm_redemption', { p_code: s }))
      if (r) toast(`Giao quà: ${r.quantity} × ${r.gift_name} cho ${r.customer_name}`)
      return
    }
    if (/^BSK:/i.test(s)) {          // mã xác minh tài khoản app khách
      const r = await attempt(() => rpc('link_customer_account', { p_code: s }))
      if (r) toast(`Đã xác minh tài khoản app cho ${r.name} (${r.phone})`)
      return
    }
    if (/^GH-/i.test(s)) { location.hash = '#/reservations/' + s.toUpperCase(); return }
    const exact = products.find((p) => p.barcode === s || p.sku.toLowerCase() === s.toLowerCase())
    const pick = exact || (filtered.length === 1 ? filtered[0] : null)
    if (pick) add(pick); else toast('Không tìm thấy sản phẩm có mã ' + s, true)
  }

  const plan = useMemo(() => lotPlan(cart, lots), [cart, lots])
  const subtotal = cart.reduce((s, l) => s + l.price * l.qty, 0)
  const pv = cfg.pointValue || 1000
  const maxPoints = customer && cfg.enabled ? Math.max(0, Math.min(customer.points, Math.floor((subtotal - discount) * (cfg.maxRedeemPercent ?? 100) / 100 / pv))) : 0
  const usePoints = Math.min(points, maxPoints)
  const total = Math.max(0, subtotal - discount - usePoints * pv)

  async function checkout() {
    if (!cart.length) return
    if (method === 'Tiền mặt' && given > 0 && given < total) { toast('Khách đưa chưa đủ tiền', true); return }
    if (usePoints > 0 && usePoints < (cfg.minRedeemPoints || 0)) { toast(`Cần dùng tối thiểu ${cfg.minRedeemPoints} điểm`, true); return }
    const short = cart.find((l) => l.batchId && (plan[l.key]?.missing || 0) > 0)
    if (short) { toast(`Lô đã chọn của ${short.p.name} không đủ hàng, hãy chọn lại lô`, true); return }
    setBusy(true)
    const ordered = [...cart].sort((a, b) => (a.batchId ? 0 : 1) - (b.batchId ? 0 : 1))   // dòng đã chọn lô trước
    const id = await attempt(() => rpc('checkout', { p: {
      lines: ordered.map((l) => ({ product_id: l.p.id, quantity: l.qty, unit_price: l.price, deal_id: l.dealId, batch_id: l.batchId })),
      customer_id: customer?.id ?? null, discount, points_used: usePoints, payment_method: method,
      amount_paid: method === 'Tiền mặt' && given > 0 ? given : 0, note: ''
    } }))
    setBusy(false)
    if (id) {
      setPaidId(id)
      if (draft) { await rpc('pos_draft_delete', { p_id: draft.id }).catch(() => {}); loadDrafts() }   // đơn tạm đã hoàn thành
      resetCart()
      loadLive()
    }
  }
  function resetCart() {
    setCart([]); setCustomer(null); setDiscount(0); setPoints(0); setGiven(0); setMethod('Tiền mặt'); setDraft(null)
  }

  /** Lưu giỏ hiện tại thành đơn tạm (cập nhật đơn tạm đang tiếp tục nếu có), rồi làm trống giỏ */
  async function saveDraft(quiet) {
    if (!cart.length) return null
    const id = await attempt(() => rpc('pos_draft_save', { p: {
      id: draft?.id ?? null, customer_id: customer?.id ?? null, total, item_count: cart.reduce((s, l) => s + l.qty, 0),
      data: { lines: cart.map((l) => ({ product_id: l.p.id, name: displayName(l.p), qty: l.qty, price: l.price, deal_id: l.dealId, batch_id: l.batchId })),
        discount, points, method, given }
    } }))
    if (!id) return null
    const list = await loadDrafts()
    const code = list.find((d) => Number(d.id) === Number(id))?.code || ''
    if (!quiet) toast(`Đã lưu đơn tạm ${code}. Mở "Đơn tạm" để tiếp tục khi cần.`)
    resetCart()
    return id
  }

  /** Tiếp tục đơn tạm: nạp lại giỏ theo giá / tồn kho / ưu đãi HIỆN TẠI */
  async function resumeDraft(d) {
    if (cart.length && draft?.id !== d.id) { if (!(await saveDraft(true))) return; toast('Giỏ đang bán dở đã được lưu thành đơn tạm') }
    const lines = d.data?.lines || []
    const ids = lines.map((l) => l.product_id)
    let prods = products.filter((p) => ids.includes(p.id))
    const missingIds = ids.filter((i) => !prods.some((p) => p.id === i))
    if (missingIds.length) prods = prods.concat(await q(sb.from('products').select('*').in('id', missingIds)).catch(() => []))
    const notes = []
    const used = {}
    const dealUsed = {}
    const next = []
    for (const l of lines) {
      const p = prods.find((x) => x.id === l.product_id)
      if (!p || !p.active) { notes.push(`${l.name || 'Sản phẩm #' + l.product_id}: đã ngừng bán`); continue }
      const a = (stock[p.id]?.qty || 0) - (used[p.id] || 0)
      let qty = Math.min(l.qty, Math.max(0, a))
      if (qty < l.qty) notes.push(`${displayName(p)}: chỉ còn ${Math.max(0, a)} (đơn tạm ${l.qty})`)
      if (qty <= 0) continue
      let dealId = null; let price = p.sale_price
      if (l.deal_id) {
        const dl = deals.find((x) => x.id === l.deal_id && dealApplicable(x))
        const rem = dl ? dealRemaining(dl) : null
        if (dl && (rem == null || rem - (dealUsed[dl.id] || 0) > 0)) {
          const q2 = rem == null ? qty : Math.min(qty, rem - (dealUsed[dl.id] || 0))
          dealUsed[dl.id] = (dealUsed[dl.id] || 0) + q2
          next.push({ key: lineKey(p.id, dl.id, l.batch_id), p, qty: q2, price: dl.deal_price, dealId: dl.id, batchId: l.batch_id || null })
          qty -= q2
          if (qty > 0) notes.push(`${displayName(p)}: hết suất ưu đãi cho ${qty} sp, tính giá thường`)
        } else notes.push(`${displayName(p)}: ưu đãi đã kết thúc, tính giá thường`)
        dealId = null
      }
      if (qty > 0) {
        if (!l.deal_id && l.price !== price) notes.push(`${displayName(p)}: giá đổi ${vnd(l.price)} → ${vnd(price)}`)
        const k = lineKey(p.id, dealId, l.batch_id)
        const j = next.findIndex((x) => x.key === k)
        if (j >= 0) next[j] = { ...next[j], qty: next[j].qty + qty }
        else next.push({ key: k, p, qty, price, dealId, batchId: l.batch_id || null })
      }
      used[p.id] = (used[p.id] || 0) + Math.min(l.qty, Math.max(0, a))
    }
    let cus = null
    if (d.customer_id) cus = (await q(sb.from('customers').select('*').eq('id', d.customer_id).limit(1)).catch(() => []))[0] || null
    setCart(next); setCustomer(cus)
    setDiscount(Number(d.data?.discount) || 0); setPoints(Number(d.data?.points) || 0)
    setMethod(d.data?.method || 'Tiền mặt'); setGiven(Number(d.data?.given) || 0)
    setDraft({ id: d.id, code: d.code, user_name: d.user_name, mine: d.mine })
    setShowDrafts(false)
    toast(notes.length ? `Đã mở đơn tạm ${d.code}. Lưu ý: ${notes.join('; ')}` : `Đã mở đơn tạm ${d.code}`, notes.length > 0)
  }
  async function deleteDraft(d) {
    const ok = await attempt(async () => { await rpc('pos_draft_delete', { p_id: d.id }); return true })
    if (ok) {
      if (draft?.id === d.id) setDraft(null)
      loadDrafts(); toast(`Đã xóa đơn tạm ${d.code}`)
    }
  }

  const today = dayStart()
  const warnDays = app.settings.expiry_warning_days || 90
  const pickLine = picking && cart.find((l) => l.key === picking)

  if (!products) return html`<${Loading} />`
  return html`<div class="pos">
    <div class="col">
      <div class="row"><h1 style="margin:0" class="grow">Bán hàng</h1>
        <button class="soft" onClick=${() => { loadDrafts(); setShowDrafts(true) }}>📋 Đơn tạm${drafts.length ? ` (${drafts.length})` : ''}</button></div>
      <input ref=${searchRef} autofocus placeholder="🔍 Tìm tên, SKU, quét mã vạch hoặc mã app khách (Enter)" value=${search}
        onInput=${(e) => setSearch(e.target.value)} onKeyDown=${onSearchKey} />
      ${products && cats.length > 0 && !search.trim() && html`<${CategoryChips} cats=${cats} items=${chipItems} value=${catF} onChange=${setCatF} />`}
      ${!search.trim() && stockLoaded && outCount > 0 && html`<div class="row small muted">
        <label style="display:inline-flex;align-items:center;gap:6px;cursor:pointer;white-space:nowrap"><input type="checkbox" style="width:auto;margin:0" checked=${inStockOnly} onChange=${(e) => setInStockOnly(e.target.checked)} />
          Chỉ hiện hàng còn bán</label>
        <span>${inStockOnly ? `(đang ẩn ${num(outCount)} sản phẩm đã hết hàng)` : `(${num(outCount)} sản phẩm đã hết hàng hiện ở cuối)`}</span></div>`}
      <div class="pgrid">${filtered.map((p) => {
        const a = avail(p) - inCart(p.id)
        const exp = stock[p.id]?.exp
        const d = dealFor(p)
        const rem = d ? dealRemaining(d) : null
        const pct = d ? Math.round((p.sale_price - d.deal_price) * 100 / p.sale_price) : 0
        return html`<div key=${p.id} class=${'pcard' + (a <= 0 ? ' off' : '')} onClick=${() => a > 0 && add(p)}>
          ${d && html`<span class="dealtag">${dealKindLabel(d.kind)} -${pct}%</span>`}
          <${ProductImg} p=${p} ratio=${1.6} />
          <div class="bold small" style="line-height:1.3">${displayName(p)}</div>
          ${d ? html`<div><span class="deal">${vnd(d.deal_price)}</span> <span class="strike">${vnd(p.sale_price)}</span></div>`
              : html`<div class="pri bold">${vnd(p.sale_price)}</div>`}
          <div class="small muted">Còn ${a}${exp ? ` • HSD ${fmtDate(exp)}` : ''}${rem != null ? ` • ${Math.max(0, rem - dealQtyInCart(d.id))} suất` : ''}</div>
        </div>`
      })}</div>
    </div>

    <div class="card cart col">
      <h2 style="margin:0">Giỏ hàng (${cart.reduce((s, l) => s + l.qty, 0)})</h2>
      ${draft && html`<div class="alert pri small row" style="padding:8px 12px;border-radius:10px">
        <span class="grow">📋 Đang tiếp tục đơn tạm <b>${draft.code}</b>${draft.mine ? '' : ` của ${draft.user_name}`}</span>
        <button class="soft sm" title="Để nguyên đơn tạm, làm trống giỏ" onClick=${resetCart}>Đóng</button></div>`}
      <div>${cart.length === 0 ? html`<div class="muted small">Chọn sản phẩm hoặc quét mã để thêm vào giỏ</div>` :
        cart.map((l) => {
          const pl = plan[l.key]
          const nLots = (lots[l.p.id] || []).length
          return html`<div class="cline" key=${l.key} style="flex-wrap:wrap">
          <div class="grow"><div class="small bold">${displayName(l.p)}</div>
            <div class="small">${l.dealId ? html`<span class="deal">${vnd(l.price)}</span> <span class="strike">${vnd(l.p.sale_price)}</span>` : html`<span class="muted">${vnd(l.price)}</span>`}</div></div>
          <div class="qty"><button class="soft sm" onClick=${() => setQty(l.key, l.qty - 1)}>−</button>
            <b style="min-width:24px;text-align:center">${l.qty}</b>
            <button class="soft sm" onClick=${() => setQty(l.key, l.qty + 1)}>+</button></div>
          <div class="right small bold" style="min-width:80px">${vnd(l.price * l.qty)}</div>
          ${l.p.track_expiry && html`<div class="lot" style="flex-basis:100%">
            <div class="row"><div class="grow">
              <div class="small muted">${l.batchId ? 'Lô đã chọn' : 'Tự động: hạn gần nhất trước'}</div>
              ${(pl?.takes || []).map((t) => {
                const days = t.b.expiry_date ? Math.round((t.b.expiry_date - today) / DAY) : null
                const cls = days == null ? '' : days <= 30 ? 'late' : days <= warnDays ? 'soon' : ''
                return html`<div class=${cls}>${t.qty} sp • HSD ${t.b.expiry_date ? fmtDate(t.b.expiry_date) : '-'}${t.b.lot_number ? ' • lô ' + t.b.lot_number : ''} • nhập ${fmtDate(t.b.created_at)}</div>`
              })}
              ${(pl?.missing || 0) > 0 && lots[l.p.id] && html`<div class="late">${l.batchId ? `Lô này thiếu ${pl.missing} sản phẩm, hãy chọn lại` : `Thiếu ${pl.missing} sản phẩm còn hạn`}</div>`}
            </div>
            ${(nLots > 1 || l.batchId) && html`<button class="soft sm" onClick=${() => setPicking(l.key)}>Chọn lô</button>`}</div>
          </div>`}
        </div>`
        })}</div>

      ${!customer && cart.length > 0 && cfg.enabled && html`<div class="alert pri small" style="padding:8px 12px;border-radius:10px">
        💡 Khách có số điện thoại? Nhập SĐT bên dưới để khách được tích${cfg.earnStep > 0 && subtotal >= cfg.earnStep ? ` khoảng ${num(Math.floor(subtotal / cfg.earnStep))} điểm` : ' điểm'} và nhận ưu đãi thành viên.</div>`}
      <${CustomerPicker} customer=${customer} onChange=${(c) => { setCustomer(c); setPoints(0) }} />
      <div class="grid g2">
        ${can('discount') && html`<${Field} label="Giảm giá (đ)"><${MoneyInput} value=${discount} onChange=${(v) => setDiscount(Math.min(v, subtotal))} /><//>`}
        ${customer && cfg.enabled && html`<${Field} label=${`Dùng điểm (có ${customer.points}, 1 điểm = ${vnd(pv)})`}>
          <input type="number" min="0" max=${maxPoints} value=${points || ''} onInput=${(e) => setPoints(Math.max(0, Math.min(Number(e.target.value) || 0, maxPoints)))} /><//>`}
      </div>
      <div class="chips">${PAYMENT_METHODS.map((m) => html`<button class=${'chip' + (method === m ? ' on' : '')} onClick=${() => setMethod(m)}>${m}</button>`)}</div>
      ${method === 'Tiền mặt' && html`<div class="grid g2"><${Field} label="Khách đưa"><${MoneyInput} value=${given} onChange=${setGiven} /><//>
        <div class="col" style="justify-content:flex-end"><div class="muted small">Tiền thừa</div><div class="bold">${given > total ? vnd(given - total) : '-'}</div></div></div>`}
      <div class="row"><span class="muted grow">Tạm tính</span><span>${vnd(subtotal)}</span></div>
      ${(discount > 0 || usePoints > 0) && html`<div class="row"><span class="muted grow">Giảm trừ</span><span>-${vnd(discount + usePoints * pv)}</span></div>`}
      <div class="row"><span class="bold grow">Khách cần trả</span><span class="total">${vnd(total)}</span></div>
      ${customer && cfg.enabled && html`<div class="small muted">Điểm được cộng tính theo hạng thành viên và khuyến mại đang chạy</div>`}
      <div class="row">
        <button class="soft big" style="flex:0 0 auto" disabled=${!cart.length || busy} title="Lưu đơn chưa xong để tiếp tục sau" onClick=${() => saveDraft()}>💾 Lưu tạm</button>
        <button class="big grow" disabled=${!cart.length || busy} onClick=${checkout}>${busy ? 'Đang thanh toán...' : 'Thanh toán'}</button>
      </div>
    </div>
    ${showDrafts && html`<${DraftList} drafts=${drafts} current=${draft?.id} onResume=${resumeDraft} onDelete=${deleteDraft} onClose=${() => setShowDrafts(false)} />`}
    ${pickLine && html`<${LotPicker} line=${pickLine} lots=${lots[pickLine.p.id] || []} cart=${cart} warnDays=${warnDays}
      onPick=${(bid, qn) => assignLot(pickLine.key, bid, qn)} onClose=${() => setPicking(null)} />`}
    ${paidId && html`<${BillModal} orderId=${paidId} justPaid=${true} onClose=${() => { setPaidId(null); searchRef.current?.focus() }} />`}
  </div>`
}

/** Danh sách đơn tạm: nhân viên thấy đơn của mình, quản trị viên thấy tất cả */
function DraftList({ drafts, current, onResume, onDelete, onClose }) {
  const [confirm, setConfirm] = useState(null)
  const [busy, setBusy] = useState(null)
  const run = async (id, f) => { setBusy(id); try { await f() } finally { setBusy(null) } }
  return html`<${Modal} title=${`Đơn tạm (${drafts.length})`} onClose=${onClose} wide>
    ${drafts.length === 0 ? html`<div class="muted">Chưa có đơn tạm. Khi đang bán dở, bấm <b>💾 Lưu tạm</b> để lưu lại và tiếp tục sau.</div>` :
      html`<div class="col">${drafts.map((d) => html`<div key=${d.id} class="card" style=${'padding:10px 12px' + (d.id === current ? ';outline:2px solid var(--pri)' : '')}>
        <div class="row" style="flex-wrap:wrap">
          <div class="grow">
            <div><b>${d.code}</b> • <span class="bold">${vnd(d.total)}</span> • ${d.item_count} sp
              ${d.customer_name ? html` • 👤 ${d.customer_name}${d.customer_phone ? ` (${d.customer_phone})` : ''}` : html` • <span class="muted">Khách lẻ</span>`}</div>
            <div class="small muted">${d.mine ? 'Của bạn' : `Nhân viên: ${d.user_name}`} • lưu ${fmtDateTime(d.updated_at || d.created_at)}</div>
            <div class="small muted" style="margin-top:2px">${(d.data?.lines || []).map((l) => `${l.qty} × ${l.name || '#' + l.product_id}`).join(', ')}</div>
          </div>
          <div class="row">
            ${confirm === d.id ? html`<button class="danger sm" disabled=${busy === d.id} onClick=${() => run(d.id, () => onDelete(d)).then(() => setConfirm(null))}>Chắc chắn xóa</button>
              <button class="soft sm" onClick=${() => setConfirm(null)}>Thôi</button>`
              : html`<button class="soft sm" onClick=${() => setConfirm(d.id)}>Xóa</button>`}
            <button class="sm" disabled=${busy === d.id || d.id === current} onClick=${() => run(d.id, () => onResume(d))}>${d.id === current ? 'Đang mở' : 'Tiếp tục'}</button>
          </div>
        </div></div>`)}</div>`}
  <//>`
}

/** Chọn lô theo HSD in trên hộp khách mua */
function LotPicker({ line, lots, cart, warnDays, onPick, onClose }) {
  const [sel, setSel] = useState(line.batchId)
  const [qty, setQty] = useState(line.qty)
  // Số còn chọn được ở mỗi lô = tồn lô - phần các dòng đã chọn lô khác đang giữ
  const held = {}
  cart.forEach((l) => { if (l.key !== line.key && l.batchId && l.p.id === line.p.id) held[l.batchId] = (held[l.batchId] || 0) + l.qty })
  const free = (b) => Math.max(0, b.quantity - (held[b.id] || 0))
  const selLot = lots.find((b) => b.id === sel)
  const maxQ = selLot ? Math.min(line.qty, free(selLot)) : line.qty
  const today = dayStart()
  return html`<${Modal} title=${'Chọn lô theo HSD trên hộp: ' + displayName(line.p)} onClose=${onClose}>
    <div class="col">
      <div class=${'lotopt' + (sel == null ? ' on' : '')} onClick=${() => { setSel(null); setQty(line.qty) }}>
        <input type="radio" checked=${sel == null} /><div><b>Tự động (hạn gần nhất trước)</b><div class="small muted">Dùng khi không cần biết hộp thuộc lô nào</div></div></div>
      ${lots.map((b) => {
        const f = free(b)
        const days = b.expiry_date ? Math.round((b.expiry_date - today) / DAY) : null
        const color = days == null ? '' : days <= 30 ? '#b42318' : days <= warnDays ? '#b45309' : '#15803d'
        return html`<div class=${'lotopt' + (sel === b.id ? ' on' : '') + (f <= 0 ? ' off' : '')} onClick=${() => { if (f > 0) { setSel(b.id); setQty(Math.min(line.qty, f)) } }}>
          <input type="radio" checked=${sel === b.id} disabled=${f <= 0} />
          <div class="grow"><b style=${'color:' + color}>${b.expiry_date ? 'HSD ' + fmtDate(b.expiry_date) : 'Không có HSD'}</b>
            <div class="small muted">${[b.lot_number && 'Lô ' + b.lot_number, 'Nhập ' + fmtDate(b.created_at), b.supplier_name, days != null && `còn ${days} ngày`].filter(Boolean).join(' • ')}</div></div>
          <b>Còn ${f}</b></div>`
      })}
      ${sel != null && line.qty > 1 && html`<div class="row"><div class="grow">Số hộp thuộc lô này<div class="small muted">Dòng có ${line.qty} sản phẩm; phần còn lại giữ chế độ cũ (tách dòng)</div></div>
        <button class="soft sm" onClick=${() => setQty(Math.max(1, qty - 1))}>−</button><b>${qty}</b><button class="soft sm" onClick=${() => setQty(Math.min(maxQ, qty + 1))}>+</button></div>`}
      <div class="row"><div class="grow"></div><button class="ghost" onClick=${onClose}>Hủy</button>
        <button disabled=${sel != null && maxQ <= 0} onClick=${() => onPick(sel, sel == null ? line.qty : Math.max(1, Math.min(qty, maxQ)))}>Chọn</button></div>
    </div>
  <//>`
}

function CustomerPicker({ customer, onChange }) {
  const [term, setTerm] = useState('')
  const [results, setResults] = useState([])
  const [adding, setAdding] = useState(false)
  useEffect(() => {
    const t = term.trim()
    if (t.length < 3) { setResults([]); return }
    const h = setTimeout(() => {
      q(sb.from('customers').select('*').or(`phone.ilike.%${t}%,name.ilike.%${t}%`).limit(6)).then(setResults).catch(() => {})
    }, 300)
    return () => clearTimeout(h)
  }, [term])

  if (customer) return html`<div class="row card" style="padding:10px">
    <div class="grow"><b>${customer.name}</b><div class="small muted">${customer.phone} • ${customer.points} điểm</div>
      ${isBirthdayToday(customer.birthday) && html`<div class="small deal">🎂 Hôm nay là sinh nhật khách!</div>`}</div>
    <button class="ghost sm" onClick=${() => onChange(null)}>Bỏ chọn</button></div>`
  return html`<div class="col" style="gap:6px">
    <div class="row"><input class="grow" placeholder="Khách hàng: nhập SĐT hoặc tên (để trống = khách lẻ)" value=${term} onInput=${(e) => setTerm(e.target.value)} />
      <button class="soft sm" onClick=${() => setAdding(true)}>+ Khách</button></div>
    ${results.map((c) => html`<div class="row click" style="padding:6px 8px;border:1px solid var(--line);border-radius:10px;cursor:pointer"
      onClick=${() => { onChange(c); setTerm(''); setResults([]) }}><div class="grow"><b>${c.name}</b> <span class="muted small">${c.phone}</span></div>
      <span class="small muted">${c.points} điểm</span></div>`)}
    ${adding && html`<${CustomerForm} initialPhone=${/^\d+$/.test(term.trim()) ? term.trim() : ''} onClose=${() => setAdding(false)}
      onSaved=${(c) => { setAdding(false); onChange(c); setTerm('') }} />`}
  </div>`
}

export function CustomerForm({ initial, initialPhone = '', onClose, onSaved }) {
  const [name, setName] = useState(initial?.name || '')
  const [phone, setPhone] = useState(initial?.phone || initialPhone)
  const [address, setAddress] = useState(initial?.address || '')
  const [birthdayText, setBirthdayText] = useState(formatBirthday(initial?.birthday))
  const [gender, setGender] = useState(initial?.gender || '')
  const birthday = parseBirthday(birthdayText)
  async function save() {
    if (birthday === null) return toast('Ngày sinh không hợp lệ', true)
    const ph = phone.replace(/\D/g, '')
    if (!name.trim()) return toast('Vui lòng nhập tên khách hàng', true)
    if (ph.length < 9 || ph.length > 11) return toast('Số điện thoại không hợp lệ', true)
    const row = { name: name.trim(), phone: ph, address: address.trim(), birthday, gender }
    const saved = await attempt(async () => initial?.id
      ? (await q(sb.from('customers').update(row).eq('id', initial.id).select()))[0]
      : (await q(sb.from('customers').insert(row).select()))[0], 'Đã lưu khách hàng')
    if (saved) onSaved(saved)
  }
  return html`<${Modal} title=${initial ? 'Sửa khách hàng' : 'Thêm khách hàng'} onClose=${onClose}>
    <div class="col">
      <${Field} label="Họ tên"><input value=${name} onInput=${(e) => setName(e.target.value)} /><//>
      <${Field} label="Số điện thoại"><input inputmode="tel" value=${phone} onInput=${(e) => setPhone(e.target.value)} /><//>
      <${Field} label="Địa chỉ"><input value=${address} onInput=${(e) => setAddress(e.target.value)} /><//>
      <${Field} label="Ngày sinh (dd/mm/yyyy hoặc dd/mm nếu không rõ năm)"><input placeholder="14/03/1995" inputmode="numeric" maxlength="10" value=${birthdayText}
        style=${birthday === null ? 'border-color:#b42318' : ''} onInput=${(e) => { const v = maskBirthday(e.target.value, birthdayText); e.target.value = v; setBirthdayText(v) }} /><//>
      ${birthday === null && html`<div class="small deal">Ngày sinh không hợp lệ</div>`}
      <${Field} label="Giới tính"><${Chips} items=${GENDERS} value=${gender} onChange=${setGender} /><//>
      <div class="row"><div class="grow"></div><button class="ghost" onClick=${onClose}>Hủy</button><button onClick=${save}>Lưu</button></div>
    </div>
  <//>`
}
