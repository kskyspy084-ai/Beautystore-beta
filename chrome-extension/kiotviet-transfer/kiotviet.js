// Khung tiện ích trên trang bán hàng KiotViet: điền hóa đơn BeautyStore (đúng hàng, đúng số lượng),
// thêm phần chênh lệch vào "Giảm giá" để KHÁCH CẦN TRẢ bằng đúng tổng tiền BeautyStore.
// - Chế độ thường: dừng để nhân viên kiểm tra và tự bấm THANH TOÁN.
// - Chế độ tự thanh toán (bản 1.2.0): kiểm tra lại giỏ, mọi thứ khớp thì tự bấm THANH TOÁN rồi làm hóa đơn kế tiếp;
//   có gì lệch thì dừng, không thanh toán.
// Thanh toán xong (giỏ trống) tự ghi nhận về BeautyStore.
// Trang đang ẩn (cửa sổ ngầm thu nhỏ): Chrome làm chậm đồng hồ của trang -> nhờ phần nền tiện ích đếm giờ
const timerPause = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
const pause = (ms) => (document.hidden
  ? chrome.runtime.sendMessage({ type: 'SLEEP', ms }).then(() => {}, () => timerPause(ms))
  : timerPause(ms))
// Phần chạy trong trang KiotViet (kiotviet-page.js) nhờ đếm giờ khi trang đang ẩn
window.addEventListener('message', (e) => {
  if (e.source !== window || e.data?.type !== 'BST_KV_SLEEP') return
  const id = e.data.id
  pause(Math.max(0, Math.min(Number(e.data.ms) || 0, 60000))).then(() => window.postMessage({ type: 'BST_KV_SLEPT', id }, location.origin))
})
const esc = (value) => String(value ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]))
const money = (n) => Number(n || 0).toLocaleString('vi-VN') + ' đ'
const digits = (s) => String(s || '').replace(/\D/g, '')
const visible = (el) => !!el && !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length)

// ---------- Gọi sang phần chạy trong trang KiotViet (kiotviet-page.js) ----------
let seq = 0
function page(action, arg, timeoutMs = 8000) {
  return new Promise((resolve, reject) => {
    const id = 'bst' + (++seq) + '-' + Date.now()
    const timer = setTimeout(() => { window.removeEventListener('message', on); reject(new Error(`KiotViet không phản hồi (lệnh ${action}), hãy tải lại trang bán hàng`)) }, timeoutMs)
    const on = (e) => {
      if (e.source !== window || e.data?.type !== 'BST_KV_PAGE_RESULT' || e.data.id !== id) return
      clearTimeout(timer); window.removeEventListener('message', on)
      e.data.ok ? resolve(e.data.data) : reject(new Error(e.data.error || 'Lỗi KiotViet'))
    }
    window.addEventListener('message', on)
    window.postMessage({ type: 'BST_KV_PAGE', id, action, arg }, location.origin)
  })
}

function setInput(input, value) {
  if (!input) throw new Error('Không tìm thấy ô nhập trên KiotViet')
  const setter = Object.getOwnPropertyDescriptor(input instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype, 'value')?.set
  if (setter) setter.call(input, String(value ?? '')); else input.value = String(value ?? '')
  input.dispatchEvent(new Event('input', { bubbles: true }))
  input.dispatchEvent(new Event('change', { bubbles: true }))
}
function pressEnter(input) {
  for (const type of ['keydown', 'keypress', 'keyup']) input.dispatchEvent(new KeyboardEvent(type, { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }))
}
const sameCode = (item, codes) => codes.some((c) => c && (item.code.toLowerCase() === c.toLowerCase() || item.barcode.toLowerCase() === c.toLowerCase()))
const codesOf = (it) => [it.barcode, it.sku].filter(Boolean)
const payKeyOf = (order) => order.paymentMethod === 'Chuyển khoản' ? 'Transfer' : order.paymentMethod === 'Quẹt thẻ' ? 'Card' : order.paymentMethod === 'Ví điện tử' ? 'Wallet' : 'Cash'

/** Gộp các dòng cùng mã (BeautyStore tách dòng theo lô) -> mỗi mã một dòng, đúng tổng số lượng */
function mergeLines(order) {
  const lines = new Map()
  for (const it of order.items || []) {
    const key = (it.barcode || it.sku || '').toLowerCase()
    if (!key) throw new Error(`Dòng “${it.productName}” chưa có mã vạch / mã hàng.`)
    const q = Number(it.quantity)
    if (!(q > 0)) throw new Error(`Số lượng “${it.productName}” không hợp lệ (${it.quantity}).`)
    const cur = lines.get(key)
    if (cur) cur.quantity += q; else lines.set(key, { ...it, quantity: q })
  }
  return [...lines.values()]
}

// ---------- Chế độ tự thanh toán ----------
// autoPay: lựa chọn của người dùng, lưu trong tiện ích (nhớ cho lần sau).
// autoRun: đang chạy liên tục, CHỈ trong lần mở trang này. Tải lại trang KiotViet là dừng và phải bấm bắt đầu lại,
// tránh tạo trùng hóa đơn nếu trang bị tải lại đúng lúc vừa thanh toán mà chưa kịp ghi nhận.
let autoPay = false
let autoRun = false
let fillingId = null           // hóa đơn đang được điền (chặn điền 2 lần khi khung vẽ lại)
// autoCreate: hàng chưa có trên KiotViet -> tự tạo mới (tồn kho = số lượng bán của hóa đơn, nhóm NEW_CATEGORY). Mặc định bật.
let autoCreate = true
const NEW_CATEGORY = 'Mỹ Phẩm'
// autoCreateCustomer: khách (có SĐT) chưa có trên KiotViet -> tự tạo mới bằng tên + SĐT. Mặc định bật.
let autoCreateCustomer = true
// autoRaiseStock: hàng đã có nhưng tồn kho KiotViet < số lượng bán -> tạo phiếu Kiểm kho nâng tồn = số lượng bán. Mặc định bật.
let autoRaiseStock = true
// autoFixPrice: giá bán KiotViet thấp hơn giá bán BeautyStore -> tự sửa GIÁ BÁN sản phẩm trên trang quản lý KiotViet. Mặc định bật.
let autoFixPrice = true
const autoReady = chrome.storage.local.get(['autoPay', 'autoCreate', 'autoCreateCustomer', 'autoRaiseStock', 'autoFixPrice']).then((r) => {
  autoPay = !!r.autoPay; autoCreate = r.autoCreate !== false; autoCreateCustomer = r.autoCreateCustomer !== false; autoRaiseStock = r.autoRaiseStock !== false; autoFixPrice = r.autoFixPrice !== false
}).catch(() => {})
const setAutoRaiseStock = (on) => { autoRaiseStock = !!on; chrome.storage.local.set({ autoRaiseStock }).catch(() => {}) }
const setAutoFixPrice = (on) => { autoFixPrice = !!on; chrome.storage.local.set({ autoFixPrice }).catch(() => {}) }
const setAutoCreate = (on) => { autoCreate = !!on; chrome.storage.local.set({ autoCreate }).catch(() => {}) }
const setAutoCreateCustomer = (on) => { autoCreateCustomer = !!on; chrome.storage.local.set({ autoCreateCustomer }).catch(() => {}) }

/** Báo lỗi của một hóa đơn về trang BeautyStore (ghi lên máy chủ để điện thoại xem được lý do) */
function reportError(order, text) {
  if (!order?.id) return
  chrome.runtime.sendMessage({ type: 'RECORD_ERROR', orderId: order.id, code: order.code, error: String(text || '').slice(0, 900) }).catch(() => {})
}

// ---------- Cảnh báo KiotViet đổi giao diện ----------
// 1) Tự kiểm tra: lúc mở trang và mỗi 10 phút, xem các nút / ô / dữ liệu tiện ích dựa vào còn không.
//    Mục quan trọng hỏng 2 lần liên tiếp mới báo (tránh báo nhầm lúc trang đang nạp).
// 2) Lỗi lúc chạy có dạng "không thấy nút / ô…" -> nghi giao diện đổi, báo luôn.
// 3) Tên các tệp mã của trang KiotViet đổi -> KiotViet vừa cập nhật phiên bản: nhắc theo dõi.
// Kết quả gửi về trang BeautyStore (ghi lên máy chủ, điện thoại xem được) và hiện đỏ trong khung tiện ích.
const UI_HINT = /không thấy|không mở được|không đọc được|không phản hồi|không chuyển được|không đặt được|không nhập được|không tìm thấy hộp/i
let uiBroken = false
let uiFailStreak = 0
const kvBuild = () => [...document.scripts].map((s) => s.src).filter((u) => u && /kiotviet/i.test(u))
  .map((u) => u.split('?')[0].split('/').pop()).filter((n) => /\.js$/i.test(n)).sort().join('|').slice(0, 600)
