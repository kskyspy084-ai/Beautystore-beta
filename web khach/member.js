// Đăng nhập, Thành viên, Xác minh, Đổi quà, Phiếu quà, Lịch sử mua hàng, Giỏ giữ hàng, Đơn giữ hàng
import {
  html, useState, useEffect, sb, q, rpc, S, emit, useStore, go, back, useLoad, Loaded, toast, Icon, Header, HoldButton, Art, Price, TierChip, Tag,
  Loading, Empty, ErrorBox, Qr, Dialog, BirthdayInput, vnd, num, fmtDate, fmtDateTime, mult, shortMoney, normalizePhone, emailOf, friendly,
  parseBirthday, formatBirthday, isBirthdayToday, GENDERS, genderLabel, accountPoints, accountName, refreshAccount, logout,
  THEMES, getTheme, setTheme, is3d, set3d
} from './core.js'

/** Chọn giao diện web (lưu trên máy khách) */
function ThemePicker() {
  useStore()                      // giao diện shop chọn tải về sau: vẽ lại cho đúng
  const [, tick] = useState(0)
  const cur = getTheme(), co3d = is3d()
  const name = (THEMES.find((t) => t[0] === cur) || [])[1] || ''
  return html`<div class="card theme-card">
    <div class="grow"><div class="bold">Giao diện</div><div class="small muted">${name}</div></div>
    ${THEMES.length > 1 && html`<div class="themes" role="radiogroup" aria-label="Giao diện">
      ${THEMES.map(([k, label]) => html`<button key=${k} type="button" role="radio" aria-checked=${cur === k} aria-label=${label} title=${label} class=${'theme-opt' + (cur === k ? ' on' : '')}
        onClick=${() => { setTheme(k); tick((n) => n + 1) }}>
        <span class=${'theme-sw sw-' + k}><i></i><b></b></span></button>`)}
    </div>`}
    <label class="row bat-3d"><span class="grow"><span class="bold">Cửa hàng 3D</span><span class="small muted">Dạo trong cửa hàng 3D, sơn theo giao diện đang chọn</span></span>
      <input type="checkbox" role="switch" class="cong-tac" checked=${co3d} onChange=${(e) => { set3d(e.target.checked); tick((n) => n + 1) }} /></label>
  </div>`
}
import { loadGifts, MemberCard, Suggest } from './shop.js'
import { CheckinCard } from './engage.js'
import { InstallCard, InstallDialog, env, installNow } from './install.js'
import { PushCard } from './push.js'
import { startTour } from './tour.js'

// ===================== ĐĂNG NHẬP / ĐĂNG KÝ =====================
export function Login({ onDone, extra }) {
  const st = useStore()
  const [register, setRegister] = useState(false)
  const [phone, setPhone] = useState('')
  const [name, setName] = useState('')
  const [pw, setPw] = useState('')
  const [pw2, setPw2] = useState('')
  const [bday, setBday] = useState('')
  const [gender, setGender] = useState('')
  const [show, setShow] = useState(false)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState(null)

  async function submit(e) {
    e.preventDefault()
    const p = normalizePhone(phone)
    const bd = parseBirthday(bday)
    const er = p.length < 10 || p.length > 11 ? 'Số điện thoại không hợp lệ'
      : register && !name.trim() ? 'Vui lòng nhập họ tên'
      : pw.length < 6 ? 'Mật khẩu cần tối thiểu 6 ký tự'
      : register && pw !== pw2 ? 'Mật khẩu nhập lại không khớp'
      : register && bd == null ? 'Ngày sinh không hợp lệ (VD: 14/03/1995 hoặc 14/03)' : null
    setErr(er)
    if (er) return
    setBusy(true)
    try {
      if (register) {
        const { data, error } = await sb.auth.signUp({ email: emailOf(p), password: pw,
          options: { data: { kind: 'customer', phone: p, full_name: name.trim(), birthday: bd || '', gender } } })
        if (error) throw error
        if (!data.session) throw new Error('Đã đăng ký nhưng máy chủ đang bật xác nhận email. Hãy báo shop tắt "Confirm email".')
      } else {
        const { error } = await sb.auth.signInWithPassword({ email: emailOf(p), password: pw })
        if (error) throw error
      }
      await refreshAccount()          // kiểm tra đúng là tài khoản khách hàng
      onDone()
    } catch (e) {
      const m = friendly(e)
      if (/khách hàng/.test(m)) { await sb.auth.signOut().catch(() => {}); setErr('Đây là tài khoản nhân viên. Hãy dùng trang quản lý.') } else setErr(m)
    } finally { setBusy(false) }
  }

  return html`<form class="login" onSubmit=${submit}>
    <div class="col center" style="gap:10px">
      <span class="logo-full logo-fx"><img src="logo.webp" alt="" /><phao-hoa></phao-hoa></span>
      <h1 class="sr-only">${st.store.name || 'Mỹ Phẩm Loan Phương'}</h1>
      <div class="muted">${register ? 'Tạo tài khoản thành viên bằng số điện thoại bạn dùng khi mua hàng tại shop'
        : 'Đăng nhập bằng số điện thoại bạn dùng khi mua hàng tại shop để xem điểm và đổi quà'}</div>
    </div>
    ${extra}
    ${register && html`<label class="field"><span>Họ tên</span><input class="input" autocomplete="name" value=${name} onInput=${(e) => setName(e.target.value)} /></label>`}
    <label class="field"><span>Số điện thoại</span><input class="input" type="tel" inputmode="tel" autocomplete="tel" value=${phone}
      onInput=${(e) => { const v = e.target.value.replace(/[^\d +]/g, '').slice(0, 15); e.target.value = v; setPhone(v) }} /></label>
    <label class="field"><span>Mật khẩu</span><div class="pw">
      <input class="input" type=${show ? 'text' : 'password'} autocomplete=${register ? 'new-password' : 'current-password'} value=${pw} onInput=${(e) => setPw(e.target.value)} />
      <button type="button" class="iconbtn" aria-label="Hiện mật khẩu" onClick=${() => setShow(!show)}><${Icon} n=${show ? 'eyeoff' : 'eye'} /></button>
    </div></label>
    ${register && html`
      <label class="field"><span>Ngày sinh (không bắt buộc)</span><${BirthdayInput} value=${bday} onChange=${setBday} />
        <span class="xs muted" style="font-weight:400">Để shop gửi ưu đãi sinh nhật cho bạn</span></label>
      <div class="chips">${GENDERS.map(([c, l]) => html`<button type="button" key=${c} class=${'chip soft' + (gender === c ? ' on' : '')} onClick=${() => setGender(gender === c ? '' : c)}>${l}</button>`)}</div>
      <label class="field"><span>Nhập lại mật khẩu</span><input class="input" type="password" autocomplete="new-password" value=${pw2} onInput=${(e) => setPw2(e.target.value)} /></label>`}
    ${err && html`<div class="err-text">${err}</div>`}
    <button class="btn block" style="height:52px" disabled=${busy}>${busy ? html`<span class="spin sm"></span>` : register ? 'Đăng ký' : 'Đăng nhập'}</button>
    <button type="button" class="link" style="align-self:center;padding:8px" onClick=${() => { setRegister(!register); setErr(null) }}>
      ${register ? 'Đã có tài khoản? Đăng nhập' : 'Chưa có tài khoản? Đăng ký'}</button>
    <div class="small muted center">Quên mật khẩu? Liên hệ shop để được hỗ trợ đặt lại.</div>
    ${!extra && html`<${InstallCard} />`}
  </form>`
}

