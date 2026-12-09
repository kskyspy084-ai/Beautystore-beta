// Thông báo đẩy: khách bật "Nhận thông báo" -> shop gửi bài đăng / quà / ưu đãi là hiện trên điện thoại, không cần mở trang.
// Android (Chrome): bật được ngay trên trình duyệt hoặc khi đã cài ra màn hình chính.
// iPhone (iOS 16.4+): CHỈ khi đã "Thêm vào MH chính" và mở từ biểu tượng đó (Apple quy định).
import { html, useState, useEffect, rpc, toast, friendly, S } from './core.js'
import { env, InstallDialog } from './install.js'

const supported = () => 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window
export const pushSupported = supported
/** iPhone chưa mở từ màn hình chính: phải thêm ra màn hình chính trước */
const needInstall = () => env.ios && !env.standalone()

const b64ToBytes = (s) => {
  const p = (s + '='.repeat((4 - (s.length % 4)) % 4)).replace(/-/g, '+').replace(/_/g, '/')
  return Uint8Array.from(atob(p), (c) => c.charCodeAt(0))
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
/** Xin quyền thông báo: hỗ trợ cả kiểu cũ (callback) và chờ thêm vì một số máy báo kết quả chậm hơn lúc khách bấm Cho phép */
async function askPermission() {
  if (Notification.permission === 'granted') return 'granted'
  let res = await new Promise((resolve) => {
    let done = false
    const fin = (v) => { if (!done) { done = true; resolve(v) } }
    try { const p = Notification.requestPermission(fin); if (p && p.then) p.then(fin, () => fin(Notification.permission)) } catch { fin(Notification.permission) }
  })
  for (let i = 0; i < 16 && res !== 'granted' && Notification.permission !== 'denied'; i++) {
    if (Notification.permission === 'granted') return 'granted'
    if (navigator.permissions?.query) {
      try { if ((await navigator.permissions.query({ name: 'notifications' })).state === 'granted') return 'granted' } catch { /* bỏ qua */ }
    }
    await sleep(500)
  }
  return Notification.permission === 'granted' ? 'granted' : res
}
const reg = async () => (await navigator.serviceWorker.getRegistration('./')) || navigator.serviceWorker.register('./sw.js')

/** Lưu đăng ký của máy này lên máy chủ (gắn với tài khoản đang đăng nhập) */
async function save(sub) {
  const j = sub.toJSON()
  await rpc('push_subscribe', { p_endpoint: j.endpoint, p_p256dh: j.keys.p256dh, p_auth: j.keys.auth, p_ua: navigator.userAgent })
}

/** Bật thông báo (phải gọi từ một lần bấm của khách) */
export async function enablePush() {
  if (!supported()) throw new Error(needInstall() ? 'Hãy thêm Mỹ Phẩm Loan Phương ra màn hình chính rồi mở từ biểu tượng để bật thông báo' : 'Trình duyệt này không hỗ trợ thông báo')
  const perm = await askPermission()
  if (perm === 'denied') throw new Error(env.ios ? 'Thông báo đang bị chặn: vào Cài đặt > Thông báo > Mỹ Phẩm Loan Phương, bật Cho phép thông báo'
    : 'Thông báo đang bị chặn: vào Cài đặt điện thoại > Ứng dụng > ' + (env.standalone() ? 'Mỹ Phẩm Loan Phương' : 'Chrome') + ' > Thông báo, bật Cho phép rồi bấm Bật lại')
  if (perm !== 'granted') throw new Error('Chưa nhận được quyền thông báo. Bấm Bật lại rồi chọn Cho phép')
  const key = await rpc('push_public_key')
  if (!key) throw new Error('Shop chưa bật tính năng thông báo')
  const r = await reg()
  await navigator.serviceWorker.ready
  let sub = await r.pushManager.getSubscription()
  // Khóa máy chủ đổi -> đăng ký lại
  if (sub && sub.options?.applicationServerKey) {
    const cur = new Uint8Array(sub.options.applicationServerKey), want = b64ToBytes(key)
    if (cur.length !== want.length || cur.some((b, i) => b !== want[i])) { await sub.unsubscribe().catch(() => {}); sub = null }
  }
  if (!sub) sub = await r.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: b64ToBytes(key) })
  if (S.session) await save(sub)          // chưa đăng nhập: đăng nhập xong syncPush() sẽ gắn máy này vào tài khoản
  return true
}

export async function disablePush() {
  const r = await navigator.serviceWorker.getRegistration('./')
  const sub = await r?.pushManager.getSubscription()
  if (sub) { await rpc('push_unsubscribe', { p_endpoint: sub.endpoint }).catch(() => {}); await sub.unsubscribe().catch(() => {}) }
}