async function uiCheck() {
  if (!location.pathname.startsWith('/sale')) return
  let checks
  try { checks = await page('health', null, 6000) }
  catch { checks = [{ label: 'Phần tiện ích chạy trong trang KiotViet không phản hồi', ok: false, critical: true }] }
  const dom = [
    ['Ô tìm hàng (#productSearchInput)', document.querySelector('#productSearchInput'), true],
    ['Nút "Bán nhanh" ở thanh dưới', quickTab(), true],
    ['Nút THANH TOÁN (#saveTransaction)', document.querySelector('#saveTransaction'), true],
    ['Ô tìm khách / nút thêm khách (#customerSearchInput, #addCustomer)', document.querySelector('#customerSearchInput, #addCustomer'), false],
    ['Nút chọn phương thức thanh toán', document.querySelector('input[ng-click^="vm.changeSinglePaymentType("]'), false],
    ['Nút "Giảm giá" hóa đơn (button.form-discount)', document.querySelector('button.form-discount'), false]
  ]
  for (const [label, el, critical] of dom) checks.push({ label, ok: !!el, critical })
  const bad = checks.filter((c) => !c.ok)
  const broken = bad.some((c) => c.critical)
  uiFailStreak = broken ? uiFailStreak + 1 : 0
  if (broken && uiFailStreak < 2) { setTimeout(uiCheck, 60000); return }      // chờ 1 phút kiểm lại cho chắc
  uiBroken = broken
  const r = await chrome.runtime.sendMessage({ type: 'UI_CHECK', problems: bad.map((c) => ({ label: c.label, critical: c.critical })), build: kvBuild() }).catch(() => null)
  showHealth(r?.health)
}
/** Lỗi khi chạy: giống dạng "không thấy nút / ô" -> báo nghi KiotViet đổi giao diện */
function noteRunError(order, text) {
  if (!UI_HINT.test(String(text || ''))) return
  // Lỗi khi tìm / sửa giá một mã cụ thể trên trang Hàng hóa là lỗi theo DỮ LIỆU (mã, đơn vị tính…), không phải KiotViet đổi giao diện
  if (/Không sửa được giá bán sản phẩm|trên trang Hàng hóa|form "Sửa hàng hóa" không thấy đúng mã/i.test(String(text || ''))) return
  chrome.runtime.sendMessage({ type: 'UI_RUN_ERROR', code: order?.code || '', message: String(text).slice(0, 400) })
    .then((r) => showHealth(r?.health)).catch(() => {})
}
function showHealth(h) {
  if (!h) return
  const warn = h.level === 'broken' || h.notice
  let box = document.getElementById('bst-health')
  if (!warn) { box?.remove(); return }
  if (!box) {
    box = document.createElement('div')
    box.id = 'bst-health'
    box.style.cssText = 'border-radius:8px;padding:7px 9px;margin-bottom:8px;font-size:12px;line-height:1.45'
    addPanel().insertBefore(box, document.getElementById('bst-body'))
  }
  const broken = h.level === 'broken'
  box.style.background = broken ? '#fde8e8' : '#fff4e5'
  box.style.color = broken ? '#9b1c1c' : '#8a4b00'
  box.innerHTML = broken
    ? `<b>⚠️ KiotViet có thể đã đổi giao diện</b> – chạy tự động có thể không hoàn tất.${uiBroken ? ' Tiện ích tạm không tự chạy phiên mới (vẫn bấm chạy tay được).' : ''}<br>${(h.problems || []).map((p) => '• ' + esc(p)).join('<br>')}<br><i>Đã báo về BeautyStore. Cần chỉnh lại tiện ích.</i>`
    : `<b>ℹ️ ${esc(h.notice)}</b>`
}
setTimeout(uiCheck, 8000)
setInterval(uiCheck, 10 * 60 * 1000)

// ---------- Hủy in hóa đơn khi chạy tự động ----------
/** Hộp hỏi in của KiotViet (nếu có) -> bấm Hủy / Bỏ qua / Không in. Trả về true nếu đã đóng một hộp. */
function dismissPrintPopup() {
  const dialogs = [...document.querySelectorAll('.k-window, .modal, [role="dialog"], .kv-window, .popup')]
    .filter((d) => visible(d) && d.id !== 'bst-kv-panel' && !d.closest('.product-add-new, .customer-window') && !d.querySelector('product-form-component, customer-form-info-component')
      && /(^|\s)in(\s|$)|bản in|mẫu in|in hóa đơn|in hoá đơn/i.test(d.innerText || ''))
  for (const d of dialogs) {
    const btn = [...d.querySelectorAll('button, a, .btn')].filter(visible)
      .find((b) => /^(hủy|huỷ|hủy in|huỷ in|bỏ qua|không in|không|đóng)$/i.test((b.innerText || b.textContent || '').trim()))
    if (btn) { btn.click(); return true }
  }
  return false
}
// Đồng bộ chế độ chặn in sang trang KiotViet: chỉ chặn khi đang chạy tự động; đang chạy thì quét và đóng hộp hỏi in
let printBlocked = null
setInterval(() => {
  const want = autoRun && autoPay
  if (want !== printBlocked) page('blockPrint', want).then(() => { printBlocked = want }).catch(() => {})
  if (want) dismissPrintPopup()
}, 700)
const setAutoPay = (on) => { autoPay = !!on; if (!autoPay) autoRun = false; chrome.storage.local.set({ autoPay }).catch(() => {}) }

// ---------- Khung tiện ích ----------
function addPanel() {
  if (document.getElementById('bst-kv-panel')) return document.getElementById('bst-kv-panel')
  const panel = document.createElement('aside')
  panel.id = 'bst-kv-panel'
  panel.innerHTML = `<div class="bst-head">BeautyStore → KiotViet <button id="bst-close" title="Ẩn">×</button></div><div id="bst-body">Đang kiểm tra hàng chờ…</div>`
  const style = document.createElement('style')
  style.textContent = `#bst-kv-panel{position:fixed;z-index:2147483647;left:14px;bottom:70px;width:340px;max-width:calc(100vw - 28px);max-height:70vh;overflow:auto;background:#fff;border:1px solid #dc2d70;border-radius:12px;box-shadow:0 8px 28px #0003;font:14px system-ui;color:#25232a;padding:12px}#bst-kv-panel .bst-head{display:flex;justify-content:space-between;align-items:center;font-weight:700;color:#b51e59;margin-bottom:8px}#bst-kv-panel button{border:0;border-radius:8px;padding:8px 10px;margin:4px 4px 0 0;background:#d6336c;color:white;font:600 13px system-ui;cursor:pointer}#bst-kv-panel button.secondary{background:#fce7ef;color:#9f174b}#bst-kv-panel button:disabled{opacity:.5}#bst-kv-panel .bst-note{font-size:12px;color:#666;margin-top:7px;line-height:1.45}#bst-kv-panel .bst-error{color:#b42318;font-weight:600}#bst-kv-panel .bst-ok{color:#16753a;font-weight:600}#bst-kv-panel table{width:100%;border-collapse:collapse;margin-top:6px}#bst-kv-panel td{padding:2px 0}#bst-kv-panel td:last-child{text-align:right;font-weight:600}#bst-kv-panel .bst-auto{display:flex;gap:6px;align-items:flex-start;margin-top:8px;font-size:13px;cursor:pointer}#bst-kv-panel .bst-auto input{margin-top:2px}#bst-kv-panel .bst-running{background:#fff4e5;border-radius:8px;padding:6px 8px;margin-top:6px;font-size:12px;color:#8a4b00;font-weight:600}`
  document.documentElement.append(style, panel)
  panel.querySelector('#bst-close').onclick = () => panel.remove()
  return panel
}
const body = () => addPanel().querySelector('#bst-body')
const getState = () => chrome.runtime.sendMessage({ type: 'GET_STATE' })
const stopButton = () => autoRun ? '<button class="secondary" id="bst-stop">Dừng tự động</button>' : ''
function bindStop(root) {
  root.querySelector('#bst-stop')?.addEventListener('click', (e) => {
    autoRun = false
    e.currentTarget.remove()
    const run = root.querySelector('.bst-running')
    if (run) run.textContent = 'Đã dừng tự động. Hóa đơn đang dở (nếu có) hãy kiểm tra và tự bấm THANH TOÁN.'
  })
}

