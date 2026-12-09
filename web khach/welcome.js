// Màn chào khi khách quét mã QR cài app (đường dẫn có ?cai=1): giống trang đăng nhập, thêm khung "Cài đặt app".
// Bấm "Cài đặt":
//   - Android (Chrome, Edge, Samsung Internet): hiện bảng cài của điện thoại, cài xong tự xin quyền thông báo.
//   - iPhone: Apple không cho trang tự cài -> hướng dẫn "Thêm vào MH chính"; mở app từ biểu tượng lần đầu sẽ hỏi bật thông báo.
//   - Mở trong Zalo / Facebook: hướng dẫn mở bằng trình duyệt.
// Lần đầu mở từ biểu tượng trên màn hình chính mà chưa bật thông báo: hiện tấm mời bật (iPhone chỉ bật được lúc này).
import { html, useState, S, sb, emit, useStore, toast, friendly, Dialog } from './core.js'
import { env, installNow, useInstall, InstallSteps } from './install.js'
import { enablePush, pushSupported, syncPush } from './push.js'
import { Login } from './member.js'
import { watchChatUnread } from './chat.js'

const ASKED = 'bs-khach-push-asked'
const get = (k) => { try { return localStorage.getItem(k) } catch { return null } }
const put = (k, v) => { try { localStorage.setItem(k, v) } catch { /* bỏ qua */ } }
const perm = () => ('Notification' in window ? Notification.permission : 'unsupported')

export function Welcome() {
  const [mode, setMode] = useState(() => {
    const qr = new URLSearchParams(location.search).has('cai')
    if (qr) history.replaceState(null, '', location.pathname + location.hash)
    if (qr && !env.standalone()) return 'welcome'
    if (env.standalone() && pushSupported() && perm() === 'default' && get(ASKED) !== '1') return 'notify'
    return null
  })
  if (mode === 'welcome') return html`<${WelcomeScreen} onClose=${() => setMode(null)} />`
  if (mode === 'notify') return html`<${NotifySheet} onClose=${() => { put(ASKED, '1'); setMode(null) }} />`
  return null
}

