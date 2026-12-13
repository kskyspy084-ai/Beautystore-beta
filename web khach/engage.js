// Giữ chân khách: sao đánh giá, đếm ngược flash sale, kho mã giảm giá, yêu thích + báo khi có hàng, điểm danh nhận điểm.
// Cần chạy server/danh_gia_yeu_thich_diem_danh.sql. Chưa chạy thì các phần này tự ẩn, trang vẫn dùng bình thường.
import {
  html, useState, useEffect, useRef, sb, q, rpc, S, go, back, useLoad, Loaded, toast, Icon, Header, Art, Dialog,
  vnd, num, fmtDate, niceName, shortMoney, refreshAccount, uploadChatImage, friendly
} from './core.js'
import { Tile } from './shop.js'

// ---------- Sao đánh giá (tải một lần cho cả trang) ----------
let ratingMap = null
let ratingP = null
const ratingSubs = new Set()
export function loadRatings(force) {
  if (ratingP && !force) return ratingP
  ratingP = q(sb.from('v_review_stats').select('product_id,avg_rating,review_count'))
    .then((rows) => Object.fromEntries((rows || []).map((r) => [r.product_id, r])))
    .catch(() => ratingMap || {})
    .then((m) => { ratingMap = m; ratingSubs.forEach((f) => f()); return m })
  return ratingP
}
function useRating(id) {
  const [, redraw] = useState(0)
  useEffect(() => {
    const f = () => redraw((n) => n + 1)
    ratingSubs.add(f)
    if (!ratingMap) loadRatings()
    return () => ratingSubs.delete(f)
  }, [])
  return ratingMap?.[id] || null
}
const dec = (v) => String(v ?? 0).replace('.', ',')
export const Stars = ({ value, size = 13 }) => html`<span class="stars" style=${{ fontSize: size + 'px' }} role="img" aria-label=${dec(value) + ' trên 5 sao'}>
  <span class="stars-on" style=${{ width: Math.max(0, Math.min(5, Number(value) || 0)) * 20 + '%' }}>★★★★★</span>★★★★★</span>`
/** Dòng sao trên thẻ sản phẩm; chưa có đánh giá thì để trống (giữ chiều cao để các thẻ thẳng hàng) */
export function RatingLine({ id }) {
  const r = useRating(id)
  if (!r || !r.review_count) return html`<div class="pc-rate"></div>`
  return html`<div class="pc-rate"><${Stars} value=${r.avg_rating} /><b>${dec(r.avg_rating)}</b><span>(${num(r.review_count)})</span></div>`
}

// ---------- Đếm ngược ----------
function useNow(ms = 1000) {
  const [t, setT] = useState(Date.now())
  useEffect(() => { const i = setInterval(() => setT(Date.now()), ms); return () => clearInterval(i) }, [])
  return t
}
const two = (n) => String(n).padStart(2, '0')
export function Countdown({ end }) {
  const now = useNow()
  let s = Math.max(0, Math.floor((end - now) / 1000))
  const d = Math.floor(s / 86400); s %= 86400
  return html`<span class="cd">${d > 0 && html`<i>${d} ngày</i>`}<i>${two(Math.floor(s / 3600))}</i>:<i>${two(Math.floor(s % 3600 / 60))}</i>:<i>${two(s % 60)}</i></span>`
}