function showCurrent(state, error = '') {
  const panelBody = body()
  const order = state.orders?.[state.index]
  if (!order) {
    autoRun = false
    if (state.results?.length) {
      // Xong hết hóa đơn của phiên: tự đóng phiên (không cần bấm), để sẵn sàng nhận hóa đơn mới
      const n = state.results.length
      const at = new Date().toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })
      panelBody.innerHTML = `<div class="bst-ok">Đã ghi nhận ${n} hóa đơn hoàn thành.</div><div class="bst-note">Đang tự đóng phiên…</div>`
      chrome.runtime.sendMessage({ type: 'CLEAR_QUEUE', onlyIfDone: true }).catch(() => {}).then(() => {
        panelBody.innerHTML = `<div class="bst-ok">Xong ${n} hóa đơn lúc ${at}. Phiên đã tự đóng.</div><div class="bst-note">Sẵn sàng nhận hóa đơn mới.</div>`
      })
      return
    }
    panelBody.innerHTML = 'Chưa có hóa đơn BeautyStore được gửi sang.'
    return
  }
  // Phiên máy trạm đang chạy trong cửa sổ ngầm: tab này chỉ báo tình trạng, KHÔNG có nút chạy (tránh 2 tab cùng xuất -> trùng hóa đơn)
  if (state.station && !state._isWorker) {
    panelBody.innerHTML = `<div><b>Đang xuất ngầm ${state.index + 1}/${state.orders.length}: ${esc(order.code)}</b></div>
      <div class="bst-note">Máy trạm đang tự xuất hóa đơn trong một cửa sổ KiotViet riêng (thu nhỏ). Tab này không cần làm gì, cứ bán hàng bình thường.</div>
      <button class="secondary" id="bst-showworker">Xem cửa sổ đang xuất</button>`
    panelBody.querySelector('#bst-showworker').addEventListener('click', () => chrome.runtime.sendMessage({ type: 'STATION_SHOW_WORKER' }).catch(() => {}))
    return
  }
  const left = state.orders.length - state.index
  const payNote = autoPay
    ? `Nếu hàng, số lượng, khách, phương thức và Khách cần trả đều khớp, tiện ích <b>tự bấm THANH TOÁN</b> rồi làm tiếp hóa đơn sau. Có gì lệch thì dừng, <b>không</b> thanh toán.`
    : `Tiện ích <b>không</b> bấm thanh toán.`
  panelBody.innerHTML = `<div><b>Hóa đơn ${state.index + 1}/${state.orders.length}: ${esc(order.code)}</b></div>
    <div>${esc(order.customerName || 'Khách lẻ')}${order.customerPhone ? ' • ' + esc(order.customerPhone) : ''} • ${esc(order.paymentMethod)}</div>
    <div>Tổng BeautyStore: <b>${money(order.total)}</b> • ${order.items.length} dòng hàng</div>
    <div class="bst-note">Tiện ích sẽ: chuyển sang "Bán nhanh", thêm đúng hàng và số lượng, chọn khách, chọn ${esc(order.paymentMethod)}, rồi thêm phần chênh lệch vào <b>Giảm giá</b> để Khách cần trả = ${money(order.total)}. ${payNote}</div>
    ${error ? `<div class="bst-error">${esc(error)}</div>` : ''}
    ${autoRun ? `<div class="bst-running">Đang chạy tự động • còn ${left} hóa đơn</div>` : ''}
    <label class="bst-auto"><input type="checkbox" id="bst-autocreate" ${autoCreate ? 'checked' : ''}><span>Hàng chưa có trên KiotViet: tự tạo mới (nhóm ${esc(NEW_CATEGORY)}, tồn kho = số lượng bán)</span></label>
    <label class="bst-auto"><input type="checkbox" id="bst-autostock" ${autoRaiseStock ? 'checked' : ''}><span>Hàng thiếu tồn trên KiotViet: tự kiểm kho nâng tồn = số lượng bán</span></label>
    <label class="bst-auto"><input type="checkbox" id="bst-autofixprice" ${autoFixPrice ? 'checked' : ''}><span>Giá bán KiotViet thấp hơn BeautyStore: tự sửa giá bán sản phẩm trên trang quản lý KiotViet (đổi giá trong danh mục)</span></label>
    <label class="bst-auto"><input type="checkbox" id="bst-autocust" ${autoCreateCustomer ? 'checked' : ''}><span>Khách chưa có trên KiotViet: tự tạo mới (tên + SĐT)</span></label>
    <label class="bst-auto"><input type="checkbox" id="bst-autopay" ${autoPay ? 'checked' : ''}><span>Tự bấm THANH TOÁN khi khớp và chạy liên tục các hóa đơn còn lại</span></label>
    <button id="bst-fill">${autoPay ? (autoRun ? 'Đang chuẩn bị…' : `Bắt đầu chạy tự động (${left})`) : 'Điền hóa đơn này'}</button>${stopButton()}${autoRun ? '' : '<button class="secondary" id="bst-cancel">Hủy phiên</button>'}`
  bindStop(panelBody)
  panelBody.querySelector('#bst-cancel')?.addEventListener('click', async () => {
    if (!confirm(`Hủy phiên chuyển (còn ${left} hóa đơn chưa làm)?\n\nCác hóa đơn này trên BeautyStore vẫn ở trạng thái "Chờ tạo trên KiotViet": vào trang Hóa đơn chuyển KiotViet, chọn chúng rồi bấm "Đưa về chưa chuyển" để chuyển lại.\n\nNếu hóa đơn ${order.code} ĐÃ được thanh toán trên KiotViet, đừng đưa nó về chưa chuyển (sẽ tạo trùng).`)) return
    autoRun = false
    await chrome.runtime.sendMessage({ type: 'CLEAR_QUEUE' })
    showCurrent({ orders: [], index: 0, results: [] })
  })
  panelBody.querySelector('#bst-autopay').addEventListener('change', (e) => { setAutoPay(e.target.checked); showCurrent(state, error) })
  panelBody.querySelector('#bst-autocreate').addEventListener('change', (e) => setAutoCreate(e.target.checked))
  panelBody.querySelector('#bst-autocust').addEventListener('change', (e) => setAutoCreateCustomer(e.target.checked))
  panelBody.querySelector('#bst-autostock').addEventListener('change', (e) => setAutoRaiseStock(e.target.checked))
  panelBody.querySelector('#bst-autofixprice').addEventListener('change', (e) => setAutoFixPrice(e.target.checked))
  const start = async (fromTimer) => {
    if (fromTimer && !(autoRun && autoPay)) return
    if (fillingId === order.id) return
    fillingId = order.id
    if (autoPay) autoRun = true
    const btn = panelBody.querySelector('#bst-fill')
    if (btn) btn.disabled = true
    const note = panelBody.querySelector('.bst-note')
    if (note) note.textContent = 'Đang điền hóa đơn, vui lòng không thao tác trên KiotViet…'
    try { const r = await fillOrder(order); fillingId = null; showReady(order, r) }
    catch (err) {
      fillingId = null
      const wasAuto = autoRun
      autoRun = false
      reportError(order, err.message || String(err))
      noteRunError(order, err.message || String(err))
      panelBody.innerHTML = `<div class="bst-error">${esc(err.message || String(err))}</div>${wasAuto ? '<div class="bst-note bst-error">Đã dừng chạy tự động ở hóa đơn ' + esc(order.code) + '.</div>' : ''}<div class="bst-note">Có thể một phần hàng đã vào giỏ. Xóa hết giỏ hàng KiotViet (hoặc mở hóa đơn mới bằng dấu +) trước khi thử lại để tránh trùng hàng.</div><button class="secondary" id="bst-retry">Thử lại sau khi đã xóa giỏ</button>`
      priceStepsShowFail(panelBody)
      panelBody.querySelector('#bst-retry').addEventListener('click', () => showCurrent(state))
    }
  }
  panelBody.querySelector('#bst-fill').addEventListener('click', () => start(false))
  if (resumeFill) { resumeFill = false; start(false) }             // vừa tải lại trang sau khi sửa giá: điền tiếp ngay
  else if (autoRun && autoPay) pause(1200).then(() => start(true))     // chạy liên tục: tự điền hóa đơn kế tiếp
}

// ---------- Điền hóa đơn ----------
// 3 chế độ ở thanh dưới KiotViet: vm.toogleSaleMode(1) = Bán nhanh (#PaymentTabId), (2) = Bán thường, (3) = Bán giao hàng.
// Phải đúng "Bán nhanh": ở "Bán giao hàng" tiền tính là thu hộ (COD) -> Khách thanh toán = 0, KiotViet ghi nợ / tạo vận đơn.
const quickTab = () => document.querySelector('a[ng-click="vm.toogleSaleMode(1)"]') || document.querySelector('#PaymentTabId')
const isQuickMode = () => !!quickTab()?.closest('li')?.classList.contains('active')
const saleModeName = () => {
  const a = document.querySelector('li.active > a[ng-click^="vm.toogleSaleMode("]')
  return (a?.innerText || '').trim() || 'không rõ'
}
async function ensureQuickMode() {
  const discountShown = () => [...document.querySelectorAll('button.form-discount')].some(visible)
  if (isQuickMode() && discountShown()) return
  const tab = quickTab()
  if (!tab) throw new Error('Không thấy nút "Bán nhanh" ở thanh dưới KiotViet. Hãy bấm "Bán nhanh" rồi thử lại.')
  tab.click()                                             // "Bán nhanh": hiện sẵn Tổng tiền hàng / Giảm giá / Khách cần trả
  for (let i = 0; i < 30; i++) { await pause(150); if (isQuickMode() && discountShown()) { await pause(300); return } }
  throw new Error(`Không chuyển được KiotViet sang chế độ "Bán nhanh" (đang ở "${saleModeName()}"). Hãy bấm "Bán nhanh" ở thanh dưới rồi thử lại.`)
}

