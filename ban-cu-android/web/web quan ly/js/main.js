import { html, render, useState, useEffect, sb, q, app, isAdmin, can, emailOf, loadSettings, toast, initials } from './lib.js'
import { SUPABASE_URL } from '../config.js'
import { Dashboard } from './pages/dashboard.js'
import { Pos } from './pages/pos.js'
import { Orders } from './pages/orders.js'
import { Products } from './pages/products.js'
import { Receipts } from './pages/receipts.js'
import { Customers } from './pages/customers.js'
import { Suppliers } from './pages/suppliers.js'
import { Expiry } from './pages/expiry.js'
import { Reports } from './pages/reports.js'
import { TaxBook } from './pages/taxbook.js'
import { Staff } from './pages/staff.js'
import { Settings } from './pages/settings.js'

// [đường dẫn, tên, biểu tượng, chỉ quản trị, trang]
import { Loyalty } from './pages/loyalty.js'
import { Deals } from './pages/deals.js'
import { Reservations } from './pages/reservations.js'
import { Posts } from './pages/posts.js'
import { AppCodes } from './pages/appcodes.js'
import { Import } from './pages/import.js'
import { Backup } from './pages/backup.js'
import { KiotViet } from './pages/kiotviet.js'
import { Game } from './pages/game.js'

const ROUTES = [
  ['dashboard', 'Tổng quan', '🏠', false, Dashboard],
  ['pos', 'Bán hàng', '🛒', false, Pos],
  ['orders', 'Đơn hàng', '🧾', false, Orders],
  ['products', 'Sản phẩm', '💄', false, Products],
  ['receipts', 'Nhập kho', '📦', 'receipts', Receipts],
  ['customers', 'Khách hàng', '👥', false, Customers],
  ['suppliers', 'Nhà cung cấp', '🏭', false, Suppliers],
  ['expiry', 'Hạn sử dụng', '⏰', false, Expiry],
  ['reservations', 'Đơn giữ hàng', '🛍️', 'reservations', Reservations],
  ['appcodes', 'Mã app khách', '📱', false, AppCodes],
  ['deals', 'Khuyến mại & thanh lý', '🏷️', 'deals', Deals],
  ['loyalty', 'Tích điểm', '🎁', 'loyalty', Loyalty],
  ['posts', 'Bài đăng & banner', '📣', 'posts', Posts],
  ['import', 'Nhập Excel', '📥', 'import', Import],
  ['kiotviet', 'Đồng bộ KiotViet', '🔄', 'import', KiotViet],
  ['game', 'Mini game', '🃏', false, Game],
  ['reports', 'Báo cáo', '📊', 'reports', Reports],
  ['taxbook', 'Sổ thuế S2a', '📑', 'reports', TaxBook],
  ['staff', 'Nhân viên', '🧑‍💼', true, Staff],
  ['backup', 'Sao lưu & khôi phục', '💾', true, Backup],
  ['settings', 'Cài đặt', '⚙️', 'settings', Settings]
]

function useHash() {
  const [hash, setHash] = useState(location.hash.slice(2) || 'dashboard')
  useEffect(() => {
    const on = () => setHash(location.hash.slice(2) || 'dashboard')
    window.addEventListener('hashchange', on)
    return () => window.removeEventListener('hashchange', on)
  }, [])
  return hash
}

function Auth({ onDone }) {
  const [mode, setMode] = useState('login')
  const [username, setUsername] = useState('')
  const [fullName, setFullName] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [msg, setMsg] = useState(null)

  async function submit(e) {
    e.preventDefault()
    setBusy(true); setMsg(null)
    try {
      if (mode === 'login') {
        await q(sb.auth.signInWithPassword({ email: emailOf(username), password }))
      } else {
        if (username.trim().length < 3) throw new Error('Tên đăng nhập cần tối thiểu 3 ký tự')
        if (!fullName.trim()) throw new Error('Vui lòng nhập họ tên')
        if (password.length < 6) throw new Error('Mật khẩu cần tối thiểu 6 ký tự')
        const data = await q(sb.auth.signUp({
          email: emailOf(username), password,
          options: { data: { username: username.trim().toLowerCase().split('@')[0], full_name: fullName.trim() } }
        }))
        if (!data.session) throw new Error('Máy chủ đang bật xác nhận email. Hãy tắt "Confirm email" trong Supabase (Authentication › Providers › Email).')
      }
      await onDone()
    } catch (err) {
      setMsg(err.message)
    } finally {
      setBusy(false)
    }
  }

  return html`<div class="auth"><form class="card col" onSubmit=${submit}>
    <div class="center"><div style="font-size:42px">🌸</div><h1 style="margin:4px 0">BeautyStore</h1>
      <div class="muted small">Quản lý bán hàng mỹ phẩm</div></div>
    ${mode === 'register' && html`<label class="f">Họ tên<input value=${fullName} onInput=${(e) => setFullName(e.target.value)} /></label>`}
    <label class="f">Tên đăng nhập<input autocomplete="username" value=${username} onInput=${(e) => setUsername(e.target.value)} /></label>
    <label class="f">Mật khẩu<input type="password" autocomplete="current-password" value=${password} onInput=${(e) => setPassword(e.target.value)} /></label>
    ${msg && html`<div class="bad small">${msg}</div>`}
    <button class="big" disabled=${busy}>${busy ? 'Đang xử lý...' : mode === 'login' ? 'Đăng nhập' : 'Đăng ký'}</button>
    <button type="button" class="ghost" onClick=${() => { setMode(mode === 'login' ? 'register' : 'login'); setMsg(null) }}>
      ${mode === 'login' ? 'Chưa có tài khoản? Đăng ký' : 'Đã có tài khoản? Đăng nhập'}</button>
    <div class="muted small center">Người đăng ký đầu tiên là quản trị viên. Người sau cần quản trị viên duyệt.</div>
  </form></div>`
}