// ---------- Kho mã giảm giá ----------
const voucherValue = (p) => p.voucher_discount_type === 'PERCENT' ? p.voucher_discount_value + '%' : shortMoney(p.voucher_discount_value)
export function VoucherShelf({ posts, reload, title = 'Mã giảm giá' }) {
  const l = (posts || []).filter((p) => p.voucher_enabled)
  if (!l.length) return null
  async function save(p) {
    if (!S.session) { toast('Đăng nhập để lưu mã giảm giá'); go('login/offers'); return }
    try { await rpc('save_post_voucher', { p_post_id: p.id }); toast('Đã lưu mã vào Quà của tôi'); reload?.() }
    catch (e) { toast(friendly(e)) }
  }
  return html`<div class="col" style="gap:10px">
    <div class="sect"><h2>${title}</h2></div>
    <div class="hscroll">${l.map((p) => html`<div class="vch" key=${p.id}>
      <div class="vch-l"><b>${voucherValue(p)}</b><span>GIẢM</span></div>
      <div class="vch-r">
        <div class="bold clamp2 small">${p.title}</div>
        <div class="xs muted">${p.voucher_min_order > 0 ? 'Đơn từ ' + vnd(p.voucher_min_order) : 'Áp dụng mọi đơn'}${p.voucher_discount_type === 'PERCENT' && p.voucher_max_discount > 0 ? ' · tối đa ' + vnd(p.voucher_max_discount) : ''}</div>
        <div class="xs muted">Dùng trong ${p.voucher_days} ngày sau khi lưu</div>
        ${p.my_voucher_code
          ? html`<button type="button" class="btn light sm" onClick=${() => go('vouchers')}>Đã lưu · Xem mã</button>`
          : html`<button type="button" class="btn sm" onClick=${() => save(p)}>Lưu mã</button>`}
      </div>
    </div>`)}</div>
  </div>`
}

// ---------- Điểm danh nhận điểm ----------
export function CheckinCard() {
  const st = useLoad(() => rpc('checkin_status'), [!!S.session])
  const [busy, setBusy] = useState(false)
  const [open, setOpen] = useState(false)
  const v = st.data
  if (!v || v.enabled === false) return null
  const doneDays = v.done ? v.streak : (v.streak >= 7 ? 0 : v.streak)
  const today = v.done ? 0 : doneDays + 1
  const per = v.points ?? 1, bonus = v.bonus7 ?? 5
  const pts = (i) => per + (i === 7 ? bonus : 0)
  async function check() {
    if (!v.login) { go('login/home'); return }
    if (!v.linked) { toast('Xác minh tài khoản tại shop để nhận điểm'); go('verify'); return }
    setBusy(true)
    try {
      const r = await rpc('do_checkin')
      toast(`Điểm danh thành công! +${r.points} điểm`)
      st.reload(); refreshAccount().catch(() => {})
    } catch (e) { toast(friendly(e)) } finally { setBusy(false) }
  }
  const full = v.done && v.streak >= 7          // hôm nay vừa xong ngày thứ 7: mai bắt đầu chuỗi mới
  const small = v.done && !open                 // đã nhận hôm nay: thu thẻ còn 1 dòng, bấm để xem 7 ô
  const sub = full ? 'Hoàn thành chuỗi 7 ngày · mai bắt đầu chuỗi mới'
    : v.done ? `Đã nhận hôm nay · chuỗi ${v.streak}/7 ngày · mai quay lại nhé`
      : `+${per} điểm mỗi ngày` + (bonus > 0 ? `, ngày thứ 7 thưởng thêm +${bonus}` : '')
  return html`<div class=${'card checkin' + (small ? ' ck-small' : '') + (full ? ' ck-full' : '')}>
    <div class="row" style="gap:10px" role=${v.done ? 'button' : null} tabindex=${v.done ? 0 : null} aria-expanded=${v.done ? open : null}
      onClick=${v.done ? () => setOpen((o) => !o) : null}>
      <span class="ck-ic">${full ? '🎉' : html`<${Icon} n="gift" />`}</span>
      <div class="grow" style="min-width:0"><div class="bold">${full ? 'Hoàn thành chuỗi điểm danh!' : 'Điểm danh mỗi ngày'}</div>
        <div class="xs muted">${sub}</div></div>
      ${v.done ? html`<span class="ck-done">✓ Đã nhận<i class=${'ck-chev' + (open ? ' up' : '')}>›</i></span>`
        : html`<button type="button" class="btn sm" disabled=${busy} onClick=${check}>${!v.login ? 'Đăng nhập' : 'Điểm danh'}</button>`}
    </div>
    ${!small && html`<div class="ck-days">${[1, 2, 3, 4, 5, 6, 7].map((i) => html`<div key=${i} class=${'ck-d' + (i <= doneDays ? ' on' : '') + (i === today ? ' today' : '') + (i === 7 ? ' big' : '')}>
      <span>${i <= doneDays ? '✓' : '+' + pts(i)}</span><small>${i === today ? 'Hôm nay' : 'Ngày ' + i}</small></div>`)}</div>`}
  </div>`
}

