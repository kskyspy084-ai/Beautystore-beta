// Trang web cho khách hàng Mỹ Phẩm Loan Phương: đủ tính năng như app khách (Android / iOS)
import './phao-hoa.js'
import { html, render, useState, useEffect, useRef, sb, S, emit, MAN, useStore, useRoute, go, Icon, getTheme, festive, shopMusic, holdCount, refreshAccount, loadStore, logout, friendly, Loading, is3d } from './core.js'
import { Home, Catalog, Product, Offers, openGamePage, Snow } from './shop.js'
import { Chat, watchChatUnread } from './chat.js'
import { Welcome } from './welcome.js'
import { syncPush } from './push.js'
import { Login, Member, Verify, Gifts, VoucherShop, Vouchers, Voucher, Orders, Hold, Reservations, Reservation } from './member.js'
import { Favorites, ReviewTodo } from './engage.js'
import { noelFx } from './noel.js'
import { fx3d } from './ba-chieu.js'

const TABS = [
  ['home', 'Trang chủ', 'home'],
  ['catalog', 'Sản phẩm', 'grid'],
  ['offers', 'Ưu đãi', 'tag'],
  ['hold', 'Giỏ hàng', 'bag'],
  ['member', 'Thành viên', 'person']
]
const PAGES = { home: Home, catalog: Catalog, offers: Offers, hold: Hold, member: Member, product: Product, chat: Chat, gifts: Gifts,
  vouchers: Vouchers, voucher: Voucher, 'voucher-shop': VoucherShop, orders: Orders, verify: Verify, reservations: Reservations, reservation: Reservation,
  favorites: Favorites, reviews: ReviewTodo }
const TITLES = { home: 'Trang chủ', catalog: 'Sản phẩm', offers: 'Ưu đãi', hold: 'Giỏ giữ hàng', member: 'Thành viên', product: 'Sản phẩm',
  chat: 'Hỏi shop', gifts: 'Đổi quà', vouchers: 'Quà của tôi', voucher: 'Phiếu nhận quà', 'voucher-shop': 'Đổi voucher', orders: 'Lịch sử mua hàng', verify: 'Xác minh tài khoản',
  reservations: 'Đơn giữ hàng', reservation: 'Đơn giữ hàng', favorites: 'Sản phẩm yêu thích', reviews: 'Đánh giá sản phẩm đã mua' }

/** Các trang cần tài khoản; còn lại (trang chủ, sản phẩm, ưu đãi, giỏ) xem tự do */
const PRIVATE = ['member', 'chat', 'gifts', 'vouchers', 'voucher', 'voucher-shop', 'orders', 'verify', 'reservations', 'reservation', 'favorites', 'reviews']

/** Đăng nhập ngay tại trang đang mở, xong thì xem tiếp trang đó. #/login/hold: đăng nhập rồi về giỏ */
function Gate({ next }) {
  return html`<${Login} onDone=${async () => {
    S.session = (await sb.auth.getSession()).data?.session || S.session
    syncPush(); watchChatUnread()
    if (next) location.replace('#/' + next)
    emit()
  }} />
  <div class="center" style="padding:0 20px 24px"><a class="link" href="#/home">Xem sản phẩm, chưa cần đăng nhập</a></div>`
}

