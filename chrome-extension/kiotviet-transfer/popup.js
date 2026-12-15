// Khung điều khiển máy trạm tự xuất HĐ: đăng nhập nhân viên + bật/tắt tự xuất nền.
// Mọi việc gọi máy chủ do background.js làm; popup chỉ gửi lệnh và hiển thị trạng thái.
const $ = (id) => document.getElementById(id)
const send = (msg) => chrome.runtime.sendMessage(msg).catch(() => null)

let timer = null

function show(state) {
  const loggedIn = !!state?.loggedIn
  $('login').hidden = loggedIn
  $('panel').hidden = !loggedIn
  if (loggedIn) {
    $('who').textContent = state.name || state.username || 'Nhân viên'
    $('enabled').checked = !!state.enabled
    const at = state.lastAt ? new Date(state.lastAt).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit', second: '2-digit' }) : ''
    const live = state.enabled ? (state.webOpen ? ' • ⚡ web Quản lý đang mở (tức thì)' : ' • kiểm tra mỗi ~1 phút') : ''
    $('info').textContent = (state.enabled ? 'Đang bật' : 'Đang tắt') + live + (state.lastInfo ? `\n${at ? at + ': ' : ''}${state.lastInfo}` : '')
    $('stuckCard').hidden = !state.busy
    $('stuckCode').textContent = state.busyCode ? ` (${state.busyCode})` : ''
    $('showWorker').hidden = !state.workerOpen
  }
}

async function refresh() {
  const state = await send({ type: 'STATION_STATUS' })
  show(state || { loggedIn: false })
  if (TRAM && state) tramTitle(state)
}

// ---------- Cửa sổ máy trạm (popup.html#tram) ----------
// Công cụ "Giữ Chrome máy trạm" (cong cu/giu-chrome-may-tram) mở trang này trong một cửa sổ thu nhỏ riêng.
// Tiêu đề có giờ của lần hỏi tiện ích gần nhất ("nhịp tim"): công cụ đọc tiêu đề cửa sổ, nhịp tim dừng lâu thì mở lại.
const TRAM = location.hash === '#tram'
const TRAM_PREFIX = 'BeautyStore máy trạm'
function tramTitle(state) {
  const t = new Date().toLocaleTimeString('en-GB', { hour12: false })   // HH:mm:ss
  const st = !state.loggedIn ? 'CHƯA ĐĂNG NHẬP' : !state.enabled ? 'đang tắt tự xuất' : state.busy ? 'đang xuất ' + (state.busyCode || '') : 'đang chờ'
  document.title = `${TRAM_PREFIX} • ${t} • ${st}`
}
async function tramSetup() {
  document.body.classList.add('tram')
  document.title = TRAM_PREFIX
  const me = await chrome.tabs.getCurrent()
  if (!me) return
  // Chỉ giữ 1 cửa sổ máy trạm: tab mới nhất (id lớn nhất) ở lại, các tab cũ tự đóng
  const base = chrome.runtime.getURL('popup.html')
  const all = (await chrome.tabs.query({})).filter((t) => (t.url || t.pendingUrl || '').startsWith(base) && (t.url || t.pendingUrl).includes('#tram'))
  const keep = Math.max(me.id, ...all.map((t) => t.id))
  const others = all.filter((t) => t.id !== keep).map((t) => t.id)
  if (keep !== me.id) { chrome.tabs.remove(me.id).catch(() => {}); return }
  if (others.length) chrome.tabs.remove(others).catch(() => {})
  await chrome.storage.local.set({ tramKeep: true })
  chrome.tabs.update(me.id, { autoDiscardable: false }).catch(() => {})   // Chrome không tự "ngủ đông" tab này
  // Mở bằng dòng lệnh thì cửa sổ hiện lên: tự thu nhỏ ngay (chỉ khi cửa sổ chỉ có tab này)
  const inWin = await chrome.tabs.query({ windowId: me.windowId })
  if (inWin.length === 1) chrome.windows.update(me.windowId, { state: 'minimized' }).catch(() => {})
  // Cửa sổ chỉ dành cho máy trạm: tab mới mở / kéo vào cửa sổ này được chuyển sang cửa sổ khác
  const moveOut = (tabId) => chrome.windows.create({ tabId, focused: true }).catch(() => {})
  chrome.tabs.onCreated.addListener((t) => { if (t.windowId === me.windowId && t.id !== me.id) moveOut(t.id) })
  chrome.tabs.onAttached.addListener((id, info) => { if (info.newWindowId === me.windowId && id !== me.id) moveOut(id) })
  $('tramMin').addEventListener('click', () => chrome.windows.update(me.windowId, { state: 'minimized' }).catch(() => {}))
  $('tramStop').addEventListener('click', async () => {
    if (!confirm('Thôi giữ cửa sổ máy trạm trên máy này?\n\nChỉ làm khi đã gỡ công cụ "Giữ Chrome máy trạm". Nếu công cụ còn cài, cửa sổ sẽ tự mở lại sau vài phút.')) return
    await chrome.storage.local.set({ tramKeep: false })
    chrome.tabs.remove(me.id).catch(() => window.close())
  })
}
if (TRAM) tramSetup()

$('login').addEventListener('submit', async (e) => {
  e.preventDefault()
  const username = $('u').value.trim()
  const password = $('p').value
  if (!username || !password) { $('loginMsg').className = 'msg bad'; $('loginMsg').textContent = 'Nhập tên đăng nhập và mật khẩu.'; return }
  $('loginBtn').disabled = true
  $('loginMsg').className = 'msg'; $('loginMsg').textContent = 'Đang đăng nhập…'
  const r = await send({ type: 'STATION_LOGIN', username, password })
  $('loginBtn').disabled = false
  if (r?.ok) { $('p').value = ''; $('loginMsg').textContent = ''; refresh() }
  else { $('loginMsg').className = 'msg bad'; $('loginMsg').textContent = r?.error || 'Không đăng nhập được.' }
})

$('logout').addEventListener('click', async () => { await send({ type: 'STATION_LOGOUT' }); refresh() })
$('enabled').addEventListener('change', async (e) => { await send({ type: 'STATION_SET_ENABLED', on: e.target.checked }); refresh() })
$('runNow').addEventListener('click', async () => { $('info').textContent = 'Đang kiểm tra…'; await send({ type: 'STATION_NUDGE', manual: true }); setTimeout(refresh, 600) })
$('showWorker').addEventListener('click', () => send({ type: 'STATION_SHOW_WORKER' }))
$('clearQueue').addEventListener('click', async () => {
  if (!confirm('Hủy phiên chuyển đang kẹt trong tiện ích?\n\nNếu một phần hàng đã vào giỏ KiotViet, hãy xóa giỏ (hoặc mở hóa đơn mới bằng dấu + trên KiotViet) trước khi chuyển lại.')) return
  await send({ type: 'CLEAR_QUEUE' })
  refresh()
})

refresh()
timer = setInterval(refresh, 3000)
window.addEventListener('unload', () => clearInterval(timer))
