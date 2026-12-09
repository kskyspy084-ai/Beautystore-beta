// Thêm trang khách ra màn hình chính điện thoại (giống một app): Android bấm 1 nút, iPhone hướng dẫn 3 bước
import { html, useState, useEffect, toast, Dialog } from './core.js'

let deferred = null                      // sự kiện cài đặt của Chrome / Edge / Samsung Internet (Android)
const subs = new Set()
window.addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); deferred = e; subs.forEach((f) => f()) })
window.addEventListener('appinstalled', () => { deferred = null; try { localStorage.setItem('bs-khach-installed', '1') } catch { /* bỏ qua */ } subs.forEach((f) => f()) })
// Đăng ký service worker (cần để Android cho phép cài như app)
if ('serviceWorker' in navigator) window.addEventListener('load', () => navigator.serviceWorker.register('./sw.js').catch(() => {}))

// Web vừa có bản mới (xem sw.js): vừa mở mà chưa bấm gì thì tự tải lại, đang dùng dở thì chỉ báo
let touched = false
for (const ev of ['pointerdown', 'keydown']) window.addEventListener(ev, () => { touched = true }, { once: true, capture: true, passive: true })
navigator.serviceWorker?.addEventListener('message', (e) => {
  if (e.data?.type !== 'ban-moi') return
  let last = 0
  try { last = Number(sessionStorage.getItem('lp_tai_lai')) || 0 } catch { /* bỏ qua */ }
  if (!touched && performance.now() < 20000 && Date.now() - last > 60000) {      // không tự tải lại liên tục
    try { sessionStorage.setItem('lp_tai_lai', String(Date.now())) } catch { return }
    location.reload()
  }
  else toast('Web có bản mới. Đóng rồi mở lại khi rảnh để cập nhật.')
})

const ua = navigator.userAgent
export const env = {
  standalone: () => window.matchMedia?.('(display-mode: standalone)').matches || navigator.standalone === true,
  ios: /iPhone|iPad|iPod/i.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1),
  android: /Android/i.test(ua),
  inApp: /Zalo|FBAN|FBAV|FB_IAB|Instagram|Line\/|TikTok|musical_ly/i.test(ua),
  iosOther: /CriOS|FxiOS|EdgiOS/i.test(ua)
}
env.mobile = env.ios || env.android

export function useInstall() {
  const [, set] = useState(0)
  useEffect(() => { const f = () => set((x) => x + 1); subs.add(f); return () => subs.delete(f) }, [])
  return deferred
}

/** Có nên mời khách thêm ra màn hình chính không (điện thoại, chưa mở dạng app, chưa tắt lời mời) */
export function shouldOffer() {
  if (env.standalone() || !env.mobile) return false
  try { if (localStorage.getItem('bs-khach-install-hide') === '1') return false } catch { /* bỏ qua */ }
  return true
}

const ShareIcon = () => html`<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="#0a84ff" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" style="vertical-align:-4px">
  <path d="M12 3v12M8 7l4-4 4 4" /><path d="M6 11H5a1 1 0 0 0-1 1v8a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-8a1 1 0 0 0-1-1h-1" /></svg>`
const Step = ({ n, children }) => html`<div class="row" style="align-items:flex-start;gap:10px">
  <span style="flex:none;width:26px;height:26px;border-radius:50%;background:var(--accent-soft);color:var(--accent);font-weight:800;display:flex;align-items:center;justify-content:center">${n}</span>
  <div style="padding-top:3px;line-height:1.45">${children}</div></div>`

