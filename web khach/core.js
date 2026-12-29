// Phần dùng chung của trang khách: máy chủ, trạng thái, định dạng, thành phần giao diện
import { h, render, useState, useEffect, useRef, useMemo, useCallback } from './vendor/preact.js'
import htm from './vendor/htm.js'
import { createClient } from './vendor/supabase.js'
import qrcode from './vendor/qrcode.js'
import { SUPABASE_URL, SUPABASE_ANON_KEY, GAME_URL } from './config.js'
import { HelpBtn } from './tour.js'
export { GAME_URL }

export const html = htm.bind(h)
export { h, render, useState, useEffect, useRef, useMemo, useCallback }

// ---------- Giao diện ----------
// Shop chọn giao diện chung trên web quản lý (lưu 'web_theme', mỗi lần đổi khách đều đổi theo).
// Khách vẫn tự chọn lại được trên máy mình; lần sau shop đổi thì lại theo shop.
// Shop để "Tự động": dịp Tết dùng giao diện Tết, tháng 12 Giáng sinh, các tháng khác Hồng – kem.
const NOEL = new Date().getMonth() === 11
// Tết Đinh Mùi (năm con dê): mùng 1 là 06/02/2027. Tự bật từ 23 tháng Chạp (30/01) đến hết rằm tháng Giêng (21/02).
const TET = (() => { const n = Date.now(); return n >= new Date(2027, 0, 30).getTime() && n < new Date(2027, 1, 22).getTime() })()
const ALL_THEMES = [
  ['rose', 'Hồng – kem', '#fbf6f7'],
  ['classic', 'Kem – thẻ đen', '#fbf6f7'],
  ['gold', 'Đen – vàng kim', '#0f0e0d'],
  ['noel', 'Giáng sinh', '#0d2a20'],
  ['noel-sang', 'Giáng sinh sáng', '#f7f9fb'],
  ['tet', 'Tết Đinh Mùi', '#6d0c12'],
  ['3d', 'Phòng trưng bày 3D', '#1a0b1f'],
  ['kinh', 'Kính hồng', '#fdeef4']
]
const read = (k) => { try { return localStorage.getItem(k) } catch { return null } }
const write = (k, v) => { try { localStorage.setItem(k, v) } catch { /* bỏ qua */ } }
// Bản cũ có giao diện 'shop3d' (Cửa hàng 3D): nay là Hồng – kem + bật dạng cửa hàng 3D
const chuan = (v) => v && v.theme === 'shop3d' ? { ...v, theme: 'rose', shop3d: true } : v
const readShop = () => { try { return chuan(JSON.parse(read('lp-theme-shop') || 'null')) } catch { return null } }
let shopTheme = readShop()      // { theme, at, music, shop3d }
if (read('lp-theme') === 'shop3d') { write('lp-theme', 'rose'); write('lp-3d', '1'); write('lp-3d-at', read('lp-theme-at') || '0') }
export const THEMES = []
// Khách chọn được mọi giao diện quanh năm (kể cả Giáng sinh, Tết), trừ giao diện shop ẩn trên web quản lý.
// Giao diện shop đang dùng (hoặc giao diện tự động theo dịp khi shop để "Tự động") thì luôn có.
// Ngày lễ chỉ dùng để tự chọn giao diện khi shop để "Tự động".
const macDinh = () => TET ? 'tet' : NOEL ? 'noel-sang' : 'rose'
function listThemes() {
  THEMES.length = 0
  const an = Array.isArray(shopTheme?.hidden) ? shopTheme.hidden : []
  const cuaShop = ALL_THEMES.some((t) => t[0] === shopTheme?.theme) ? shopTheme.theme : macDinh()
  ALL_THEMES.forEach((t) => { if (t[0] === cuaShop || !an.includes(t[0])) THEMES.push(t) })
}
listThemes()
/** Trang đang chạy trong màn hình của shop 3D (index.html?man=1 nằm trong khung iframe): không có thanh dưới */
export const MAN = new URLSearchParams(location.search).has('man')
/** Giao diện màu (khách tự chọn mới hơn thì theo khách, không thì theo shop) */
export function getTheme() {
  const mine = read('lp-theme'), at = Number(read('lp-theme-at')) || 0
  if (THEMES.some((x) => x[0] === mine) && !(shopTheme?.at > at)) return mine
  if (shopTheme && THEMES.some((x) => x[0] === shopTheme.theme)) return shopTheme.theme
  return macDinh()
}
/** Dạng cửa hàng 3D (bật/tắt riêng, dùng được với mọi giao diện màu): khách tự bật/tắt mới hơn thì theo khách, không thì theo shop */
export function is3d() {
  const mine = read('lp-3d'), at = Number(read('lp-3d-at')) || 0
  if (mine !== null && !(shopTheme?.at > at)) return mine === '1'
  return !!shopTheme?.shop3d
}
/** Khung ngoài đang chạy dạng 3D lúc mở trang (đổi bật/tắt thì phải tải lại) */
const LUC_MO_3D = MAN || is3d()
const taiLaiNeuDoi3d = () => { if (!MAN && is3d() !== LUC_MO_3D) location.reload() }
export function set3d(on) {
  write('lp-3d', on ? '1' : '0'); write('lp-3d-at', String(Date.now()))
  taiLaiNeuDoi3d()        // trang trong màn hình shop: khung ngoài nghe sự kiện 'storage' bên dưới rồi tự tải lại
}
/** Shop cho phát nhạc nền trên trang khách không (web quản lý > Cài đặt > Giao diện trang khách) */
export const shopMusic = () => shopTheme?.music !== false
/** Giao diện lễ đang dùng ('noel' | 'tet' | null): có hoa/tuyết rơi và nhạc. Trong màn hình shop 3D thì shop tự trang trí, trang không rơi tuyết/phát nhạc */
export const festive = () => { if (MAN) return null; const t = getTheme(); return t === 'tet' ? t : t.startsWith('noel') ? 'noel' : null }
export function applyTheme(t) {
  const th = ALL_THEMES.find((x) => x[0] === t) || ALL_THEMES[0]
  const root = document.documentElement
  if (th[0] === 'classic') root.removeAttribute('data-theme'); else root.setAttribute('data-theme', th[0])
  document.querySelectorAll('meta[name="theme-color"]').forEach((m) => m.setAttribute('content', th[2]))
  dispatchEvent(new CustomEvent('lp-theme', { detail: th[0] }))
}
export function setTheme(t) {
  write('lp-theme', t); write('lp-theme-at', String(Date.now()))
  applyTheme(t)
}
/** Giao diện shop chọn (đọc từ máy chủ khi mở trang) */
function setShopTheme(v) {
  v = chuan(v)
  const next = v && v.theme ? { theme: String(v.theme), at: Number(v.at) || 0, music: v.music !== false, shop3d: !!v.shop3d, hidden: Array.isArray(v.hidden) ? v.hidden.map(String) : [] } : null
  if (JSON.stringify(next) === JSON.stringify(shopTheme)) return
  shopTheme = next
  write('lp-theme-shop', JSON.stringify(next))
  listThemes()
  applyTheme(getTheme())
  taiLaiNeuDoi3d()
}
// Trang khác cùng máy (vd. trang trong màn hình shop 3D) đổi giao diện: đổi màu theo, đổi bật/tắt 3D thì tải lại
addEventListener('storage', (e) => {
  if (!/^lp-(theme|3d)/.test(e.key || '')) return
  shopTheme = readShop(); listThemes()
  applyTheme(getTheme())
  taiLaiNeuDoi3d()
})
applyTheme(getTheme())