/** Mở trang (đã đăng nhập): máy đã cho phép thì gửi lại đăng ký để luôn gắn đúng tài khoản */
export async function syncPush() {
  try {
    if (!supported() || Notification.permission !== 'granted' || !S.session) return
    const r = await navigator.serviceWorker.getRegistration('./')
    const sub = await r?.pushManager.getSubscription()
    if (sub) await save(sub); else await enablePush()
  } catch { /* bỏ qua */ }
}

async function status() {
  if (!supported()) return needInstall() ? 'install' : 'none'
  if (Notification.permission === 'denied') return 'denied'
  const r = await navigator.serviceWorker.getRegistration('./')
  const sub = await r?.pushManager.getSubscription()
  return sub && Notification.permission === 'granted' ? 'on' : 'off'
}

/**
 * Thẻ "Nhận thông báo". chat = đặt trong khung Hỏi shop. compact = trang chủ (ẩn khi đã bật / khách bấm ẩn); đầy đủ = trang Thành viên (có nút tắt).
 */
export function PushCard({ compact, chat }) {
  const HIDE = chat ? 'bs-khach-push-hide-chat' : 'bs-khach-push-hide'
  const [st, setSt] = useState(null)
  const [busy, setBusy] = useState(false)
  const [dlg, setDlg] = useState(false)
  const [hidden, setHidden] = useState(() => { try { return compact && localStorage.getItem(HIDE) === '1' } catch { return false } })
  useEffect(() => { status().then(setSt).catch(() => setSt('none')) }, [])
  if (!st || st === 'none' || hidden) return null
  if (compact && st === 'on') return null
  const hide = () => { try { localStorage.setItem(HIDE, '1') } catch { /* bỏ qua */ } setHidden(true) }
  const on = async () => {
    if (!S.session) return toast('Hãy đăng nhập app khách trước khi bật thông báo')
    setBusy(true)
    try { await enablePush(); setSt('on'); toast('Đã bật thông báo 🔔') } catch (e) { toast(friendly(e)); setSt(await status().catch(() => 'off')) }
    setBusy(false)
  }
  const off = async () => { setBusy(true); await disablePush().catch(() => {}); setSt('off'); setBusy(false); toast('Đã tắt thông báo') }

  const title = chat ? 'Báo khi shop trả lời' : 'Nhận thông báo ưu đãi, quà tặng'
  const box = 'card row'
  const style = 'gap:12px;border-color:var(--tint-line);background:var(--tint)'
  const x = compact && html`<button type="button" class="iconbtn" aria-label="Ẩn" style="width:32px;height:32px;color:var(--muted)" onClick=${hide}>✕</button>`
  if (st === 'on') {
    return html`<div class=${box} style="gap:12px">
      <div style="font-size:26px">🔔</div>
      <div class="grow"><div class="bold">Đang nhận thông báo</div><div class="small muted">Ưu đãi, quà tặng, tin từ shop hiện ngay trên điện thoại</div></div>
      <button type="button" class="btn out sm" disabled=${busy} onClick=${off}>Tắt</button>
    </div>`
  }
  if (st === 'denied') {
    if (compact) return null
    return html`<div class=${box} style="gap:12px">
      <div style="font-size:26px">🔕</div>
      <div class="grow"><div class="bold">Thông báo đang bị chặn</div>
        <div class="small muted">${env.ios ? 'Vào Cài đặt > Thông báo > Mỹ Phẩm Loan Phương, bật Cho phép thông báo.' : 'Bấm biểu tượng ổ khóa / ⋮ > Cài đặt trang web > Thông báo > Cho phép, rồi mở lại trang.'}</div></div>
    </div>`
  }
  if (st === 'install') {
    return html`<div class=${box} style=${style}>
      <div style="font-size:26px">🔔</div>
      <div class="grow"><div class="bold">${title}</div>
        <div class="small muted">Trên iPhone: thêm Mỹ Phẩm Loan Phương ra màn hình chính, mở từ biểu tượng rồi bấm Bật thông báo</div></div>
      <button type="button" class="btn sm" onClick=${() => setDlg(true)}>Xem cách</button>${x}
      ${dlg && html`<${InstallDialog} onClose=${() => setDlg(false)} />`}
    </div>`
  }
  return html`<div class=${box} style=${style}>
    <div style="font-size:26px">🔔</div>
    <div class="grow"><div class="bold">${title}</div><div class="small muted">${chat ? 'Không cần mở trang để chờ tin' : 'Shop gửi khuyến mãi, quà sinh nhật là hiện ngay trên điện thoại'}</div></div>
    <button type="button" class="btn sm" disabled=${busy} onClick=${on}>${busy ? '...' : 'Bật'}</button>${x}
  </div>`
}