// ===================== THÀNH VIÊN =====================
function MenuRow({ icon, label, danger, onClick }) {
  return html`<button class="menu-row" style=${danger ? 'color:var(--bad)' : ''} onClick=${onClick}>
    <${Icon} n=${icon} /><span class="grow">${label}</span><span class="chev"><${Icon} n="chev" /></span></button>`
}

/** Thẻ nhắc xác minh tài khoản tại shop */
export function VerifyPrompt({ a }) {
  return html`<div class="dark col" style="gap:8px">
    <div class="bold" style="font-size:17px">Xin chào ${a.full_name || ''}</div>
    <div class="sub">Tài khoản chưa được xác minh. Lần tới mua hàng, đưa mã xác minh cho nhân viên quét để gắn tài khoản với hồ sơ của bạn tại shop (số ${a.phone || ''}).</div>
    <div><button class="btn light sm" style="height:42px" onClick=${() => go('verify')}><${Icon} n="qr" /> Mở mã xác minh</button></div>
  </div>`
}

function TierJourney({ a, tiers }) {
  if (!tiers.length) return null
  return html`<div class="card">
    <div class="row"><span class="bold grow">Hành trình hạng</span><span class="small muted">Chi tiêu ${vnd(a.spend)}</span></div>
    <div class="journey" style="margin-top:12px">${tiers.map((t) => {
      const reached = (a.spend || 0) >= t.min_spend
      const cur = t.name === a.tier?.name
      return html`<div key=${t.name}>
        <span class=${'dot' + (reached ? ' on' : '') + (cur ? ' cur' : '')}></span>
        <span style=${{ fontWeight: cur ? 700 : 500, color: reached ? 'var(--ink)' : 'var(--muted)' }}>${t.name}</span>
        <span class="muted">${shortMoney(t.min_spend)}</span>
      </div>`
    })}</div>
    ${a.next_tier && html`<div class="small muted center" style="margin-top:10px">Mua thêm ${vnd(a.to_next)} để lên ${a.next_tier.name} (x${mult(a.next_tier.multiplier)} điểm)</div>`}
  </div>`
}