/** Nội dung hướng dẫn theo loại điện thoại / trình duyệt */
export function InstallSteps({ onDone }) {
  const prompt = useInstall()
  const url = location.origin + location.pathname
  const copy = async () => { try { await navigator.clipboard.writeText(url); toast('Đã chép đường dẫn') } catch { toast(url) } }
  if (env.standalone()) return html`<div>Bạn đang mở Mỹ Phẩm Loan Phương từ màn hình chính rồi 🎉</div>`
  if (prompt) {
    return html`<div class="col" style="gap:12px">
      <div>Bấm nút dưới đây, rồi chọn <b>Cài đặt</b> (hoặc <b>Thêm</b>).</div>
      <button type="button" class="btn block" onClick=${async () => { prompt.prompt(); const r = await prompt.userChoice.catch(() => null); deferred = null; if (r?.outcome === 'accepted') { toast('Đã thêm Mỹ Phẩm Loan Phương ra màn hình chính'); onDone?.() } }}>
        📲 Thêm vào màn hình chính</button>
    </div>`
  }
  if (env.inApp) {
    return html`<div class="col" style="gap:12px">
      <div>Bạn đang mở trong Zalo / Facebook nên chưa thêm được. Hãy mở bằng trình duyệt ${env.ios ? 'Safari' : 'Chrome'}:</div>
      <${Step} n="1">Bấm nút <b>•••</b> (hoặc <b>⋮</b>) ở góc trên bên phải<//>
      <${Step} n="2">Chọn <b>Mở bằng trình duyệt</b>${env.ios ? ' / Mở trong Safari' : ''}<//>
      <${Step} n="3">Trang mở ra sẽ hướng dẫn tiếp để thêm ra màn hình chính<//>
      <button type="button" class="btn out block" onClick=${copy}>Chép đường dẫn trang</button>
    </div>`
  }
  if (env.ios) {
    return html`<div class="col" style="gap:12px">
      ${env.iosOther && html`<div class="small muted">Nên dùng Safari để thêm dễ nhất. Với Chrome trên iPhone, nút Chia sẻ nằm ở thanh địa chỉ phía trên.</div>`}
      <${Step} n="1">Bấm nút <b>Chia sẻ</b> <${ShareIcon} /> ${env.iosOther ? 'ở thanh địa chỉ' : 'ở thanh dưới cùng của Safari (iPad: góc trên)'}<//>
      <${Step} n="2">Kéo xuống, chọn <b>Thêm vào MH chính</b> (Add to Home Screen)<//>
      <${Step} n="3">Bấm <b>Thêm</b> ở góc trên bên phải. Biểu tượng trái tim Mỹ Phẩm Loan Phương sẽ hiện trên màn hình<//>
    </div>`
  }
  return html`<div class="col" style="gap:12px">
    <${Step} n="1">Bấm nút <b>⋮</b> ở góc trên bên phải trình duyệt Chrome<//>
    <${Step} n="2">Chọn <b>Thêm vào màn hình chính</b> hoặc <b>Cài đặt ứng dụng</b><//>
    <${Step} n="3">Bấm <b>Thêm</b> / <b>Cài đặt</b>. Biểu tượng Mỹ Phẩm Loan Phương sẽ hiện trên màn hình<//>
  </div>`
}

/** Android: mở ngay bảng "Cài đặt" của điện thoại (khách chỉ bấm Cài đặt). Trả về false nếu máy không hỗ trợ */
export function installNow(onDone) {
  const p = deferred
  if (!p) return false
  p.prompt()
  p.userChoice.then((r) => {
    deferred = null; subs.forEach((f) => f())
    if (r?.outcome === 'accepted') { toast('Đã cài Mỹ Phẩm Loan Phương ra màn hình chính'); try { localStorage.setItem('bs-khach-install-hide', '1') } catch { /* bỏ qua */ } }
    onDone?.(r?.outcome)
  }).catch(() => onDone?.())
  return true
}

/** Hộp hướng dẫn (iPhone / trình duyệt không có nút cài) */
export function InstallDialog({ onClose }) {
  return html`<${Dialog} title="Thêm Mỹ Phẩm Loan Phương ra màn hình chính" onClose=${onClose} actions=${[html`<button type="button" onClick=${onClose}>Để sau</button>`]}>
    <div class="small muted">Lần sau chỉ cần chạm biểu tượng trên điện thoại để xem điểm, ưu đãi, đổi quà, giữ hàng - như dùng app.</div>
    <${InstallSteps} onDone=${onClose} />
  <//>`
}

/** Android: tấm mời cài phủ màn hình - chạm bất kỳ đâu (trừ "Để sau") là hiện bảng Cài đặt của điện thoại */
function AndroidSheet({ onClose }) {
  const go = (e) => { e.stopPropagation(); if (!installNow(() => onClose())) onClose() }
  return html`<div class="overlay install-sheet" onClick=${go}>
    <div class="sheet" onClick=${go}>
      <img src="icon-192.png" alt="" width="84" height="84" style="border-radius:20px;margin:0 auto" />
      <div class="bold" style="font-size:21px">Cài Mỹ Phẩm Loan Phương vào điện thoại</div>
      <div class="muted">Biểu tượng sẽ nằm trên màn hình chính - chạm là mở, xem điểm, ưu đãi, đổi quà như dùng app.</div>
      <button type="button" class="btn block" style="height:56px;font-size:18px" onClick=${go}>📲 Cài đặt</button>
      <button type="button" class="link" style="padding:10px" onClick=${(e) => { e.stopPropagation(); onClose() }}>Để sau</button>
    </div>
  </div>`
}

