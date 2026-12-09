// Phần dùng chung của trang khách: máy chủ, trạng thái, định dạng, thành phần giao diện
import { h, render, useState, useEffect, useRef, useMemo, useCallback } from './vendor/preact.js'
import htm from './vendor/htm.js'
import { createClient } from './vendor/supabase.js'
import qrcode from './vendor/qrcode.js'
import { SUPABASE_URL, SUPABASE_ANON_KEY, GAME_URL } from './config.js'
export { GAME_URL }

export const html = htm.bind(h)
export { h, render, useState, useEffect, useRef, useMemo, useCallback }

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
export const title = (p) => (p?.name || '') + (p?.variant ? ` (${p.variant})` : '')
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
  const st = { name: '', address: '', phone: '', footer: '' }
  for (const r of rows || []) {
    let v = null
    try { v = typeof r.value === 'string' ? JSON.parse(r.value) : r.value } catch { v = null }
    if (!v) continue
    if (r.key === 'store_info') { st.name = v.name || ''; st.address = v.address || '' }
    if (r.key === 'bill') { st.phone = v.phone || ''; st.footer = v.footer || '' }
  }
  S.store = st
  emit()
}
export async function logout() {
  try { await sb.auth.signOut() } catch { /* bỏ qua */ }
  S.session = null; S.account = null; S.hold = []
  emit()
  location.hash = '#/'
}
export const accountPoints = (a) => a?.customer?.points || 0
export const accountName = (a) => a?.customer?.name || a?.full_name || ''

