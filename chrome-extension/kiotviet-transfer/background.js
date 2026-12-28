const SALE_URL = 'https://0335521466.kiotviet.vn/sale/'

async function getState() {
  return (await chrome.storage.local.get('transferState')).transferState || { orders: [], index: 0, results: [] }
}

async function setState(state) {
  await chrome.storage.local.set({ transferState: state })
}

// Kết quả đã thanh toán trên KiotViet nhưng CHƯA ghi được về BeautyStore (tab BeautyStore đang đóng...):
// lưu riêng, không mất khi đóng phiên; trang BeautyStore lấy lại và xác nhận (ACK) khi mở.
async function getPending() { return (await chrome.storage.local.get('pendingResults')).pendingResults || [] }
async function setPending(list) { await chrome.storage.local.set({ pendingResults: list }) }
async function pushResultToBeautyStore(result) {
  const tabs = await chrome.tabs.query({ url: 'https://mploanphuong-ql.netlify.app/*' })
  for (const tab of tabs) chrome.tabs.sendMessage(tab.id, { type: 'TRANSFER_RESULT', result }).catch(() => {})
}

// ---------- Cửa sổ KiotViet chạy ngầm (máy trạm tự xuất) ----------
// Phiên do máy trạm nhận (state.station) chạy trong một cửa sổ Chrome RIÊNG, thu nhỏ, chỉ tiện ích dùng:
// không đụng / không bật tab Bán hàng người dùng đang mở. Xong phiên thì tự đóng; lỗi thì giữ lại để xem.
const sess = chrome.storage.session
async function getWorker() {
  const { workerTabId } = await sess.get('workerTabId').catch(() => ({}))
  if (!workerTabId) return null
  try { const t = await chrome.tabs.get(workerTabId); return { tabId: t.id, windowId: t.windowId } } catch { /* đã đóng */ }
  await sess.remove(['workerTabId', 'workerWindowId']).catch(() => {})
  return null
}
const isWorkerSender = async (sender) => { const w = await getWorker(); return !!w && sender?.tab?.id === w.tabId }
async function openWorker() {
  const w = await getWorker()
  if (w) return w
  const win = await chrome.windows.create({ url: SALE_URL, state: 'minimized', focused: false })
  const tab = win.tabs?.[0] || (await chrome.tabs.query({ windowId: win.id }))[0]
  await sess.set({ workerTabId: tab.id, workerWindowId: win.id })
  chrome.tabs.update(tab.id, { autoDiscardable: false }).catch(() => {})   // Chrome không tự "ngủ đông" tab này
  return { tabId: tab.id, windowId: win.id }
}
/** Đóng cửa sổ ngầm (tab Bán hàng + tab Hàng hóa/Kiểm kho nằm trong đó) */
async function closeWorker(delayMs = 0) {
  const w = await getWorker()
  if (!w) return
  await sess.remove(['workerTabId', 'workerWindowId']).catch(() => {})
  setTimeout(async () => {
    const tabs = await chrome.tabs.query({ windowId: w.windowId }).catch(() => [])
    const { stockTabId } = await sess.get('stockTabId').catch(() => ({}))
    if (tabs.some((t) => t.id === stockTabId)) await sess.remove('stockTabId').catch(() => {})
    // chỉ đóng tab KiotViet của tiện ích; người dùng có mở thêm tab khác trong cửa sổ này thì giữ nguyên
    const mine = tabs.filter((t) => t.id === w.tabId || t.id === stockTabId || /^https:\/\/0335521466\.kiotviet\.vn\//.test(t.url || t.pendingUrl || ''))
    if (mine.length) chrome.tabs.remove(mine.map((t) => t.id)).catch(() => {})
  }, delayMs)
}
// ---------- Đánh thức cửa sổ ngầm bị Chrome "đóng băng" ----------
// Trang ẩn đang làm việc thì đếm giờ qua phần nền (SLEEP) -> ghi "nhịp". Im lặng quá lâu = trang bị Chrome làm đứng
// (đóng băng / tiết kiệm pin): hiện cửa sổ lên vài giây không giành bàn phím rồi thu nhỏ lại, giống người mở tay.
let beatMem = 0
async function noteBeat(sender) {
  const now = Date.now()
  if (now - beatMem < 5000) return
  beatMem = now
  const w = await getWorker()
  if (w && sender?.tab?.id === w.tabId) await sess.set({ workerBeat: now }).catch(() => {})
}
async function wakeWorker(w) {
  const win = await chrome.windows.get(w.windowId).catch(() => null)
  if (!win) return false
  const wasMin = win.state === 'minimized'
  await chrome.windows.update(w.windowId, { state: 'normal', focused: false }).catch(() => {})
  await chrome.tabs.update(w.tabId, { active: true }).catch(() => {})
  if (wasMin) setTimeout(() => chrome.windows.update(w.windowId, { state: 'minimized' }).catch(() => {}), 8000)
  return true
}

/** Dấu "!" trên biểu tượng tiện ích: phiên ngầm cần người xem (lỗi / dừng lâu) */
function setAttention(on) {
  chrome.action.setBadgeText({ text: on ? '!' : '' }).catch(() => {})
  if (on) chrome.action.setBadgeBackgroundColor({ color: '#c8283c' }).catch(() => {})
}

async function notifyKiot(message) {
  // Phiên máy trạm: chỉ báo cho cửa sổ ngầm, không mở / không bật tab Bán hàng của người dùng
  if ((await getState()).station) {
    const w = await getWorker()
    if (w) { chrome.tabs.sendMessage(w.tabId, message).catch(() => {}); return }
  }
  const tabs = await chrome.tabs.query({ url: 'https://0335521466.kiotviet.vn/sale/*' })
  const tab = tabs[0] || await chrome.tabs.create({ url: SALE_URL })
  if (tabs[0]) await chrome.tabs.update(tab.id, { active: true })
  try { await chrome.tabs.sendMessage(tab.id, message) } catch { /* trang đang nạp; content script tự lấy hàng chờ */ }
}

// ---------- Nâng tồn kho bằng phiếu Kiểm kho (tab quản lý KiotViet riêng của tiện ích) ----------
const MAN_URL = 'https://0335521466.kiotviet.vn/man/#/StockTakes'
async function stockTab() {
  // Dùng tab riêng do tiện ích mở (không đụng tab quản lý nhân viên đang dùng)
  // Đang chạy ngầm: tab quản lý mở trong cửa sổ ngầm (không hiện thêm tab ở cửa sổ người dùng)
  const worker = await getWorker()
  const { stockTabId } = await chrome.storage.session.get('stockTabId').catch(() => ({}))
  if (stockTabId) {
    try {
      const t = await chrome.tabs.get(stockTabId)
      if (t?.url?.startsWith('https://0335521466.kiotviet.vn/man/') && (!worker || t.windowId === worker.windowId)) return t
    } catch { /* tab đã đóng */ }
  }
  const t = await chrome.tabs.create({ url: MAN_URL, active: false, ...(worker ? { windowId: worker.windowId } : {}) })
  await chrome.storage.session.set({ stockTabId: t.id }).catch(() => {})
  chrome.tabs.update(t.id, { autoDiscardable: false }).catch(() => {})
  return t
}
async function raiseStock(lines, note) {
  const tab = await stockTab()
  // Chờ trang quản lý nạp xong và content script sẵn sàng
  let ready = false
  for (let i = 0; i < 60 && !ready; i++) {
    try { ready = !!(await chrome.tabs.sendMessage(tab.id, { type: 'PING_MAN' }))?.ok } catch { /* đang nạp */ }
    if (!ready) await new Promise((r) => setTimeout(r, 500))
  }
  if (!ready) throw new Error('Không mở được trang quản lý KiotViet (Kiểm kho). Kiểm tra đã đăng nhập KiotViet.')
  const r = await chrome.tabs.sendMessage(tab.id, { type: 'DO_STOCKTAKE', lines, note })
  if (!r?.ok) throw new Error(r?.error || 'Không tạo được phiếu kiểm kho')
  return r.code || ''
}
// Nâng giá bán sản phẩm trên trang quản lý KiotViet (/man/#/Products), dùng chung tab quản lý với kiểm kho.
// Đang xem trang Bán hàng thì chuyển sang tab Hàng hóa cho thấy từng bước, xong quay lại trang Bán hàng;
// đang làm việc khác (tab Bán hàng ở nền) thì chạy ngầm, không giành màn hình.
let priceSaleTabId = null
async function setProductPrices(lines, saleTabId) {
  priceSaleTabId = saleTabId || null
  const tab = await stockTab()
  let watching = false   // chỉ khi người dùng thật sự đang nhìn tab Bán hàng (cửa sổ đang mở, đang chọn) — cửa sổ ngầm thì không
  try {
    const st = await chrome.tabs.get(saleTabId)
    const win = await chrome.windows.get(st.windowId)
    watching = !!st.active && !!win.focused && win.state !== 'minimized'
  } catch { /* tab đã đóng */ }
  try {
    if (watching) await chrome.tabs.update(tab.id, { active: true }).catch(() => {})
    let ready = false
    for (let i = 0; i < 60 && !ready; i++) {
      try { ready = !!(await chrome.tabs.sendMessage(tab.id, { type: 'PING_MAN' }))?.ok } catch { /* đang nạp */ }
      if (!ready) await new Promise((r) => setTimeout(r, 500))
    }
    if (!ready) throw new Error('Không mở được trang quản lý KiotViet (Hàng hóa). Kiểm tra đã đăng nhập KiotViet.')
    const r = await chrome.tabs.sendMessage(tab.id, { type: 'DO_SET_PRICE', lines })
    if (!r?.ok) throw new Error(r?.error || 'Không sửa được giá bán sản phẩm trên KiotViet')
    return r.notes || []
  } finally {
    // B5: quay lại trang Bán hàng đang chạy để tiếp tục
    if (watching) await chrome.tabs.update(saleTabId, { active: true }).catch(() => {})
  }
}

// ---------- Cảnh báo KiotViet đổi giao diện (tiện ích tự kiểm tra + lỗi lúc chạy) ----------
// uiHealth: { checkProblems: [{label, critical}], runProblem, notice, build, checkedAt }
async function getUiRaw() { return (await chrome.storage.local.get('uiHealth')).uiHealth || { checkProblems: [], runProblem: '', notice: '', build: '' } }
function uiView(h) {
  const critical = (h.checkProblems || []).filter((p) => p.critical).map((p) => p.label)
  const minor = (h.checkProblems || []).filter((p) => !p.critical).map((p) => p.label)
  const problems = [...critical, ...(h.runProblem ? ['Lỗi lúc chạy: ' + h.runProblem] : [])]
  return {
    level: problems.length ? 'broken' : minor.length ? 'warn' : 'ok',
    problems, minor, notice: h.notice || '', at: h.checkedAt || Date.now(), version: chrome.runtime.getManifest().version
  }
}
const uiSig = (v) => JSON.stringify([v.level, v.problems, v.minor, v.notice])
async function saveUi(h) {
  const before = uiSig(uiView(await getUiRaw()))
  await chrome.storage.local.set({ uiHealth: h })
  const view = uiView(h)
  if (uiSig(view) !== before) {               // chỉ báo về BeautyStore khi tình trạng đổi
    const tabs = await chrome.tabs.query({ url: 'https://mploanphuong-ql.netlify.app/*' })
    for (const tab of tabs) chrome.tabs.sendMessage(tab.id, { type: 'UI_HEALTH', health: view }).catch(() => {})
  }
  return view
}

chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  // Đếm giờ hộ trang đang ẩn (cửa sổ thu nhỏ): Chrome làm chậm đồng hồ của trang ẩn, phần nền tiện ích thì không
  if (message?.type === 'SLEEP') {
    noteBeat(sender)
    setTimeout(() => sendResponse({ ok: true }), Math.max(0, Math.min(Number(message.ms) || 0, 60000)))
    return true
  }
  if (message?.type === 'RAISE_STOCK') {
    raiseStock(message.lines || [], message.note).then((code) => sendResponse({ ok: true, code }), (e) => sendResponse({ ok: false, error: e.message || String(e) }))
    return true
  }
  if (message?.type === 'SET_PRODUCT_PRICE') {
    setProductPrices(message.lines || [], sender.tab?.id).then((notes) => sendResponse({ ok: true, notes }), (e) => sendResponse({ ok: false, error: e.message || String(e) }))
    return true
  }
  if (message?.type === 'PRICE_PROGRESS') {          // tiến trình sửa giá (tab Hàng hóa) -> panel trên trang Bán hàng
    if (priceSaleTabId) chrome.tabs.sendMessage(priceSaleTabId, message).catch(() => {})
    return
  }
  (async () => {
    // ----- Máy trạm tự xuất HĐ nền (đăng nhập riêng, chạy kể cả khi web Quản lý đóng) -----
    if (message?.type === 'STATION_LOGIN') {
      try { const s = await stationLogin(message.username, message.password); sendResponse({ ok: true, username: s.username }) }
      catch (e) { sendResponse({ ok: false, error: e.message || 'Không đăng nhập được' }) }
      return
    }
    if (message?.type === 'STATION_LOGOUT') { await clearStationSession(); await ensureStationAlarm(); sendResponse({ ok: true }); return }
    if (message?.type === 'STATION_SET_ENABLED') {
      await stSet({ stationEnabled: !!message.on })
      await ensureStationAlarm()
      if (message.on) stationTick(true)
      sendResponse({ ok: true }); return
    }
    if (message?.type === 'STATION_STATUS') {
      const s = await getStationSession()
      const cfg = await stGet(['stationEnabled', 'stationLastInfo', 'stationLastAt'])
      const tabs = await chrome.tabs.query({ url: 'https://mploanphuong-ql.netlify.app/*' })
      const st = await getState()
      const busy = st.index < st.orders.length
      sendResponse({ loggedIn: !!s, username: s?.username, name: s?.name, enabled: !!cfg.stationEnabled,
        lastInfo: cfg.stationLastInfo || '', lastAt: cfg.stationLastAt || 0, webOpen: tabs.length > 0,
        busy, busyCode: busy ? (st.orders[st.index]?.code || '') : '', workerOpen: !!(await getWorker()) })
      return
    }
    // Hiện cửa sổ KiotViet đang chạy ngầm (để xem lỗi / xử lý tay)
    if (message?.type === 'STATION_SHOW_WORKER') {
      const w = await getWorker()
      if (w) {
        await chrome.windows.update(w.windowId, { state: 'normal', focused: true }).catch(() => {})
        await chrome.tabs.update(w.tabId, { active: true }).catch(() => {})
        setAttention(false)
      }
      sendResponse({ ok: !!w })
      return
    }
    if (message?.type === 'STATION_NUDGE') { stationTick(!!message.manual); sendResponse({ ok: true }); return }
    if (message?.type === 'PREFLIGHT') {
      const state = await getState()
      const busy = state.index < state.orders.length
      const cur = state.orders[state.index]
      sendResponse({ ready: !busy, error: busy
        ? `Tiện ích đang có phiên chuyển chưa xong (đã xong ${state.index}/${state.orders.length} hóa đơn, đang chờ ${cur?.code || '?'}). Mở trang Bán hàng KiotViet để làm tiếp, hoặc bấm "Hủy phiên" trong khung tiện ích bên KiotViet rồi thử lại.`
        : '' })
      // mở / chuyển sang tab KiotViet để thấy phiên đang dở (trừ khi trang chỉ kiểm tra lặng lẽ: máy trạm tự xuất)
      if (busy && !message.quiet) await notifyKiot({ type: 'SHOW_QUEUE' })
      return
    }
    if (message?.type === 'QUEUE_ORDERS') {
      const orders = Array.isArray(message.orders) ? message.orders : []
      if (!orders.length) throw new Error('Không có hóa đơn để chuyển')
      const previous = await getState()
      if (previous.index < previous.orders.length) throw new Error('Đang có một phiên chuyển chưa hoàn tất. Hãy tiếp tục phiên đó trên KiotViet trước khi tạo phiên mới.')
      // autoStartedAt = null: phiên mới, chưa tự chạy lần nào. Trang KiotViet (đã bật "Tự bấm THANH TOÁN") sẽ tự chạy một lần
      // rồi ghi lại thời điểm -> tải lại trang giữa chừng không tự chạy lại (tránh trùng hóa đơn).
      const state = { orders, index: 0, results: [], startedAt: Date.now(), autoStartedAt: null }
      await setState(state)
      await notifyKiot({ type: 'SHOW_QUEUE', autoStart: true })
      sendResponse({ ok: true, count: orders.length })
      return
    }
    // Trang KiotViet đã tự chạy phiên này: ghi lại để không tự chạy lần nữa
    if (message?.type === 'MARK_AUTOSTARTED') {
      const state = await getState()
      if (state.autoStartedAt) { sendResponse({ ok: false }); return }       // đã có trang khác tự chạy rồi
      if (state.station && !(await isWorkerSender(sender))) { sendResponse({ ok: false }); return }   // phiên máy trạm: chỉ cửa sổ ngầm được chạy
      state.autoStartedAt = Date.now()
      state.progressAt = Date.now()
      await setState(state)
      sendResponse({ ok: true })
      return
    }
    // Lỗi khi tạo hóa đơn trên KiotViet: gửi về trang BeautyStore để ghi lên máy chủ (điện thoại xem được); giữ lại tới khi trang xác nhận
    if (message?.type === 'RECORD_ERROR') {
      const result = { id: message.orderId, code: message.code || '', error: String(message.error || '').slice(0, 900), at: Date.now() }
      const list = (await chrome.storage.local.get('pendingErrors')).pendingErrors || []
      await chrome.storage.local.set({ pendingErrors: [...list.filter((x) => x.id !== result.id), result] })
      const tabs = await chrome.tabs.query({ url: 'https://mploanphuong-ql.netlify.app/*' })
      for (const tab of tabs) chrome.tabs.sendMessage(tab.id, { type: 'TRANSFER_ERROR', result }).catch(() => {})
      await stationNoteError(result)
      reportSoon()
      const stNow = await getState()
      if (stNow.station) {
        stNow.stuckError = `Lỗi ở hóa đơn ${result.code}: ${result.error.slice(0, 160)}`
        await setState(stNow)
        setAttention(true)
        await stationNote(`Lỗi ở hóa đơn ${result.code}: ${result.error.slice(0, 160)} — bấm "Xem cửa sổ KiotViet" để kiểm tra.`)
      }
      sendResponse({ ok: true })
      return
    }
    if (message?.type === 'GET_PENDING_ERRORS') {
      sendResponse({ ok: true, errors: (await chrome.storage.local.get('pendingErrors')).pendingErrors || [] })
      return
    }
    if (message?.type === 'ACK_ERROR') {
      const list = (await chrome.storage.local.get('pendingErrors')).pendingErrors || []
      await chrome.storage.local.set({ pendingErrors: list.filter((x) => x.id !== message.orderId) })
      sendResponse({ ok: true })
      return
    }
    if (message?.type === 'UI_CHECK') {
      const h = await getUiRaw()
      h.checkProblems = Array.isArray(message.problems) ? message.problems.slice(0, 30) : []
      h.checkedAt = Date.now()
      const build = String(message.build || '')
      if (build && h.build && build !== h.build) h.notice = `KiotViet vừa cập nhật phiên bản trang bán hàng (${new Date().toLocaleString('vi-VN')}). Theo dõi lần chuyển hóa đơn kế tiếp.`
      if (build) h.build = build
      sendResponse({ ok: true, health: await saveUi(h) })
      return
    }
    if (message?.type === 'UI_RUN_ERROR') {
      const h = await getUiRaw()
      h.runProblem = `${message.code ? message.code + ': ' : ''}${String(message.message || '').slice(0, 400)}`
      h.checkedAt = Date.now()
      sendResponse({ ok: true, health: await saveUi(h) })
      return
    }
    if (message?.type === 'GET_UI_HEALTH') {
      sendResponse({ ok: true, health: uiView(await getUiRaw()) })
      return
    }
    if (message?.type === 'GET_STATE') {
      const st = await getState()
      sendResponse({ ...st, _isWorker: await isWorkerSender(sender), _resumeMine: !!st.reloadResume && st.reloadResume.tabId === sender?.tab?.id })
      return
    }
    // Sửa giá danh mục xong -> trang Bán hàng tự tải lại để lấy giá mới, rồi điền tiếp đúng hóa đơn này (chỉ tab đã tải lại)
    if (message?.type === 'SET_RELOAD_RESUME') {
      const st = await getState()
      st.reloadResume = { orderId: message.orderId, codes: message.codes || [], notes: message.notes || [], prices: message.prices || [], auto: !!message.auto, tabId: sender?.tab?.id, at: Date.now() }
      st.progressAt = Date.now()
      await setState(st)
      sendResponse({ ok: true })
      return
    }
    if (message?.type === 'CLEAR_RELOAD_RESUME') {
      const st = await getState()
      delete st.reloadResume
      await setState(st)
      sendResponse({ ok: true })
      return
    }
    if (message?.type === 'RECORD_DONE') {
      const state = await getState()
      const order = state.orders[state.index]
      if (!order || order.id !== message.orderId) throw new Error('Hóa đơn hiện tại không khớp')
      const result = { id: order.id, code: order.code, ok: true, completedAt: Date.now(), kvInvoiceCode: String(message.kvInvoiceCode || '') }
      state.results.push(result)
      state.index += 1
      state.progressAt = Date.now()
      state.stuckError = ''
      await setState(state)
      if (state.station) setAttention(false)
      await setPending([...(await getPending()).filter((r) => r.id !== result.id), result])
      await pushResultToBeautyStore(result)
      await stationRecordDone(result)
      reportSoon()
      // Chạy trọn một hóa đơn = giao diện vẫn dùng được: xóa lỗi lúc chạy và lời nhắc "vừa cập nhật"
      const uh = await getUiRaw()
      if (uh.runProblem || uh.notice) { uh.runProblem = ''; uh.notice = ''; await saveUi(uh) }
      sendResponse({ ok: true, done: state.index, total: state.orders.length, finished: state.index >= state.orders.length })
      return
    }
    if (message?.type === 'STAGE_NEXT') {
      const state = await getState()
      if (state.index >= state.orders.length) { sendResponse({ finished: true }); return }
      await notifyKiot({ type: 'STAGE_CURRENT' })
      sendResponse({ ok: true })
      return
    }
    if (message?.type === 'GET_PENDING_RESULTS') {
      sendResponse({ ok: true, results: await getPending() })
      return
    }
    if (message?.type === 'ACK_RESULT') {
      await setPending((await getPending()).filter((r) => r.id !== message.orderId))
      sendResponse({ ok: true })
      return
    }
    if (message?.type === 'CLEAR_QUEUE') {
      const cur = await getState()
      // Trang tự đóng phiên khi xong: nếu máy trạm vừa nạp lô mới thì không xóa nhầm lô đó
      if (message.onlyIfDone && cur.index < cur.orders.length) { sendResponse({ ok: true, skipped: true }); return }
      const wasStation = !!cur.station
      await setState({ orders: [], index: 0, results: [] })
      if (wasStation) { setAttention(false); await closeWorker(4000) }   // xong / hủy phiên ngầm: đóng cửa sổ ngầm
      reportSoon()
      sendResponse({ ok: true })
    }
  })().catch((error) => sendResponse({ ok: false, error: error.message || String(error) }))
  return true
})