// ---------- Yêu thích + báo khi có hàng ----------
export const useProductState = (id) => useLoad(() => (S.session ? rpc('my_product_state', { p_product_id: Number(id) }).catch(() => null) : { login: false }), [id, !!S.session])

async function setFav(id, row) {
  // row: null = bỏ yêu thích; {notify} = lưu / cập nhật
  if (!row) return q(sb.from('product_favorites').delete().eq('product_id', id))
  // like_product: lưu yêu thích + cộng điểm nếu đã mua (server/diem_thich_san_pham.sql); máy chủ chưa có hàm thì lưu như cũ
  try { return await rpc('like_product', { p_product_id: Number(id), p_notify: !!row.notify }) }
  catch (e) { if (!/like_product|function|schema cache/i.test(e?.message || '')) throw e }
  return q(sb.from('product_favorites').upsert({ product_id: id, notify: !!row.notify }, { onConflict: 'auth_id,product_id' }))
}
export function FavButton({ id, st }) {
  const v = st.data
  if (!v) return null
  async function toggle() {
    if (!v.login) { toast('Đăng nhập để lưu sản phẩm yêu thích'); go('member'); return }
    try {
      const r = await setFav(id, v.favorite ? null : { notify: v.notify })
      toast(v.favorite ? 'Đã bỏ khỏi yêu thích' : r?.points > 0 ? `Đã lưu vào yêu thích · +${r.points} điểm` : 'Đã lưu vào yêu thích'); st.reload()
    }
    catch (e) { toast(friendly(e)) }
  }
  return html`<button type="button" class=${'iconbtn fav' + (v.favorite ? ' on' : '')} aria-pressed=${!!v.favorite} aria-label=${v.favorite ? 'Bỏ yêu thích' : 'Lưu yêu thích' + (v.like_points > 0 ? ` (+${v.like_points} điểm)` : '')}
    title=${!v.favorite && v.like_points > 0 ? `Thích sản phẩm bạn đã mua: +${v.like_points} điểm` : ''} onClick=${toggle}><${Icon} n="heart" />${!v.favorite && v.like_points > 0 ? html`<b class="fav-pts">+${v.like_points}</b>` : ''}</button>`
}
export function NotifyButton({ id, st }) {
  const v = st.data
  if (!v) return null
  async function toggle() {
    if (!v.login) { toast('Đăng nhập để nhận báo khi có hàng'); go('member'); return }
    try {
      await setFav(id, { notify: !v.notify })
      toast(v.notify ? 'Đã tắt báo khi có hàng' : v.linked ? 'Shop sẽ báo bạn khi có hàng' : 'Đã lưu. Xác minh tài khoản tại shop để nhận được thông báo')
      st.reload()
    } catch (e) { toast(friendly(e)) }
  }
  return html`<button type="button" class=${'btn ' + (v.notify ? 'light' : 'out')} style="flex:1.4" onClick=${toggle}><${Icon} n="bell" /> ${v.notify ? 'Đã bật báo có hàng' : 'Báo khi có hàng'}</button>`
}

export function Favorites() {
  const l = useLoad(() => rpc('my_favorites'))
  return html`<div>
    <${Header} title="Sản phẩm yêu thích" onBack=${() => back('member')} />
    <div class="page" style="padding-top:4px">
      <${Loaded} st=${l} empty="Chưa có sản phẩm yêu thích. Bấm ♥ trên trang sản phẩm để lưu lại.">${(x) => html`<div class="grid">${x.map((p) => html`<${Tile} key=${p.id} p=${p} />`)}</div>`}<//>
    </div>
  </div>`
}

