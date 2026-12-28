// Chạy trên trang quản lý KiotViet (/man/): tạo phiếu Kiểm kho để nâng tồn kho lên đúng số lượng cần bán,
// dùng khi KiotViet tắt "Cho phép bán hàng khi hết tồn kho" mà hóa đơn BeautyStore cần bán hàng đang thiếu tồn.
// Các bước giống nhân viên làm tay: Kiểm kho › + Kiểm kho › tìm mã › nhập "Thực tế" › Hoàn thành › Đồng ý.
// Trang đang ẩn (tab nền / cửa sổ ngầm): Chrome làm chậm đồng hồ của trang -> nhờ phần nền tiện ích đếm giờ
const timerPause = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
const pause = (ms) => (document.hidden
  ? chrome.runtime.sendMessage({ type: 'SLEEP', ms }).then(() => {}, () => timerPause(ms))
  : timerPause(ms))
const visible = (el) => !!el && !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length)

function setVal(el, value) {
  const proto = el instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype
  Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, String(value))
  el.dispatchEvent(new Event('input', { bubbles: true }))
  el.dispatchEvent(new Event('change', { bubbles: true }))
}
function pressEnter(el) {
  for (const type of ['keydown', 'keypress', 'keyup']) el.dispatchEvent(new KeyboardEvent(type, { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }))
}
async function waitFor(fn, ms, what) {
  for (let t = 0; t < ms; t += 200) { const v = fn(); if (v) return v; await pause(200) }
  throw new Error('KiotViet (trang quản lý) không phản hồi: ' + what)
}
const errorToast = () => [...document.querySelectorAll('.toast-error, .toast-warning, [class*="toast"][class*="error"], [class*="notification"][class*="error"]')].filter(visible).map((t) => t.innerText.trim()).filter(Boolean).join(' • ')
const rowOf = (code) => [...document.querySelectorAll('tr')].filter(visible)
  .find((r) => r.querySelector('input[ng-model="dataItem.ActualCount"]') && r.innerText.split(/\s+/).some((w) => w.toLowerCase() === code.toLowerCase()))

/** lines: [{ code, actual, name }] -> tạo và cân bằng 1 phiếu kiểm kho. Trả về mã phiếu (nếu đọc được). */
async function doStockTake(lines, note) {
  // Mở form kiểm kho mới, sạch (đi qua danh sách trước để KiotViet tạo form mới)
  if (location.hash !== '#/StockTakes') { location.hash = '#/StockTakes'; await pause(1500) }
  location.hash = '#/StockTakes/0'
  const search = await waitFor(() => { const i = document.querySelector('#productSearchInput'); return visible(i) && i }, 20000, 'chưa mở được form Kiểm kho')
  await pause(800)
  document.querySelector('[ng-click="onGotIt()"]')?.click()      // hộp hướng dẫn lần đầu (nếu có)
  if (document.querySelector('input[ng-model="dataItem.ActualCount"]')) throw new Error('Form Kiểm kho đang có sẵn hàng (phiếu tạm cũ?). Đã dừng để tránh cân bằng nhầm.')

  for (const line of lines) {
    search.focus()
    setVal(search, line.code)
    await pause(1200)
    pressEnter(search)
    const row = await waitFor(() => rowOf(line.code), 10000, `không thêm được mã ${line.code} vào phiếu kiểm kho`)
    const input = row.querySelector('input[ng-model="dataItem.ActualCount"]')
    input.focus()
    setVal(input, line.actual)
    input.dispatchEvent(new Event('blur'))
    input.blur()
    await pause(500)
    if (Number(rowOf(line.code)?.querySelector('input[ng-model="dataItem.ActualCount"]')?.value) !== Number(line.actual)) {
      throw new Error(`Không nhập được số thực tế ${line.actual} cho mã ${line.code} trong phiếu kiểm kho`)
    }
  }
  // Chỉ đúng các mã cần nâng, không thừa dòng nào
  const rows = [...document.querySelectorAll('input[ng-model="dataItem.ActualCount"]')].filter(visible)
  if (rows.length !== lines.length) throw new Error(`Phiếu kiểm kho có ${rows.length} dòng, cần đúng ${lines.length}. Đã dừng, chưa cân bằng kho.`)

  const des = document.querySelector('#stockTakeDes')
  if (des) setVal(des, note || 'BeautyStore: nâng tồn bằng số lượng bán')
  await pause(300)
  const done = document.querySelector('[ng-click="adjust()"]')
  if (!visible(done)) throw new Error('Không thấy nút "Hoàn thành" của phiếu kiểm kho')
  done.click()
  const alertBox = await waitFor(() => [...document.querySelectorAll('.k-window-alert')].find(visible), 8000, 'không thấy hộp xác nhận "Cân bằng kho"')
  if (!/cân bằng kho/i.test(alertBox.innerText)) throw new Error('Hộp xác nhận không phải "Cân bằng kho": ' + alertBox.innerText.slice(0, 120))
  const ok = [...alertBox.querySelectorAll('button')].find((b) => visible(b) && b.innerText.trim() === 'Đồng ý')
  if (!ok) throw new Error('Không thấy nút "Đồng ý" trong hộp "Cân bằng kho"')
  ok.click()
  await waitFor(() => {
    const err = errorToast()
    if (err) throw new Error('KiotViet báo lỗi khi cân bằng kho: ' + err)
    return location.hash === '#/StockTakes'
  }, 20000, 'chưa thấy phiếu kiểm kho được lưu')
  await pause(1500)
  const first = [...document.querySelectorAll('tr')].filter(visible).map((r) => r.innerText).find((t) => /KK\d+/.test(t)) || ''
  return (first.match(/KK\d+/) || [''])[0]
}