// ======================================================================
// Máy trạm tự xuất HĐ nền: tiện ích tự nối Supabase, định kỳ lấy hóa đơn
// "Chờ máy tính xuất" (điện thoại gửi) rồi xuất sang KiotViet — chạy kể cả
// khi KHÔNG mở web Quản lý. Đăng nhập riêng trong khung tiện ích (popup).
// ======================================================================
const SUPA_URL = 'https://ystqiqkcyiwonkajkgfm.supabase.co'
// Khóa anon là khóa công khai (giống web Quản lý); dữ liệu được bảo vệ bằng phân quyền trên máy chủ.
const SUPA_ANON = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InlzdHFpcWtjeWl3b25rYWprZ2ZtIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTE5MzY2MDIsImV4cCI6MjEwNzUxMjYwMn0.JEO_XQbOqxUxiGhosplnyfddHYdPchgRecEJX1yrXc4'
const STATION_ALARM = 'station-tick'

const stGet = (keys) => chrome.storage.local.get(keys)
const stSet = (obj) => chrome.storage.local.set(obj)
const getStationSession = async () => (await stGet('stationSession')).stationSession || null
const setStationSession = (s) => stSet({ stationSession: s })
const clearStationSession = () => chrome.storage.local.remove('stationSession')
const stationNote = (info) => stSet({ stationLastInfo: String(info || ''), stationLastAt: Date.now() }).catch(() => {})