function Pending({ user }) {
  return html`<div class="auth"><div class="card col center">
    <div style="font-size:42px">⏳</div>
    <h2>Tài khoản đang chờ duyệt</h2>
    <div class="muted">Tài khoản <b>${user?.username}</b> cần quản trị viên kích hoạt (mục Nhân viên).</div>
    <button onClick=${() => location.reload()}>Kiểm tra lại</button>
    <button class="ghost" onClick=${async () => { await sb.auth.signOut(); location.reload() }}>Đăng xuất</button>
  </div></div>`
}

function Layout() {
  const hash = useHash()
  const [page, ...params] = hash.split('/')
  // r[3]: false = mọi nhân viên, true = chỉ quản trị viên, chuỗi = cần quyền đó
  const routes = ROUTES.filter((r) => !r[3] || (r[3] === true ? isAdmin() : can(r[3])))
  const route = routes.find((r) => r[0] === page) || routes[0]
  const Page = route[4]
  return html`<div class="layout">
    <aside class="side">
      <div class="brand"><div class="logo">🌸</div>${app.settings.store_info?.name || 'BeautyStore'}</div>
      <nav class="nav">${routes.map((r) => html`<a href=${'#/' + r[0]} class=${r === route ? 'active' : ''}><span>${r[2]}</span>${r[1]}</a>`)}</nav>
      <div class="me">
        <div class="row"><div class="thumb" style="width:34px;height:34px;aspect-ratio:auto;font-size:13px;border-radius:50%">${initials(app.user.full_name)}</div>
          <div><div class="bold">${app.user.full_name}</div><div class="muted small">${app.user.role === 'ADMIN' ? 'Quản trị' : 'Nhân viên'}</div></div></div>
        <button class="ghost sm" style="margin-top:10px;width:100%" onClick=${async () => { await sb.auth.signOut(); location.hash = ''; location.reload() }}>Đăng xuất</button>
      </div>
    </aside>
    <main class="main"><${Page} key=${hash} params=${params} /></main>
  </div>`
}

function App() {
  const [state, setState] = useState('loading')

  async function boot() {
    const { data } = await sb.auth.getSession()
    if (!data.session) { setState('auth'); return }
    const rows = await q(sb.from('users').select('*').eq('auth_id', data.session.user.id))
    app.user = rows[0] || null
    if (!app.user) { setState('noprofile'); return }
    if (!app.user.active) { setState('pending'); return }
    await loadSettings()
    setState('ready')
    watchSession()
  }

  // Phiên đăng nhập bị mất (hết hạn, đổi mật khẩu, bị đăng xuất ở nơi khác...): không để trang tiếp tục
  // hiện như đang đăng nhập trong khi máy chủ đã coi là khách vô danh -> báo và đưa về màn hình đăng nhập
  function sessionLost() {
    if (app.sessionLost) return
    app.sessionLost = true
    toast('Phiên đăng nhập đã hết hoặc bị đăng xuất ở nơi khác. Vui lòng đăng nhập lại.', true)
    setTimeout(async () => { try { await sb.auth.signOut() } catch {} location.reload() }, 2500)
  }
  async function checkSession() {
    if (!app.user || app.sessionLost) return
    try {
      const { data, error } = await sb.auth.getUser()      // hỏi máy chủ, không chỉ xem bộ nhớ trình duyệt
      if (error && (error.status === 401 || error.status === 403 || /session|jwt|token/i.test(error.message))) sessionLost()
      else if (!error && !data?.user) sessionLost()
    } catch { /* mất mạng: bỏ qua, kiểm tra lần sau */ }
  }
  function watchSession() {
    if (app.watching) return
    app.watching = true
    sb.auth.onAuthStateChange((event) => { if (event === 'SIGNED_OUT' && app.user) sessionLost() })
    window.addEventListener('focus', checkSession)
    setInterval(checkSession, 5 * 60 * 1000)
  }

  useEffect(() => {
    if (SUPABASE_URL.includes('YOUR-PROJECT')) { setState('config'); return }
    boot().catch((e) => { toast(e.message, true); setState('auth') })
  }, [])

  if (state === 'loading') return html`<div class="boot">Đang tải...</div>`
  if (state === 'config') return html`<div class="auth"><div class="card col"><h2>Chưa cấu hình máy chủ</h2>
    <div>Mở file <b>config.js</b>, điền <b>SUPABASE_URL</b> và <b>SUPABASE_ANON_KEY</b> (Supabase › Project Settings › API) rồi tải lại trang.</div></div></div>`
  if (state === 'auth') return html`<${Auth} onDone=${boot} />`
  if (state === 'pending') return html`<${Pending} user=${app.user} />`
  if (state === 'noprofile') return html`<div class="auth"><div class="card col"><h2>Không tìm thấy hồ sơ tài khoản</h2>
    <div class="muted">Hãy kiểm tra đã chạy file <b>server/schema.sql</b> trên Supabase trước khi đăng ký.</div>
    <button class="ghost" onClick=${async () => { await sb.auth.signOut(); location.reload() }}>Đăng xuất</button></div></div>`
  return html`<${Layout} />`
}

render(html`<${App} />`, document.getElementById('app'))