// ---------- Sửa GIÁ BÁN sản phẩm trên trang quản lý (/man/#/Products) ----------
// Dùng khi giá KiotViet thấp hơn giá bán BeautyStore: nâng "Giá bán" của sản phẩm cho bằng BeautyStore.
// CHỈ nâng (không hạ), khớp mã chính xác, kiểm tra lại trước khi lưu để tránh sửa nhầm sản phẩm.
// Thao tác đúng như làm tay:
//   1. mở /man/#/Products
//   2. dán mã vào ô "Theo mã, tên hàng" › Enter (KiotViet tự mở chi tiết sản phẩm, KHÔNG click thêm vào dòng — click sẽ gập chi tiết lại)
//   3. bấm "Chỉnh sửa" (góc phải dưới của khung chi tiết)
//   4. trong "Sửa hàng hóa": sửa ô "Giá bán" › "Lưu"
//   5. (trang Bán hàng tự cập nhật giá trong giỏ và chạy tiếp)
// Mỗi bước báo tiến trình về panel trên trang Bán hàng (PRICE_PROGRESS).
const numOf = (s) => Number(String(s ?? '').replace(/[^\d]/g, '')) || 0
/** So khớp chữ tiếng Việt chắc chắn: bỏ dấu, chữ thường, gộp khoảng trắng (tránh lệch Unicode NFC/NFD, "hóa"/"hoá") */
const fold = (s) => String(s ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/[đĐ]/g, 'd').toLowerCase().replace(/\s+/g, ' ').trim()
const labelOf = (el) => fold(el.innerText || el.textContent || el.value || '').replace(/[^a-z0-9 ]/g, ' ').replace(/\s+/g, ' ').trim()
const sameCode = (a, b) => String(a ?? '').trim().toLowerCase() === String(b ?? '').trim().toLowerCase()
// Có đúng mã (đứng riêng, cho phép dính dấu câu như "Mã vạch: 8809…" / "(SP001)"; không khớp một phần của mã dài hơn)
const escRe = (x) => String(x).replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
const hasCode = (el, code) => {
  if (!el || !String(code || '').trim()) return false
  const re = new RegExp(`(^|[^A-Za-z0-9_-])${escRe(String(code).trim())}($|[^A-Za-z0-9_-])`, 'i')
  return re.test(el.innerText || '') || [...el.querySelectorAll('input')].some((i) => sameCode(i.value, code))
}
const progress = (step, state, extra = {}) => { try { chrome.runtime.sendMessage({ type: 'PRICE_PROGRESS', step, state, ...extra }).catch(() => {}) } catch { /* bỏ qua */ } }
function fireClick(el) {
  for (const t of ['mousedown', 'mouseup', 'click']) el.dispatchEvent(new MouseEvent(t, { bubbles: true, cancelable: true, view: window }))
}