// ---------- Đánh giá sản phẩm ----------
const RATING_TEXT = ['', 'Rất tệ', 'Chưa hài lòng', 'Bình thường', 'Hài lòng', 'Rất hài lòng']

export function Reviews({ p, st }) {
  const stats = useLoad(async () => (await q(sb.from('v_review_stats').select('*').eq('product_id', p.id)))[0] || null, [p.id])
  const list = useLoad(() => rpc('product_reviews_list', { p_product_id: p.id, p_limit: 30 }), [p.id, !!S.session])
  const [writing, setWriting] = useState(false)
  const [zoom, setZoom] = useState(null)
  if (stats.error && list.error) return null        // chưa chạy SQL: ẩn cả mục
  const me = st.data
  const s = stats.data
  function done() { setWriting(false); stats.reload(); list.reload(); st.reload(); loadRatings(true); refreshAccount().catch(() => {}) }
  return html`<div class="col rv" style="gap:12px">
    <div class="sect"><h2>Đánh giá sản phẩm</h2></div>
    ${s?.review_count ? html`<div class="rv-sum">
      <div class="rv-big"><b>${dec(s.avg_rating)}</b><${Stars} value=${s.avg_rating} size=${15} /><span class="xs muted">${num(s.review_count)} đánh giá</span></div>
      <div class="rv-bars">${[5, 4, 3, 2, 1].map((k) => html`<div class="rv-bar" key=${k}><span>${k} ★</span><i><b style=${{ width: (s['r' + k] || 0) * 100 / s.review_count + '%' }}></b></i><span>${s['r' + k] || 0}</span></div>`)}</div>
    </div>` : html`<div class="small muted">Chưa có đánh giá nào. ${me?.can_review ? 'Hãy là người đầu tiên đánh giá!' : ''}</div>`}
    ${me?.can_review ? html`<button type="button" class="btn out block" onClick=${() => setWriting(true)}><${Icon} n="star" /> ${me.review ? 'Sửa đánh giá của bạn' : 'Viết đánh giá' + (me.review_points > 0 ? ` (+${me.review_points} điểm)` : '')}</button>`
      : me?.login && me.linked ? html`<div class="xs muted">Chỉ khách đã mua sản phẩm này tại shop mới viết được đánh giá.</div>` : null}
    ${(list.data || []).map((r) => html`<div class="rv-item" key=${r.id}>
      <div class="row" style="gap:10px">
        <span class="rv-av">${(r.display_name || 'K').trim()[0]}</span>
        <div class="grow"><div class="bold small">${r.display_name}${r.mine ? ' (bạn)' : ''}</div>
          <div class="row" style="gap:6px"><${Stars} value=${r.rating} size=${12} /><span class="xs muted">${fmtDate(r.created_at)}</span></div></div>
        <span class="tag ok">Đã mua hàng</span>
      </div>
      ${r.body && html`<div class="rv-body">${r.body}</div>`}
      ${r.images?.length > 0 && html`<div class="rv-imgs">${r.images.map((u) => html`<img key=${u} src=${u} alt="Ảnh khách chụp" loading="lazy" onClick=${() => setZoom(u)} />`)}</div>`}
      ${r.reply && html`<div class="rv-reply"><b>Phản hồi của shop: </b>${r.reply}</div>`}
    </div>`)}
    ${writing && html`<${ReviewDialog} pid=${p.id} name=${niceName(p.name)} old=${me?.review} onClose=${() => setWriting(false)} onDone=${done} />`}
    ${zoom && html`<div class="overlay" onClick=${() => setZoom(null)}><img class="rv-zoom" src=${zoom} alt="" /></div>`}
  </div>`
}