// Tồn kho đọc từ gợi ý ô tìm hàng, theo mã của từng dòng (đặt lại mỗi hóa đơn)
const stockHints = new Map()

async function addItem(item) {
  const productInput = document.querySelector('#productSearchInput')
  if (!productInput) throw new Error('Không thấy ô tìm hàng KiotViet. Hãy vào màn hình Bán hàng rồi thử lại.')
  const codes = codesOf(item)
  let added = false
  for (const code of codes) {
    const before = await page('summary')
    setInput(productInput, code)
    await pause(700)
    // Ghi lại tồn kho KiotViet hiện trong gợi ý ("Tồn: N") trước khi thêm vào giỏ: dùng để biết hàng có thiếu tồn không
    for (let i = 0; i < 8; i++) {
      const sug = await page('suggestStock', { codes }).catch(() => null)
      if (sug) { stockHints.set(codes.join('|').toLowerCase(), sug); break }
      await pause(200)
    }
    pressEnter(productInput)
    for (let i = 0; i < 25; i++) {
      await pause(200)
      const s = await page('summary')
      if (s.items.some((x) => sameCode(x, codes))) { added = true; break }
      if (s.items.length > before.items.length) {
        const extra = s.items.find((x) => !before.items.some((b) => b.code === x.code))
        throw new Error(`Mã ${code} của “${item.productName}” trên KiotViet ra hàng khác (“${extra?.name || '?'}”). Đã dừng để tránh bán nhầm.`)
      }
    }
    if (added) break
  }
  let created = ''
  if (!added) {
    if (!autoCreate) throw new Error(`Không tìm thấy “${item.productName}” trên KiotViet theo mã ${codes.join(' / ')}. Kiểm tra mã vạch / mã hàng bên KiotViet, hoặc bật "tự tạo mới".`)
    setInput(productInput, '')
    await createMissing(item)
    created = `Đã tạo mới trên KiotViet: “${item.productName}” (${codes.join(' / ')}), giá ${money(item.unitPrice)}, tồn kho ${item.quantity}.`
  }
  await page('setQty', { codes, qty: item.quantity })
  const s = await page('summary')
  const row = s.items.find((x) => sameCode(x, codes))
  if (!row || Math.abs(row.qty - item.quantity) > 1e-9) throw new Error(`Không đặt được số lượng ${item.quantity} cho “${item.productName}” (KiotViet đang là ${row?.qty ?? 0}).`)
  return created
}

/**
 * Tạo hàng chưa có trên KiotViet qua form "Thêm mới hàng hóa" (KiotViet tự thêm hàng vừa tạo vào giỏ).
 * Mã hàng KiotViet chỉ nhận chữ, số, dấu "-" (tối đa 40 ký tự); mã vạch tối đa 16 ký tự.
 */
async function createMissing(item) {
  const okCode = (c) => !!c && c.length <= 40 && /^[a-zA-Z0-9-]+$/.test(c)
  const barcode = item.barcode && item.barcode.length <= 16 ? item.barcode : ''
  const code = okCode(item.sku) ? item.sku : okCode(item.barcode) ? item.barcode : ''
  if (!code && !barcode) throw new Error(`Không tạo được “${item.productName}” trên KiotViet: mã ${[item.sku, item.barcode].filter(Boolean).join(' / ')} không hợp lệ với KiotViet (mã hàng chỉ gồm chữ, số, "-"; mã vạch tối đa 16 ký tự).`)
  const name = item.productName.replace(/[{}©]/g, '').slice(0, 255)
  const s = await page('createProduct', {
    code, barcode, name, price: item.unitPrice, cost: item.unitCost || 0,
    unit: (item.unitName || '').slice(0, 50), onHand: Math.max(1, Math.ceil(Number(item.quantity) || 1)), categoryName: NEW_CATEGORY
  }, 25000)
  if (!s?.items?.some((x) => sameCode(x, codesOf(item)))) throw new Error(`Đã lưu “${item.productName}” trên KiotViet nhưng không thấy hàng này trong giỏ. Kiểm tra lại giỏ và danh sách hàng hóa KiotViet.`)
}

/** Chọn khách theo SĐT. Trả về { msg, block }: block = true thì không được tự thanh toán. */
/** Gõ SĐT vào ô tìm khách và chọn đúng khách. Trả về 'picked' | 'notfound' | 'nobox' */
async function searchSelectCustomer(want) {
  const input = document.querySelector('#customerSearchInput')
  if (!input || !visible(input)) return 'nobox'
  input.focus()
  setInput(input, want)
  input.dispatchEvent(new KeyboardEvent('keyup', { key: want.slice(-1), keyCode: 48 + Number(want.slice(-1)), bubbles: true }))
  let li = null
  for (let i = 0; i < 20 && !li; i++) {
    await pause(200)
    li = [...document.querySelectorAll('li.output-item')].filter(visible).find((x) => digits(x.querySelector('.output-phone')?.innerText) === want)
  }
  if (!li) { setInput(input, ''); return 'notfound' }
  for (const t of ['mouseover', 'mousedown', 'mouseup', 'click']) li.dispatchEvent(new MouseEvent(t, { bubbles: true, cancelable: true, view: window }))
  await pause(600)
  return 'picked'
}

async function pickCustomer(phone, name) {
  const want = digits(phone)
  if (want.length < 9) return null
  const found = await searchSelectCustomer(want)
  if (found === 'nobox') return { msg: 'Giỏ KiotViet đang có sẵn khách, tiện ích giữ nguyên.', block: true }
  let created = ''
  if (found === 'notfound') {
    if (!autoCreateCustomer) return { msg: `KiotViet chưa có khách SĐT ${phone}: để Khách lẻ.`, block: false }
    const custName = name && !/^khách lẻ$/i.test(name.trim()) ? name.trim() : want
    await page('createCustomer', { name: custName, phone: want }, 25000)
    created = `Đã tạo khách mới trên KiotViet: ${custName} • ${want}.`
    // KiotViet thường tự chọn khách vừa tạo; chưa chọn thì tìm và chọn lại theo SĐT
    if (digits((await page('summary')).customerPhone) !== want) await searchSelectCustomer(want)
  }
  const s = await page('summary')
  if (digits(s.customerPhone) !== want) return { msg: `${created ? created + ' Nhưng ' : ''}Không chọn được khách ${phone} trên KiotViet: kiểm tra lại ô khách hàng.`, block: true }
  return created ? { msg: created, block: false } : null
}