const CLICKABLE = 'button, a, .btn, [ng-click], [role="button"], input[type="button"], input[type="submit"]'
const clickables = (root) => [...(root || document).querySelectorAll(CLICKABLE)].filter((el) => visible(el) && !el.disabled && el.getAttribute('aria-disabled') !== 'true')
/** Các nút có chữ đúng một trong các nhãn (đã bỏ dấu, bỏ icon) */
const buttonsLabeled = (labels, root) => { const want = labels.map((l) => fold(l)); return clickables(root).filter((el) => want.includes(labelOf(el))) }
function clickLabel(labels, root) { const b = buttonsLabeled(labels, root)[0]; if (b) { b.click(); return true } return false }

const onProductsPage = () => location.hash.indexOf('#/Products') === 0
let lastSearch = null
/** Ô "Theo mã, tên hàng" trên trang Hàng hóa */
function productSearchBox() {
  if (lastSearch?.isConnected && visible(lastSearch) && onProductsPage()) return lastSearch
  const inputs = [...document.querySelectorAll('input')].filter((el) => visible(el) && !el.disabled && !el.readOnly &&
    ['text', 'search', ''].includes((el.getAttribute('type') || 'text').toLowerCase()))
  const found = inputs.find((el) => /ma, ?ten hang/.test(fold(el.placeholder))) ||
    ['#txtKeyword', 'input[ng-model="filter.keyword"]', 'input[ng-model="vm.filter.keyword"]', 'input[ng-model*="eyword"]']
      .map((s) => document.querySelector(s)).find((el) => el && inputs.includes(el)) ||
    besideCreateButton(inputs) ||          // ô đang có thẻ mã thì KiotViet ẩn chữ gợi ý -> nhận theo vị trí
    inputs.filter((el) => /\b(ma|ten|tim|hang|keyword|search)\b/.test(fold([el.placeholder, el.getAttribute('aria-label'), el.name, el.id].join(' '))))
      .sort((a, b) => a.getBoundingClientRect().top - b.getBoundingClientRect().top)[0]
  if (found) lastSearch = found
  return found || null
}
/** Ô nhập cùng hàng, nằm bên trái nút "Tạo mới" (thanh công cụ trang Hàng hóa) */
function besideCreateButton(inputs) {
  const tao = buttonsLabeled(['Tạo mới'])[0]
  if (!tao) return null
  const tr = tao.getBoundingClientRect(), mid = (tr.top + tr.bottom) / 2
  return inputs.filter((el) => { const r = el.getBoundingClientRect(); return Math.abs((r.top + r.bottom) / 2 - mid) < 25 && r.right <= tr.left + 5 })
    .sort((a, b) => b.getBoundingClientRect().right - a.getBoundingClientRect().right)[0] || null
}