// Phiên đăng nhập của khách lưu riêng (không lẫn với tài khoản nhân viên trên trang quản lý cùng tên miền)
export const sb = createClient(SUPABASE_URL, SUPABASE_ANON_KEY, {
  auth: { persistSession: true, autoRefreshToken: true, storageKey: 'bs-khach-auth' }
})

// ---------- Định dạng ----------
const grp = (n) => Math.round(Number(n) || 0).toString().replace(/\B(?=(\d{3})+(?!\d))/g, '.')
export const vnd = (n) => grp(n) + 'đ'
export const num = (n) => grp(n)
const pad = (n) => String(n).padStart(2, '0')
export const fmtDate = (ms) => { if (!ms) return ''; const d = new Date(Number(ms)); return `${pad(d.getDate())}/${pad(d.getMonth() + 1)}/${d.getFullYear()}` }
export const fmtDateTime = (ms) => { if (!ms) return ''; const d = new Date(Number(ms)); return `${pad(d.getHours())}:${pad(d.getMinutes())} ${fmtDate(ms)}` }
export const mult = (x) => String(Number(x) || 0).replace('.', ',')
/** Chữ tìm kiếm không dấu, chữ thường (khớp cột search_text trên máy chủ) */
export const norm = (s) => String(s || '').toLowerCase().replace(/đ/g, 'd').normalize('NFD').replace(/[̀-ͯ]/g, '')
export const shortMoney = (v) => v <= 0 ? '0đ' : v >= 1e6 ? String(Math.round(v / 1e5) / 10).replace('.', ',') + 'tr' : Math.floor(v / 1000) + 'k'
/** 0901 234 567 / +84901234567 -> 0901234567 */
export function normalizePhone(raw) {
  let d = String(raw || '').replace(/\D/g, '')
  if (d.startsWith('84') && d.length === 11) d = '0' + d.slice(2)
  if (d.length === 9 && !d.startsWith('0')) d = '0' + d
  return d
}
/** Email nội bộ của tài khoản khách (giống app khách) */
export const emailOf = (phone) => normalizePhone(phone) + '@khach.beautystore.app'
export const dealKindLabel = (k) => ({ SALE: 'Khuyến mại', DISCOUNT: 'Giảm giá', CLEARANCE: 'Thanh lý' }[k] || 'Ưu đãi')
export const GENDERS = [['FEMALE', 'Nữ'], ['MALE', 'Nam'], ['OTHER', 'Khác']]
export const genderLabel = (g) => (GENDERS.find((x) => x[0] === g) || ['', ''])[1]

