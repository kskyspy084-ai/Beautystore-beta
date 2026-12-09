import { html, useState, useMemo, useAsync, rpc, q, sb, vnd, num, fmtDate, fmtDateTime, dayStart, displayName, initials, isAdmin, can, attempt, toast,
  Modal, Field, MoneyInput, Loading, UNITS, app, DAY, Tag, dealKindLabel, dealRemaining, ProductImg, uploadProductImage,
  catTree, catPath, matchCat, CategoryChips, CategorySelect, allRows } from '../lib.js'
import { DealForm } from './deals.js'

export function Products() {
  const [term, setTerm] = useState('')
  const [cat, setCat] = useState({ group: 'all', child: null })
  const [editing, setEditing] = useState(null)
  const [openId, setOpenId] = useState(null)
  const [managingCats, setManagingCats] = useState(false)
  const { data, loading, reload } = useAsync(async () => {
    const [products, cats] = await Promise.all([allRows((a, b) => sb.from('products').select('*').order('name').order('id').range(a, b)),
      q(sb.from('categories').select('*').order('sort_order').order('name'))])
    return { products, cats }
  })
  const list = useMemo(() => {
    if (!data) return []
    const s = term.trim().toLowerCase()
    const tree = catTree(data.cats)
    return data.products.filter((p) => matchCat(tree, cat, p.category_id) &&
      (!s || [p.name, p.sku, p.barcode, p.brand].some((v) => (v || '').toLowerCase().includes(s))))
  }, [data, term, cat])

  if (loading && !data) return html`<${Loading} />`
  return html`<div class="col">
    <div class="row"><h1 class="grow" style="margin:0">Sản phẩm (${data.products.length})</h1>
      ${can('products') && html`<button class="ghost" onClick=${() => setManagingCats(true)}>Danh mục</button><button onClick=${() => setEditing({})}>+ Thêm sản phẩm</button>`}</div>
    <input placeholder="Tìm tên, SKU, mã vạch, thương hiệu" value=${term} onInput=${(e) => setTerm(e.target.value)} />
    <${CategoryChips} cats=${data.cats} items=${data.products} value=${cat} onChange=${setCat} />
    <div class="muted small">${num(list.length)} sản phẩm${cat.group !== 'all' ? ' trong ' + (cat.child ? catPath(catTree(data.cats), cat.child) : (catTree(data.cats).byId[cat.group]?.name || 'Sản phẩm khác')) : ''}</div>
    <div class="card table-wrap"><table>
      <thead><tr><th>Sản phẩm</th><th>SKU / Mã vạch</th><th class="right">Giá bán</th>${can('cost') && html`<th class="right">Giá vốn</th>`}<th class="right">Tồn</th></tr></thead>
      <tbody>${list.slice(0, 500).map((p) => html`<tr class="click" onClick=${() => setOpenId(p.id)}>
        <td><div class="row" style="flex-wrap:nowrap"><${ProductImg} p=${p} size=${40} />
          <div><b>${displayName(p)}</b><div class="muted small">${p.brand}${p.active ? '' : ' • Ngừng bán'}</div>
            <span class="catpath">${catPath(catTree(data.cats), p.category_id)}</span></div></div></td>
        <td class="small">${p.sku}<div class="muted">${p.barcode}</div></td><td class="right">${vnd(p.sale_price)}</td>
        ${can('cost') && html`<td class="right small">${vnd(p.cost_price)}</td>`}
        <td class=${'right bold ' + (p.stock <= p.min_stock ? 'warn' : '')}>${p.stock}</td></tr>`)}</tbody></table>
      ${list.length > 500 && html`<div class="muted small">Hiển thị 500 / ${list.length}. Hãy tìm kiếm để thu hẹp.</div>`}</div>
    ${editing && html`<${ProductForm} initial=${editing} cats=${data.cats} onClose=${() => setEditing(null)} onSaved=${() => { setEditing(null); reload() }} />`}
    ${openId && html`<${ProductDetail} id=${openId} cats=${data.cats} onClose=${() => setOpenId(null)} onEdit=${(p) => { setOpenId(null); setEditing(p) }} onChanged=${reload} />`}
    ${managingCats && html`<${Categories} cats=${data.cats} onClose=${() => setManagingCats(false)} onChanged=${reload} />`}
  </div>`
}