export function Member() {
  const st = useStore()
  const a = st.account
  const tiers = useLoad(() => q(sb.from('v_tiers').select('*').order('min_spend')))
  const hist = useLoad(() => (a?.linked ? rpc('my_points_history', { p_limit: 20 }) : []), [a?.linked, accountPoints(a)])
  const [dlg, setDlg] = useState(null)      // 'pw' | 'profile' | 'logout'
  const [showHist, setShowHist] = useState(false)      // Lịch sử điểm: mặc định thu gọn, bấm mới hiện
  useEffect(() => { refreshAccount().catch((e) => toast(friendly(e))) }, [])

  return html`<div>
    <${Header} title="Thành viên"><button class="iconbtn" aria-label="Tải lại" onClick=${() => { refreshAccount().catch(() => {}); hist.reload(); tiers.reload() }}><${Icon} n="refresh" /></button><//>
    <div class="page" style="padding-top:4px;gap:14px">
      ${!a ? html`<${Loading} />` : !a.linked ? html`<${VerifyPrompt} a=${a} />` : html`
        <div class="col" style="gap:14px">
          <${MemberCard} a=${a} />
          ${isBirthdayToday(a.birthday) && html`<div class="bold" style="color:var(--accent)">🎂 Chúc mừng sinh nhật!</div>`}
          <div class="row" style="gap:10px">
            <button class="btn grow" onClick=${() => go('gifts')}><${Icon} n="gift" /> Đổi quà</button>
            <button class="btn grow" onClick=${() => go('voucher-shop')}><${Icon} n="ticket" /> Đổi voucher</button>
          </div>
          <${TierJourney} a=${a} tiers=${tiers.data || []} />
          <${CheckinCard} />
          <${PushCard} />
          <div class="card" style="padding:4px 14px">
            <${MenuRow} icon="ticket" label="Quà của tôi" onClick=${() => go('vouchers')} />
            <div class="divider"></div>
            <${MenuRow} icon="receipt" label="Lịch sử mua hàng" onClick=${() => go('orders')} />
            <div class="divider"></div>
            <${MenuRow} icon="star" label="Đánh giá sản phẩm đã mua" onClick=${() => go('reviews')} />
          </div>
          <div class="card" style="padding:0">
            <button class=${'menu-row hist-head' + (showHist ? ' open' : '')} onClick=${() => setShowHist((v) => !v)}>
              <${Icon} n="coin" /><span class="grow">Lịch sử tích điểm</span><span class="chev"><${Icon} n="chev" /></span></button>
            ${showHist && html`<div style="padding:2px 14px 8px"><${Loaded} st=${hist} empty="Chưa có giao dịch điểm">${(l) => l.map((tx, i) => html`
              <div key=${tx.id} class="row" style=${'padding:10px 0' + (i ? ';border-top:1px solid var(--line)' : '')}>
                <div class="grow"><div class="bold">${txLabel(tx.type)}</div><div class="small muted clamp2">${tx.note || ''} · ${fmtDate(tx.created_at)}</div></div>
                <span class="bold" style=${{ color: tx.points >= 0 ? 'var(--ok)' : 'var(--bad)' }}>${tx.points >= 0 ? '+' : ''}${num(tx.points)}</span>
              </div>`)}<//></div>`}
          </div>
        </div>`}
      ${a && html`<div class="card row">
        <div class="grow"><div class="bold">Thông tin cá nhân</div>
          <div class="small muted">${formatBirthday(a.birthday) ? 'Sinh nhật ' + formatBirthday(a.birthday) : 'Chưa có ngày sinh'} • ${genderLabel(a.gender) || 'Chưa có giới tính'}</div></div>
        <button class="link" onClick=${() => setDlg('profile')}>Cập nhật</button>
      </div>`}
      <${ThemePicker} />
      <div class="card" style="padding:4px 14px">
        <${MenuRow} icon="heart" label="Sản phẩm yêu thích" onClick=${() => go('favorites')} />
        <div class="divider"></div>
        <${MenuRow} icon="bag" label="Đơn giữ hàng của tôi" onClick=${() => go('reservations')} />
        <div class="divider"></div>
        <${MenuRow} icon="help" label="Xem hướng dẫn sử dụng" onClick=${startTour} />
        <div class="divider"></div>
        ${env.mobile && !env.standalone() && html`<${MenuRow} icon="heart" label="Cài vào màn hình chính" onClick=${() => { if (!installNow()) setDlg('install') }} /><div class="divider"></div>`}
        <${MenuRow} icon="lock" label="Đổi mật khẩu" onClick=${() => setDlg('pw')} />
        <div class="divider"></div>
        <${MenuRow} icon="logout" label="Đăng xuất" danger onClick=${() => setDlg('logout')} />
      </div>
    </div>
    ${dlg === 'pw' && html`<${PasswordDialog} onClose=${() => setDlg(null)} />`}
    ${dlg === 'install' && html`<${InstallDialog} onClose=${() => setDlg(null)} />`}
    ${dlg === 'profile' && a && html`<${ProfileDialog} a=${a} onClose=${() => setDlg(null)} />`}
    ${dlg === 'logout' && html`<${Dialog} title="Đăng xuất?" onClose=${() => setDlg(null)}
      actions=${[html`<button onClick=${() => setDlg(null)}>Hủy</button>`, html`<button class="danger" onClick=${() => { setDlg(null); logout() }}>Đăng xuất</button>`]}>
      <div class="muted">Bạn cần đăng nhập lại bằng số điện thoại và mật khẩu.</div><//>`}
  </div>`
}
const txLabel = (t) => ({ EARN: 'Tích điểm', REDEEM_ORDER: 'Dùng điểm khi mua', REDEEM_GIFT: 'Đổi quà', REVERSE: 'Điều chỉnh do hủy đơn',
  GIFT_REFUND: 'Hoàn điểm đổi quà', REDEEM_VOUCHER: 'Đổi voucher', VOUCHER_REFUND: 'Hoàn điểm hủy voucher',
  ADJUST: 'Điều chỉnh', OPENING: 'Số dư đầu kỳ', CHECKIN: 'Điểm danh', REVIEW: 'Đánh giá sản phẩm', LIKE: 'Yêu thích sản phẩm' }[t] || t || '')

function ProfileDialog({ a, onClose }) {
  const [bday, setBday] = useState(formatBirthday(a.birthday))
  const [gender, setGender] = useState(a.gender || '')
  const [busy, setBusy] = useState(false)
  const parsed = parseBirthday(bday)
  async function save() {
    setBusy(true)
    try {
      await rpc('update_my_profile', { p_birthday: parsed || '', p_gender: gender })
      await refreshAccount().catch(() => {})
      toast('Đã cập nhật thông tin'); onClose()
    } catch (e) { toast(friendly(e)) } finally { setBusy(false) }
  }
  return html`<${Dialog} title="Thông tin cá nhân" onClose=${onClose}
    actions=${[html`<button onClick=${onClose}>Hủy</button>`, html`<button disabled=${busy || parsed == null} onClick=${save}>Lưu</button>`]}>
    <label class="field"><span>Ngày sinh</span><${BirthdayInput} value=${bday} onChange=${setBday} err=${parsed == null} />
      <span class="xs" style=${{ fontWeight: 400, color: parsed == null ? 'var(--bad)' : 'var(--muted)' }}>${parsed == null ? 'Ngày sinh không hợp lệ' : 'Không muốn ghi năm thì chỉ nhập ngày/tháng'}</span></label>
    <div class="field"><span>Giới tính</span><div class="chips">${GENDERS.map(([c, l]) => html`<button key=${c} class=${'chip soft' + (gender === c ? ' on' : '')} onClick=${() => setGender(gender === c ? '' : c)}>${l}</button>`)}</div></div>
  <//>`
}

function PasswordDialog({ onClose }) {
  const [pw, setPw] = useState('')
  const [pw2, setPw2] = useState('')
  const [busy, setBusy] = useState(false)
  async function save() {
    if (pw.length < 6) return toast('Mật khẩu cần tối thiểu 6 ký tự')
    if (pw !== pw2) return toast('Mật khẩu nhập lại không khớp')
    setBusy(true)
    try { const { error } = await sb.auth.updateUser({ password: pw }); if (error) throw error; toast('Đã đổi mật khẩu'); onClose() }
    catch (e) { toast(friendly(e)) } finally { setBusy(false) }
  }
  return html`<${Dialog} title="Đổi mật khẩu" onClose=${onClose}
    actions=${[html`<button onClick=${onClose}>Hủy</button>`, html`<button disabled=${busy} onClick=${save}>Lưu</button>`]}>
    <label class="field"><span>Mật khẩu mới</span><input class="input" type="password" autocomplete="new-password" value=${pw} onInput=${(e) => setPw(e.target.value)} /></label>
    <label class="field"><span>Nhập lại</span><input class="input" type="password" autocomplete="new-password" value=${pw2} onInput=${(e) => setPw2(e.target.value)} /></label>
  <//>`
}