// ---------- Ngày sinh: lưu '1995-03-14' / '0000-03-14' (không rõ năm), nhập '14/03/1995' hoặc '14/03' ----------
/** Ô ngày sinh: gõ số tự chèn "/" (02 → 02/, 0213 → 02/13/, 02131984 → 02/13/1984) */
export function maskBirthday(value, prev = '') {
  const parts = String(value || '').split('/')
  for (let i = 0; i < Math.min(2, parts.length - 1); i++) { const d = parts[i].replace(/\D/g, ''); if (d.length === 1) parts[i] = '0' + d }
  const d = parts.join('').replace(/\D/g, '').slice(0, 8)
  const adding = String(value || '').length > String(prev || '').length
  let s = d.slice(0, 2)
  if (d.length > 2 || (adding && d.length === 2)) s += '/' + d.slice(2, 4)
  if (d.length > 4 || (adding && d.length === 4)) s += '/' + d.slice(4)
  return s
}
export function parseBirthday(input) {
  const s = (input || '').trim()
  if (!s) return ''
  const p = s.split(/[\/\-. ]+/).filter(Boolean)
  if (p.length < 2 || p.length > 3 || p.some((x) => !/^\d+$/.test(x))) return null
  const d = +p[0]; const m = +p[1]; let y = 0
  if (p.length === 3) { y = +p[2]; if (p[2].length <= 2) y += y > new Date().getFullYear() % 100 ? 1900 : 2000 }
  if (m < 1 || m > 12 || d < 1 || d > 31) return null
  if (y && (y < 1900 || y > new Date().getFullYear())) return null
  const t = new Date(y || 2000, m - 1, d)
  if (t.getMonth() !== m - 1) return null
  return `${String(y).padStart(4, '0')}-${pad(m)}-${pad(d)}`
}
export function formatBirthday(b) {
  const r = (b || '').match(/^(\d{4})-(\d{2})-(\d{2})$/)
  if (!r) return ''
  return r[1] === '0000' ? `${r[3]}/${r[2]}` : `${r[3]}/${r[2]}/${r[1]}`
}
export const isBirthdayToday = (b) => { const r = (b || '').match(/^\d{4}-(\d{2})-(\d{2})$/); const t = new Date(); return !!r && +r[1] === t.getMonth() + 1 && +r[2] === t.getDate() }