// ---------- Điều hướng (#/trang/tham-số) ----------
export function useRoute() {
  const [hash, setHash] = useState(location.hash)
  useEffect(() => { const f = () => setHash(location.hash); window.addEventListener('hashchange', f); return () => window.removeEventListener('hashchange', f) }, [])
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
const P = {
  home: 'M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z',
  grid: 'M3 3h8v8H3zm2 2v4h4V5zm8-2h8v8h-8zm2 2v4h4V5zM3 13h8v8H3zm2 2v4h4v-4zm8-2h8v8h-8zm2 2v4h4v-4z',
  tag: 'M21.41 11.58l-9-9C12.05 2.22 11.55 2 11 2H4c-1.1 0-2 .9-2 2v7c0 .55.22 1.05.59 1.42l9 9c.36.36.86.58 1.41.58s1.05-.22 1.41-.59l7-7c.37-.36.59-.86.59-1.41s-.23-1.06-.59-1.42zM5.5 7C4.67 7 4 6.33 4 5.5S4.67 4 5.5 4 7 4.67 7 5.5 6.33 7 5.5 7z',
  bag: 'M18 6h-2c0-2.21-1.79-4-4-4S8 3.79 8 6H6c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2zm-6-2c1.1 0 2 .9 2 2h-4c0-1.1.9-2 2-2zm6 16H6V8h2v2c0 .55.45 1 1 1s1-.45 1-1V8h4v2c0 .55.45 1 1 1s1-.45 1-1V8h2v12z',
  person: 'M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z',
  search: 'M15.5 14h-.79l-.28-.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3S3 5.91 3 9.5 5.91 16 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z',
  back: 'M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z',
  chat: 'M20 2H4c-1.1 0-2 .9-2 2v18l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm0 14H6l-2 2V4h16v12z',
  gift: 'M20 6h-2.18c.11-.31.18-.65.18-1 0-1.66-1.34-3-3-3-1.05 0-1.96.54-2.5 1.35l-.5.67-.5-.68C10.96 2.54 10.05 2 9 2 7.34 2 6 3.34 6 5c0 .35.07.69.18 1H4c-1.11 0-1.99.89-1.99 2L2 19c0 1.11.89 2 2 2h16c1.11 0 2-.89 2-2V8c0-1.11-.89-2-2-2zm-5-2c.55 0 1 .45 1 1s-.45 1-1 1-1-.45-1-1 .45-1 1-1zM9 4c.55 0 1 .45 1 1s-.45 1-1 1-1-.45-1-1 .45-1 1-1zm11 15H4v-2h16v2zm0-5H4V8h5.08L7 10.83 8.62 12 11 8.76l1-1.36 1 1.36L15.38 12 17 10.83 14.92 8H20v6z',
  qr: 'M3 11h8V3H3v8zm2-6h4v4H5V5zM3 21h8v-8H3v8zm2-6h4v4H5v-4zM13 3v8h8V3h-8zm6 6h-4V5h4v4zM13 13h2v2h-2zM15 15h2v2h-2zM13 17h2v2h-2zM17 17h2v2h-2zM19 19h2v2h-2zM15 19h2v2h-2zM17 13h2v2h-2zM19 15h2v2h-2z',
  receipt: 'M18 17H6v-2h12v2zm0-4H6v-2h12v2zm0-4H6V7h12v2zM3 22l1.5-1.5L6 22l1.5-1.5L9 22l1.5-1.5L12 22l1.5-1.5L15 22l1.5-1.5L18 22l1.5-1.5L21 22V2l-1.5 1.5L18 2l-1.5 1.5L15 2l-1.5 1.5L12 2l-1.5 1.5L9 2 7.5 3.5 6 2 4.5 3.5 3 2v20z',
  close: 'M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z',
  star: 'M12 17.27L18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z',
  store: 'M20 4H4v2h16V4zm1 10v-2l-1-5H4l-1 5v2h1v6h10v-6h4v6h2v-6h1zm-9 4H6v-4h6v4z',
  lock: 'M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z',
  logout: 'M17 7l-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5zM4 5h8V3H4c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h8v-2H4V5z',
  chev: 'M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z',
  ticket: 'M22 10V6c0-1.11-.9-2-2-2H4c-1.1 0-1.99.89-1.99 2v4c1.1 0 1.99.9 1.99 2s-.89 2-2 2v4c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2v-4c-1.1 0-2-.9-2-2s.9-2 2-2zm-9 7.5h-2v-2h2v2zm0-4.5h-2v-2h2v2zm0-4.5h-2v-2h2v2z',
  check: 'M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 15l-5-5 1.41-1.41L10 14.17l7.59-7.59L19 8l-9 9z',
  heart: 'M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z',
  phone: 'M6.62 10.79c1.44 2.83 3.76 5.14 6.59 6.59l2.2-2.2c.27-.27.67-.36 1.02-.24 1.12.37 2.33.57 3.57.57.55 0 1 .45 1 1V20c0 .55-.45 1-1 1-9.39 0-17-7.61-17-17 0-.55.45-1 1-1h3.5c.55 0 1 .45 1 1 0 1.25.2 2.45.57 3.57.11.35.03.74-.25 1.02l-2.2 2.2z',
  eye: 'M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zm0-8c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z',
  eyeoff: 'M12 7c2.76 0 5 2.24 5 5 0 .65-.13 1.26-.36 1.83l2.92 2.92c1.51-1.26 2.7-2.89 3.43-4.75-1.73-4.39-6-7.5-11-7.5-1.4 0-2.74.25-3.98.7l2.16 2.16C10.74 7.13 11.35 7 12 7zM2 4.27l2.28 2.28.46.46C3.08 8.3 1.78 10.02 1 12c1.73 4.39 6 7.5 11 7.5 1.55 0 3.03-.3 4.38-.84l.42.42L19.73 22 21 20.73 3.27 3 2 4.27zM7.53 9.8l1.55 1.55c-.05.21-.08.43-.08.65 0 1.66 1.34 3 3 3 .22 0 .44-.03.65-.08l1.55 1.55c-.67.33-1.41.53-2.2.53-2.76 0-5-2.24-5-5 0-.79.2-1.53.53-2.2z',
  refresh: 'M17.65 6.35C16.2 4.9 14.21 4 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08c-.82 2.33-3.04 4-5.65 4-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z'
}
export const Icon = ({ n, size, style }) => html`<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" style=${{ width: size, height: size, ...(style || {}) }}><path d=${P[n]} /></svg>`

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

export function Header({ title: t, onBack, children }) {
  return html`<div class="head">
    ${onBack && html`<button class="iconbtn" aria-label="Quay lại" onClick=${onBack}><${Icon} n="back" /></button>`}
    <h1>${t}</h1>
    ${children}
  </div>`
}

export function HoldButton() {
  useStore()
  const n = holdCount()
  return html`<button class="iconbtn" aria-label="Giỏ giữ hàng" onClick=${() => go('hold')}><${Icon} n="bag" />${n > 0 && html`<span class="badge">${n}</span>`}</button>`
}

/** Ảnh sản phẩm: nền + chữ viết tắt; có ảnh thì phủ lên (ảnh lỗi vẫn còn chữ) */
export function Art({ name, url, cls = '', style, children }) {
  const [bad, setBad] = useState(false)
  const ini = String(name || '').split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w[0].toUpperCase()).join('')
  return html`<div class=${'art ' + cls} style=${style}>
    <span class="ini">${ini}</span>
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
export function Qr({ text, size = 180, label }) {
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
    g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, c.height)
    g.fillStyle = '#2b1d24'
    for (let r = 0; r < n; r++) for (let k = 0; k < n; k++) if (qr.isDark(r, k)) g.fillRect(k * px, r * px, px, px)
  }, [text, size])
  return html`<div class="qr"><canvas ref=${ref} role="img" aria-label=${label || 'Mã QR'}></canvas></div>`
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