let notesOld = ''
async function fillOrder(order, retry = 0, carry = null) {
  priceStepsEl = null                                  // danh sách bước sửa giá của hóa đơn trước (nếu có) không dùng lại
  await page('summary').then((s) => { if (!s) throw new Error('Chưa mở màn hình Bán hàng KiotViet') })
  await ensureQuickMode()
  let start = await page('summary')
  if (start.items.length) {
    // Còn hóa đơn cũ chưa thanh toán trong giỏ (thường là lần chạy trước bị dừng giữa chừng): hủy nó rồi tạo hóa đơn mới.
    // Cửa sổ ngầm / đang chạy tự động: tự hủy. Tab nhân viên đang dùng: hỏi trước (có thể là đơn đang bán dở).
    const st = await getState().catch(() => null)
    const names = start.items.map((x) => x.name || x.code).slice(0, 4).join(', ') + (start.items.length > 4 ? '…' : '')
    const ok = (st?._isWorker && st?.station) || autoRun ||
      confirm(`Giỏ KiotViet đang có hóa đơn cũ chưa thanh toán (${start.items.length} dòng: ${names}).\n\nHủy hóa đơn cũ này để tạo hóa đơn ${order.code}?`)
    if (!ok) throw new Error('Giỏ hàng KiotViet đang có hàng. Xóa giỏ hoặc mở hóa đơn mới (dấu + trên thanh hóa đơn) rồi bấm lại.')
    const box = body().querySelector('.bst-note')
    if (box) box.textContent = `Đang hủy hóa đơn cũ trong giỏ (${start.items.length} dòng) để tạo hóa đơn ${order.code}…`
    start = await page('clearCart', { withCustomer: true }, 20000)
    if (start.items.length) throw new Error(`Không tự xóa được hóa đơn cũ trong giỏ KiotViet (còn ${start.items.length} dòng). Xóa giỏ tay hoặc mở hóa đơn mới (dấu +) rồi bấm lại.`)
    if (start.customerId) throw new Error('Đã xóa hàng của hóa đơn cũ nhưng giỏ KiotViet vẫn còn chọn khách cũ. Bỏ khách trong giỏ rồi bấm lại.')
    notesOld = `Đã hủy hóa đơn cũ chưa thanh toán trong giỏ KiotViet (${names}).`
  }

  const notes = carry ? [...carry] : []
  if (notesOld) { notes.push(notesOld); notesOld = '' }
  stockHints.clear()
  if (!retry) catalogFixed.clear()          // điền lại: giữ các mã đã sửa giá, không sửa lại
  // Vừa tải lại trang sau khi sửa giá danh mục (cho hóa đơn này): giữ ghi chú, không sửa lại các mã đó
  const resumed = resumeInfo && resumeInfo.orderId === order.id ? resumeInfo : null
  resumeInfo = null
  if (resumed) {
    for (const c of resumed.codes) catalogFixed.add(String(c).toLowerCase())
    for (const n of resumed.notes) notes.push(n)
    priceStepsStart()
    for (const step of [1, 2, 3, 4]) priceStep({ step, state: 'done' })
    priceStep({ step: 5, state: 'start' })
    if (resumed.prices?.length) await waitFreshPrices(resumed.prices, 60000)
  }
  // Giá KiotViet thấp hơn BeautyStore: sửa giá danh mục TRƯỚC khi thêm hàng, rồi tải lại trang để giỏ lấy giá mới
  const pre = await preFixCatalogPrices(order)
  if (resumed) pre.started = true
  for (const n of pre.notes) notes.push(n)
  for (const it of mergeLines(order)) { const created = await addItem(it); if (created) notes.push(created) }
  if (pre.started) {
    // Bước 5 chỉ xong khi các dòng vừa sửa giá đã vào giỏ với giá mới (không thì bước kiểm sau sẽ xử lý / báo lỗi)
    const s0 = await page('summary')
    const fixedOk = mergeLines(order).every((it) => {
      const row = s0.items.find((x) => sameCode(x, codesOf(it)))
      return !row || !catalogFixed.has(String(row.code).toLowerCase()) || Math.round(row.price) >= Math.round(Number(it.unitPrice || 0))
    })
    if (fixedOk) priceStep({ step: 5, state: 'done' })
  }

  // Hàng thiếu tồn (KiotViet tắt "bán khi hết tồn"): kiểm kho nâng tồn = số lượng bán
  const raised = await raiseShortStock(order)
  if (raised) notes.push(raised)

  const blockers = []
  const cust = await pickCustomer(order.customerPhone, order.customerName)
  if (cust) (cust.block ? blockers : notes).push(cust.msg)


  document.querySelector(`input[ng-click="vm.changeSinglePaymentType('${payKeyOf(order)}')"]`)?.click()
  await pause(400)

  // Giá KiotViet THẤP hơn giá bán BeautyStore -> nâng đơn giá dòng trên KiotViet cho khớp (phần cao hơn vẫn đưa vào Giảm giá)
  let lowNotes
  try { lowNotes = await raiseLowPrices(order, { retried: retry > 0, notes }) }
  catch (e) { if (e?.restart) return fillOrder(order, retry + 1, e.notes); throw e }
  for (const n of lowNotes) notes.push(n)

  // Chênh lệch -> Giảm giá hóa đơn
  let s = await page('summary')
  const target = Math.round(Number(order.total || 0))
  const diff = Math.round(s.total) - target
  if (diff < 0) throw new Error(`KiotViet tính ${money(s.total)}, THẤP hơn BeautyStore ${money(target)} (lệch ${money(-diff)}). Không thể dùng giảm giá âm: hãy sửa đơn giá trên KiotViet cho khớp, hoặc kiểm tra lại giá.`)
  if (diff > 0) s = await page('setDiscount', s.discount + diff)
  if (Math.round(s.total) !== target) throw new Error(`Sau khi giảm giá, Khách cần trả trên KiotViet là ${money(s.total)} chưa bằng ${money(target)}. Kiểm tra khuyến mại / thu khác trên KiotViet.`)

  // Chuyển khoản: chọn đúng tài khoản nhận như trên BeautyStore (làm sau giảm giá vì KiotViet có thể tính lại dòng thanh toán)
  if (payKeyOf(order) === 'Transfer') {
    if (order.bankNumber) {
      const acc = await page('setBankAccount', { number: order.bankNumber })
      s = await page('summary')
      if (digits(s.bankAccountNumber) !== digits(order.bankNumber)) throw new Error(`Không chọn được tài khoản nhận ${order.bankName || order.bankNumber} trên KiotViet (đang là ${s.bankAccountNumber || 'trống'}).`)
      notes.push(`Tài khoản nhận: ${acc.bank ? acc.bank + ' • ' : ''}${acc.account}`)
    } else notes.push('Hóa đơn BeautyStore chưa ghi tài khoản nhận: giữ tài khoản mặc định của KiotViet.')
  }
  return { kvSubTotal: s.subTotal, discount: s.discount, total: s.total, notes, blockers }
}

/**
 * Giá bán trên KiotViet THẤP hơn giá bán BeautyStore -> nâng đơn giá dòng đó trên KiotViet cho bằng BeautyStore.
 * (KiotViet bằng hoặc cao hơn thì giữ nguyên; phần cao hơn sẽ được đưa vào Giảm giá để Khách cần trả vẫn khớp.)
 * Trả về danh sách ghi chú các dòng đã nâng giá.
 */
async function raiseLowPrices(order, ctx = {}) {
  const notes = []
  const low = []                                      // dòng có giá KiotViet thấp hơn giá bán BeautyStore
  for (const it of mergeLines(order)) {
    const bsPrice = Math.round(Number(it.unitPrice || 0))
    if (!(bsPrice > 0)) continue
    const s = await page('summary')
    const row = s.items.find((x) => sameCode(x, codesOf(it)))
    if (!row) continue
    const kvPrice = Math.round(Number(row.price || 0))
    if (kvPrice >= bsPrice) continue                 // KiotViet bằng / cao hơn -> giữ nguyên
    low.push({ it, kvPrice, bsPrice, code: row.code || codesOf(it)[0] || '' })
  }
  if (!low.length) return notes

  // 1) Sửa GIÁ BÁN sản phẩm trên trang quản lý KiotViet (/man/#/Products) cho bằng BeautyStore (tùy chọn, mặc định bật).
  //    Mã đã sửa ở bước kiểm giá trước khi thêm hàng thì không sửa lại.
  const needCatalog = autoFixPrice ? low.filter((x) => !catalogFixed.has(String(x.code).toLowerCase())) : []
  if (needCatalog.length) {
    const box = body().querySelector('.bst-note')
    if (box) box.textContent = 'Đang sửa giá bán sản phẩm trên trang quản lý KiotViet…'
    priceStepsStart()
    const lines = needCatalog.map((x) => ({ code: x.code, price: x.bsPrice, name: x.it.productName }))
    const r = await chrome.runtime.sendMessage({ type: 'SET_PRODUCT_PRICE', lines })
    if (!r?.ok) throw new Error('Không sửa được giá bán sản phẩm trên KiotViet: ' + (r?.error || 'lỗi không rõ') + '. (Bỏ tick "tự sửa giá bán sản phẩm KiotViet" nếu muốn chuyển mà không sửa giá.)')
    for (const n of (r.notes || [])) notes.push(n)
    for (const x of needCatalog) catalogFixed.add(String(x.code).toLowerCase())
    priceStep({ step: 5, state: 'start' })
  }

  // 2) Giỏ vẫn mang giá cũ (dòng đã thêm trước khi sửa danh mục / bảng giá riêng): đổi đơn giá dòng,
  //    rồi BẮT BUỘC tổng tiền hàng phải được KiotViet tính lại (không thì dừng, không đánh dấu xong)
  for (const x of low) {
    const after = await page('setPrice', { codes: codesOf(x.it), price: x.bsPrice }, 20000)
    const now = after.items.find((y) => sameCode(y, codesOf(x.it)))
    if (!now || Math.round(Number(now.price || 0)) !== x.bsPrice) {
      throw new Error(`Chưa cập nhật được đơn giá “${x.it.productName}” trong giỏ KiotViet (${money(x.kvPrice)} → ${money(x.bsPrice)})${autoFixPrice ? ' (giá bán sản phẩm đã sửa, nhưng giỏ đang mở chưa nhận giá mới)' : ''}. Xóa dòng này rồi thêm lại, hoặc sửa tay.`)
    }
    if (after.subTotalOk === false && autoFixPrice && !ctx.retried && catalogFixed.has(String(x.code).toLowerCase())) {
      // Giá bán sản phẩm đã sửa nhưng giỏ mang giá cũ (trang chưa nhận bảng giá mới): xóa giỏ, chờ giá mới, điền lại từ đầu
      // (một lần mỗi hóa đơn; chưa thanh toán gì nên an toàn)
      const box = body().querySelector('.bst-note')
      if (box) box.textContent = 'Giỏ KiotViet còn giữ giá cũ: đang xóa giỏ, chờ giá mới rồi điền lại…'
      const cleared = await page('clearCart', { withCustomer: true }, 20000).catch(() => null)
      if (cleared && cleared.items.length === 0) {
        await waitFreshPrices(low.map((y) => ({ codes: codesOf(y.it), price: y.bsPrice })), 60000)
        const e = new Error('restart'); e.restart = true; e.notes = [...(ctx.notes || []), ...notes]; throw e
      }
    }
    if (after.subTotalOk === false) {
      throw new Error(`Đã đổi đơn giá “${x.it.productName}” trong giỏ thành ${money(x.bsPrice)} nhưng KiotViet chưa tính lại Tổng tiền hàng (đang ${money(after.subTotal)}, cần ${money(after.wantSubTotal)}).` +
        `${autoFixPrice ? ' Giá bán sản phẩm trên KiotViet đã sửa xong: xóa giỏ (hoặc mở hóa đơn mới bằng dấu +) rồi bấm Thử lại, hàng sẽ được thêm với giá mới.' : ' Xóa dòng này rồi thêm lại, hoặc sửa tay.'}` +
        ` [tính lại đã thử: ${(after.recalcTried || []).join(', ') || 'không có'}]`)
    }
    if (!autoFixPrice) notes.push(`Nâng đơn giá “${x.it.productName}” trong hóa đơn: ${money(x.kvPrice)} → ${money(x.bsPrice)}.`)
  }
  if (needCatalog.length) priceStep({ step: 5, state: 'done' })
  return notes
}