const emailOf = (login) => { const s = String(login || '').trim().toLowerCase(); return s.includes('@') ? s : s + '@beautystore.app' }

async function stationLogin(username, password) {
  const res = await fetch(SUPA_URL + '/auth/v1/token?grant_type=password', {
    method: 'POST', headers: { apikey: SUPA_ANON, 'Content-Type': 'application/json' },
    body: JSON.stringify({ email: emailOf(username), password })
  })
  const data = await res.json().catch(() => ({}))
  if (!res.ok || !data.access_token) throw new Error(data.error_description || data.msg || data.message || 'Sai tên đăng nhập hoặc mật khẩu')
  const meta = data.user?.user_metadata || {}
  const s = {
    access_token: data.access_token, refresh_token: data.refresh_token,
    expires_at: Date.now() + (data.expires_in || 3600) * 1000,
    username: meta.username || String(username).toLowerCase().split('@')[0], name: meta.full_name || username
  }
  await setStationSession(s)
  await ensureStationAlarm()
  return s
}

async function refreshStationSession(s) {
  if (!s?.refresh_token) throw new Error('SESSION_EXPIRED')
  const res = await fetch(SUPA_URL + '/auth/v1/token?grant_type=refresh_token', {
    method: 'POST', headers: { apikey: SUPA_ANON, 'Content-Type': 'application/json' },
    body: JSON.stringify({ refresh_token: s.refresh_token })
  })
  const data = await res.json().catch(() => ({}))
  if (!res.ok || !data.access_token) { await clearStationSession(); throw new Error('SESSION_EXPIRED') }
  const n = { ...s, access_token: data.access_token, refresh_token: data.refresh_token || s.refresh_token, expires_at: Date.now() + (data.expires_in || 3600) * 1000 }
  await setStationSession(n)
  return n
}