// ===================== XÁC MINH TẠI SHOP =====================
export function Verify() {
  const st = useStore()
  const [code, setCode] = useState(null)
  const [err, setErr] = useState(null)
  const [tick, setTick] = useState(0)
  const [now, setNow] = useState(Date.now())
  useEffect(() => { rpc('my_link_code').then((c) => { setCode(c); setErr(null) }, (e) => setErr(friendly(e))) }, [tick])
  // Đếm ngược + kiểm tra đã được nhân viên xác minh chưa (mỗi 4 giây)
  useEffect(() => {
    let n = 0
    const t = setInterval(async () => {
      setNow(Date.now())
      if (++n % 4 === 0) {
        try { const a = await refreshAccount(); if (a.linked) { clearInterval(t); toast('Xác minh thành công! Bạn đã có thể xem điểm và đổi quà.'); back('member') } } catch { /* thử lại */ }
      }
    }, 1000)
    return () => clearInterval(t)
  }, [])
  useEffect(() => { if (code?.expires_at && code.expires_at <= now) setTick((x) => x + 1) }, [now])
  const left = code ? Math.max(0, Math.floor((code.expires_at - now) / 1000)) : 0
  return html`<div>
    <${Header} title="Xác minh tài khoản" onBack=${() => back('member')} />
    <div class="page" style="max-width:520px;margin:0 auto">
      <div class="card col center" style="align-items:center;gap:10px;padding:22px">
        ${err ? html`<${ErrorBox} msg=${err} retry=${() => setTick(tick + 1)} />` : !code ? html`<${Loading} />` : html`
          <div class="bold" style="font-size:17px">Đưa mã này cho nhân viên</div>
          <${Qr} text=${code.qr || 'BSK:' + code.code} size=${200} label="Mã xác minh tài khoản" />
          <div class="code-big">${code.code}</div>
          <div class="small muted">Mã còn hiệu lực ${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}</div>
          <button class="link" onClick=${() => setTick(tick + 1)}>Tạo mã mới</button>`}
      </div>
      <div class="small muted center">Nhân viên quét mã bằng ứng dụng quản lý của shop. Tài khoản sẽ được gắn với hồ sơ khách có số điện thoại
        ${' ' + (st.account?.phone || '')} (chưa có thì shop tạo mới). Màn hình này tự chuyển khi xác minh xong.</div>
    </div>
  </div>`
}

// ===================== ĐỔI QUÀ =====================
export function Gifts() {
  const st = useStore()
  const a = st.account
  const gifts = useLoad(loadGifts)
  const [affordable, setAffordable] = useState(false)
  const [pick, setPick] = useState(null)
  const points = accountPoints(a)
  const linked = !!a?.linked
  const available = (g) => g.unlimited || (g.stock || 0) > 0
  return html`<div>
    <${Header} title="Đổi quà" onBack=${() => back('member')} />
    <div class="page" style="padding-top:4px;gap:10px;max-width:760px">
      <div class="dark row" style="border-radius:16px;padding:14px">
        <span style="color:var(--hl)"><${Icon} n="star" size="26px" /></span>
        <div class="grow"><div class="small sub">Bạn đang có</div><div style="font-size:21px;font-weight:800">${linked ? num(points) + ' điểm' : 'Chưa xác minh'}</div></div>
        <button class="btn light sm" onClick=${() => go('vouchers')}>Quà của tôi</button>
      </div>
      ${!linked && a && html`<${VerifyPrompt} a=${a} />`}
      ${a?.loyalty_enabled === false && html`<${Empty}>Shop đang tạm dừng chương trình tích điểm<//>`}
      <div class="chips">
        <button class=${'chip soft' + (affordable ? ' on' : '')} onClick=${() => setAffordable(true)}>Đủ điểm đổi</button>
        <button class=${'chip soft' + (!affordable ? ' on' : '')} onClick=${() => setAffordable(false)}>Tất cả quà</button>
      </div>
      <${Loaded} st=${{ ...gifts, data: gifts.data && (affordable ? gifts.data.filter((g) => g.points_cost <= points && available(g)) : gifts.data) }}
        empty=${affordable ? 'Chưa có quà nào đủ điểm đổi' : 'Shop chưa có quà tặng'}>${(l) => l.map((g) => {
        const ok = linked && points >= g.points_cost && available(g) && a?.loyalty_enabled !== false
        return html`<div class="list-row" key=${g.id} style="cursor:default">
          <${Art} name=${g.name} style=${{ width: '72px' }} />
          <div class="grow col" style="gap:3px">
            <div class="bold">${g.name}</div>
            <div class="row" style="gap:4px;color:var(--accent)"><${Icon} n="star" size="15px" /><span class="bold">${num(g.points_cost)} điểm</span></div>
            <div class="small muted">${g.unlimited ? 'Không giới hạn' : (g.stock || 0) <= 0 ? 'Tạm hết quà' : 'Còn ' + g.stock + ' phần'}</div>
            ${g.description && html`<div class="small muted clamp2">${g.description}</div>`}
          </div>
          ${ok ? html`<button class="btn sm" onClick=${() => setPick(g)}>Đổi</button>`
            : linked && available(g) ? html`<div class="small muted" style="text-align:right">Thiếu<br />${num(g.points_cost - points)} điểm</div>` : null}
        </div>`
      })}<//>
      <div class="small muted">Đổi quà xong, đưa mã nhận quà cho nhân viên tại shop trong 30 ngày. Có thể hủy phiếu trước khi nhận để được hoàn điểm.</div>
    </div>
    ${pick && html`<${RedeemDialog} g=${pick} points=${points} onClose=${() => setPick(null)} onDone=${(id) => { setPick(null); gifts.reload(); go('voucher/' + id) }} />`}
  </div>`
}
function RedeemDialog({ g, points, onClose, onDone }) {
  const [qty, setQty] = useState(1)
  const [busy, setBusy] = useState(false)
  const maxQty = Math.max(1, Math.min(g.unlimited ? 99 : (g.stock || 1), Math.floor(points / Math.max(1, g.points_cost))))
  async function ok() {
    setBusy(true)
    try {
      const r = await rpc('redeem_gift', { p_gift_id: g.id, p_qty: qty })
      await refreshAccount().catch(() => {})
      onDone(r.id)
    } catch (e) { toast(friendly(e)) } finally { setBusy(false) }
  }
  return html`<${Dialog} title="Đổi quà" onClose=${() => !busy && onClose()}
    actions=${[html`<button disabled=${busy} onClick=${onClose}>Hủy</button>`, html`<button disabled=${busy} onClick=${ok}>Xác nhận đổi</button>`]}>
    <div class="bold">${g.name}</div>
    <div class="row"><span class="grow">Số lượng</span><div class="qty">
      <button onClick=${() => qty > 1 && setQty(qty - 1)}>−</button><b>${qty}</b><button onClick=${() => qty < maxQty && setQty(qty + 1)}>+</button></div></div>
    <div class="muted">Trừ ${num(g.points_cost * qty)} điểm · còn lại ${num(points - g.points_cost * qty)} điểm</div>
  <//>`
}