function Nav({ route }) {
  useStore()
  const n = holdCount()
  const tab = TABS.some((t) => t[0] === route) ? route : null
  const badge = (k) => k === 'hold' && n > 0 ? html`<span class="badge">${n}</span>` : null
  return html`
    <nav class="topbar">
      <a class="brand" href="#/home"><span class="logo-sm logo-fx"><img src="logo-nho.png" alt="" /><phao-hoa nho></phao-hoa></span>${S.store.name || 'Mỹ Phẩm Loan Phương'}</a>
      ${TABS.map(([k, l]) => html`<a key=${k} class=${'tab' + (tab === k ? ' on' : '')} href=${'#/' + k}>${l}${badge(k)}</a>`)}
      <span class="grow"></span>
      <a class=${'tab' + (route === 'chat' ? ' on' : '')} href="#/chat">Hỏi shop${S.chatUnread > 0 && html`<span class="badge">${S.chatUnread}</span>`}</a>
      <a class="tab" href="javascript:void 0" onClick=${(e) => { e.preventDefault(); openGamePage() }}>🃏 Mini game</a>
    </nav>
    ${tab && html`<nav class="tabbar" style=${'--n:' + TABS.length}>
      <svg class="tb-defs" width="0" height="0" aria-hidden="true"><filter id="goo-tab"><feGaussianBlur in="SourceGraphic" stdDeviation="9" result="b" /><feColorMatrix in="b" values="1 0 0 0 0  0 1 0 0 0  0 0 1 0 0  0 0 0 22 -10" result="g" /><feComposite in="SourceGraphic" in2="g" operator="atop" /></filter></svg>
      <span class="tb-goo" aria-hidden="true"><i key=${tab} style=${'--i:' + TABS.findIndex((t) => t[0] === tab)}></i></span>
      ${TABS.map(([k, l, ic]) => html`<a key=${k} class=${tab === k ? 'on' : ''} href=${'#/' + k}>
      <span class="ic"><${Icon} n=${ic} />${badge(k)}</span>${l}</a>`)}</nav>`}`
}

/** Nút nhạc Giáng sinh (góc phải dưới). Bật sẵn, nhạc phát từ lần chạm đầu tiên vào trang; khách tắt thì nhớ trên máy. */
function MusicButton({ song }) {
  const [want, setWant] = useState(() => { try { return localStorage.getItem('lp-nhac') !== '0' } catch { return true } })
  const [playing, setPlaying] = useState(false)
  const kick = useRef(null)
  useEffect(() => {
    if (!want) return
    let m = null, dead = false
    const start = () => { off(); import('./nhac.js').then((x) => { if (dead) return; m = x; m.playMusic(song); setPlaying(true) }) }
    const tap = (e) => { if (!e.target.closest?.('.nhac')) start() }      // chạm nút nhạc thì để nút tự xử lý
    const off = () => { window.removeEventListener('pointerdown', tap, true); window.removeEventListener('keydown', tap, true) }
    kick.current = start
    const onVis = () => { if (!m) return; if (document.hidden) { m.stopMusic(); setPlaying(false) } else { m.playMusic(song); setPlaying(true) } }
    if (navigator.userActivation?.hasBeenActive) start()
    else { window.addEventListener('pointerdown', tap, true); window.addEventListener('keydown', tap, true) }
    document.addEventListener('visibilitychange', onVis)
    return () => {
      dead = true
      off(); kick.current = null
      document.removeEventListener('visibilitychange', onVis)
      m?.stopMusic(); setPlaying(false)
    }
  }, [want])
  const toggle = (e) => {
    if (want && !playing && kick.current) return kick.current()      // đang chờ chạm: bấm nút là phát luôn
    const v = !want
    try { localStorage.setItem('lp-nhac', v ? '1' : '0') } catch { /* bỏ qua */ }
    setWant(v)
  }
  return html`<button type="button" class=${'nhac' + (playing ? ' on' : '')} aria-label=${want ? 'Tắt nhạc' : 'Bật nhạc'} title=${want ? 'Tắt nhạc' : 'Bật nhạc'}
    onClick=${toggle}>${want ? (song === 'tet' ? '🧧' : '🔔') : '🔕'}</button>`
}

function Main() {
  const st = useStore()
  const { name, arg } = useRoute()
  const gate = (name === 'login' && !st.account) || (!st.session && PRIVATE.includes(name))
  const Page = PAGES[name] || Home
  if (MAN) return html`<main class="shell">${gate ? html`<${Gate} key="gate" next=${name === 'login' ? arg || 'home' : null} />` : html`<${Page} key=${name + '/' + (arg || '')} id=${arg} />`}</main><${BaoDem} />`
  noelFx(festive() === 'noel')
  fx3d(getTheme() === '3d')
  const snowy = name === 'home' || (festive() === 'noel' && (name === 'catalog' || name === 'offers'))
  useEffect(() => { document.title = (TITLES[name] || 'Trang chủ') + ' – ' + (S.store.name || 'Mỹ Phẩm Loan Phương'); if (name !== 'product') window.scrollTo(0, 0) }, [name, arg])
  return html`<div>
    <${Nav} route=${name} />
    <main class="shell">${gate ? html`<${Gate} key="gate" next=${name === 'login' ? arg || 'home' : null} />` : html`<${Page} key=${name + '/' + (arg || '')} id=${arg} />`}
      ${festive() && snowy && html`<${Snow} key=${'s' + festive() + name + '/' + (arg || '') + gate} kind=${festive() === 'tet' ? 'mai' : 'snow'} />`}</main>
    ${festive() && shopMusic() && html`<${MusicButton} key=${festive()} song=${festive()} />`}
  </div>`
}

