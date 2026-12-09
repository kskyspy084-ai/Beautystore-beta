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
}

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