function ProductForm({ initial, cats, onClose, onSaved }) {
  const [p, setP] = useState({ sku: '', name: '', brand: '', origin: '', category_id: null, variant: '', unit: 'Chai', barcode: '', cost_price: 0,
    sale_price: 0, min_stock: 3, track_expiry: true, description: '', active: true, image_url: '', ...initial })
  const [uploading, setUploading] = useState(false)
  async function pickImage(e) {
    const file = e.target.files?.[0]; e.target.value = ''
    if (!file) return
    setUploading(true)
    try { const url = await uploadProductImage(file, p.sku || p.name); setP((o) => ({ ...o, image_url: url })); toast('Đã tải ảnh lên') }
    catch (err) { toast(err.message, true) } finally { setUploading(false) }
  }
  const [openingStock, setOpeningStock] = useState(0)
  const set = (k) => (e) => setP({ ...p, [k]: e?.target ? (e.target.type === 'checkbox' ? e.target.checked : e.target.value) : e })
  async function save() {
    if (!p.name.trim() || !p.sku.trim()) return toast('Vui lòng nhập tên và mã SKU', true)
    if (!(p.sale_price > 0)) return toast('Giá bán phải lớn hơn 0', true)
    const row = { sku: p.sku.trim().toUpperCase(), name: p.name.trim(), brand: p.brand.trim(), origin: p.origin.trim(),
      category_id: p.category_id ? Number(p.category_id) : null, variant: p.variant.trim(), unit: p.unit, barcode: p.barcode.trim(),
      cost_price: p.cost_price, sale_price: p.sale_price, min_stock: Number(p.min_stock) || 0, track_expiry: p.track_expiry,
      description: p.description, active: p.active, image_url: (p.image_url || '').trim() }
    if (row.image_url && !/^https?:\/\//i.test(row.image_url)) return toast('Đường dẫn ảnh phải bắt đầu bằng http:// hoặc https://', true)
    const ok = await attempt(async () => {
      if (p.id) { await q(sb.from('products').update(row).eq('id', p.id)); return true }
      const created = (await q(sb.from('products').insert(row).select()))[0]
      if (!p.track_expiry && openingStock > 0) await rpc('adjust_stock', { p_product_id: created.id, p_actual: openingStock })
      return true
    }, 'Đã lưu sản phẩm')
    if (ok) onSaved()
  }
  return html`<${Modal} title=${p.id ? 'Sửa sản phẩm' : 'Thêm sản phẩm'} wide onClose=${onClose}>
    <div class="grid g3">
      <${Field} label="Mã SKU *"><input value=${p.sku} onInput=${set('sku')} /><//>
      <${Field} label="Tên sản phẩm *"><input value=${p.name} onInput=${set('name')} /><//>
      <${Field} label="Thương hiệu"><input value=${p.brand} onInput=${set('brand')} /><//>
      <${Field} label="Danh mục"><${CategorySelect} cats=${cats} value=${p.category_id} onChange=${(v) => setP((o) => ({ ...o, category_id: v }))} /><//>
      <${Field} label="Dung tích / màu"><input value=${p.variant} onInput=${set('variant')} /><//>
      <${Field} label="Đơn vị tính"><select value=${p.unit} onChange=${set('unit')}>${UNITS.map((u) => html`<option>${u}</option>`)}</select><//>
      <${Field} label="Mã vạch"><input value=${p.barcode} onInput=${set('barcode')} /><//>
      <${Field} label="Xuất xứ"><input value=${p.origin} onInput=${set('origin')} /><//>
      <${Field} label="Tồn tối thiểu"><input type="number" value=${p.min_stock} onInput=${set('min_stock')} /><//>
      <${Field} label="Giá vốn"><${MoneyInput} value=${p.cost_price} onChange=${set('cost_price')} /><//>
      <${Field} label="Giá bán *"><${MoneyInput} value=${p.sale_price} onChange=${set('sale_price')} /><//>
      ${!p.id && !p.track_expiry && html`<${Field} label="Tồn kho ban đầu"><input type="number" min="0" value=${openingStock || ''} onInput=${(e) => setOpeningStock(Number(e.target.value) || 0)} /><//>`}
    </div>
    <div class="row" style="align-items:flex-start;margin-top:8px">
      <${ProductImg} p=${p} size=${96} />
      <div class="grow col">
        <${Field} label="Ảnh sản phẩm (đường dẫn)"><input placeholder="https://..." value=${p.image_url} onInput=${set('image_url')} /><//>
        <div class="row"><label class="soft sm" style="cursor:pointer;padding:6px 12px;border-radius:10px;background:var(--pri-soft)">
          ${uploading ? 'Đang tải...' : '📷 Tải ảnh từ máy'}<input type="file" accept="image/*" style="display:none" disabled=${uploading} onChange=${pickImage} /></label>
          ${p.image_url && html`<button class="ghost sm" onClick=${() => setP({ ...p, image_url: '' })}>Bỏ ảnh</button>`}
          <span class="small muted">Ảnh tự thu nhỏ, lưu ở kho ảnh của cửa hàng; hiện trên app khách và màn bán hàng.</span></div>
      </div>
    </div>
    <${Field} label="Mô tả"><textarea rows="2" value=${p.description} onInput=${set('description')}></textarea><//>
    <div class="row" style="margin-top:10px">
      <label class="row"><input type="checkbox" style="width:auto" checked=${p.track_expiry} disabled=${p.id && p.stock > 0} onChange=${set('track_expiry')} />Quản lý hạn sử dụng (theo lô)</label>
      <label class="row"><input type="checkbox" style="width:auto" checked=${p.active} onChange=${set('active')} />Đang kinh doanh</label>
      <div class="grow"></div><button class="ghost" onClick=${onClose}>Hủy</button><button onClick=${save}>Lưu</button></div>
    ${p.track_expiry && !p.id && html`<div class="muted small">Hàng có hạn sử dụng: nhập tồn kho qua mục Nhập kho (ghi số lô, HSD).</div>`}
  <//>`
}

function ProductDetail({ id, cats, onClose, onEdit, onChanged }) {
  const { data, loading, reload } = useAsync(async () => {
    const [p, batches, history, sales, deals] = await Promise.all([
      q(sb.from('products').select('*').eq('id', id)),
      q(sb.from('batches').select('*').eq('product_id', id).order('created_at', { ascending: false }).limit(200)),
      q(sb.from('purchase_items').select('*').eq('product_id', id).order('id', { ascending: false }).limit(50)),
      rpc('product_sales', { p_product_id: id }),
      q(sb.from('product_deals').select('*').eq('product_id', id).eq('active', true).gte('end_at', Date.now()).order('end_at'))
    ])
    // Gắn thông tin phiếu nhập (truy vấn riêng, không cần khóa ngoại)
    const ids = [...new Set(history.map((h) => h.receipt_id))]
    const receipts = ids.length ? await q(sb.from('purchase_receipts').select('id,code,created_at,supplier_name').in('id', ids)) : []
    const byId = Object.fromEntries(receipts.map((r) => [r.id, r]))
    history.forEach((h) => { h.purchase_receipts = byId[h.receipt_id] })
    return { p: p[0], batches, history, sales: sales[0], deals }
  }, [id])
  const [dealEditing, setDealEditing] = useState(null)
  /** Khuyến mại (giảm 10%, 14 ngày) / thanh lý (giảm 30%, tiêu đề cận date, chạy tới trước HSD gần nhất, tối đa 30 ngày) */
  function quickDeal(kind) {
    const p = data.p
    const d0 = dayStart()
    if (kind === 'SALE') {
      setDealEditing({ product_id: p.id, kind, deal_price: Math.floor(p.sale_price * 0.9 / 1000) * 1000, title: '', note: '', start_at: d0, end_at: d0 + 14 * DAY - 1, active: true, quantity_limit: null })
      return
    }
    const near = data.batches.filter((b) => b.quantity > 0 && b.expiry_date && b.expiry_date >= d0).map((b) => b.expiry_date).sort((a, b) => a - b)[0]
    const endDay = near ? Math.max(d0, Math.min(dayStart(new Date(near)) - DAY, d0 + 29 * DAY)) : d0 + 29 * DAY
    const dt = near ? new Date(near) : null
    setDealEditing({ product_id: p.id, kind, deal_price: Math.floor(p.sale_price * 0.7 / 1000) * 1000,
      title: dt ? `Cận date ${String(dt.getMonth() + 1).padStart(2, '0')}/${dt.getFullYear()}` : '', note: '', start_at: d0, end_at: endDay + DAY - 1, active: true, quantity_limit: null })
  }

  async function adjustBatch(b) {
    const v = prompt(`Số lượng thực tế của lô ${b.lot_number || ''} (hiện ${b.quantity}). Nhập 0 để xuất hủy:`, b.quantity)
    if (v === null) return
    const ok = await attempt(() => rpc('adjust_batch', { p_batch_id: b.id, p_actual: Number(v) }), 'Đã cập nhật lô')
    if (ok !== undefined) { reload(); onChanged() }
  }
  async function adjustStock() {
    const v = prompt(`Tồn kho thực tế (hiện ${data.p.stock}):`, data.p.stock)
    if (v === null) return
    const ok = await attempt(() => rpc('adjust_stock', { p_product_id: id, p_actual: Number(v) }), 'Đã cập nhật tồn kho')
    if (ok !== undefined) { reload(); onChanged() }
  }

  if (loading || !data?.p) return html`<${Modal} title="Sản phẩm" onClose=${onClose}><${Loading} /><//>`
  const p = data.p
  const today = dayStart()
  const profit = data.sales.revenue - data.sales.discount - data.sales.cost
  return html`<${Modal} title=${displayName(p)} wide onClose=${onClose}>
    <div class="col">
      ${p.image_url && html`<div><${ProductImg} p=${p} size=${160} /></div>`}
      <div class="grid g4">
        <div class="card"><div class="muted small">Giá bán</div><b>${vnd(p.sale_price)}</b></div>
        <div class="card"><div class="muted small">Tồn kho</div><b>${p.stock}</b> ${p.unit}</div>
        ${can('cost') && html`<div class="card"><div class="muted small">Giá vốn BQ</div><b>${vnd(p.cost_price)}</b></div>
          <div class="card"><div class="muted small">Đã bán / Lãi</div><b>${num(data.sales.qty)}</b> <span class="ok small">${vnd(profit)}</span></div>`}
      </div>
      <div class="muted small">SKU ${p.sku} • Mã vạch ${p.barcode || '-'} • ${p.brand} • ${catPath(catTree(cats), p.category_id) || 'Chưa phân loại'} • ${p.track_expiry ? 'Quản lý HSD' : 'Không HSD'}</div>
      ${(can('products') || can('stock')) && html`<div class="row"><button class="soft" onClick=${() => onEdit(p)}>Sửa thông tin</button>
        ${!p.track_expiry && html`<button class="ghost" onClick=${adjustStock}>Kiểm kê tồn kho</button>`}</div>`}
      ${can('deals') && html`<div class="card col"><b>Khuyến mại & thanh lý</b>
        ${data.deals.length === 0 ? html`<div class="small muted">Đang bán giá thường. Chuyển sang khuyến mại hoặc thanh lý để áp giá ưu đãi tại quầy và hiện trên app khách.</div>
          <div class="row"><button onClick=${() => quickDeal('SALE')}>🏷️ Khuyến mại</button><button class="soft" onClick=${() => quickDeal('CLEARANCE')}>🔻 Thanh lý</button></div>`
        : data.deals.map((d) => html`<div class="row"><div class="grow"><${Tag} cls="bad">${dealKindLabel(d.kind)}<//> <span class="deal">${vnd(d.deal_price)}</span>
            <span class="small muted">(-${Math.round((p.sale_price - d.deal_price) * 100 / p.sale_price)}%) • ${fmtDate(d.start_at)} → ${fmtDate(d.end_at)}${d.quantity_limit != null ? ` • còn ${dealRemaining(d)} / ${d.quantity_limit} suất` : ''}</span>
            ${d.title && html`<div class="small">${d.title}</div>`}</div>
          <button class="ghost sm" onClick=${() => setDealEditing(d)}>Sửa</button></div>`)}
      </div>`}
      ${dealEditing && html`<${DealForm} d=${dealEditing} products=${[data.p]} lockProduct=${true} onClose=${() => setDealEditing(null)} onSaved=${() => { setDealEditing(null); reload() }} />`}
      <h3>Lô hàng</h3>
      <div class="table-wrap"><table><thead><tr><th>Lô</th><th>HSD</th><th>NCC / Phiếu</th><th class="right">Còn / Nhập</th>${can('cost') && html`<th class="right">Giá nhập</th>`}${can('stock') && html`<th></th>`}</tr></thead>
        <tbody>${data.batches.map((b) => html`<tr style=${b.quantity === 0 ? 'opacity:.5' : ''}>
          <td>${b.lot_number || '-'}</td>
          <td>${b.expiry_date ? html`<span class=${b.expiry_date < today ? 'bad' : b.expiry_date < today + (app.settings.expiry_warning_days || 90) * DAY ? 'warn' : ''}>${fmtDate(b.expiry_date)}</span>` : '-'}</td>
          <td class="small">${b.supplier_name || '-'}<div class="muted">${b.receipt_code} ${fmtDate(b.created_at)}</div></td>
          <td class="right"><b>${b.quantity}</b> / ${b.initial_quantity}</td>
          ${can('cost') && html`<td class="right small">${vnd(b.cost_price)}</td>`}${can('stock') && html`<td><button class="ghost sm" onClick=${() => adjustBatch(b)}>Điều chỉnh</button></td>`}</tr>`)}</tbody></table></div>
      <h3>Lịch sử nhập</h3>
      <div class="table-wrap"><table><thead><tr><th>Phiếu</th><th>Ngày</th><th>NCC</th><th class="right">SL</th>${can('cost') && html`<th class="right">Giá nhập</th>`}</tr></thead>
        <tbody>${data.history.map((h) => html`<tr><td>${h.purchase_receipts?.code}</td><td>${fmtDate(h.purchase_receipts?.created_at)}</td>
          <td>${h.purchase_receipts?.supplier_name}</td><td class="right">${h.quantity}</td>${can('cost') && html`<td class="right">${vnd(h.unit_cost)}</td>`}</tr>`)}</tbody></table></div>
    </div>
  <//>`
}

/** Quản lý cây danh mục: nhóm lớn (biểu tượng, thứ tự) -> danh mục con */
function Categories({ cats, onClose, onChanged }) {
  const tree = catTree(cats)
  const [gName, setGName] = useState('')
  const [gIcon, setGIcon] = useState('🛍️')
  const [childFor, setChildFor] = useState(null)
  const [cName, setCName] = useState('')
  const run = async (fn, ok) => { if (await attempt(fn, ok) !== undefined) onChanged() }
  const addGroup = () => gName.trim() && run(() => q(sb.from('categories').insert({ name: gName.trim(), icon: gIcon.trim(), sort_order: tree.groups.length + 1 })), 'Đã thêm nhóm').then(() => setGName(''))
  const addChild = (g) => cName.trim() && run(() => q(sb.from('categories').insert({ name: cName.trim(), parent_id: g.id, sort_order: (tree.children[g.id] || []).length + 1 })), 'Đã thêm danh mục').then(() => { setCName(''); setChildFor(null) })
  async function rename(c) {
    const v = prompt('Tên mới:', c.name); if (!v?.trim()) return
    run(() => q(sb.from('categories').update({ name: v.trim() }).eq('id', c.id)))
  }
  async function setIcon(g) {
    const v = prompt('Biểu tượng (một emoji, VD 💄 ✨ 🌸):', g.icon || ''); if (v === null) return
    run(() => q(sb.from('categories').update({ icon: v.trim() }).eq('id', g.id)))
  }
  /** Đổi thứ tự trong cùng cấp: đánh lại số thứ tự 1..n */
  async function move(list, idx, dir) {
    const j = idx + dir; if (j < 0 || j >= list.length) return
    const arr = [...list]; [arr[idx], arr[j]] = [arr[j], arr[idx]]
    run(() => Promise.all(arr.map((c, k) => q(sb.from('categories').update({ sort_order: k + 1 }).eq('id', c.id)))))
  }
  async function moveTo(c, parentId) { run(() => q(sb.from('categories').update({ parent_id: parentId ? Number(parentId) : null }).eq('id', c.id)), 'Đã chuyển nhóm') }
  async function remove(c) {
    const kids = tree.children[c.id] || []
    if (!confirm(`Xóa "${c.name}"?` + (kids.length ? ` ${kids.length} danh mục con sẽ thành nhóm lớn riêng.` : '') + ' Sản phẩm trong đó chuyển sang "Sản phẩm khác".')) return
    run(() => q(sb.from('categories').delete().eq('id', c.id)), 'Đã xóa')
  }
  const btn = (label, fn, title) => html`<button class="ghost sm" title=${title || label} onClick=${fn}>${label}</button>`
  return html`<${Modal} title="Cây danh mục" onClose=${onClose} wide><div class="col cattree">
    <div class="small muted">Nhóm lớn hiện ở hàng trên (app khách, bán hàng); danh mục con hiện khi bấm vào nhóm. Sản phẩm chưa có danh mục tự vào nhóm "Sản phẩm khác".</div>
    ${tree.groups.map((g, gi) => html`<div class="grp">
      <div class="row" style="flex-wrap:nowrap">
        <button class="ghost ico" title="Đổi biểu tượng" onClick=${() => setIcon(g)}>${g.icon || '·'}</button>
        <b class="grow">${g.name}</b>
        ${btn('↑', () => move(tree.groups, gi, -1), 'Lên')}${btn('↓', () => move(tree.groups, gi, 1), 'Xuống')}
        ${btn('Sửa tên', () => rename(g))}${btn('+ Danh mục con', () => { setChildFor(g.id); setCName('') })}${btn('Xóa', () => remove(g))}
      </div>
      ${(tree.children[g.id] || []).map((c, ci, arr) => html`<div class="child">
        <span class="grow">${c.name}</span>
        ${btn('↑', () => move(arr, ci, -1), 'Lên')}${btn('↓', () => move(arr, ci, 1), 'Xuống')}
        <select style="width:auto" value=${g.id} onChange=${(e) => moveTo(c, e.target.value)} title="Chuyển sang nhóm khác">
          ${tree.groups.map((x) => html`<option value=${x.id}>${x.name}</option>`)}<option value="">(Thành nhóm lớn)</option></select>
        ${btn('Sửa', () => rename(c))}${btn('Xóa', () => remove(c))}</div>`)}
      ${childFor === g.id && html`<div class="child"><input class="grow" placeholder="Tên danh mục con mới" value=${cName} onInput=${(e) => setCName(e.target.value)} />
        <button onClick=${() => addChild(g)}>Thêm</button><button class="ghost" onClick=${() => setChildFor(null)}>Hủy</button></div>`}
    </div>`)}
    <div class="row"><input style="width:60px" value=${gIcon} onInput=${(e) => setGIcon(e.target.value)} title="Biểu tượng" />
      <input class="grow" placeholder="Tên nhóm lớn mới (VD: Chăm sóc bé)" value=${gName} onInput=${(e) => setGName(e.target.value)} /><button onClick=${addGroup}>Thêm nhóm</button></div>
  </div><//>`
}