/** Khung ô tìm (gồm các thẻ mã đã Enter, nút × và biểu tượng lọc) — không lan ra thanh công cụ */
function searchWrap(search) {
  let box = search.parentElement || search
  for (let p = box; p && p !== document.body; p = p.parentElement) {
    if (p.getBoundingClientRect().height > 70) break
    if ([...p.querySelectorAll('input')].filter(visible).length > 1) break
    if (buttonsLabeled(['Tạo mới', 'Import file', 'Xuất file'], p).length) break
    box = p
  }
  return box
}
/** Xóa các mã cũ còn nằm trong ô tìm (lần chạy trước để lại), để chỉ tìm đúng 1 mã */
async function clearSearch(search) {
  const box = searchWrap(search)
  for (let i = 0; i < 8 && fold(box.innerText); i++) {
    const xs = [...box.querySelectorAll('*')].filter((el) => el !== search && visible(el) && (
      /^[×✕✖x]$/i.test((el.textContent || '').trim()) ||
      /(clear|close|remove|delete|times|xoa)/.test(fold([el.getAttribute('class'), el.getAttribute('title'), el.getAttribute('aria-label')].join(' ')))))
    if (!xs.length) break
    fireClick(xs.sort((a, b) => b.getBoundingClientRect().left - a.getBoundingClientRect().left)[0])  // × ngoài cùng bên phải = xóa hết
    await pause(500)
  }
  for (let i = 0; i < 10 && fold(box.innerText); i++) {   // dự phòng: Backspace trong ô trống xóa từng thẻ
    search.focus()
    search.dispatchEvent(new KeyboardEvent('keydown', { key: 'Backspace', code: 'Backspace', keyCode: 8, which: 8, bubbles: true }))
    await pause(250)
  }
  setVal(search, '')
}

/** Modal "Sửa hàng hóa" đang mở (khung nhỏ nhất có tiêu đề, ô Giá bán và nút Lưu) */
function editModal() {
  const isForm = (m) => { const t = fold(m.innerText); return t.includes('sua hang hoa') && t.includes('gia ban') && !!m.querySelector('input') && buttonsLabeled(['Lưu'], m).length > 0 }
  const known = [...document.querySelectorAll('.modal, .modal-content, .modal-dialog, .k-window, [role="dialog"], [class*="modal"], [class*="dialog"], [class*="drawer"], [class*="popup"]')]
    .filter((m) => visible(m) && isForm(m))
  if (known.length) return known.sort((a, b) => (a.innerText || '').length - (b.innerText || '').length)[0]
  const title = [...document.querySelectorAll('h1, h2, h3, h4, h5, div, span')].find((e) => visible(e) && fold(e.innerText) === 'sua hang hoa')
  for (let p = title; p && p !== document.body; p = p.parentElement) if (isForm(p)) return p
  return null
}

/** Khung chi tiết sản phẩm chứa nút "Chỉnh sửa" (khung nhỏ nhất có "Mã hàng"; không tính ô tìm) */
function detailOf(btn, search) {
  let p = btn
  for (let d = 0; p && d < 20; d++, p = p.parentElement) {
    if (search && p.contains(search)) return null
    if (/\bma hang\b/.test(fold(p.innerText))) return p
  }
  return null
}
/** Nút "Chỉnh sửa" của ĐÚNG sản phẩm mã code (khung chi tiết phải có đúng mã đó) */
const editButtons = () => { const modal = editModal(); return buttonsLabeled(['Chỉnh sửa']).filter((b) => !(modal && modal.contains(b))) }
function editButtonFor(code, search) {
  const all = editButtons()
  for (const b of all) {
    const box = detailOf(b, search)
    if (box && hasCode(box, code)) return b
  }
  // Ô tìm đã lọc đúng mã và chỉ có MỘT chi tiết sản phẩm đang mở: dùng nút đó.
  // (An toàn: form "Sửa hàng hóa" mở ra vẫn phải có đúng mã, không thì bấm Bỏ qua và không sửa gì.)
  if (all.length === 1) return all[0]
  return null
}
/** Dự phòng khi Enter không tự mở chi tiết (nhiều kết quả / gợi ý): bấm vào dòng / gợi ý có đúng mã */
function clickRowOf(code, search) {
  const modal = editModal(), wrap = searchWrap(search)
  const el = [...document.querySelectorAll('tr, [role="row"], li, [class*="item"], [class*="row"]')]
    .filter((e) => visible(e) && hasCode(e, code) && !e.contains(search) && !wrap.contains(e) && !(modal && modal.contains(e)))
    .sort((a, b) => (a.innerText || '').length - (b.innerText || '').length)[0]
  if (el) fireClick(el)
  return !!el
}
/** Giá bán đang hiện trong khung chi tiết (số ngay dưới nhãn "Giá bán"), null nếu không đọc được */
function detailPrice(code, search) {
  const b = editButtonFor(code, search), box = b && detailOf(b, search)
  if (!box) return null
  const lb = [...box.querySelectorAll('*')].find((e) => visible(e) && fold(e.innerText) === 'gia ban')
  if (!lb) return null
  const lr = lb.getBoundingClientRect()
  const v = [...box.querySelectorAll('*')].filter((e) => visible(e) && !e.children.length && /^[\d.,]+$/.test((e.innerText || '').trim()))
    .map((e) => ({ e, r: e.getBoundingClientRect() }))
    .filter(({ r }) => r.top >= lr.bottom - 2 && r.top - lr.bottom < 40 && Math.abs(r.left - lr.left) < 60)
    .sort((a, b) => a.r.top - b.r.top)[0]
  return v ? numOf(v.e.innerText) : null
}