// Mã đã sửa giá danh mục trong hóa đơn đang điền (đặt lại mỗi hóa đơn)
const catalogFixed = new Set()

/**
 * Trang Bán hàng KiotViet giữ sẵn bảng giá trong máy và chỉ cập nhật sau một lúc: sửa giá xong (kể cả tải lại trang)
 * thêm hàng ngay vẫn có thể ra GIÁ CŨ. Chờ tới khi gợi ý ô tìm hàng hiện giá mới (>= giá cần) rồi mới thêm hàng.
 * lines: [{ codes, price }]. Trả về danh sách mã còn giá cũ khi hết giờ (rỗng = đã có giá mới).
 */
async function waitFreshPrices(lines, maxMs) {
  const input = document.querySelector('#productSearchInput')
  if (!input || !lines.length) return []
  const box = body().querySelector('.bst-note')
  const t0 = Date.now()
  let stale = lines
  for (let round = 0; stale.length; round++) {
    const still = []
    for (const ln of stale) {
      let sug = null
      for (const code of ln.codes) {
        setInput(input, code)
        await pause(700)
        for (let i = 0; i < 8 && !sug; i++) { sug = await page('suggestStock', { codes: ln.codes }).catch(() => null); if (!sug) await pause(200) }
        if (sug) break
      }
      if (!sug || !(Math.round(Number(sug.price) || 0) >= Math.round(ln.price))) still.push(ln)
    }
    setInput(input, '')
    stale = still
    if (!stale.length || Date.now() - t0 > maxMs) break
    if (box) box.textContent = `Đã sửa giá bán trên KiotViet, đang chờ trang Bán hàng nhận giá mới (${Math.round((Date.now() - t0) / 1000)} giây)…`
    await pause(3000)
  }
  await pause(200)
  return stale.map((ln) => ln.codes[0])
}

/**
 * Trước khi thêm hàng: gõ từng mã vào ô tìm hàng, đọc giá bán KiotViet trong gợi ý. Thấp hơn giá bán BeautyStore thì
 * sửa giá danh mục (tab Hàng hóa) ngay, để lúc thêm hàng giỏ lấy luôn giá mới và KiotViet tự tính tổng như bình thường.
 * Không đọc được giá trong gợi ý thì bỏ qua: bước kiểm sau khi thêm hàng (raiseLowPrices) vẫn xử lý.
 */
async function preFixCatalogPrices(order) {
  const res = { notes: [], started: false }
  if (!autoFixPrice) return res
  const productInput = document.querySelector('#productSearchInput')
  if (!productInput) return res
  const low = []
  for (const it of mergeLines(order)) {
    const bsPrice = Math.round(Number(it.unitPrice || 0))
    if (!(bsPrice > 0)) continue
    const codes = codesOf(it)
    let sug = null
    for (const code of codes) {
      setInput(productInput, code)
      await pause(700)
      for (let i = 0; i < 8 && !sug; i++) { sug = await page('suggestStock', { codes }).catch(() => null); if (!sug) await pause(200) }
      if (sug) break
    }
    setInput(productInput, '')
    await pause(200)
    if (!sug || !(Number(sug.price) > 0)) continue
    if (catalogFixed.has(String(sug.code || codes[0]).toLowerCase())) continue   // vừa sửa rồi (trước khi tải lại trang)
    const kvPrice = Math.round(Number(sug.price))
    if (kvPrice < bsPrice) low.push({ code: sug.code || codes[0], price: bsPrice, name: it.productName, codes })
  }
  if (!low.length) return res
  const box = body().querySelector('.bst-note')
  if (box) box.textContent = 'Giá KiotViet thấp hơn BeautyStore: đang sửa giá bán sản phẩm trước khi thêm hàng…'
  priceStepsStart()
  res.started = true
  const r = await chrome.runtime.sendMessage({ type: 'SET_PRODUCT_PRICE', lines: low })
  if (!r?.ok) throw new Error('Không sửa được giá bán sản phẩm trên KiotViet: ' + (r?.error || 'lỗi không rõ') + '. (Bỏ tick "tự sửa giá bán sản phẩm KiotViet" nếu muốn chuyển mà không sửa giá.)')
  for (const x of low) catalogFixed.add(String(x.code).toLowerCase())
  for (const n of (r.notes || [])) res.notes.push(n)
  priceStep({ step: 5, state: 'start' })
  // B5: chờ trang Bán hàng nhận giá mới (thường vài giây) rồi mới thêm hàng
  const prices = low.map((x) => ({ codes: [...new Set([...x.codes, x.code].filter(Boolean))], price: x.price }))
  if (!(await waitFreshPrices(prices, 30000)).length) return res
  // Chờ mãi chưa có: tải lại trang (như F5) để lấy bảng giá mới, rồi tự điền tiếp hóa đơn này (giỏ đang trống nên an toàn)
  const cur = await page('summary').catch(() => null)
  if (cur && cur.items.length === 0) {
    await chrome.runtime.sendMessage({ type: 'SET_RELOAD_RESUME', orderId: order.id, codes: [...catalogFixed], notes: res.notes, auto: autoRun, prices })
    if (box) box.textContent = 'Đã sửa giá. Đang tải lại trang Bán hàng để lấy giá mới, rồi tự điền tiếp hóa đơn này…'
    await pause(600)
    location.reload()
    await new Promise(() => {})                         // dừng ở đây: trang sẽ tải lại và tự làm tiếp
  }
  return res
}

// Điền tiếp sau khi tải lại trang (sửa giá danh mục xong): { orderId, codes, notes, auto }
let resumeInfo = null
let resumeFill = false

// ---------- Tiến trình sửa giá bán: hiện từng bước trong panel, bước xong thì mờ đi ----------
const PRICE_STEPS = [
  'Mở trang Hàng hóa KiotViet (/man/#/Products)',
  'Dán mã vào ô "Theo mã, tên hàng" rồi Enter',
  'Bấm "Chỉnh sửa" ở chi tiết sản phẩm',
  'Sửa ô "Giá bán" = giá BeautyStore rồi bấm "Lưu"',
  'Quay lại trang Bán hàng, thêm hàng với giá mới'
]
let priceStepsEl = null
function priceStepsStart() {
  if (!document.getElementById('bst-steps-style')) {
    const st = document.createElement('style')
    st.id = 'bst-steps-style'
    st.textContent = '#bst-kv-panel .bst-steps{margin-top:8px;border:1px solid #f3c4d6;border-radius:8px;padding:6px 8px;background:#fff8fb;font-size:12px}#bst-kv-panel .bst-steps-head{font-weight:700;color:#9f174b;margin-bottom:4px}#bst-kv-panel .bst-steps ol{margin:0;padding-left:18px}#bst-kv-panel .bst-steps li{margin:3px 0;color:#444;transition:opacity .3s}#bst-kv-panel .bst-steps li.cur{font-weight:700;color:#b51e59}#bst-kv-panel .bst-steps li.done{opacity:.35}#bst-kv-panel .bst-steps li.done::after{content:" ✓";color:#16753a}#bst-kv-panel .bst-steps li.fail{color:#b42318;font-weight:700}#bst-kv-panel .bst-steps li.fail::after{content:" ✗"}'
    document.documentElement.append(st)
  }
  priceStepsEl = document.createElement('div')
  priceStepsEl.className = 'bst-steps'
  priceStepsEl.innerHTML = `<div class="bst-steps-head">Sửa giá bán trên KiotViet <span class="bst-steps-sp"></span></div><ol>${PRICE_STEPS.map((t, i) => `<li data-step="${i + 1}">${esc(t)}</li>`).join('')}</ol>`
  body().append(priceStepsEl)
}
/** m: { step 1..5, state 'start'|'done', idx, total, code, name } */
function priceStep(m) {
  if (!priceStepsEl) return
  if (m.total) priceStepsEl.querySelector('.bst-steps-sp').textContent = `• SP ${m.idx}/${m.total}: ${m.name || m.code}`
  const lis = [...priceStepsEl.querySelectorAll('li')]
  if (m.state === 'start') {
    lis.forEach((li, i) => {
      const n = i + 1
      if (n === m.step) li.className = 'cur'
      else if (n > m.step && n <= 4 && m.step >= 2) li.className = ''   // sản phẩm kế tiếp: làm lại bước 2–4
    })
  } else if (m.state === 'done' && lis[m.step - 1]) lis[m.step - 1].className = 'done'
}
/** Lỗi giữa chừng: giữ danh sách bước trong khung báo lỗi, đánh dấu bước đang làm là lỗi */
function priceStepsShowFail(root) {
  if (!priceStepsEl) return
  priceStepsEl.querySelector('li.cur')?.classList.replace('cur', 'fail')
  root.append(priceStepsEl)
  priceStepsEl = null
}

