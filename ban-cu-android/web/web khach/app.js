// Trang web cho khách hàng BeautyStore: đủ tính năng như app khách (Android / iOS)
import { html, render, useState, useEffect, sb, S, emit, useStore, useRoute, go, Icon, holdCount, refreshAccount, loadStore, logout, friendly, Loading } from './core.js'
import { Home, Catalog, Product, Offers, Chat, openGamePage } from './shop.js'
import { InstallFlow } from './install.js'
import { syncPush } from './push.js'
import { Login, Member, Verify, Gifts, Vouchers, Voucher, Orders, Hold, Reservations, Reservation } from './member.js'

const TABS = [
  ['home', 'Trang chủ', 'home'],
  ['catalog', 'Sản phẩm', 'grid'],
  ['offers', 'Ưu đãi', 'tag'],
  ['hold', 'Giỏ hàng', 'bag'],
  ['member', 'Thành viên', 'person']
]
const PAGES = { home: Home, catalog: Catalog, offers: Offers, hold: Hold, member: Member, product: Product, chat: Chat, gifts: Gifts,
  vouchers: Vouchers, voucher: Voucher, orders: Orders, verify: Verify, reservations: Reservations, reservation: Reservation }
const TITLES = { home: 'Trang chủ', catalog: 'Sản phẩm', offers: 'Ưu đãi', hold: 'Giỏ giữ hàng', member: 'Thành viên', product: 'Sản phẩm',
  chat: 'Hỏi shop', gifts: 'Đổi quà', vouchers: 'Quà của tôi', voucher: 'Phiếu nhận quà', orders: 'Lịch sử mua hàng', verify: 'Xác minh tài khoản',
  reservations: 'Đơn giữ hàng', reservation: 'Đơn giữ hàng' }

function Nav({ route }) {
  useStore()
  const n = holdCount()
  const tab = TABS.some((t) => t[0] === route) ? route : null
  const badge = (k) => k === 'hold' && n > 0 ? html`<span class="badge">${n}</span>` : null
  return html`
    <nav class="topbar">
      <a class="brand" href="#/home"><span style="color:var(--accent)"><${Icon} n="heart" size="22px" /></span>${S.store.name || 'BeautyStore'}</a>
      ${TABS.map(([k, l]) => html`<a key=${k} class=${'tab' + (tab === k ? ' on' : '')} href=${'#/' + k}>${l}${badge(k)}</a>`)}
      <span class="grow"></span>
      <a class="tab" href="#/chat">Hỏi shop</a>
      <a class="tab" href="javascript:void 0" onClick=${(e) => { e.preventDefault(); openGamePage() }}>🃏 Mini game</a>
    </nav>
    ${tab && html`<nav class="tabbar">${TABS.map(([k, l, ic]) => html`<a key=${k} class=${tab === k ? 'on' : ''} href=${'#/' + k}>
      <span class="ic"><${Icon} n=${ic} />${badge(k)}</span>${l}</a>`)}</nav>`}`
}

function Main() {
  const { name, arg } = useRoute()
  const Page = PAGES[name] || Home
  useEffect(() => { document.title = (TITLES[name] || 'Trang chủ') + ' – ' + (S.store.name || 'BeautyStore'); if (name !== 'product') window.scrollTo(0, 0) }, [name, arg])
  return html`<div>
    <${Nav} route=${name} />
    <main class="shell"><${Page} key=${name + '/' + (arg || '')} id=${arg} /></main>
  </div>`
}

function App() {
  const st = useStore()
  const [phase, setPhase] = useState('boot')      // boot | login | app
  useEffect(() => {
    loadStore().catch(() => {})
    sb.auth.getSession().then(async ({ data }) => {
      if (!data?.session) { setPhase('login'); return }
      S.session = data.session
      setPhase('app')
      syncPush()
      try { await refreshAccount() } catch (e) {
        // Tài khoản không phải khách hàng / phiên hết hạn -> đăng xuất
        if (/khách hàng|hết hạn|JWT|refresh/i.test(friendly(e))) { await logout(); setPhase('login') }
      }
    })
    const { data: sub } = sb.auth.onAuthStateChange((ev, session) => {
      S.session = session
      if (ev === 'SIGNED_OUT') { S.account = null; emit(); setPhase('login') }
    })
    // Quay lại trang (đổi thẻ trình duyệt): cập nhật điểm
    const onVis = () => { if (document.visibilityState === 'visible' && S.session) refreshAccount().catch(() => {}) }
    document.addEventListener('visibilitychange', onVis)
    return () => { sub?.subscription?.unsubscribe(); document.removeEventListener('visibilitychange', onVis) }
  }, [])
  const dlg = html`<${InstallFlow} />`
  if (phase === 'boot') return html`<${Loading} />${dlg}`
  if (phase === 'login') return html`<${Login} onDone=${() => { setPhase('app'); syncPush(); if (!location.hash || location.hash === '#/') go('home') }} />${dlg}`
  return html`<${Main} />${dlg}`
}

render(html`<${App} />`, document.getElementById('app'))