/** Ô "Giá bán" trong form sửa (KHÔNG nhầm Giá vốn): ô nằm ngay dưới / ngay phải nhãn "Giá bán" */
function priceInputIn(modal) {
  const scope = modal || document
  const byModel = ['input[ng-model="product.BasePrice"]', 'input[ng-model="vm.product.BasePrice"]', 'input[ng-model="productForm.BasePrice"]', 'input[name="BasePrice"]', 'input[name="basePrice"]', '#BasePrice', '#basePrice']
    .map((s) => scope.querySelector(s)).find((el) => visible(el) && !el.disabled)
  if (byModel) return byModel
  const inputs = [...scope.querySelectorAll('input')].filter((el) => visible(el) && !el.disabled && !el.readOnly &&
    ['text', 'tel', 'number', ''].includes((el.getAttribute('type') || 'text').toLowerCase()))
  const labels = [...scope.querySelectorAll('label, span, div, p, td, th')].filter((e) => {
    if (!visible(e)) return false
    const t = fold(e.innerText)
    return t === 'gia ban' || (t.startsWith('gia ban ') && e.getBoundingClientRect().height < 30)   // "Giá bán  Thiết lập giá"
  })
  for (const lb of labels) {
    const lr = lb.getBoundingClientRect()
    let best = null, bestScore = Infinity
    for (const inp of inputs) {
      const r = inp.getBoundingClientRect()
      const below = r.top >= lr.top - 4 && r.top - lr.bottom < 50 && Math.abs(r.left - lr.left) < 60
      const right = Math.abs((r.top + r.bottom) / 2 - (lr.top + lr.bottom) / 2) < 20 && r.left >= lr.right - 4 && r.left - lr.right < 250
      if (!below && !right) continue
      const score = below ? (r.top - lr.bottom) + Math.abs(r.left - lr.left) : 100 + (r.left - lr.right)
      if (score < bestScore) { best = inp; bestScore = score }
    }
    if (best) return best
  }
  return null
}
/** Gõ giá như người dùng (chọn hết rồi gõ đè); trả về true nếu ô hiện đúng giá */
async function typeInto(input, value) {
  input.focus(); input.select?.()
  let ok = false
  try { ok = document.execCommand('selectAll', false) && document.execCommand('insertText', false, String(value)) } catch { ok = false }
  if (!ok || numOf(input.value) !== Number(value)) setVal(input, value)
  input.blur()
  await pause(600)
  return numOf(input.value) === Number(value)
}
/** Sau khi bấm Lưu: chờ form đóng; còn mở thì báo kèm lỗi / hộp thoại KiotViet đang hiện */
async function waitSaved(code) {
  for (let t = 0; t < 20000; t += 300) {
    const err = errorToast()
    if (err) throw new Error('KiotViet báo lỗi khi lưu giá: ' + err)
    if (!editModal()) return
    await pause(300)
  }
  const m = editModal()
  const msg = m ? [...m.querySelectorAll('[class*="error"], [class*="invalid"], .help-block, .text-danger')].filter(visible).map((e) => e.innerText.trim()).filter(Boolean).join(' • ') : ''
  const dlg = [...document.querySelectorAll('[role="dialog"], .modal, [class*="modal"], [class*="confirm"]')].filter(visible)
    .map((e) => (e.innerText || '').trim()).find((t) => t && !fold(t).includes('sua hang hoa')) || ''
  throw new Error(`Đã bấm "Lưu" nhưng form "Sửa hàng hóa" mã ${code} chưa đóng${msg ? ': ' + msg : ''}${dlg ? ' • Hộp thoại: ' + dlg.slice(0, 160) : ''}`)
}