export function ReviewDialog({ pid, name, old, onClose, onDone }) {
  const [rating, setRating] = useState(old?.rating || 5)
  const [body, setBody] = useState(old?.body || '')
  const [imgs, setImgs] = useState(old?.images || [])
  const [busy, setBusy] = useState('')
  const file = useRef()
  async function add(e) {
    const fs = [...e.target.files].slice(0, 4 - imgs.length)
    e.target.value = ''
    for (const f of fs) {
      setBusy('Đang tải ảnh...')
      try { const u = await uploadChatImage(f); setImgs((l) => [...l, u].slice(0, 4)) } catch (err) { toast(friendly(err)); break }
    }
    setBusy('')
  }
  async function send() {
    setBusy('Đang gửi...')
    try {
      const r = await rpc('submit_review', { p_product_id: pid, p_rating: rating, p_body: body, p_images: imgs })
      toast(r?.points > 0 ? `Cảm ơn bạn đã đánh giá! +${r.points} điểm` : 'Đã lưu đánh giá')
      onDone()
    } catch (e) { toast(friendly(e)); setBusy('') }
  }
  return html`<${Dialog} title="Đánh giá sản phẩm" onClose=${onClose}
    actions=${[html`<button type="button" onClick=${onClose}>Hủy</button>`, html`<button type="button" disabled=${!!busy} onClick=${send}>${busy || 'Gửi đánh giá'}</button>`]}>
    <div class="small muted clamp2">${name}</div>
    <div class="rv-pick">${[1, 2, 3, 4, 5].map((i) => html`<button type="button" key=${i} class=${i <= rating ? 'on' : ''} aria-label=${i + ' sao'} onClick=${() => setRating(i)}>★</button>`)}
      <span class="small bold">${RATING_TEXT[rating]}</span></div>
    <textarea class="input" rows="4" maxlength="1000" placeholder="Sản phẩm dùng thế nào? Có hợp với da bạn không?" value=${body} onInput=${(e) => setBody(e.target.value)}></textarea>
    <div class="rv-imgs">
      ${imgs.map((u, i) => html`<span class="rv-th" key=${u}><img src=${u} alt="" /><button type="button" aria-label="Bỏ ảnh" onClick=${() => setImgs((l) => l.filter((_, j) => j !== i))}>×</button></span>`)}
      ${imgs.length < 4 && S.store.imageServer && html`<button type="button" class="rv-add" onClick=${() => file.current.click()}><${Icon} n="image" /><span class="xs">Thêm ảnh</span></button>`}
    </div>
    <input ref=${file} type="file" accept="image/*" multiple hidden onChange=${add} />
  <//>`
}

/** Trang "Đánh giá sản phẩm đã mua": các món đã mua chưa đánh giá */
export function ReviewTodo() {
  const l = useLoad(() => rpc('my_review_todo'))
  const [pick, setPick] = useState(null)
  return html`<div>
    <${Header} title="Đánh giá sản phẩm đã mua" onBack=${() => back('member')} />
    <div class="page" style="padding-top:4px;gap:10px;max-width:760px">
      <${Loaded} st=${l} empty="Bạn đã đánh giá hết các sản phẩm đã mua. Cảm ơn bạn!">${(x) => x.map((p) => html`
        <div class="list-row" key=${p.product_id} onClick=${() => go('product/' + p.product_id)}>
          <${Art} name=${p.name} url=${p.image_url} />
          <div class="grow col" style="gap:3px"><div class="bold clamp2 small">${niceName(p.name)}</div><div class="xs muted">Mua ngày ${fmtDate(p.bought_at)}</div></div>
          <button type="button" class="btn sm" onClick=${(e) => { e.stopPropagation(); setPick(p) }}>Đánh giá</button>
        </div>`)}<//>
    </div>
    ${pick && html`<${ReviewDialog} pid=${pick.product_id} name=${niceName(pick.name)} onClose=${() => setPick(null)}
      onDone=${() => { setPick(null); l.reload(); loadRatings(true); refreshAccount().catch(() => {}) }} />`}
  </div>`
}