// ===================== PHIẾU QUÀ =====================
const voucherTag = (r) => r.status === 'PENDING' ? html`<${Tag} kind="warn">Chờ nhận<//>` : r.status === 'DONE' ? html`<${Tag} kind="ok">Đã nhận<//>`
  : html`<${Tag}>${{ CANCELLED: 'Đã hủy', EXPIRED: 'Quá hạn' }[r.status] || r.status}<//>`

export function Vouchers() {
  const list = useLoad(() => rpc('my_redemptions'))
  const discounts = useLoad(() => rpc('my_post_vouchers'))
  const [cancel, setCancel] = useState(null)   // voucher đổi điểm đang chờ xác nhận hủy
  async function doCancel() {
    const v = cancel; setCancel(null)
    try { await rpc('cancel_points_voucher', { p_id: v.id }); await refreshAccount().catch(() => {}); toast('Đã hủy voucher và hoàn điểm'); discounts.reload() }
    catch (e) { toast(friendly(e)) }
  }
  return html`<div>
    <${Header} title="Quà của tôi" onBack=${() => back('member')} />
    <div class="page" style="padding-top:4px;gap:10px;max-width:760px">
      <div class="label-up">Voucher giảm giá</div>
      <${Loaded} st=${discounts} empty="Bạn chưa lưu voucher giảm giá nào">${(l) => l.map((v) => {
        const expired = Date.now() > Number(v.end_at)
        const used = !!v.used_at
        const active = !expired && !used
        const canCancel = active && v.source === 'POINTS' && Date.now() - Number(v.created_at) <= 3 * 86400000
        const value = v.discount_type === 'PERCENT' ? `${v.discount_value}%${v.max_discount ? ` (tối đa ${vnd(v.max_discount)})` : ''}` : vnd(v.discount_value)
        return html`<div class="card col" key=${'pv' + v.id}>
          <div class="row"><div class="grow"><div class="bold">${v.post_title}</div><div class="small muted">Giảm ${value}${v.min_order ? ` · đơn từ ${vnd(v.min_order)}` : ''}</div></div>
            ${used ? html`<${Tag} kind="ok">Đã sử dụng<//>` : expired ? html`<${Tag} kind="mute">Hết hạn<//>` : html`<${Tag} kind="warn">Còn hiệu lực<//>`}</div>
          ${active && html`<div class="col" style="align-items:center;text-align:center"><${Qr} text=${v.code} size=${180} label=${v.voucher_mode === 'SHARED' ? 'QR voucher dùng chung' : 'QR voucher riêng của bạn'} />
            <div class="code-big" style="letter-spacing:2px">${v.code}</div><div class="small muted">Có hiệu lực đến ${fmtDateTime(v.end_at)} · ${v.voucher_mode === 'SHARED' ? 'Mã dùng chung; tài khoản của bạn được sử dụng một lần' : 'Chỉ tài khoản của bạn dùng được, một lần'}</div></div>`}
          ${used && v.order_id && html`<div class="small muted">Đã áp dụng vào hóa đơn #${v.order_id}</div>`}
          ${canCancel && html`<button class="link danger" style="align-self:flex-end" onClick=${() => setCancel(v)}>Hủy & hoàn ${num(Math.round(Number(v.discount_value) / 1000))} điểm</button>`}
        </div>`
      })}<//>
      <div class="label-up" style="margin-top:12px">Phiếu đổi quà</div>
      <${Loaded} st=${list} empty="Bạn chưa đổi quà nào">${(l) => l.map((r) => html`
        <div class="card click row" key=${r.id} onClick=${() => go('voucher/' + r.id)}>
          <div class="grow"><div class="bold">${r.quantity} × ${r.gift_name}</div><div class="small muted">${fmtDateTime(r.created_at)} · ${num(r.points)} điểm</div></div>
          ${voucherTag(r)}
        </div>`)}<//>
    </div>
    ${cancel && html`<${Dialog} title="Hủy voucher?" onClose=${() => setCancel(null)}
      actions=${[html`<button onClick=${() => setCancel(null)}>Giữ lại</button>`, html`<button class="danger" onClick=${doCancel}>Hủy voucher</button>`]}>
      <div class="muted">Bạn sẽ được hoàn ${num(Math.round(Number(cancel.discount_value) / 1000))} điểm. Chỉ hủy được trong 3 ngày kể từ khi đổi và khi voucher chưa dùng.</div><//>`}
  </div>`
}

// ===================== ĐỔI ĐIỂM LẤY VOUCHER =====================
const VOUCHER_MENH_GIA = [100000, 50000, 30000]      // 100đ→100k, 50đ→50k, 30đ→30k
export function VoucherShop() {
  const st = useStore()
  const a = st.account
  const points = accountPoints(a)
  const [busy, setBusy] = useState(0)                // mệnh giá đang xử lý
  async function doi(value) {
    if (busy) return
    setBusy(value)
    try {
      await rpc('redeem_points_voucher', { p_value: value })
      await refreshAccount().catch(() => {})
      toast('Đã đổi voucher ' + vnd(value) + '. Xem ở "Quà của tôi".')
      go('vouchers')
    } catch (e) { toast(friendly(e)) } finally { setBusy(0) }
  }
  return html`<div>
    <${Header} title="Đổi voucher" onBack=${() => back('member')} />
    <div class="page" style="padding-top:4px;gap:12px;max-width:520px;margin:0 auto">
      ${!a || !a.linked ? html`<${Empty}>Hãy đăng nhập và xác minh tài khoản để đổi voucher<//>` : html`
        <div class="card row"><div class="grow bold">Điểm hiện có</div><div class="bold" style="color:var(--accent)">${num(points)} điểm</div></div>
        <div class="small muted">1 điểm = 1.000đ. Đổi điểm lấy voucher giảm giá, khi thanh toán đưa mã QR cho nhân viên quét. Có thể cộng dồn nhiều voucher.</div>
        ${VOUCHER_MENH_GIA.map((value) => {
          const cost = value / 1000
          const du = points >= cost
          return html`<div class="card row" key=${value} style="align-items:center">
            <div class="grow"><div class="bold" style="font-size:17px">Voucher ${vnd(value)}</div><div class="small muted">Đổi bằng ${num(cost)} điểm</div></div>
            <button class="btn" disabled=${!du || busy === value} onClick=${() => doi(value)}>${busy === value ? 'Đang đổi…' : du ? 'Đổi' : 'Thiếu điểm'}</button>
          </div>`
        })}`}
    </div>
  </div>`
}

export function Voucher({ id }) {
  const st = useStore()
  const data = useLoad(async () => (await rpc('my_redemptions') || []).find((r) => String(r.id) === String(id)) || null, [id])
  const [confirm, setConfirm] = useState(false)
  const r = data.data
  async function cancel() {
    setConfirm(false)
    try { await rpc('cancel_my_redemption', { p_id: r.id }); await refreshAccount().catch(() => {}); toast('Đã hủy phiếu và hoàn điểm'); data.reload() }
    catch (e) { toast(friendly(e)) }
  }
  return html`<div>
    <${Header} title="Phiếu nhận quà" onBack=${() => back('vouchers')} />
    <div class="page" style="padding-top:4px;max-width:520px;margin:0 auto">
      ${!r ? (data.error ? html`<${ErrorBox} msg=${data.error} retry=${data.reload} />` : data.loading ? html`<${Loading} />` : html`<${Empty}>Không tìm thấy phiếu quà<//>`) : html`
        <div class="card col" style="align-items:center;gap:10px;border-radius:22px;padding:20px;text-align:center">
          ${voucherTag(r)}
          <div class="bold" style="font-size:17px">${r.quantity} × ${r.gift_name}</div>
          ${r.status === 'PENDING' && r.code ? html`
            <${Qr} text=${r.code} size=${196} label="Mã QR nhận quà" />
            <div class="code-big" style="letter-spacing:2px">${r.code}</div>
            <div class="small muted">Đưa mã này cho nhân viên để nhận quà</div>`
          : r.status === 'DONE' ? html`<span style="color:var(--ok)"><${Icon} n="check" size="56px" /></span>
            <div style="color:var(--ok)">Đã nhận quà${r.received_at ? ' lúc ' + fmtDateTime(r.received_at) : ''}</div>` : null}
        </div>
        <div class="card">
          <div class="info-line"><span>Điểm đã trừ</span><span class="bold">${num(r.points)} điểm</span></div>
          <div class="info-line"><span>Ngày đổi</span><span>${fmtDateTime(r.created_at)}</span></div>
          ${st.store.address && html`<div class="info-line"><span>Nhận tại</span><span>${st.store.address}</span></div>`}
          ${r.expires_at && r.status === 'PENDING' && html`<div class="info-line"><span>Hạn nhận quà</span><span>${fmtDate(r.expires_at)}</span></div>`}
        </div>
        ${r.status === 'PENDING' && html`<button class="btn danger block" onClick=${() => setConfirm(true)}>Hủy phiếu và hoàn ${num(r.points)} điểm</button>`}`}
    </div>
    ${confirm && html`<${Dialog} title="Hủy phiếu quà?" onClose=${() => setConfirm(false)}
      actions=${[html`<button onClick=${() => setConfirm(false)}>Giữ lại</button>`, html`<button class="danger" onClick=${cancel}>Hủy phiếu</button>`]}>
      <div class="muted">Bạn sẽ được hoàn ${num(r.points)} điểm.</div><//>`}
  </div>`
}

// ===================== LỊCH SỬ MUA HÀNG =====================
function OrderLines({ id }) {
  const lines = useLoad(() => rpc('my_order_items', { p_order_id: id }), [id])
  return html`<div style="margin-top:8px;border-top:1px solid var(--line)">
    ${lines.data == null ? (lines.error ? html`<div class="small muted" style="padding-top:8px">${lines.error}</div>` : html`<${Loading} />`)
      : lines.data.length === 0 ? html`<div class="small muted" style="padding-top:8px">Không có chi tiết</div>`
      : lines.data.map((l, i) => html`<div class="row" key=${i} style="padding-top:8px"><span class="grow">${l.quantity} × ${l.product_name}</span><span>${vnd(l.unit_price * l.quantity)}</span></div>`)}
  </div>`
}
export function Orders() {
  const orders = useLoad(() => rpc('my_orders', { p_limit: 50 }))
  const [open, setOpen] = useState(null)
  return html`<div>
    <${Header} title="Lịch sử mua hàng" onBack=${() => back('member')} />
    <div class="page" style="padding-top:4px;gap:10px;max-width:760px">
      <${Loaded} st=${orders} empty="Chưa có đơn hàng nào gắn với tài khoản">${(l) => l.map((o) => html`
        <div class="card click" key=${o.id} onClick=${() => setOpen(open === o.id ? null : o.id)}>
          <div class="row">
            <div class="grow">
              <div class="bold">${o.code}</div>
              <div class="small muted">${fmtDateTime(o.created_at)} · ${o.payment_method || ''}</div>
              ${(o.points_earned > 0 || o.points_used > 0) && html`<div class="small" style="color:var(--ok)">${[o.points_earned > 0 ? '+' + o.points_earned + ' điểm' : null, o.points_used > 0 ? 'dùng ' + o.points_used + ' điểm' : null].filter(Boolean).join(' · ')}</div>`}
            </div>
            <div style="text-align:right"><div class="bold">${vnd(o.total)}</div>${o.status === 'CANCELLED' && html`<${Tag} kind="bad">Đã hủy<//>`}</div>
          </div>
          ${open === o.id && html`<${OrderLines} id=${o.id} />`}
        </div>`)}<//>
    </div>
  </div>`
}

// ===================== GIỎ GIỮ HÀNG =====================
export function Hold() {
  const st = useStore()
  const [delivery, setDelivery] = useState(false)
  const [address, setAddress] = useState('')
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  const cart = st.hold
  const total = cart.reduce((s, x) => s + x.price * x.quantity, 0)
  const setQty = (i, d) => {
    const h = cart[i]
    const q2 = h.quantity + d
    if (q2 < 1) return
    if (q2 > h.max) { toast(h.dealId ? `Chỉ còn ${h.max} suất ưu đãi` : 'Cửa hàng không đủ hàng để giữ thêm'); return }
    cart[i] = { ...h, quantity: q2 }; emit()
  }
  async function send() {
    if (delivery && !address.trim()) { toast('Vui lòng nhập địa chỉ giao hàng'); return }
    setBusy(true)
    try {
      const r = await rpc('create_reservation', { p: { type: delivery ? 'DELIVERY' : 'PICKUP', address: address.trim(), note: note.trim(),
        items: cart.map((h) => ({ product_id: h.productId, quantity: h.quantity, ...(h.dealId ? { deal_id: h.dealId } : {}) })) } })
      S.hold = []; emit()
      toast('Đã gửi đơn, shop sẽ xác nhận sớm')
      location.replace('#/reservation/' + r.id)
    } catch (e) { toast(friendly(e)) } finally { setBusy(false) }
  }
  if (!cart.length) {
    return html`<div><${Header} title="Giỏ giữ hàng" />
      <${Empty}>Giỏ giữ hàng đang trống. Chọn sản phẩm rồi bấm "Thêm vào giỏ giữ hàng".<//>
      <div class="center col" style="align-items:center"><a class="btn out sm" href="#/catalog">Xem sản phẩm</a><a class="link" style="padding:12px" href="#/reservations">Xem đơn giữ hàng của tôi</a></div>
      <div class="page" style="padding-top:8px"><${Suggest} title="Gợi ý cho bạn" /></div>
    </div>`
  }
  return html`<div>
    <${Header} title="Giỏ giữ hàng"><a class="link" href="#/reservations" style="padding:0 8px">Đơn của tôi</a><//>
    <div class="page" style="padding-top:4px;gap:10px;max-width:760px">
      ${cart.map((h, i) => html`<div class="card" key=${h.productId + '-' + (h.dealId || 0)}>
        <div class="row">
          <${Art} name=${h.name} url=${h.imageUrl} style=${{ width: '56px', borderRadius: '10px', flex: 'none' }} />
          <div class="grow" style="cursor:pointer" onClick=${() => go('product/' + h.productId)}><div class="bold clamp2">${h.name}</div><${Price} price=${h.price} original=${h.dealId ? h.originalPrice : null} /></div>
          <button class="iconbtn" aria-label="Bỏ khỏi giỏ" style="color:var(--muted)" onClick=${() => { cart.splice(i, 1); emit() }}><${Icon} n="close" /></button>
        </div>
        <div class="row" style="margin-top:6px"><span class="muted grow">Số lượng</span>
          <div class="qty"><button onClick=${() => setQty(i, -1)}>−</button><b>${h.quantity}</b><button onClick=${() => setQty(i, 1)}>+</button></div></div>
      </div>`)}
      ${st.session && html`<div class="card col" style="gap:8px">
        <div class="bold">Hình thức nhận hàng</div>
        <div class="chips">
          <button class=${'chip soft' + (!delivery ? ' on' : '')} onClick=${() => setDelivery(false)}>Giữ hàng tại shop</button>
          <button class=${'chip soft' + (delivery ? ' on' : '')} onClick=${() => setDelivery(true)}>Đặt giao hàng</button>
        </div>
        <div class="small muted" style="white-space:pre-line">${delivery ? 'Shop gọi xác nhận và giao hàng; thanh toán khi nhận hàng.'
          : 'Shop giữ hàng cho bạn 48 giờ; đến shop thanh toán và nhận hàng.' + (st.store.address ? '\nĐịa chỉ: ' + st.store.address : '')}</div>
        ${delivery && html`<label class="field"><span>Địa chỉ giao hàng</span><textarea class="input" rows="2" value=${address} onInput=${(e) => setAddress(e.target.value)}></textarea></label>`}
        <label class="field"><span>Ghi chú cho shop (không bắt buộc)</span><input class="input" maxlength="300" value=${note} onInput=${(e) => setNote(e.target.value)} /></label>
      </div>`}
      <div class="small muted">Giá ưu đãi được giữ nguyên khi shop xác nhận thanh toán. Bạn chưa phải trả tiền lúc này.</div>
    </div>
    <div class="bar-bottom" style="max-width:760px">
      <div class="grow"><div class="small muted">Tạm tính</div><div class="price" style="font-size:22px">${vnd(total)}</div></div>
      ${!st.session ? html`<button class="btn" onClick=${() => go('login/hold')}>Đăng nhập để giữ hàng</button>` : html`<button class="btn" disabled=${busy} onClick=${send}>${busy ? html`<span class="spin sm"></span>` : delivery ? 'Gửi đơn đặt hàng' : 'Gửi đơn giữ hàng'}</button>`}
    </div>
  </div>`
}

// ===================== ĐƠN GIỮ HÀNG CỦA TÔI =====================
const resOpen = (r) => r.status === 'PENDING' || r.status === 'CONFIRMED'
const resType = (r) => (r.type === 'DELIVERY' ? 'Giao hàng' : 'Giữ hàng tại shop')
const resLabel = (r) => ({ PENDING: 'Chờ shop xác nhận', CONFIRMED: r.type === 'DELIVERY' ? 'Shop đã nhận, chuẩn bị giao' : 'Shop đã giữ hàng, mời bạn đến lấy',
  COMPLETED: 'Đã thanh toán', CANCELLED: 'Đã hủy', EXPIRED: 'Quá hạn giữ hàng' }[r.status] || r.status)
function ResTag({ r }) {
  if (r.status === 'PENDING') return html`<${Tag} kind="warn">Chờ xác nhận<//>`
  if (r.status === 'CONFIRMED') return html`<${Tag} kind="acc">${r.type === 'DELIVERY' ? 'Đang chuẩn bị' : 'Đã giữ hàng'}<//>`
  if (r.status === 'COMPLETED') return html`<${Tag} kind="ok">Đã thanh toán<//>`
  return html`<${Tag}>${r.status === 'EXPIRED' ? 'Quá hạn' : 'Đã hủy'}<//>`
}
export function Reservations() {
  const data = useLoad(() => rpc('my_reservations'))
  return html`<div>
    <${Header} title="Đơn giữ hàng của tôi" onBack=${() => back('member')}><${HoldButton} /><//>
    <div class="page" style="padding-top:4px;gap:10px;max-width:760px">
      <${Loaded} st=${data} empty="Bạn chưa giữ hàng hay đặt hàng nào">${(l) => l.map((r) => html`
        <div class="card click row" key=${r.id} onClick=${() => go('reservation/' + r.id)}>
          <div class="grow col" style="gap:3px">
            <div class="bold">${r.code}</div>
            <div class="small muted">${resType(r)} · ${fmtDateTime(r.created_at)}</div>
            <div class="small clamp2">${(r.items || []).map((x) => `${x.quantity} × ${x.product_name || ''}`).join(', ')}</div>
          </div>
          <div class="col" style="align-items:flex-end;gap:4px"><span class="bold">${vnd(r.total)}</span><${ResTag} r=${r} /></div>
        </div>`)}<//>
    </div>
  </div>`
}
export function Reservation({ id }) {
  const st = useStore()
  const data = useLoad(async () => (await rpc('my_reservations') || []).find((r) => String(r.id) === String(id)) || null, [id])
  const [confirm, setConfirm] = useState(false)
  const r = data.data
  async function cancel() {
    setConfirm(false)
    try { await rpc('cancel_my_reservation', { p_id: r.id }); toast('Đã hủy đơn'); data.reload() } catch (e) { toast(friendly(e)) }
  }
  return html`<div>
    <${Header} title="Đơn giữ hàng" onBack=${() => back('reservations')} />
    <div class="page" style="padding-top:4px;max-width:560px;margin:0 auto">
      ${!r ? (data.error ? html`<${ErrorBox} msg=${data.error} retry=${data.reload} />` : data.loading ? html`<${Loading} />` : html`<${Empty}>Không tìm thấy đơn<//>`) : html`
        <div class="card col" style="align-items:center;gap:10px;border-radius:22px;padding:20px;text-align:center">
          <${ResTag} r=${r} />
          <div class="bold" style="font-size:17px">${resLabel(r)}</div>
          ${resOpen(r) && r.code ? html`
            <${Qr} text=${r.code} size=${180} label="Mã đơn giữ hàng" />
            <div class="code-big" style="letter-spacing:2px">${r.code}</div>
            <div class="small muted">${r.type === 'DELIVERY' ? 'Shop sẽ liên hệ xác nhận và giao hàng' : 'Đưa mã này cho nhân viên khi đến shop · giữ đến ' + fmtDateTime(r.hold_until)}</div>`
          : r.status === 'COMPLETED' ? html`<span style="color:var(--ok)"><${Icon} n="check" size="52px" /></span><div style="color:var(--ok)">Cảm ơn bạn đã mua hàng!</div>`
          : r.cancel_reason ? html`<div class="small muted">Lý do: ${r.cancel_reason}</div>` : null}
        </div>
        <div class="card">
          <div class="bold">${resType(r)}</div>
          ${r.type === 'DELIVERY' && r.address && html`<div class="small muted">Giao tới: ${r.address}</div>`}
          ${r.type !== 'DELIVERY' && st.store.address && html`<div class="small muted">Nhận tại: ${st.store.address}</div>`}
          ${r.note && html`<div class="small muted">Ghi chú: ${r.note}</div>`}
          <div class="divider" style="margin:10px 0 2px"></div>
          ${(r.items || []).map((x, i) => html`<div class="row" key=${i} style="padding-top:8px;align-items:flex-start">
            <div class="grow">${x.quantity} × ${x.product_name}${x.deal_id && html`<div class="xs" style="color:var(--bad)">Giá ưu đãi</div>`}</div><span>${vnd(x.unit_price * x.quantity)}</span></div>`)}
          <div class="row" style="margin-top:10px"><span class="bold grow">Tổng tiền</span><span class="price">${vnd(r.total)}</span></div>
        </div>
        ${resOpen(r) && html`<button class="btn danger block" onClick=${() => setConfirm(true)}>Hủy đơn</button>`}`}
    </div>
    ${confirm && html`<${Dialog} title="Hủy đơn giữ hàng?" onClose=${() => setConfirm(false)}
      actions=${[html`<button onClick=${() => setConfirm(false)}>Giữ lại</button>`, html`<button class="danger" onClick=${cancel}>Hủy đơn</button>`]}>
      <div class="muted">Sản phẩm và suất ưu đãi sẽ được trả lại cho shop.</div><//>`}
  </div>`
}