function App() {
  const st = useStore()
  const [phase, setPhase] = useState('boot')      // boot | app
  useEffect(() => {
    loadStore().catch(() => {})
    sb.auth.getSession().then(async ({ data }) => {
      if (!data?.session) { setPhase('app'); return }      // khách chưa đăng nhập: vẫn xem hàng
      S.session = data.session
      setPhase('app')
      syncPush()
      watchChatUnread()
      try { await refreshAccount() } catch (e) {
        // Tài khoản không phải khách hàng / phiên hết hạn -> đăng xuất
        if (/khách hàng|hết hạn|JWT|refresh/i.test(friendly(e))) await logout()
      }
    })
    const { data: sub } = sb.auth.onAuthStateChange((ev, session) => {
      S.session = session
      if (ev === 'SIGNED_OUT') { S.account = null; S.chatUnread = 0; emit() }
    })
    // Quay lại trang (đổi thẻ trình duyệt): cập nhật điểm
    const onVis = () => { if (document.visibilityState === 'visible' && S.session) refreshAccount().catch(() => {}) }
    document.addEventListener('visibilitychange', onVis)
    return () => { sub?.subscription?.unsubscribe(); document.removeEventListener('visibilitychange', onVis) }
  }, [])
  const dlg = html`<${Welcome} />`
  if (phase === 'boot') return html`<${Loading} />${dlg}`
  return html`<${Main} />${dlg}`
}

// Cuộn trang: "cuon" = đã rời đầu trang (ẩn dây đèn lồng dưới thanh tìm kiếm), "xuong" = đang cuộn xuống (ẩn nút nhạc để khỏi che sản phẩm)
let lastY = 0
addEventListener('scroll', () => {
  const y = window.scrollY, r = document.documentElement
  r.classList.toggle('cuon', y > 40)
  if (Math.abs(y - lastY) > 8) { r.classList.toggle('xuong', y > lastY && y > 120); lastY = y }
}, { passive: true })

// Trang trong màn hình shop 3D: báo cho shop biết đang ở trang nào (shop đưa khách tới đúng góc) và số món trong giỏ, tin nhắn chưa đọc
const baoShop = (d) => { try { parent.postMessage(d, location.origin) } catch { /* bỏ qua */ } }
function BaoDem() {
  const st = useStore(), gio = holdCount(), chat = st.chatUnread
  useEffect(() => { baoShop({ t: 'dem', gio, chat }) }, [gio, chat])
  return null
}
// Dạng cửa hàng 3D (shop bật trên web quản lý, hoặc khách tự bật; dùng với mọi giao diện màu): cả web là cửa hàng 3D,
// mỗi trang hiện trên màn hình đặt trong shop (index.html?man=1). Tắt: web phẳng như thường.
// ?2d / ?3d: ép giao diện phẳng / 3D để kiểm tra
const QS = new URLSearchParams(location.search)
const PHANG = QS.has('2d') || (!QS.has('3d') && !is3d())
if (MAN) {
  document.documentElement.classList.add('man')
  const bao = () => baoShop({ t: 'doi', hash: location.hash || '#/home' })
  addEventListener('hashchange', bao); bao()
  render(html`<${App} />`, document.getElementById('app'))
} else if (PHANG || !CSS.supports('transform-style', 'preserve-3d')) {
  render(html`<${App} />`, document.getElementById('app'))
} else {
  document.querySelector('link[href="khach.css"]')?.remove()
  const l = document.createElement('link'); l.rel = 'stylesheet'; l.href = 'shop3d.css'; document.head.appendChild(l)
  import('./shop3d.js')
}