function WelcomeScreen({ onClose }) {
  const st = useStore()
  const prompt = useInstall()
  const [installed, setInstalled] = useState(false)
  const [push, setPush] = useState(perm)
  const [busy, setBusy] = useState(false)
  const [guide, setGuide] = useState(false)
  const pushOk = push === 'granted'
  const canPush = pushSupported()

  async function turnOnPush() {
    if (!pushSupported()) return
    try { await enablePush(); put(ASKED, '1'); setPush('granted'); toast('Đã bật thông báo') }
    catch (e) { setPush(perm()); if (perm() === 'denied') toast(friendly(e)) }
  }
  function install() {
    if (busy) return
    // Không tự cài được (iPhone, Zalo/Facebook, trình duyệt không hỗ trợ): hướng dẫn; Android vẫn xin thông báo ngay trong lần bấm này
    if (env.ios || env.inApp || !prompt) {
      if (!env.ios && !env.inApp) turnOnPush()
      setGuide(true)
      return
    }
    setBusy(true)
    installNow(async (outcome) => {
      if (outcome === 'accepted') { setInstalled(true); await turnOnPush() }
      setBusy(false)
    })
  }

  const box = html`<div class="wl-box">
    <div class="row" style="gap:12px">
      <img src="apple-touch-icon.png" alt="" width="48" height="48" style="border-radius:12px;flex:none" />
      <div class="grow" style="text-align:left"><div class="bold">Cài app ${st.store.name || 'Mỹ Phẩm Loan Phương'}</div>
        <div class="xs muted">Mở nhanh từ màn hình chính, nhận thông báo ưu đãi, quà tặng và tin nhắn của shop</div></div>
    </div>
    <div class="wl-steps">
      <span class=${'wl-step' + (installed ? ' ok' : '')}><b>${installed ? '✓' : '1'}</b>Cài ra màn hình chính</span>
      ${canPush || env.ios ? html`<span class=${'wl-step' + (pushOk ? ' ok' : '')}><b>${pushOk ? '✓' : '2'}</b>Bật thông báo</span>` : ''}
    </div>
    ${!installed ? html`<button type="button" class="btn block wl-btn" disabled=${busy} onClick=${install}>${busy ? html`<span class="spin sm"></span>` : '📲 Cài đặt'}</button>`
      : canPush && !pushOk ? html`<button type="button" class="btn block wl-btn" onClick=${turnOnPush}>🔔 Bật thông báo</button>`
      : html`<div class="wl-done">🎉 Xong! Lần sau chạm biểu tượng trên màn hình chính để mở.</div>`}
    ${env.ios && !installed && html`<div class="xs muted">iPhone: thêm ra màn hình chính rồi mở từ biểu tượng, app sẽ hỏi bật thông báo.</div>`}
  </div>`

  const done = async () => {
    S.session = (await sb.auth.getSession()).data?.session || S.session
    syncPush(); watchChatUnread(); emit()
  }

  return html`<div class="welcome">
    <div class="shell">
      ${st.session ? html`<div class="login">
          <div class="col center" style="gap:10px">
            <span class="logo-full logo-fx"><img src="logo.webp" alt="" /><phao-hoa></phao-hoa></span>
            <div class="muted">Bạn đã đăng nhập. Cài app để mở nhanh và nhận thông báo nhé.</div>
          </div>
          ${box}
          <button type="button" class="btn out block" style="height:50px" onClick=${onClose}>Vào trang chủ</button>
        </div>`
        : html`<${Login} extra=${box} onDone=${done} />`}
      <div class="center" style="padding:0 20px 28px"><button type="button" class="link" onClick=${onClose}>${st.session ? 'Để sau' : 'Xem sản phẩm, chưa cần đăng nhập'}</button></div>
    </div>
    ${guide && html`<${Dialog} title="Thêm vào màn hình chính" onClose=${() => setGuide(false)}
        actions=${[html`<button type="button" onClick=${() => { setGuide(false); setInstalled(env.standalone()) }}>Đã hiểu</button>`]}>
      <${InstallSteps} onDone=${() => { setGuide(false); setInstalled(true); turnOnPush() }} />
      ${env.ios && !env.inApp && html`<div class="small muted" style="margin-top:12px">Thêm xong, mở app từ biểu tượng trên màn hình chính, app sẽ hỏi bật thông báo. Bấm <b>Cho phép</b> là xong.</div>`}
    <//>`}
  </div>`
}

/** Lần đầu mở từ màn hình chính: mời bật thông báo (một lần bấm) */
function NotifySheet({ onClose }) {
  const st = useStore()
  const [busy, setBusy] = useState(false)
  const on = async () => {
    setBusy(true)
    try { await enablePush(); toast('Đã bật thông báo 🎉'); onClose() }
    catch (e) { toast(friendly(e)); if (perm() !== 'default') onClose() }
    finally { setBusy(false) }
  }
  return html`<div class="overlay install-sheet" onClick=${onClose}>
    <div class="sheet" onClick=${(e) => e.stopPropagation()}>
      <div style="font-size:46px;line-height:1">🔔</div>
      <div class="bold" style="font-size:20px">Bật thông báo từ ${st.store.name || 'Mỹ Phẩm Loan Phương'}</div>
      <div class="muted">Nhận ngay tin ưu đãi, quà sinh nhật, hàng về và tin nhắn shop trả lời. Bạn tắt lại được bất cứ lúc nào.</div>
      <button type="button" class="btn block" style="height:54px;font-size:17px" disabled=${busy} onClick=${on}>${busy ? html`<span class="spin sm"></span>` : 'Bật thông báo'}</button>
      <button type="button" class="link" style="padding:10px" onClick=${onClose}>Để sau</button>
    </div>
  </div>`
}