async function validStationSession() {
  let s = await getStationSession()
  if (!s) throw new Error('NOT_LOGGED_IN')
  if (Date.now() > s.expires_at - 60000) s = await refreshStationSession(s)   // gia hạn trước khi hết hạn 1 phút
  return s
}

// Gọi REST Supabase bằng phiên máy trạm; tự gia hạn một lần nếu gặp 401
async function sApi(path, { method = 'GET', body } = {}) {
  let s = await validStationSession()
  const call = (token) => fetch(SUPA_URL + '/rest/v1/' + path, {
    method, headers: { apikey: SUPA_ANON, Authorization: 'Bearer ' + token, 'Content-Type': 'application/json', ...(method !== 'GET' ? { Prefer: 'return=representation' } : {}) },
    body: body != null ? JSON.stringify(body) : undefined
  })
  let res = await call(s.access_token)
  if (res.status === 401) { s = await refreshStationSession(await getStationSession()); res = await call(s.access_token) }
  const data = await res.json().catch(() => null)
  if (!res.ok) throw new Error((data && (data.message || data.hint)) || ('Lỗi máy chủ ' + res.status))
  return data
}
const sRpc = (fn, args) => sApi('rpc/' + fn, { method: 'POST', body: args })

// Dựng dữ liệu hóa đơn cho tiện ích (giống trang web): lấy SKU/mã vạch từ products / product_units
async function stationBuildPayload(rows) {
  const ids = (sel) => [...new Set(rows.flatMap((o) => (o.items || []).map((it) => Number(it[sel])).filter(Boolean)))]
  const fetchIds = async (table, columns, list) => {
    const out = []
    for (let i = 0; i < list.length; i += 200) {
      const part = list.slice(i, i + 200)
      if (part.length) out.push(...await sApi(`${table}?select=${columns}&id=in.(${part.join(',')})`))
    }
    return out
  }
  const products = await fetchIds('products', 'id,sku,barcode,name', ids('product_id'))
  const units = await fetchIds('product_units', 'id,product_id,sku,barcode,unit_name', ids('unit_id'))
  const productById = new Map(products.map((p) => [Number(p.id), p]))
  const unitById = new Map(units.map((u) => [Number(u.id), u]))
  const payload = []
  for (const o of rows) {
    const items = (o.items || []).map((it) => {
      const p = productById.get(Number(it.product_id)), u = unitById.get(Number(it.unit_id))
      return { productName: it.product_name || p?.name || '', unitName: it.unit_name || u?.unit_name || '',
        sku: it.sku || u?.sku || p?.sku || '', barcode: it.barcode || u?.barcode || p?.barcode || '',
        quantity: Number(it.quantity || 0), unitPrice: Number(it.unit_price || 0), unitCost: Number(it.unit_cost || 0) }
    })
    const missing = items.filter((it) => !it.barcode && !it.sku)
    if (missing.length) {
      const msg = 'Thiếu mã vạch/SKU cho: ' + missing.map((it) => it.productName).slice(0, 5).join('; ') + '. Chưa đưa hóa đơn vào hàng chờ.'
      await sRpc('note_kiotviet_transfer_error', { p_source_order_id: o.source_order_id, p_error: msg }).catch(() => {})
      continue
    }
    payload.push({
      id: o.source_order_id, code: o.code, customerName: o.customer_name || 'Khách lẻ', customerPhone: o.customer_phone || '',
      paymentMethod: o.payment_method, total: Number(o.total || 0), discount: Number(o.discount || 0), pointsUsed: Number(o.points_used || 0),
      bankNumber: o.bank_account?.number || '', bankName: o.bank_account ? `${o.bank_account.bank || ''} ${o.bank_account.number || ''}`.trim() : '',
      items
    })
  }
  return payload
}