// ---------- Sản phẩm ----------
/** Tên hàng cho dễ đọc (chỉ đổi cách hiện): bỏ ký hiệu thừa ở đầu; tên viết TOÀN CHỮ HOA -> Viết Hoa Đầu Từ, giữ SPF, B5, 3CE... */
const KEEP = new Set(['PA', 'UV', 'UVA', 'UVB', 'EGF', 'DNA', 'AHA', 'BHA', 'PHA', 'HA', 'MAC'])
export function niceName(raw) {
  let s = String(raw || '').normalize('NFC').replace(/^[^\p{L}\p{N}[(]+/u, '').replace(/\s+/g, ' ').trim()
  if (!s) return String(raw || '')
  const letters = s.match(/\p{L}/gu) || []
  if (letters.length > 5 && letters.filter((c) => c !== c.toLowerCase()).length > letters.length * 0.7) {
    s = s.replace(/[\p{L}\p{N}]+/gu, (w) => (/^\d+(ML|GR?|KG|L|CM|MM)(X\d+)?$/i.test(w) ? w.toLowerCase()
      : /\d/.test(w) || KEEP.has(w) || !/[aeiouy]/.test(norm(w)) ? w : w[0] + w.slice(1).toLowerCase()))
  }
  return s[0].toUpperCase() + s.slice(1)
}
export const title = (p) => niceName(p?.name) + (p?.variant ? ` (${p.variant})` : '')
export const onDeal = (p) => p.deal_price != null && p.deal_price > 0 && p.deal_price < p.sale_price
export const priceOf = (p) => (onDeal(p) ? p.deal_price : p.sale_price)
export const percentOff = (p) => (onDeal(p) && p.sale_price > 0 ? Math.round((p.sale_price - p.deal_price) * 100 / p.sale_price) : 0)

// ---------- Máy chủ ----------
/** Lỗi máy chủ -> câu dễ hiểu (giống app khách) */
export function friendly(e) {
  const m = e?.message || e?.error_description || String(e || 'Có lỗi xảy ra')
  if (/Invalid login credentials/i.test(m)) return 'Sai số điện thoại hoặc mật khẩu'
  if (/already registered/i.test(m)) return 'Số điện thoại này đã đăng ký. Hãy đăng nhập.'
  if (/Password should be/i.test(m)) return 'Mật khẩu cần tối thiểu 6 ký tự'
  if (/JWT expired/i.test(m)) return 'Phiên đăng nhập đã hết hạn, hãy đăng nhập lại'
  if (/Failed to fetch|NetworkError|Load failed/i.test(m)) return 'Không kết nối được máy chủ, kiểm tra mạng rồi thử lại'
  return m
}
export async function q(builder) {
  const { data, error } = await builder
  if (error) throw new Error(friendly(error))
  return data
}
export const rpc = (name, args = {}) => q(sb.rpc(name, args))

// ---------- Trạng thái chung ----------
const HOLD_KEY = 'bs-khach-hold'
export const S = {
  session: null,
  account: null,
  store: { name: '', address: '', phone: '', footer: '' },
  catalogGroup: null,       // nhóm danh mục mở sẵn khi chuyển sang Sản phẩm từ trang chủ
  chatUnread: 0,           // tin shop gửi mà khách chưa xem
  chatProduct: null,        // sản phẩm đang hỏi shop (từ trang chi tiết sản phẩm)
  hold: (() => { try { return JSON.parse(localStorage.getItem(HOLD_KEY) || '[]') } catch { return [] } })()
}
const subs = new Set()
export function emit() {
  try { localStorage.setItem(HOLD_KEY, JSON.stringify(S.hold)) } catch { /* bỏ qua */ }
  subs.forEach((f) => f())
}
/** Vẽ lại khi trạng thái chung đổi */
export function useStore() {
  const [, set] = useState(0)
  useEffect(() => { const f = () => set((x) => x + 1); subs.add(f); return () => subs.delete(f) }, [])
  return S
}
// Giỏ đổi ở nơi khác (shop 3D bỏ món vào giỏ, hoặc thẻ trình duyệt khác): đọc lại để không ghi đè mất món
addEventListener('storage', (e) => {
  if (e.key !== HOLD_KEY) return
  try { S.hold = JSON.parse(e.newValue || '[]') } catch { S.hold = [] }
  subs.forEach((f) => f())
})
export const holdCount = () => S.hold.reduce((s, x) => s + x.quantity, 0)
/** Thêm vào giỏ giữ hàng (cùng sản phẩm + cùng ưu đãi thì cộng dồn, không vượt max) */
export function addToHold(item) {
  const i = S.hold.findIndex((x) => x.productId === item.productId && (x.dealId || null) === (item.dealId || null))
  if (i >= 0) {
    const cur = S.hold[i]
    if (cur.quantity >= cur.max) return false
    S.hold[i] = { ...cur, ...item, quantity: Math.min(cur.max, cur.quantity + item.quantity), max: item.max }
  } else {
    if (item.max <= 0) return false
    S.hold.push({ ...item, quantity: Math.max(1, Math.min(item.quantity, item.max)) })
  }
  emit()
  return true
}
export async function refreshAccount() {
  const a = await rpc('my_account')
  S.account = a
  emit()
  return a
}
export async function loadStore() {
  const rows = await q(sb.from('v_store').select('*'))
  const st = { name: '', address: '', phone: '', footer: '', imageServer: '' }
  let hasTheme = false
  for (const r of rows || []) {
    if (r.key === 'web_theme') { hasTheme = true; let v = null; try { v = JSON.parse(r.value) } catch { /* bỏ qua */ } setShopTheme(v); continue }
    if (r.key === 'image_server') { let u = r.value; try { u = JSON.parse(u) } catch { /* chuỗi thường */ } st.imageServer = String(u || '').trim().replace(/\/+$/, ''); continue }
    let v = null
    try { v = typeof r.value === 'string' ? JSON.parse(r.value) : r.value } catch { v = null }
    if (!v) continue
    if (r.key === 'store_info') { st.name = /beauty\s*store/i.test(v.name || '') ? '' : (v.name || ''); st.address = v.address || '' }
    if (r.key === 'bill') { st.phone = v.phone || ''; st.footer = v.footer || '' }
  }
  if (!hasTheme) setShopTheme(null)
  S.store = st
  emit()
}
/**
 * Gỡ đăng ký thông báo của máy này khỏi tài khoản đang đăng nhập (máy dùng chung không còn nhận thông báo riêng của người trước).
 * Giữ quyền thông báo của trình duyệt: lần sau đăng nhập, trang tự gắn lại máy này với tài khoản mới.
 */
async function dropPushOfThisDevice() {
  try {
    const r = await navigator.serviceWorker?.getRegistration('./')
    const sub = await r?.pushManager?.getSubscription()
    if (sub) await Promise.race([sb.rpc('push_unsubscribe', { p_endpoint: sub.endpoint }), new Promise((ok) => setTimeout(ok, 4000))])
  } catch { /* bỏ qua: không chặn đăng xuất */ }
}
/**
 * Nén ảnh trước khi gửi: cạnh dài tối đa 1080px, ưu tiên WebP (nhẹ hơn JPEG ~30%), máy không hỗ trợ thì JPEG.
 * Tự hạ chất lượng / kích thước tới khi ảnh dưới ~200 KB. Ảnh gốc đã nhỏ hơn thì giữ ảnh gốc.
 */
export async function compressImage(file, { max = 1080, target = 200 * 1024 } = {}) {
  if (!file?.type?.startsWith('image/')) throw new Error('File không phải ảnh')
  let bmp
  try { bmp = await createImageBitmap(file, { imageOrientation: 'from-image' }) } catch { bmp = await createImageBitmap(file) }
  const encode = (w, h, type, q) => {
    const c = document.createElement('canvas')
    c.width = w; c.height = h
    const g = c.getContext('2d')
    g.fillStyle = '#fff'; g.fillRect(0, 0, w, h)            // ảnh PNG nền trong suốt -> nền trắng
    g.imageSmoothingQuality = 'high'
    g.drawImage(bmp, 0, 0, w, h)
    return new Promise((ok) => c.toBlob(ok, type, q))
  }
  let k = Math.min(1, max / Math.max(bmp.width, bmp.height))
  let type = 'image/webp', q = 0.74, out = null
  for (let i = 0; i < 8; i++) {
    const w = Math.max(1, Math.round(bmp.width * k)), h = Math.max(1, Math.round(bmp.height * k))
    out = await encode(w, h, type, q)
    if (!out || (type === 'image/webp' && out.type !== 'image/webp')) {   // Safari cũ không xuất được WebP
      type = 'image/jpeg'; out = await encode(w, h, type, q)
    }
    if (!out || out.size <= target) break
    if (q > 0.5) q -= 0.08; else k *= 0.82                     // giảm chất lượng trước, rồi mới thu nhỏ
  }
  bmp.close?.()
  if (!out) throw new Error('Không đọc được ảnh')
  const keepOriginal = /^image\/(jpeg|webp)$/.test(file.type) && file.size <= out.size && file.size <= target
  return keepOriginal ? file : out
}
/** Tải ảnh chat lên máy chủ ảnh của shop (Cloudflare R2) -> đường dẫn ảnh */
export async function uploadChatImage(file) {
  const server = S.store.imageServer
  if (!server) throw new Error('Shop chưa bật gửi ảnh. Bạn có thể gửi ảnh qua Zalo.')
  const blob = await compressImage(file)
  const { data } = await sb.auth.getSession()
  const token = data.session?.access_token
  if (!token) throw new Error('Phiên đăng nhập đã hết, hãy đăng nhập lại')
  let r
  try { r = await fetch(server + '/chat-upload', { method: 'POST', headers: { Authorization: 'Bearer ' + token, 'Content-Type': blob.type || 'image/jpeg' }, body: blob }) }
  catch { throw new Error('Không gửi được ảnh, kiểm tra mạng rồi thử lại') }
  const j = await r.json().catch(() => ({}))
  if (!r.ok || !j.url) throw new Error(j.error || 'Không gửi được ảnh (mã ' + r.status + ')')
  return j.url
}

export async function logout() {
  await dropPushOfThisDevice()          // phải chạy TRƯỚC khi đăng xuất (cần phiên đăng nhập)
  try { await sb.auth.signOut() } catch { /* bỏ qua */ }
  S.session = null; S.account = null; S.hold = []
  emit()
  location.hash = '#/'
}
export const accountPoints = (a) => a?.customer?.points || 0
export const accountName = (a) => a?.customer?.name || a?.full_name || ''

// ---------- Điều hướng (#/trang/tham-số) ----------
// Chuyển trang mượt: trình duyệt chụp ảnh trang cũ và trang mới rồi trượt hai ảnh bằng card đồ họa
// (không đụng vào trang thật nên không giật dù trang mới còn đang tải). Máy không hỗ trợ thì đổi trang ngay.
const TAB_ORDER = ['home', 'catalog', 'offers', 'hold', 'member']
const routeName = (h) => h.replace(/^#\/?/, '').split('?')[0].split('/').filter(Boolean)
function chieuChuyen(from, to) {
  const [a = 'home', x] = routeName(from), [b = 'home', y] = routeName(to)
  if (a === b && x === y) return ''
  if (a === 'chat' || b === 'chat' || a === 'login' || b === 'login') return ''
  const i = TAB_ORDER.indexOf(a), k = TAB_ORDER.indexOf(b)
  if (i >= 0 && k >= 0) return k > i ? 'phai' : 'trai'
  return k < 0 ? 'vao' : 'ra'
}
const coChuyen = () => !MAN && document.startViewTransition && !matchMedia('(prefers-reduced-motion: reduce)').matches && document.visibilityState === 'visible'
export function useRoute() {
  const [hash, setHash] = useState(location.hash)
  useEffect(() => {
    let cur = location.hash
    const f = () => {
      const next = location.hash, dir = chieuChuyen(cur, next); cur = next
      if (!dir || !coChuyen()) return setHash(next)
      const root = document.documentElement
      root.dataset.chuyen = dir
      // Preact vẽ lại ở microtask; chờ 1 nhịp để ảnh "trang mới" là trang đã vẽ xong
      const t = document.startViewTransition(() => { setHash(next); return new Promise((r) => setTimeout(r, 0)) })
      t.ready.catch(() => {})   // trình duyệt hủy hiệu ứng (vd thanh địa chỉ co giãn): trang vẫn đổi, chỉ không có hiệu ứng
      t.finished.catch(() => {}).finally(() => { if (root.dataset.chuyen === dir) delete root.dataset.chuyen })
    }
    window.addEventListener('hashchange', f); return () => window.removeEventListener('hashchange', f)
  }, [])
  const parts = hash.replace(/^#\/?/, '').split('?')[0].split('/').filter(Boolean)
  return { name: parts[0] || 'home', arg: parts[1] }
}
export const go = (path) => { location.hash = '#/' + path }
export const back = (fallback = 'home') => { if (history.length > 1) history.back(); else go(fallback) }

// ---------- Tải dữ liệu ----------
/** Tải dữ liệu khi vào màn hình (và khi deps đổi hoặc gọi reload) */
export function useLoad(fn, deps = []) {
  const [st, setSt] = useState({ data: null, error: null, loading: true })
  const [tick, setTick] = useState(0)
  useEffect(() => {
    let alive = true
    setSt((s) => ({ ...s, loading: true }))
    Promise.resolve().then(fn).then(
      (data) => alive && setSt({ data, error: null, loading: false }),
      (e) => alive && setSt((s) => ({ data: s.data, error: friendly(e), loading: false })))
    return () => { alive = false }
  }, [...deps, tick])
  return { ...st, reload: () => setTick((t) => t + 1) }
}

// ---------- Thông báo ----------
export function toast(msg) {
  const box = document.getElementById('toasts')
  if (!box) return
  const el = document.createElement('div')
  el.textContent = msg
  box.appendChild(el)
  setTimeout(() => el.remove(), 3200)
}

// ---------- Biểu tượng ----------
// Bộ icon nét mảnh (vẽ bằng đường viền, đồng bộ toàn web)
const P = {
  home: 'M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z',
  grid: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z',
  tag: 'M20.6 13.4l-7.2 7.2a2 2 0 0 1-2.8 0L3 13V3h10l7.6 7.6a2 2 0 0 1 0 2.8zM7.5 7.5h.01',
  bag: 'M5 8h14l-1 12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1L5 8zM9 8V6a3 3 0 0 1 6 0v2',
  person: 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21a8 8 0 0 1 16 0',
  search: 'M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14zM20 20l-4-4',
  back: 'M15 5l-7 7 7 7',
  chat: 'M21 12a8 8 0 0 1-11.6 7.1L4 20l1.1-4.6A8 8 0 1 1 21 12z',
  gift: 'M3 9h18v4H3zM5 13h14v8H5zM12 9v12M12 9S8 9 7.4 7.8C6.6 6 8.6 4.4 10.3 5.6 11.4 6.4 12 9 12 9zM12 9s4 0 4.6-1.2c.8-1.8-1.2-3.4-2.9-2.2C12.6 6.4 12 9 12 9z',
  qr: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 14h2M14 18v2h2M18 18h2v2h-2z',
  receipt: 'M6 3h12v18l-3-2-3 2-3-2-3 2zM9 8h6M9 12h6M9 16h3',
  close: 'M6 6l12 12M18 6 6 18',
  send: 'M4 12l16-8-6 16-2.5-6.5zM11.5 13.5 20 4',
  image: 'M4 5h16v14H4zM4 16l5-5 4 4 3-3 4 4M15.5 9.5a1.5 1.5 0 1 0 0-.01',
  star: 'M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z',
  store: 'M4 9l1.5-5h13L20 9zM4 9a2.7 2.7 0 0 0 5.3 0 2.7 2.7 0 0 0 5.4 0 2.7 2.7 0 0 0 5.3 0M5 11v9h14v-9M10 20v-5h4v5',
  lock: 'M6 11h12v10H6zM8.5 11V7.5a3.5 3.5 0 0 1 7 0V11',
  logout: 'M9 4H5v16h4M15 8l4 4-4 4M19 12H9',
  chev: 'M9 6l6 6-6 6',
  ticket: 'M3 7h18v3a2 2 0 0 0 0 4v3H3v-3a2 2 0 0 0 0-4zM14 7v2M14 11v2M14 15v2',
  check: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM8 12l3 3 5-6',
  heart: 'M12 20s-7.5-4.6-9-9.3C2 7.3 4.3 4.5 7.3 4.5c2 0 3.4 1.1 4.7 2.8 1.3-1.7 2.7-2.8 4.7-2.8 3 0 5.3 2.8 4.3 6.2C19.5 15.4 12 20 12 20z',
  phone: 'M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2z',
  eye: 'M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12zM12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z',
  eyeoff: 'M3 3l18 18M10.6 5.1A10 10 0 0 1 12 5c6.4 0 10 7 10 7a17 17 0 0 1-3.2 4.2M6.6 6.6C3.9 8.4 2 12 2 12s3.6 7 10 7c1.8 0 3.4-.5 4.8-1.3M9.9 9.9a3 3 0 0 0 4.2 4.2',
  refresh: 'M20 11a8 8 0 0 0-14.9-3M4 4v4h4M4 13a8 8 0 0 0 14.9 3M20 20v-4h-4',
  bell: 'M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4',
  help: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM9.6 9.2a2.5 2.5 0 0 1 4.4 1.6c0 1.7-2 2-2 3.4M12 17h.01',
  coin: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM8.5 12h7M12 8.5v7',
  game: 'M6 8h12a4 4 0 0 1 4 4v1a4 4 0 0 1-7 2.6L14 15h-4l-1 .6A4 4 0 0 1 2 13v-1a4 4 0 0 1 4-4zM7 10.5v3M5.5 12h3M16 11.5h.01M18 13.5h.01',
  // Nhóm hàng mỹ phẩm (danh mục + ảnh thay thế khi sản phẩm chưa có ảnh)
  lipstick: 'M9 21h6v-8H9zM10 13V8.5L14 5v8M8 21h8',
  sun: 'M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4',
  perfume: 'M10 3h4v3h-4zM12 6v2M7 8h10a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2zM12 12a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z',
  mask: 'M12 3c4.5 0 7 3 7 8s-3 10-7 10-7-5-7-10 2.5-8 7-8zM9 10h.01M15 10h.01M9.5 15c1.5 1 3.5 1 5 0',
  brush: 'M14 4l6 6-7 7-6-6zM7 11l-3 3c-1 1-1 3 0 4s3 1 4 0l3-3',
  cotton: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8z',
  drop: 'M12 3s6 6.5 6 11a6 6 0 0 1-12 0c0-4.5 6-11 6-11z',
  serum: 'M10 3h4v3h-4zM9 6h6l1 3v11a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V9zM8 13h8',
  jar: 'M5 10h14v9a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2zM6 6h12v4H6z',
  leaf: 'M5 19C5 10 10 5 20 4c-1 10-6 15-15 15zM5 19l7-7',
  body: 'M9 3h5v2M12 5v3M8 8h8l1 2v10a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V10z',
  hair: 'M4 9h16v4H4zM6 13v6M9 13v6M12 13v6M15 13v6M18 13v6',
  food: 'M3 11h18a9 9 0 0 1-18 0zM8 7c0-1.5 1-2 1-3.5M12 7c0-1.5 1-2 1-3.5M16 7c0-1.5 1-2 1-3.5',
  sparkle: 'M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8zM19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8z'
}
export const Icon = ({ n, size, style }) => html`<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" style=${{ width: size, height: size, ...(style || {}) }}><path d=${P[n] || P.sparkle} /></svg>`

/** Đoán biểu tượng theo tên danh mục / sản phẩm */
const KIND = [
  [/chong nang|sunscreen|\bspf\b|\buv\b/, 'sun'],
  [/\bson\b|lip|\bduong moi\b|^trang diem$/, 'lipstick'],
  [/nuoc hoa(?! hong)|perfume|body mist|\bedp\b|\bedt\b/, 'perfume'],
  [/mat na|\bmask\b/, 'mask'],
  [/\bco\b|brush|bong mut|\bmut\b|dung cu|phu kien/, 'brush'],
  [/tay trang|bong tay|cotton/, 'cotton'],
  [/sua rua|rua mat|cleanser|toner|nuoc hoa hong|xit khoang|lotion/, 'drop'],
  [/serum|tinh chat|ampoule|essence/, 'serum'],
  [/trang diem|makeup|make up|\bphan\b|che khuyet|kem nen|ke mat|chi ke|mascara|ma hong|cushion|eyeliner/, 'sparkle'],
  [/\bkem\b|cream|duong am|\bgel\b/, 'jar'],
  [/\btoc\b|dau goi|dau xa|hair|shampoo/, 'hair'],
  [/sua tam|\btam\b|body|duong the|xa phong/, 'body'],
  [/thuc pham|vitamin|collagen|do uong|nuoc uong|\bfood\b/, 'food'],
  [/duong da|cham soc da|skincare|\bskin\b/, 'leaf']
]
export function iconFor(text) {
  const t = norm(text)
  for (const [re, ic] of KIND) if (re.test(t)) return ic
  return 'sparkle'
}

// ---------- Thành phần ----------
export const Loading = () => html`<div class="loading"><div class="spin"></div></div>`
export const Empty = ({ children }) => html`<div class="empty">${children}</div>`
export const ErrorBox = ({ msg, retry }) => html`<div class="errbox"><div>${msg}</div>${retry && html`<button class="btn out sm" onClick=${retry}>Thử lại</button>`}</div>`

/** Nội dung theo trạng thái tải: đang tải / lỗi / trống / có dữ liệu */
export function Loaded({ st, empty, children }) {
  if (st.data == null && st.error) return html`<${ErrorBox} msg=${st.error} retry=${st.reload} />`
  if (st.data == null) return html`<${Loading} />`
  if (Array.isArray(st.data) && st.data.length === 0 && empty) return html`<${Empty}>${empty}<//>`
  return children(st.data)
}

export function Header({ title: t, onBack, children, chat = true }) {
  return html`<div class="head">
    ${onBack && html`<button class="iconbtn" aria-label="Quay lại" onClick=${onBack}><${Icon} n="back" /></button>`}
    <h1>${t}</h1>
    ${children}
    ${chat && html`<${ChatLink} />`}
    ${chat && html`<${HelpBtn} />`}
  </div>`
}

export function HoldButton() {
  useStore()
  const n = holdCount()
  return html`<button class="iconbtn" aria-label="Giỏ giữ hàng" onClick=${() => go('hold')}><${Icon} n="bag" />${n > 0 && html`<span class="badge">${n}</span>`}</button>`
}

/** Nút "Hỏi shop" (biểu tượng chat) ở góc trên mỗi trang: mở khung chat với shop */
export function ChatLink({ label = true }) {
  useStore()
  return html`<button class=${'iconbtn chat-link' + (label ? ' has-label' : '')} aria-label="Hỏi shop" onClick=${() => go('chat')}>
    <${Icon} n="chat" />${label && html`<span>Hỏi shop</span>`}${S.chatUnread > 0 && html`<span class="badge">${S.chatUnread}</span>`}</button>`
}

/** Ảnh sản phẩm: nền + chữ viết tắt; có ảnh thì phủ lên (ảnh lỗi vẫn còn chữ) */
export function Art({ name, url, cls = '', style, children }) {
  const [bad, setBad] = useState(false)
  return html`<div class=${'art ' + cls} style=${style}>
    <span class="ini"><${Icon} n=${iconFor(name)} /></span>
    ${url && !bad && html`<img src=${url} alt=${name || ''} loading="lazy" onError=${() => setBad(true)} />`}
    ${children}
  </div>`
}

export function Price({ price, original, big }) {
  const deal = original != null && original > price
  return html`<div>
    <div class=${'price' + (deal ? ' deal-p' : '')} style=${{ fontSize: big ? '26px' : '15px' }}>${vnd(price)}</div>
    ${deal && html`<div class="strike" style=${{ fontSize: big ? '15px' : '12px' }}>${vnd(original)}</div>`}
  </div>`
}
export const DealBadge = ({ percent, kind, style }) => percent > 0 ? html`<span class="deal" style=${style}>${kind ? kind + ' ' : ''}-${percent}%</span>` : null
export const TierChip = ({ name, multiplier }) => name ? html`<span class="tier">${name}${multiplier != null ? ' · x' + mult(multiplier) : ''}</span>` : null
export const Tag = ({ kind = 'mute', children }) => html`<span class=${'tag ' + kind}>${children}</span>`

/** Mã QR vẽ ngay trên trình duyệt (không cần mạng) */
export function Qr({ text, size = 180, label, fg = '#2b1d24', bg = '#fff', cls = 'qr' }) {
  const ref = useRef()
  useEffect(() => {
    const c = ref.current
    if (!c || !text) return
    const qr = qrcode(0, 'M')
    qr.addData(text)
    qr.make()
    const n = qr.getModuleCount()
    const dpr = window.devicePixelRatio || 1
    const px = Math.max(1, Math.floor(size * dpr / n))
    c.width = c.height = n * px
    c.style.width = c.style.height = size + 'px'
    const g = c.getContext('2d')
    g.fillStyle = bg; g.fillRect(0, 0, c.width, c.height)
    g.fillStyle = fg
    for (let r = 0; r < n; r++) for (let k = 0; k < n; k++) if (qr.isDark(r, k)) g.fillRect(k * px, r * px, px, px)
  }, [text, size, fg, bg])
  return html`<div class=${cls}><canvas ref=${ref} role="img" aria-label=${label || 'Mã QR'}></canvas></div>`
}

/** Hộp thoại xác nhận / nhập liệu */
export function Dialog({ title: t, onClose, children, actions }) {
  useEffect(() => {
    const f = (e) => e.key === 'Escape' && onClose?.()
    window.addEventListener('keydown', f)
    return () => window.removeEventListener('keydown', f)
  }, [])
  return html`<div class="overlay" onClick=${(e) => e.target === e.currentTarget && onClose?.()}>
    <div class="dialog" role="dialog" aria-modal="true">
      ${t && html`<h3>${t}</h3>`}
      ${children}
      ${actions && html`<div class="actions">${actions}</div>`}
    </div>
  </div>`
}

/** Ô ngày sinh có tự chèn "/" */
export function BirthdayInput({ value, onChange, err, placeholder = '14/03/1995 hoặc 14/03' }) {
  return html`<input class=${'input' + (err ? ' err' : '')} inputmode="numeric" placeholder=${placeholder} value=${value}
    onInput=${(e) => { const v = maskBirthday(e.target.value, value); e.target.value = v; onChange(v) }} />`
}

/** Mở trang Zalo / gọi điện cho shop */
export const zaloUrl = (phone) => 'https://zalo.me/' + String(phone || '').replace(/\D/g, '')
export const telUrl = (phone) => 'tel:' + String(phone || '').replace(/\D/g, '')

/** Mã vạch sản phẩm: mã EAN-13 / UPC-A hợp lệ thì vẽ vạch (quét được), mã khác chỉ hiện số */
const EAN_L = ['0001101', '0011001', '0010011', '0111101', '0100011', '0110001', '0101111', '0111011', '0110111', '0001011']
const EAN_G = ['0100111', '0110011', '0011011', '0100001', '0011101', '0111001', '0000101', '0010001', '0001001', '0010111']
const EAN_P = ['LLLLLL', 'LLGLGG', 'LLGGLG', 'LLGGGL', 'LGLLGG', 'LGGLLG', 'LGGGLL', 'LGLGLG', 'LGLGGL', 'LGGLGL']
function ean13Bits(code) {
  let c = String(code || '').trim()
  if (/^\d{12}$/.test(c)) c = '0' + c                     // UPC-A = EAN-13 bắt đầu bằng 0
  if (!/^\d{13}$/.test(c)) return null
  const d = c.split('').map(Number)
  const sum = d.slice(0, 12).reduce((s, x, i) => s + x * (i % 2 ? 3 : 1), 0)
  if ((10 - sum % 10) % 10 !== d[12]) return null         // sai số kiểm tra -> không vẽ vạch
  let bits = '101'
  for (let i = 1; i <= 6; i++) bits += (EAN_P[d[0]][i - 1] === 'L' ? EAN_L : EAN_G)[d[i]]
  bits += '01010'
  for (let i = 7; i <= 12; i++) bits += EAN_L[d[i]].replace(/./g, (b) => (b === '0' ? '1' : '0'))
  return { bits: bits + '101', text: c }
}
export function Barcode({ code }) {
  const v = String(code || '').trim()
  if (!v) return null
  const e = ean13Bits(v)
  const rects = []
  if (e) for (let i = 0; i < e.bits.length; i++) if (e.bits[i] === '1') rects.push(html`<rect x=${i} y="0" width="1" height="30" />`)
  return html`<div class="bcode" aria-label=${'Mã vạch ' + v}>
    ${e && html`<svg viewBox=${'0 0 ' + e.bits.length + ' 30'} preserveAspectRatio="none" aria-hidden="true">${rects}</svg>`}
    <div class="bcode-t">${e ? e.text : v}</div>
  </div>`
}