/**
 * Dòng hàng có tồn kho KiotViet < số lượng bán -> tạo 1 phiếu Kiểm kho (tab quản lý riêng) đặt "Thực tế" = số lượng bán,
 * rồi cập nhật tồn trong giỏ đang mở. Trả về ghi chú (hoặc '' nếu không cần).
 */
async function raiseShortStock(order) {
  const s = await page('summary')
  const short = [], unknown = []
  for (const it of mergeLines(order)) {
    const row = s.items.find((x) => sameCode(x, codesOf(it)))
    if (!row) continue
    // Tồn đọc từ gợi ý ô tìm hàng ("Tồn: N") lúc thêm hàng; không có thì đọc từ dòng trong giỏ
    const hint = stockHints.get(codesOf(it).join('|').toLowerCase())
    const onHand = hint?.onHand ?? row.onHand
    if (onHand == null) { unknown.push(it.productName); continue }
    const need = Math.ceil(Number(it.quantity) || 0)
    if (onHand >= need) continue
    if (row.batch || hint?.batch) throw new Error(`“${it.productName}” quản lý theo lô/serial trên KiotViet, tồn ${onHand} < ${need}: tiện ích không tự kiểm kho được, hãy nhập hàng / kiểm kho tay.`)
    short.push({ code: hint?.code || row.code, actual: need, name: it.productName, before: onHand })
  }
  const unknownNote = unknown.length ? `Không đọc được tồn KiotViet của: ${unknown.join(', ')} (chưa kiểm tra / nâng tồn).` : ''
  if (!short.length) return unknownNote
  if (!autoRaiseStock) throw new Error('Hàng thiếu tồn trên KiotViet: ' + short.map((x) => `“${x.name}” tồn ${x.before}, cần ${x.actual}`).join('; ') + '. Bật "tự kiểm kho nâng tồn" hoặc nhập hàng trên KiotViet.')
  const box = body().querySelector('.bst-note')
  if (box) box.textContent = 'Đang tạo phiếu kiểm kho nâng tồn trên trang quản lý KiotViet (tab riêng)…'
  const r = await chrome.runtime.sendMessage({ type: 'RAISE_STOCK', lines: short.map(({ code, actual, name }) => ({ code, actual, name })), note: `BeautyStore ${order.code}: nâng tồn bằng số lượng bán` })
  if (!r?.ok) throw new Error('Không nâng được tồn kho trên KiotViet: ' + (r?.error || 'lỗi không rõ'))
  await page('setLocalOnHand', short)
  return `Đã kiểm kho${r.code ? ' ' + r.code : ''} nâng tồn: ` + short.map((x) => `“${x.name}” ${x.before} → ${x.actual}`).join('; ') + '.' + (unknownNote ? ' ' + unknownNote : '')
}

/** Kiểm tra lại toàn bộ giỏ KiotViet ngay trước khi tự thanh toán. Trả về danh sách điểm lệch (rỗng = khớp). */
async function verifyCart(order) {
  const s = await page('summary').catch(() => null)
  if (!s) return ['Không đọc được giỏ hàng KiotViet']
  const problems = []
  if (!isQuickMode()) problems.push(`KiotViet đang ở chế độ "${saleModeName()}", không phải "Bán nhanh"`)
  const want = mergeLines(order)
  for (const it of want) {
    const qty = s.items.filter((x) => sameCode(x, codesOf(it))).reduce((sum, x) => sum + x.qty, 0)
    if (Math.abs(qty - it.quantity) > 1e-9) problems.push(`“${it.productName}”: KiotViet ${qty}, BeautyStore ${it.quantity}`)
  }
  const extra = s.items.filter((x) => !want.some((it) => sameCode(x, codesOf(it))))
  if (extra.length) problems.push('Giỏ KiotViet có hàng không thuộc hóa đơn: ' + extra.map((x) => x.name || x.code).join(', '))
  const target = Math.round(Number(order.total || 0))
  if (Math.round(s.total) !== target) problems.push(`Khách cần trả ${money(s.total)} khác BeautyStore ${money(target)}`)
  // Khách thanh toán phải đủ tiền, nếu không KiotViet sẽ ghi nợ cho khách
  if (s.paying == null) problems.push(`Chưa đọc được ô "Khách thanh toán" của KiotViet [${s.payDebug || ''}]`)
  else if (Math.round(s.paying) !== target) problems.push(`Ô "Khách thanh toán" là ${money(s.paying)}, chưa bằng ${money(target)} [${s.payDebug || ''}]`)
  const phone = digits(order.customerPhone)
  if (phone.length >= 9 && s.customerId && digits(s.customerPhone) !== phone) problems.push(`Khách trên KiotViet (${s.customerName || s.customerPhone}) khác khách BeautyStore`)
  if (phone.length < 9 && s.customerId) problems.push(`Đơn BeautyStore là Khách lẻ nhưng KiotViet đang chọn khách ${s.customerName || ''}`)
  if (typeof s.payType === 'string' && s.payType && s.payType.toLowerCase() !== payKeyOf(order).toLowerCase()) problems.push(`Phương thức trên KiotViet (${s.payType}) khác ${order.paymentMethod}`)
  // Chuyển khoản có tài khoản nhận: KiotViet phải đang chọn đúng tài khoản đó (ô chọn và dòng thanh toán)
  if (payKeyOf(order) === 'Transfer' && order.bankNumber) {
    if (digits(s.bankAccountNumber) !== digits(order.bankNumber)) problems.push(`Tài khoản nhận trên KiotViet (${s.bankAccountNumber || 'trống'}) khác BeautyStore (${order.bankName || order.bankNumber})`)
    else if ((s.transferAccountIds || []).some((id) => id != null && Number(id) !== Number(s.bankAccountId))) problems.push('Dòng thanh toán chuyển khoản trên KiotViet đang ghi tài khoản khác')
  }
  return problems
}