// Nạp hóa đơn vào phiên của tiện ích và tự chạy trên KiotViet (giống nhánh QUEUE_ORDERS)
async function stationStartQueue(orders) {
  const previous = await getState()
  if (previous.index < previous.orders.length) throw new Error('Đang có phiên chuyển chưa hoàn tất')
  // station: true -> chạy trong cửa sổ KiotViet ngầm của tiện ích (không cần mở sẵn trang, không giành màn hình)
  await setState({ orders, index: 0, results: [], startedAt: Date.now(), progressAt: Date.now(), autoStartedAt: null, station: true })
  const w = await openWorker()
  chrome.tabs.sendMessage(w.tabId, { type: 'SHOW_QUEUE', autoStart: true }).catch(() => { /* trang đang nạp: tự lấy phiên khi nạp xong */ })
  reportSoon()
}

/** Phiên ngầm đang dở: cửa sổ bị đóng / dừng quá lâu -> mở lại (nếu chưa chạy) hoặc báo người xem */
async function stationWatch(state) {
  const cur = state.orders[state.index]
  const w = await getWorker()
  if (state.stuckError) { setAttention(true); return state.stuckError + ' — bấm "Xem cửa sổ KiotViet" để kiểm tra, hoặc "Hủy phiên đang dở".' }
  if (!w) {
    if (!state.autoStartedAt) { await openWorker(); return `Mở lại cửa sổ KiotViet ngầm để xuất ${state.orders.length} hóa đơn…` }
    setAttention(true)
    return `Cửa sổ KiotViet ngầm bị đóng khi đang xuất hóa đơn ${cur?.code || ''}. Kiểm tra trên KiotViet hóa đơn này đã thanh toán chưa, rồi bấm "Hủy phiên đang dở".`
  }
  // Đang chạy mà cửa sổ ngầm im lặng > 2 phút: đánh thức (tối đa 3 lần mỗi hóa đơn)
  if (state.autoStartedAt) {
    const { workerBeat = 0, wakeInfo = {} } = await sess.get(['workerBeat', 'wakeInfo']).catch(() => ({}))
    const quiet = Date.now() - Math.max(workerBeat, state.progressAt || 0, state.autoStartedAt || 0)
    const tries = wakeInfo.index === state.index && wakeInfo.at === state.startedAt ? wakeInfo.n : 0
    if (quiet > 2 * 60000 && tries < 3 && await wakeWorker(w)) {
      await sess.set({ wakeInfo: { index: state.index, at: state.startedAt, n: tries + 1 }, workerBeat: Date.now() }).catch(() => {})
      return `Cửa sổ KiotViet ngầm bị Chrome làm đứng ở hóa đơn ${cur?.code || ''} — đã tự đánh thức (lần ${tries + 1}/3).`
    }
  }
  if (Date.now() - (state.progressAt || state.startedAt || 0) > 8 * 60000) {
    setAttention(true)
    return `Xuất ngầm đang dừng ở hóa đơn ${cur?.code || ''} hơn 8 phút — bấm "Xem cửa sổ KiotViet" để kiểm tra.`
  }
  return `Đang xuất ngầm ${state.index + 1}/${state.orders.length} hóa đơn trên KiotViet…`
}