/** lines: [{ code, price, name }] -> nâng Giá bán sản phẩm trên KiotViet. Trả về danh sách ghi chú. */
async function doSetPrice(lines) {
  const total = lines.length
  // B1: mở trang Hàng hóa
  progress(1, 'start')
  if (!onProductsPage()) { location.hash = '#/Products'; await pause(1800) }
  const leftover = editModal()                       // form sửa còn mở từ lần trước -> Bỏ qua
  if (leftover) { clickLabel(['Bỏ qua'], leftover); await pause(800) }
  let search = await waitFor(() => onProductsPage() && productSearchBox(), 20000, 'không thấy ô "Theo mã, tên hàng" trên trang Hàng hóa KiotViet')
  progress(1, 'done')

  const notes = []
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i]
    const code = String(line.code || '').trim()
    const target = Math.max(0, Math.round(Number(line.price) || 0))
    if (!code || !(target > 0)) continue
    const info = { idx: i + 1, total, code, name: line.name || code }
    const money = (n) => n.toLocaleString('vi-VN') + 'đ'

    // B2: dán mã vào ô "Theo mã, tên hàng" › Enter › chờ chi tiết ĐÚNG mã tự mở
    progress(2, 'start', info)
    search = productSearchBox() || search
    await clearSearch(search)
    search = productSearchBox() || search
    search.focus(); setVal(search, code); await pause(1200); pressEnter(search)
    // Trang ẩn (cửa sổ ngầm) mở chi tiết chậm: chờ đủ lâu rồi mới bấm dòng — bấm sớm sẽ GẬP chi tiết vừa mở.
    // Bấm rồi vẫn chưa thấy thì bấm thêm 1 lần (mở lại nếu lần trước lỡ gập).
    let editBtn = null, rowClicks = 0
    for (let t = 0; t < 26000 && !editBtn; t += 300) {
      editBtn = editButtonFor(code, search)
      if (!editBtn && !editButtons().length && ((rowClicks === 0 && t >= 9000) || (rowClicks === 1 && t >= 17000))) { clickRowOf(code, search); rowClicks++ }
      if (!editBtn) await pause(300)
    }
    if (!editBtn) {
      const n = editButtons().length
      throw new Error(`Đã tìm mã ${code} trên trang Hàng hóa nhưng ${n ? `có ${n} sản phẩm đang mở chi tiết, không xác định được đúng mã này` : 'chi tiết sản phẩm chưa mở ra'} (mã có thể thuộc đơn vị tính / hàng cùng loại khác). Hãy kiểm tra mã trên KiotViet.`)
    }
    progress(2, 'done', info)

    // B3: bấm "Chỉnh sửa" › chờ form "Sửa hàng hóa" của đúng mã
    progress(3, 'start', info)
    editBtn.click()
    let modal = await waitFor(editModal, 10000, `đã bấm "Chỉnh sửa" nhưng chưa mở form "Sửa hàng hóa" của mã ${code}`)
    // Form mở trước, KiotViet điền dữ liệu sau một nhịp: chờ có ô mang đúng mã VÀ ô Giá bán đã có số
    let loaded = false
    for (let t = 0; t < 12000 && !loaded; t += 300) {
      modal = editModal() || modal
      const hasCodeInput = [...modal.querySelectorAll('input')].some((el) => sameCode(el.value, code))
      const priceBox = priceInputIn(modal)
      loaded = hasCodeInput && !!priceBox && String(priceBox.value).trim() !== ''
      if (!loaded) await pause(300)
    }
    if (!loaded) {
      const seen = [...modal.querySelectorAll('input')].filter(visible).map((el) => (el.value || '').trim()).filter(Boolean).slice(0, 5).join(' | ')
      clickLabel(['Bỏ qua'], modal)
      throw new Error(`Form "Sửa hàng hóa" không thấy đúng mã ${code} (các ô đang có: ${seen || 'trống'}). Đã bấm Bỏ qua, không sửa gì.`)
    }
    await pause(400)                                   // cho form ổn định hẳn trước khi gõ
    progress(3, 'done', info)

    // B4: sửa ô "Giá bán" › "Lưu"
    progress(4, 'start', info)
    const input = await waitFor(() => priceInputIn(editModal()), 8000, `không thấy ô "Giá bán" trong form sửa mã ${code}`)
    const cur = numOf(input.value)
    if (cur >= target) {   // KiotViet đã bằng / cao hơn -> không hạ giá, bấm "Bỏ qua"
      clickLabel(['Bỏ qua'], editModal() || modal)
      await pause(800)
      progress(4, 'done', info)
      notes.push(`“${info.name}” giá bán KiotViet ${money(cur)} đã ≥ ${money(target)}, giữ nguyên.`)
      continue
    }
    if (!(await typeInto(input, target))) {
      clickLabel(['Bỏ qua'], editModal() || modal)
      throw new Error(`Không nhập được giá bán ${money(target)} vào ô "Giá bán" của mã ${code} (ô đang hiện ${input.value}). Đã bấm Bỏ qua, chưa lưu gì.`)
    }
    if (!clickLabel(['Lưu'], editModal() || modal)) throw new Error(`Không thấy nút "Lưu" trong form sửa mã ${code}`)
    await waitSaved(code)
    // Kiểm tra lại giá đang hiện trong chi tiết (đọc được mà sai thì báo)
    let shown = null
    for (let t = 0; t < 6000; t += 300) { shown = detailPrice(code, search); if (shown === target) break; await pause(300) }
    if (shown !== null && shown !== target) throw new Error(`Đã bấm "Lưu" nhưng chi tiết mã ${code} vẫn hiện giá bán ${money(shown)} (cần ${money(target)}). Kiểm tra lại trên KiotViet.`)
    progress(4, 'done', info)
    notes.push(`Đã sửa giá bán “${info.name}” trên KiotViet: ${money(cur)} → ${money(target)}.`)
  }
  return notes
}

let busy = false
chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  if (message?.type === 'PING_MAN') { sendResponse({ ok: true }); return }
  if (message?.type === 'DO_SET_PRICE') {
    if (busy) { sendResponse({ ok: false, error: 'Đang bận một thao tác quản lý khác trên KiotViet' }); return true }
    busy = true
    doSetPrice(message.lines || [])
      .then((notes) => { busy = false; sendResponse({ ok: true, notes }) }, (e) => { busy = false; sendResponse({ ok: false, error: e.message || String(e) }) })
    return true
  }
  if (message?.type !== 'DO_STOCKTAKE') return
  if (busy) { sendResponse({ ok: false, error: 'Đang tạo một phiếu kiểm kho khác' }); return }
  busy = true
  doStockTake(message.lines || [], message.note)
    .then((code) => { busy = false; sendResponse({ ok: true, code }) }, (e) => { busy = false; sendResponse({ ok: false, error: e.message || String(e) }) })
  return true
})