/** iPhone (Safari): Apple không cho trang tự cài, chỉ ra đúng nút cần bấm bằng mũi tên */
function IosSheet({ onClose }) {
  return html`<div class="overlay install-sheet" onClick=${onClose}>
    <div class="sheet" style=${env.iosOther ? '' : 'padding-bottom:64px'} onClick=${(e) => e.stopPropagation()}>
      <div class="row" style="gap:12px;text-align:left">
        <img src="apple-touch-icon.png" alt="" width="56" height="56" style="border-radius:14px;flex:none" />
        <div><div class="bold" style="font-size:18px">Thêm Mỹ Phẩm Loan Phương vào iPhone</div><div class="small muted">Chỉ vài lần chạm, không cần tải app</div></div>
      </div>
      <div style="text-align:left"><${InstallSteps} /></div>
      <button type="button" class="link" style="padding:8px" onClick=${onClose}>Để sau</button>
    </div>
    ${!env.iosOther && html`<div class="ios-arrow">⬇</div>`}
  </div>`
}

/** Thẻ mời nhỏ (trang đăng nhập / trang chủ) - Android bấm "Cài đặt" là hiện bảng cài ngay */
export function InstallCard() {
  const prompt = useInstall()
  const [show, setShow] = useState(shouldOffer())
  const [open, setOpen] = useState(false)
  if (!show) return null
  const hide = () => { try { localStorage.setItem('bs-khach-install-hide', '1') } catch { /* bỏ qua */ } setShow(false) }
  return html`<div class="card row slim-card" style="gap:12px;border-color:var(--tint-line);background:var(--tint)">
    <img src="apple-touch-icon.png" alt="" width="40" height="40" style="border-radius:10px;flex:none" />
    <div class="grow"><div class="bold">Cài app lên điện thoại</div><div class="xs muted">Mở nhanh như app, không cần tải</div></div>
    <button type="button" class="btn sm" onClick=${() => { if (!installNow((o) => o === 'accepted' && setShow(false))) setOpen(true) }}>${prompt ? 'Cài đặt' : 'Thêm'}</button>
    <button type="button" class="iconbtn" aria-label="Ẩn" style="width:32px;height:32px;color:var(--muted)" onClick=${hide}>✕</button>
    ${open && html`<${InstallDialog} onClose=${() => setOpen(false)} />`}
  </div>`
}

/**
 * Mở từ mã QR (?cai=1): Android có bảng cài -> tấm "Cài đặt" (1 lần bấm); iPhone Safari -> mũi tên chỉ nút Chia sẻ;
 * Zalo / Facebook / trình duyệt khác -> hướng dẫn. Bỏ tham số khỏi đường dẫn để mở lại không hiện nữa.
 */
export function InstallFlow() {
  const [mode, setMode] = useState(null)       // null | 'android' | 'ios' | 'steps'
  useInstall()
  useEffect(() => {
    const qr = new URLSearchParams(location.search).has('cai')
    if (qr) history.replaceState(null, '', location.pathname + location.hash)
    if (!qr || !env.mobile || env.standalone()) return
    if (env.ios && !env.inApp) { setMode('ios'); return }
    if (deferred) { setMode('android'); return }
    if (env.inApp || !env.android) { setMode('steps'); return }
    // Chrome báo "có thể cài" sau khi tải trang một chút: chờ tối đa 3 giây
    const t = setTimeout(() => setMode((m) => m || (deferred ? 'android' : 'steps')), 3000)
    const f = () => { if (deferred) { clearTimeout(t); setMode((m) => m || 'android') } }
    subs.add(f)
    return () => { clearTimeout(t); subs.delete(f) }
  }, [])
  const close = () => setMode('done')
  if (mode === 'android') return html`<${AndroidSheet} onClose=${close} />`
  if (mode === 'ios') return html`<${IosSheet} onClose=${close} />`
  if (mode === 'steps') return html`<${InstallDialog} onClose=${close} />`
  return null
}