/** Công tắc "Tự động chuyển sang KiotViet" ở web Xuất HĐ (store_settings.kiotviet_auto_transfer = { on, since }) */
async function stationAutoSetting() {
  try {
    const rows = await sApi('store_settings?select=value&key=eq.kiotviet_auto_transfer')
    const v = rows?.[0]?.value
    const o = typeof v === 'string' ? JSON.parse(v || '{}') : (v || {})
    return { on: !!o.on, since: Number(o.since) || 0 }
  } catch { return { on: false, since: 0 } }
}

let stationTicking = false
async function stationTick(manual) {
  const { stationEnabled } = await stGet('stationEnabled')
  if (!stationEnabled && !manual) return
  if (stationTicking) return
  stationTicking = true
  try {
    if (!(await getStationSession())) { await stationNote('Chưa đăng nhập máy trạm.'); return }
    const state = await getState()
    if (state.index < state.orders.length) {
      await stationNote(state.station ? await stationWatch(state) : `Đang xuất dở ${state.index}/${state.orders.length} hóa đơn trên KiotViet…`)
      return
    }
    const sel = 'select=source_order_id,code,customer_name,customer_phone,payment_method,total,discount,points_used,bank_account,items,status,kiotviet_status'
    const reqs = (await sApi(`kiotviet_transfer_copies?${sel}&kiotviet_status=eq.REQUESTED&status=eq.COMPLETED&kiotviet_error=eq.&order=kiotviet_requested_at.asc&limit=20`)) || []
    // Web Xuất HĐ bật "Tự động chuyển sang KiotViet": nhận thêm hóa đơn "Chưa chuyển" vào Xuất HĐ từ lúc bật (không cần bấm nút)
    const auto = await stationAutoSetting()
    if (auto.on && auto.since && reqs.length < 20) {
      reqs.push(...((await sApi(`kiotviet_transfer_copies?${sel}&kiotviet_status=eq.READY&status=eq.COMPLETED&kiotviet_error=eq.&copied_at=gte.${auto.since}&order=copied_at.asc&limit=${20 - reqs.length}`)) || []))
    }
    if (!reqs.length) { await stationNote(auto.on ? 'Tự động chuyển đang bật — đang chờ hóa đơn mới vào Xuất HĐ…' : 'Đang chờ lệnh chuyển (tự động chuyển đang tắt ở web Xuất HĐ)…'); return }
    const payload = await stationBuildPayload(reqs)
    if (!payload.length) { await stationNote('Các hóa đơn chờ đều thiếu mã vạch/SKU — đã ghi lỗi để điện thoại xem.'); return }
    await sRpc('queue_kiotviet_transfer_copies', { p_source_order_ids: payload.map((o) => o.id) })
    await stationStartQueue(payload)
    await stationNote(`Đã nhận ${payload.length} hóa đơn, đang xuất trên KiotViet…`)
  } catch (e) {
    const m = e.message || ''
    if (/NOT_LOGGED_IN|SESSION_EXPIRED/.test(m)) await stationNote('Phiên đăng nhập máy trạm đã hết — hãy mở khung tiện ích và đăng nhập lại.')
    else await stationNote('Lỗi: ' + (m || 'không rõ'))
  } finally {
    stationTicking = false
    stationReport(true).catch(() => {})
  }
}