// ---------- Sau khi điền: chờ THANH TOÁN (người bấm hoặc tiện ích tự bấm), tự ghi nhận ----------
let watcher = null
function showReady(order, r) {
  const auto = autoRun && autoPay
  body().innerHTML = `<div class="bst-ok">Đã điền hóa đơn ${esc(order.code)}.</div>
    <table><tr><td>Tổng tiền hàng KiotViet</td><td>${money(r.kvSubTotal)}</td></tr>
    <tr><td>Giảm giá (đã thêm)</td><td>${money(r.discount)}</td></tr>
    <tr><td>Khách cần trả</td><td>${money(r.total)}</td></tr>
    <tr><td>Tổng BeautyStore</td><td>${money(order.total)}</td></tr></table>
    ${r.blockers.map((n) => `<div class="bst-note bst-error">${esc(n)}</div>`).join('')}
    ${r.notes.map((n) => `<div class="bst-note"><b>${esc(n)}</b></div>`).join('')}
    ${auto ? '<div class="bst-running">Đang chạy tự động: kiểm tra lại rồi tự bấm THANH TOÁN…</div>' : '<div class="bst-note">Kiểm tra lại rồi bấm <b>THANH TOÁN</b> trên KiotViet. Thanh toán xong tiện ích tự ghi nhận về BeautyStore và chuẩn bị hóa đơn kế tiếp.</div>'}
    <div id="bst-wait" class="bst-note"></div>
    ${stopButton()}<button class="secondary" id="bst-confirm">Đã thanh toán nhưng tiện ích chưa nhận</button><button class="secondary" id="bst-fail">Hủy phiên</button>`
  bindStop(body())
  const waitBox = () => body().querySelector('#bst-wait') || { textContent: '', innerHTML: '' }
  const stopWatch = () => { if (watcher) { document.removeEventListener('click', watcher, true); watcher = null } }
  let finished = false             // đã ghi nhận hóa đơn này (tránh ghi 2 lần: nút xác nhận tay + vòng chờ)
  const done = async (kvInvoiceCode) => {
    if (finished) return
    finished = true
    stopWatch()
    const result = await chrome.runtime.sendMessage({ type: 'RECORD_DONE', orderId: order.id, kvInvoiceCode: kvInvoiceCode || '' })
    if (!result?.ok) { autoRun = false; body().innerHTML = `<div class="bst-error">${esc(result?.error || 'Không lưu được nhật ký.')}</div>`; return }
    if (result.finished) showCurrent(await getState())
    else { await chrome.runtime.sendMessage({ type: 'STAGE_NEXT' }); showCurrent(await getState()) }
  }
  // Theo dõi nút THANH TOÁN: KiotViet lưu xong thì giỏ trống -> tự ghi nhận (kèm mã hóa đơn KiotViet nếu đọc được)
  const handler = async (e) => {
    if (finished || !e.target.closest?.('#saveTransaction')) return
    stopWatch()                    // đang chờ lần bấm này; hết giờ chờ mới theo dõi lại
    const s = await page('summary').catch(() => null)
    if (s && Math.round(s.total) !== Math.round(order.total)) {
      waitBox().innerHTML = `<span class="bst-error">Cảnh báo: Khách cần trả ${money(s.total)} khác BeautyStore ${money(order.total)}. Nếu KiotViet đã lưu, hãy sửa hóa đơn bên KiotViet.</span>`
    } else waitBox().textContent = 'Đang chờ KiotViet lưu hóa đơn…'
    const seen = new Set(document.body.innerText.match(/HD\d{5,}/g) || [])
    for (let i = 0; i < 60; i++) {
      await pause(500)
      if (finished) return
      if (autoRun && autoPay) dismissPrintPopup()   // trang ẩn: vòng chặn in 700ms bị Chrome giãn, nên quét ở đây
      const now = await page('summary').catch(() => null)
      if (now && now.items.length === 0) {
        await pause(800)
        const code = (document.body.innerText.match(/HD\d{5,}/g) || []).find((c) => !seen.has(c)) || ''
        await done(code)
        return
      }
    }
    const wasAuto = autoRun
    autoRun = false
    if (wasAuto) reportError(order, 'Đã bấm THANH TOÁN nhưng chưa thấy KiotViet lưu xong (có thể đang hiện hộp thoại / báo lỗi). Kiểm tra trên máy tính ở shop.')
    body().querySelector('#bst-stop')?.remove()
    waitBox().innerHTML = `<span class="bst-error">${wasAuto ? 'Đã dừng chạy tự động. ' : ''}Chưa thấy KiotViet lưu xong (có thể đang hiện hộp thoại hoặc báo lỗi). Nếu KiotViet đã báo thanh toán thành công, bấm nút bên dưới; nếu chưa, xử lý trên KiotViet rồi bấm THANH TOÁN.</span>`
    listen()
  }
  const listen = () => { stopWatch(); watcher = handler; document.addEventListener('click', handler, true) }
  listen()
  body().querySelector('#bst-confirm').addEventListener('click', () => done(''))
  body().querySelector('#bst-fail').addEventListener('click', async () => {
    finished = true; stopWatch(); autoRun = false
    await chrome.runtime.sendMessage({ type: 'CLEAR_QUEUE' }); showCurrent({ orders: [], index: 0, results: [] })
  })

  if (auto) autoPayNow(order, r, handler)
}

/** Chạy tự động: kiểm tra lại giỏ, khớp hết mới bấm THANH TOÁN. Lệch -> dừng, không thanh toán. */
async function autoPayNow(order, r, handler) {
  const wait = body().querySelector('#bst-wait')
  const halt = (msg) => {
    autoRun = false
    body().querySelector('#bst-stop')?.remove()
    const run = body().querySelector('.bst-running'); if (run) run.remove()
    if (wait) wait.innerHTML = `<span class="bst-error">Đã dừng chạy tự động, CHƯA thanh toán.</span><br>${msg}<br>Kiểm tra trên KiotViet rồi tự bấm THANH TOÁN (tiện ích vẫn ghi nhận), hoặc xóa giỏ và Hủy phiên.`
    noteRunError(order, msg.replace(/<br>/g, '; ').replace(/<[^>]+>/g, ''))
    reportError(order, 'Đã dừng, chưa thanh toán: ' + msg.replace(/<br>/g, '; ').replace(/<[^>]+>/g, '').replace(/&[a-z#0-9]+;/gi, ' '))
  }
  await pause(500)
  if (!autoRun) return
  // KiotViet tính lại tiền thanh toán chậm hơn giỏ hàng một chút: lệch thì chờ và kiểm tra lại vài lần rồi mới dừng
  let problems = []
  for (let attempt = 0; attempt < 4; attempt++) {
    problems = [...r.blockers, ...await verifyCart(order)]
    if (!problems.length || r.blockers.length || !autoRun) break
    await pause(1000)
  }
  if (problems.length) { halt(problems.map((p) => '• ' + esc(p)).join('<br>')); return }
  if (!autoRun) return                     // người dùng bấm "Dừng tự động" trong lúc kiểm tra
  const btn = document.querySelector('#saveTransaction')
  if (!btn || !visible(btn) || btn.disabled) { halt('Không thấy nút THANH TOÁN của KiotViet.'); return }
  if (watcher !== handler) { halt('Trạng thái theo dõi thanh toán không khớp.'); return }
  if (wait) wait.textContent = 'Đã khớp. Đang bấm THANH TOÁN…'
  await page('blockPrint', true).then(() => { printBlocked = true }).catch(() => {})   // chắc chắn đã chặn in trước khi thanh toán
  btn.click()                             // watcher (bắt sự kiện click) sẽ chờ KiotViet lưu xong rồi ghi nhận
}

/**
 * Phiên MỚI (chưa tự chạy lần nào, chưa xong hóa đơn nào) + đã bật "Tự bấm THANH TOÁN" -> tự chạy, không cần bấm.
 * Đánh dấu "đã tự chạy" trước khi chạy: tải lại trang giữa chừng sẽ KHÔNG tự chạy lại (tránh trùng hóa đơn đã thanh toán mà chưa kịp ghi nhận).
 */
async function maybeAutoStart(state) {
  // Cửa sổ ngầm của máy trạm: không có ai bấm -> luôn tự chạy + tự thanh toán khi khớp (chỉ trong tab này, không đổi lựa chọn đã lưu)
  if (state?._isWorker && state.station) autoPay = true
  if (!autoPay || autoRun || fillingId != null) return state
  if (uiBroken) {                             // nghi KiotViet đổi giao diện: không tự chạy, để người kiểm tra
    const cur = state?.orders?.[state.index]
    if (state?._isWorker && cur && !state.autoStartedAt) reportError(cur, 'Nghi KiotViet vừa đổi giao diện: cửa sổ ngầm không tự xuất. Mở cửa sổ KiotViet để kiểm tra, hoặc Hủy phiên.')
    return state
  }
  if (!state?.orders?.length || state.index !== 0 || (state.results || []).length || state.autoStartedAt) return state
  const r = await chrome.runtime.sendMessage({ type: 'MARK_AUTOSTARTED' }).catch(() => null)
  if (r?.ok) autoRun = true
  return getState()
}

chrome.runtime.onMessage.addListener((message) => {
  if (message?.type === 'PRICE_PROGRESS') { priceStep(message); return }
  if (message?.type === 'SHOW_QUEUE' || message?.type === 'STAGE_CURRENT') {
    autoReady.then(getState).then((state) => (message.type === 'SHOW_QUEUE' ? maybeAutoStart(state) : state)).then(showCurrent)
  }
})

// Mở / tải lại trang KiotViet: hiện phiên đang có; phiên mới chưa tự chạy thì tự chạy (nếu đã bật)
setTimeout(() => autoReady.then(getState).then(async (state) => {
  // Trang vừa tự tải lại sau khi sửa giá danh mục: điền tiếp đúng hóa đơn đó (chỉ tab đã tải lại, trong 3 phút)
  const r = state.reloadResume
  if (state._resumeMine && r && Date.now() - r.at < 180000 && state.orders?.[state.index]?.id === r.orderId) {
    await chrome.runtime.sendMessage({ type: 'CLEAR_RELOAD_RESUME' }).catch(() => {})
    resumeInfo = r
    if (r.auto) { if (state._isWorker && state.station) autoPay = true; autoRun = autoPay }
    resumeFill = true
    showCurrent(state)
    return
  }
  state = await maybeAutoStart(state)
  if (state.orders?.length) showCurrent(state)
}), 1500)