// ---------- Báo tình hình máy trạm về web Xuất HĐ + nhận lệnh "Hủy phiên" từ web ----------
// (máy chủ cần chạy server/theo_doi_may_tram_xuat_hd.sql; chưa chạy thì bỏ qua, không ảnh hưởng việc xuất HĐ)
let reportAt = 0, reporting = false, reportMissing = false
async function stationReport(force) {
  if (reporting || reportMissing || (!force && Date.now() - reportAt < 20000)) return
  if (!(await getStationSession())) return
  reporting = true
  try {
    const st = await getState()
    const cfg = await stGet(['stationEnabled', 'stationLastInfo'])
    const busy = st.index < st.orders.length
    const cur = busy ? st.orders[st.index] : null
    const r = await sRpc('report_kiotviet_station', { p: {
      version: chrome.runtime.getManifest().version, enabled: !!cfg.stationEnabled, info: cfg.stationLastInfo || '',
      busy, total: st.orders.length, done: st.index, current_id: cur?.id ?? '', current_code: cur?.code || '',
      order_ids: st.orders.map((o) => o.id), stuck_error: st.stuckError || '', worker_open: !!(await getWorker()),
      started_at: st.startedAt || '', progress_at: st.progressAt || ''
    } })
    reportAt = Date.now()
    if (r?.cancel_requested_at && !(r.cancel_done_at >= r.cancel_requested_at)) await stationCancelFromWeb()
  } catch (e) {
    if (/report_kiotviet_station|schema cache|does not exist/i.test(e.message || '')) reportMissing = true
  } finally { reporting = false }
}
const reportSoon = () => setTimeout(() => stationReport(true).catch(() => {}), 300)

/** Web bấm "Hủy phiên": đóng phiên đang dở. Hóa đơn đang xuất dở ghi lỗi (cần xem KiotViet đã thanh toán chưa rồi mới
 *  "Thử lại"); các hóa đơn chưa tới lượt đưa về "Chưa chuyển". Cửa sổ KiotViet ngầm đóng lại (bỏ giỏ hàng dở). */
async function stationCancelFromWeb() {
  const st = await getState()
  let note = 'Không có phiên nào đang chạy.'
  if (st.index < st.orders.length) {
    const cur = st.orders[st.index]
    const started = !!st.autoStartedAt
    const rest = st.orders.slice(started ? st.index + 1 : st.index).map((o) => o.id)
    if (started && cur) {
      await sRpc('note_kiotviet_transfer_error', { p_source_order_id: cur.id, p_error:
        'Phiên bị hủy từ web khi đang xuất hóa đơn này. Kiểm tra trên KiotViet hóa đơn đã được thanh toán chưa: CHƯA thì bấm "Thử lại", RỒI thì đừng thử lại (sẽ trùng).' }).catch(() => {})
    }
    if (rest.length) await sRpc('unqueue_kiotviet_transfer_copies', { p_source_order_ids: rest }).catch(() => {})
    note = `Đã hủy phiên ${st.index}/${st.orders.length}` + (started && cur ? `, hóa đơn ${cur.code} cần kiểm tra trên KiotViet` : '') + (rest.length ? `, ${rest.length} hóa đơn về "Chưa chuyển"` : '') + '.'
  }
  const wasStation = !!st.station
  await setState({ orders: [], index: 0, results: [] })
  setAttention(false)
  if (wasStation) await closeWorker(0)
  await stationNote('Web đã hủy phiên. ' + note)
  await sRpc('ack_kiotviet_station_cancel', { p_note: note }).catch(() => {})
}

// Ghi kết quả / lỗi về máy chủ ngay tại tiện ích (không cần web Quản lý mở)
async function stationRecordDone(result) {
  if (!(await getStationSession())) return
  try {
    await sRpc('record_kiotviet_transfer_result', { p_source_order_id: result.id, p_invoice_code: result.kvInvoiceCode || '' })
    await setPending((await getPending()).filter((r) => r.id !== result.id))   // đã ghi -> bỏ khỏi hàng chờ ghi của tiện ích
    setTimeout(() => stationTick(false), 500)   // xong một hóa đơn: hết phiên thì nhận lượt kế tiếp
  } catch { /* để lại pending; web Quản lý mở hoặc lần tick sau sẽ ghi lại */ }
}
async function stationNoteError(result) {
  if (!(await getStationSession())) return
  try {
    await sRpc('note_kiotviet_transfer_error', { p_source_order_id: result.id, p_error: result.error || '' })
    const list = (await stGet('pendingErrors')).pendingErrors || []
    await stSet({ pendingErrors: list.filter((x) => x.id !== result.id) })
  } catch { /* để lại pendingErrors */ }
}

async function ensureStationAlarm() {
  const { stationEnabled } = await stGet('stationEnabled')
  const s = await getStationSession()
  if (stationEnabled && s) chrome.alarms.create(STATION_ALARM, { periodInMinutes: 1 })
  else chrome.alarms.clear(STATION_ALARM)
}
// ---------- Cửa sổ máy trạm (popup.html#tram) ----------
// Công cụ "Giữ Chrome máy trạm" mở trang popup.html#tram trong cửa sổ thu nhỏ riêng (trang tự đặt tramKeep = true).
// Bị đóng mà Chrome vẫn chạy: mỗi phút tiện ích tự mở lại, thu nhỏ, không giành màn hình. Tắt bằng nút "Thôi giữ cửa sổ này".
const TRAM_ALARM = 'tram-keep'
const TRAM_URL = chrome.runtime.getURL('popup.html') + '#tram'
let tramOpening = false
async function ensureTram() {
  const { tramKeep } = await stGet('tramKeep')
  if (!tramKeep || tramOpening) return
  const base = chrome.runtime.getURL('popup.html')
  const tabs = await chrome.tabs.query({}).catch(() => [])
  if (tabs.some((t) => (t.url || t.pendingUrl || '').startsWith(base) && (t.url || t.pendingUrl).includes('#tram'))) return
  tramOpening = true
  try { await chrome.windows.create({ url: TRAM_URL, state: 'minimized', focused: false }) } catch { /* Chrome đang tắt dần */ }
  finally { setTimeout(() => { tramOpening = false }, 15000) }
}
async function ensureTramAlarm() {
  const { tramKeep } = await stGet('tramKeep')
  if (tramKeep) chrome.alarms.create(TRAM_ALARM, { periodInMinutes: 1 })
  else chrome.alarms.clear(TRAM_ALARM)
}
chrome.storage.onChanged.addListener((ch, area) => { if (area === 'local' && ch.tramKeep) ensureTramAlarm() })

chrome.alarms.onAlarm.addListener((a) => {
  if (a.name === STATION_ALARM) stationTick(false)
  if (a.name === TRAM_ALARM) ensureTram()
})
chrome.runtime.onStartup.addListener(() => {
  ensureStationAlarm(); ensureTramAlarm()
  setTimeout(() => ensureTram(), 10000)   // chờ Chrome khôi phục tab cũ (có thể đã có cửa sổ máy trạm)
})
chrome.runtime.onInstalled.addListener(() => { ensureStationAlarm(); ensureTramAlarm() })
ensureStationAlarm()
ensureTramAlarm()
