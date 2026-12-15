// Trang chủ, Sản phẩm, Chi tiết sản phẩm, Ưu đãi, Mini game (Hỏi shop: chat.js)
import {
  html, useState, useEffect, useRef, useMemo, sb, q, rpc, S, useStore, go, back, useLoad, Loaded, toast, Icon, Header, HoldButton, ChatLink, Art, Price,
  DealBadge, TierChip, Tag, Loading, Empty, ErrorBox, vnd, num, fmtDate, mult, norm, title, niceName, onDeal, priceOf, percentOff, dealKindLabel,
  accountPoints, accountName, addToHold, getTheme, refreshAccount, zaloUrl, telUrl, emit, GAME_URL, Qr, iconFor, Barcode, MAN } from './core.js'
import { InstallCard } from './install.js'
import { PushCard } from './push.js'
import { HomeTour, HelpBtn } from './tour.js'
import { buildIndex, search } from './search.js'
import { NoelCard } from './noel.js'
import { Ring3D } from './ba-chieu.js'
import { RatingLine, Countdown, VoucherShelf, CheckinCard, useProductState, FavButton, NotifyButton, Reviews } from './engage.js'

// ---------- Dữ liệu ----------
const SORTS = [
  ['Phù hợp', 'in_stock.desc,image_url.desc,name.asc,id.asc'],      // món có ảnh lên trước
  ['Giá thấp → cao', 'in_stock.desc,sale_price.asc,name.asc'],
  ['Giá cao → thấp', 'in_stock.desc,sale_price.desc,name.asc'],
  ['Mới nhất', 'in_stock.desc,created_at.desc']
]
const applyOrder = (b, order) => order.split(',').reduce((x, o) => { const [c, d] = o.split('.'); return x.order(c, { ascending: d !== 'desc', nullsFirst: false }) }, b)
const clean = (s) => String(s || '').trim().replace(/[,()]/g, ' ')

/** Một trang sản phẩm + tổng số; có chữ tìm kiếm thì tìm không dấu trên toàn bộ sản phẩm */
async function catalogPage({ ids, withOther, term, inStock, brand, order, offset, limit = 40 }) {
  const build = (accentless) => {
    let b = sb.from('v_catalog').select('*', { count: 'exact' })
    if (!term && ids) b = withOther ? b.or(`category_id.is.null,category_id.in.(${ids.join(',')})`) : b.in('category_id', ids)
    if (inStock) b = b.eq('in_stock', true)
    if (brand) b = b.eq('brand', brand)
    if (term) b = accentless ? b.ilike('search_text', `%${norm(term)}%`) : b.or(`name.ilike.*${term}*,brand.ilike.*${term}*,sku.ilike.*${term}*`)
    return applyOrder(b, order).range(offset, offset + limit - 1)
  }
  let r = await build(true)
  if (r.error && term) r = await build(false)          // máy chủ chưa có cột search_text
  if (r.error) throw new Error(r.error.message)
  return { rows: r.data || [], total: r.count }
}

// ---------- Tìm kiếm theo chủ đề (cách chấm điểm: search.js) ----------
const CMP = [null, (a, b) => a.sale_price - b.sale_price, (a, b) => b.sale_price - a.sale_price, (a, b) => b.created_at - a.created_at]
let idx = null      // { at, p: Promise } danh sách rút gọn của toàn bộ sản phẩm, giữ 10 phút
function searchIndex() {
  if (idx && Date.now() - idx.at < 600000) return idx.p
  const page = (from) => q(sb.from('v_catalog').select('id,name,brand,variant,sku,barcode,category_name,in_stock,sale_price,created_at').order('id').range(from, from + 999))
  const all = async () => {
    const out = []
    for (let from = 0; ; from += 4000) {
      const parts = await Promise.all([0, 1000, 2000, 3000].map((x) => page(from + x)))
      parts.forEach((r) => out.push(...r))
      if (parts[3].length < 1000) return out
    }
  }
  const p = Promise.all([all(), q(sb.from('v_best_sellers').select('id,sales_rank').order('sales_rank').limit(1000)).catch(() => [])])
    .then(([rows, best]) => buildIndex(rows, Object.fromEntries(best.map((b) => [b.id, b.sales_rank]))))
  idx = { at: Date.now(), p }
  p.catch(() => { idx = null })
  return p
}
let found = { key: null, hits: [] }
async function searchPage({ term, inStock, brand, sort, offset, limit = 40 }) {
  const index = await searchIndex()
  const key = JSON.stringify([term, inStock, brand, sort, idx?.at])
  const hits = found.key === key ? found.hits : search(index, term, { filter: (p) => (!inStock || p.in_stock) && (!brand || p.brand === brand), compare: CMP[sort] })
  found = { key, hits }
  const part = hits.slice(offset, offset + limit)
  const rows = part.length ? await q(sb.from('v_catalog').select('*').in('id', part.map((h) => h.id))) : []
  const by = new Map(rows.map((p) => [p.id, p]))
  return { rows: part.map((h) => by.get(h.id) && { ...by.get(h.id), related: h.related }).filter(Boolean), total: hits.length, next: offset + part.length, end: offset + limit >= hits.length }
}

const loadCategories = () => q(sb.from('v_categories').select('*').order('sort_order').order('name'))
  .catch(() => q(sb.from('v_categories').select('*').order('name')))
/** Cây danh mục: nhóm lớn -> danh mục con; nhóm "Sản phẩm khác" gồm cả sản phẩm chưa có danh mục */
function catTree(all) {
  const sorter = (a, b) => (a.sort_order || 0) - (b.sort_order || 0) || String(a.name || '').localeCompare(String(b.name || ''), 'vi')
  const groups = (all || []).filter((c) => c.parent_id == null).sort(sorter)
  const children = {}
  ;(all || []).filter((c) => c.parent_id != null).forEach((c) => { (children[c.parent_id] = children[c.parent_id] || []).push(c) })
  Object.values(children).forEach((l) => l.sort(sorter))
  return {
    groups, children,
    ids: (g, child) => (child ? [child] : [g, ...(children[g] || []).map((c) => c.id)]),
    isOther: (g) => g != null && groups.find((x) => x.id === g)?.name === 'Sản phẩm khác'
  }
}
const loadDeals = (kind) => { let b = sb.from('v_deals').select('*'); if (kind) b = b.eq('kind', kind); return q(b.order('percent_off', { ascending: false }).limit(200)) }
const loadPromos = () => q(sb.from('v_promotions').select('*').order('start_at'))
const loadPosts = async () => (await (S.session ? rpc('my_posts') : q(sb.from('v_posts').select('*').order('created_at', { ascending: false }).limit(50))) || []).sort((a, b) => (b.personal ? 1 : 0) - (a.personal ? 1 : 0))
const loadGifts = () => q(sb.from('v_gifts').select('*').order('points_cost'))
export { loadGifts }

export function promoText(p) {
  const l = []
  if (p.multiplier > 1) l.push('Nhân x' + mult(p.multiplier) + ' điểm')
  if (p.bonus_points > 0) l.push('Thưởng +' + p.bonus_points + ' điểm')
  if (p.min_order > 0) l.push('đơn từ ' + vnd(p.min_order))
  l.push('đến ' + fmtDate(p.end_at))
  return l.join(' · ')
}

// ---------- Ô sản phẩm ----------
/** Thêm 1 sản phẩm vào giỏ giữ hàng */
function holdOne(p) {
  const deal = onDeal(p)
  const stockMax = Math.max(1, p.stock_hint || 0)
  const max = deal ? Math.min(stockMax, p.deal_remaining ?? stockMax) : stockMax
  const ok = addToHold({ productId: p.id, name: title(p), price: priceOf(p), originalPrice: p.sale_price, dealId: deal ? p.deal_id : null, quantity: 1, max, imageUrl: p.image_url })
  toast(ok ? 'Đã thêm vào giỏ giữ hàng' : 'Đã đạt số lượng tối đa có thể giữ')
}
/** "Đã bán 1,2k": số lượt bán gọn (0 hoặc chưa có dữ liệu thì không hiện) */
export const soldText = (n) => {
  n = Number(n) || 0
  if (n <= 0) return ''
  return 'Đã bán ' + (n < 1000 ? n : (Math.floor(n / 100) / 10).toLocaleString('vi-VN') + 'k')
}
/** Thẻ sản phẩm: ảnh, thương hiệu, tên 2 dòng, giá + % giảm, giá gốc gạch ngang, lượt bán, nút ở dưới cùng */
function Card({ pid, name, brand, url, rank, price, original, percent, note, out, sold, onOpen, plus, children }) {
  const deal = original != null && original > price
  return html`<div class="pc" onClick=${onOpen}>
    <${Art} name=${name} url=${url}>
      ${rank && html`<span class=${'rank' + (rank <= 3 ? ' top' : '')}>#${rank}</span>`}
      ${out && html`<span class="pc-out">Hết hàng</span>`}
      ${plus}
    <//>
    <div class="pc-body">
      <div class="pc-brand">${brand && brand !== 'Khác' ? brand : ' '}</div>
      <div class="pc-name clamp2">${name}</div>
      ${pid && html`<${RatingLine} id=${pid} />`}
      ${note}
      <div class="pc-price"><span class=${'price' + (deal ? ' deal-p' : '')}>${vnd(price)}</span>${percent > 0 && html`<span class="pc-off">${percent}%</span>`}</div>
      <div class="pc-old"><span>${deal && html`<s>${vnd(original)}</s>`}</span>${soldText(sold) && html`<span class="pc-sold">${soldText(sold)}</span>`}</div>
      ${children}
    </div>
  </div>`
}
/** Nút "+" tròn ở góc ảnh: thêm 1 món vào giỏ giữ hàng không cần mở sản phẩm; đã có trong giỏ thì hiện số lượng */
function AddBtn({ p }) {
  const n = useStore().hold.filter((x) => x.productId === p.id).reduce((s, x) => s + x.quantity, 0)
  if (!p.in_stock) return null
  return html`<button type="button" class=${'plus' + (n ? ' on' : '')} aria-label=${'Thêm vào giỏ: ' + title(p) + (n ? ` (đang có ${n})` : '')} title="Thêm vào giỏ"
    onClick=${(e) => { e.stopPropagation(); holdOne(p) }}>${n || '+'}</button>`
}
export function Tile({ p, rank }) {
  return html`<${Card} pid=${p.id} name=${title(p)} brand=${p.brand} url=${p.image_url} rank=${rank} price=${priceOf(p)} original=${onDeal(p) ? p.sale_price : null}
    percent=${percentOff(p)} out=${!p.in_stock} sold=${p.sold_count} onOpen=${() => go('product/' + p.id)} plus=${html`<${AddBtn} p=${p} />`} />`
}
const ProductCard = Tile
function DealTile({ d }) {
  return html`<${Card} pid=${d.product_id} name=${title(d)} brand=${d.brand} url=${d.image_url} price=${d.deal_price} original=${d.sale_price} percent=${d.percent_off}
    note=${(d.title || d.remaining != null) && html`<div class="pc-note">${d.remaining != null ? `Còn ${d.remaining} suất` : d.title}</div>`}
    onOpen=${() => go('product/' + d.product_id)} />`
}

/** Flash sale: ưu đãi được shop đánh dấu "flash", đếm ngược tới lúc kết thúc sớm nhất */
function FlashTile({ d }) {
  const sold = d.quantity_limit ? d.quantity_limit - (d.remaining ?? d.quantity_limit) : null
  const note = d.quantity_limit ? html`<div class="fl-bar"><b style=${{ width: Math.max(8, Math.min(100, sold * 100 / d.quantity_limit)) + '%' }}></b>
    <span>${d.remaining <= 3 ? `Sắp hết · còn ${d.remaining}` : `Đã bán ${sold}/${d.quantity_limit}`}</span></div>` : null
  return html`<${Card} pid=${d.product_id} name=${title(d)} brand=${d.brand} url=${d.image_url} price=${d.deal_price} original=${d.sale_price} percent=${d.percent_off}
    note=${note} out=${!d.in_stock} onOpen=${() => go('product/' + d.product_id)} />`
}
function FlashSale({ deals }) {
  const l = (deals || []).filter((d) => d.flash)
  if (!l.length) return null
  return html`<div class="flash">
    <div class="flash-head"><span class="flash-t">⚡ FLASH SALE</span><span class="xs">Kết thúc sau</span><${Countdown} end=${Math.min(...l.map((d) => d.end_at))} />
      <a class="flash-all" href="#/offers">Xem tất cả<${Icon} n="chev" size="16px" /></a></div>
    <div class="hscroll">${l.map((d) => html`<${FlashTile} key=${'f' + d.id} d=${d} />`)}</div>
  </div>`
}

// ---------- Thẻ thành viên (trang chủ) ----------
const fmtPhone = (p) => String(p || '').replace(/\D/g, '').replace(/^(\d{4})(\d{3})(\d+)$/, '$1 $2 $3')

function QrOverlay({ a, onClose }) {
  const phone = a?.customer?.phone || a?.phone || ''
  return html`<div class="lux-overlay" onClick=${(e) => { e.stopPropagation(); onClose() }}>
    <div class="lux-overlay-box" onClick=${(e) => e.stopPropagation()}>
      <div class="lux-brand" style="font-size:20px">Mỹ Phẩm Loan Phương</div>
      <div class="lux-dim small" style="margin-bottom:6px">${accountName(a)} · ${fmtPhone(phone)}</div>
      <${Qr} text=${'BSC:' + phone} size=${240} label="Mã QR thành viên" fg="#17130f" bg="#fbf5e6" cls="lux-qr-in" />
      <div class="lux-dim small center">Đưa mã này cho nhân viên khi thanh toán để tích điểm</div>
      <button class="lux-close" onClick=${onClose}>Đóng</button>
    </div>
  </div>`
}

/** Thẻ thành viên kiểu thẻ thật: nền đen mờ, chữ vàng ánh kim, có QR thành viên (BSC:<SĐT>) để nhân viên quét */
export function MemberCard({ a }) {
  const [big, setBig] = useState(false)
  const phone = a?.customer?.phone || a?.phone || ''
  const qrText = 'BSC:' + phone
  const pct = a?.next_tier?.min_spend > 0 ? Math.min(100, (a.spend || 0) * 100 / a.next_tier.min_spend) : 100
  return html`<div><div class="lux-card" role="button" tabindex="0" onClick=${() => go('member')}>
    <div class="lux-top">
      <div class="col" style="gap:2px">
        <span class="lux-brand">Loan Phương</span>
        <span class="lux-label">Mỹ phẩm · Thẻ thành viên</span>
      </div>
      ${a?.linked && a.tier?.name && html`<span class="lux-tier">${a.tier.name}${a.tier.multiplier != null ? ' · x' + mult(a.tier.multiplier) : ''}</span>`}
    </div>
    ${!a ? html`<div class="lux-mid"><span class="lux-dim">Đang tải...</span></div>` : !a.linked ? html`
      <div class="lux-mid">
        <div class="grow col" style="gap:4px">
          <div class="lux-gold" style="font-size:18px;font-weight:700">Xác minh tài khoản tại shop</div>
          <div class="lux-dim small">Đưa mã xác minh cho nhân viên lần tới mua hàng để xem điểm và đổi quà</div>
        </div>
      </div>` : html`
      <div class="lux-mid">
        <div class="grow col lux-info" style="min-width:0">
          <div>
            <div class="row" style="align-items:baseline;gap:6px">
              <span class="lux-points lux-gold">${num(accountPoints(a))}</span><span class="lux-dim">điểm</span>
            </div>
            <div class="lux-dim xs" style="margin-top:2px">≈ ${vnd(accountPoints(a) * (a.point_value || 1000))}</div>
          </div>
          <div style="min-width:0">
            <div class="lux-name">${accountName(a) || 'Thành viên'}</div>
            <div class="lux-phone">${fmtPhone(phone)}</div>
          </div>
        </div>
        ${phone && html`<button class="lux-qr" aria-label="Phóng to mã QR thành viên" onClick=${(e) => { e.stopPropagation(); setBig(true) }}>
          <${Qr} text=${qrText} size=${80} label="Mã QR thành viên" fg="#17130f" bg="#fbf5e6" cls="lux-qr-in" />
        </button>`}
      </div>
      ${a.next_tier && a.next_tier.min_spend > 0 && html`<div>
        <div class="lux-progress"><div style=${{ width: pct + '%' }}></div></div>
        <div class="lux-dim xs" style="margin-top:5px">Còn ${vnd(a.to_next)} để lên hạng <b class="lux-gold">${a.next_tier.name}</b></div>
      </div>`}`}
    </div>
    ${big && html`<${QrOverlay} a=${a} onClose=${() => setBig(false)} />`}
  </div>`
}

/** Ô thông báo tự chuyển mỗi 5 giây (bài riêng trước, banner chung, khuyến mại tích điểm đang chạy) */
function Notices({ items }) {
  const [i, setI] = useState(0)
  const [hold, setHold] = useState(false)
  useEffect(() => {
    if (items.length <= 1 || hold) return
    const t = setInterval(() => setI((x) => (x + 1) % items.length), 5000)
    return () => clearInterval(t)
  }, [items.length, hold])
  const n = items[i % items.length]
  const startX = useRef(null)
  return html`<div onMouseEnter=${() => setHold(true)} onMouseLeave=${() => setHold(false)}
      onTouchStart=${(e) => { startX.current = e.touches[0].clientX; setHold(true) }}
      onTouchEnd=${(e) => { const dx = e.changedTouches[0].clientX - (startX.current ?? 0); if (Math.abs(dx) > 40) setI((x) => (x + (dx < 0 ? 1 : items.length - 1)) % items.length); setHold(false) }}>
    <div class=${'notice' + (n.image ? ' pic' : '')} style=${{ backgroundImage: n.image ? `linear-gradient(90deg, rgba(20,8,14,.75), rgba(20,8,14,.15)), url("${n.image.replace(/["\\\s]/g, encodeURIComponent)}")` : '' }} onClick=${() => go('offers')}>
      <div class="grow">
        <div class="xs bold">${n.label}</div>
        <div class="nt clamp2">${n.title.charAt(0).toUpperCase() + n.title.slice(1)}</div>
        <div class="small clamp2">${n.body}</div>
        ${n.voucher_enabled && html`<button class="btn light sm" style="margin-top:8px" onClick=${async (e) => {
          e.stopPropagation()
          try { await rpc('save_post_voucher', { p_post_id: n.post_id }); toast('Đã lưu voucher riêng vào Quà của tôi'); go('vouchers') }
          catch (err) { toast(err.message || 'Không lưu được voucher', true) }
        }}>${n.my_voucher_code ? '✓ Voucher đã lưu · xem mã QR' : 'Lưu voucher riêng của tôi'}</button>`}
      </div>
      ${!n.image && html`<div class="nb">${n.badge}</div>`}
    </div>
    ${items.length > 1 && html`<div class="dots">${items.map((_, k) => html`<i class=${k === i % items.length ? 'on' : ''} onClick=${() => setI(k)}></i>`)}</div>`}
  </div>`
}

// ===================== TRANG CHỦ =====================
/** Giao diện Giáng sinh: tuyết rơi và bám vào chữ, biểu tượng (chỉ tải khi cần) */
export function Snow({ kind }) {
  const ref = useRef(null)
  useEffect(() => {
    let stop = null, off = false
    import('./tuyet.js').then((m) => { if (!off) stop = m.startSnow(ref.current?.parentElement, kind) }, () => {})
    return () => { off = true; stop?.() }
  }, [])
  return html`<i ref=${ref} hidden></i>`
}
/** 12 món để trưng ở trang chủ: món có ảnh đứng trước, giữ nguyên thứ tự */
const withPhoto = (l) => [...l.filter((p) => p.image_url), ...l.filter((p) => !p.image_url)].slice(0, 12)
export function Home() {
  const st = useStore()
  const a = st.account
  const newest = useLoad(() => q(sb.from('v_catalog').select('*').eq('in_stock', true).order('created_at', { ascending: false }).limit(60)).then(withPhoto))
  const best = useLoad(() => q(sb.from('v_best_sellers').select('*').order('sales_rank').limit(60)).then(withPhoto).catch(() => []))
  const promos = useLoad(loadPromos)
  const posts = useLoad(loadPosts)
  const banners = { data: (posts.data || []).filter((b) => b.personal || b.kind === 'BANNER') }
  const deals = useLoad(() => loadDeals(null))
  const cats = useLoad(loadCategories)
  const groups = useMemo(() => catTree(cats.data).groups.filter((g) => g.name !== 'Sản phẩm khác'), [cats.data])
  const brands = useLoad(() => q(sb.from('v_brands').select('*').order('product_count', { ascending: false }).limit(20)).then((l) => l.filter((b) => b.brand && b.brand !== 'Khác').slice(0, 12)).catch(() => []))
  useEffect(() => { if (S.session) refreshAccount().catch(() => {}) }, [])
  // Bấm danh mục / thương hiệu: mở trang Sản phẩm đã lọc sẵn (bỏ bộ lọc cũ)
  const openCat = (id) => { Object.assign(catState, { query: '', child: null, brand: null, group: id, saved: null, y: 0 }); S.catalogGroup = id; go('catalog') }
  const openBrand = (b) => { Object.assign(catState, { query: '', group: null, child: null, brand: b, saved: null, y: 0 }); go('catalog') }

  const now = Date.now()
  const notices = [
    ...(banners.data || []).map((b) => ({ label: b.personal ? 'DÀNH RIÊNG CHO BẠN' : 'ĐANG DIỄN RA', title: b.title || '', body: ((b.body || '') + (b.voucher_enabled ? ` · Voucher giảm ${b.voucher_discount_type === 'PERCENT' ? b.voucher_discount_value + '%' : vnd(b.voucher_discount_value)}` : '')).slice(0, 120), badge: b.personal ? '🎁' : 'Mới', personal: b.personal, image: b.image_url,
      post_id: b.id, voucher_enabled: b.voucher_enabled, my_voucher_code: b.my_voucher_code })),
    ...(promos.data || []).filter((p) => now >= p.start_at && now <= p.end_at).map((p) => ({ label: 'ĐANG DIỄN RA', title: p.name || '', body: promoText(p), badge: p.multiplier > 1 ? 'x' + mult(p.multiplier) : '+' + p.bonus_points, personal: false }))
  ]
  const first = (accountName(a) || '').trim().split(/\s+/).pop()
  const Sect = ({ t, href }) => html`<div class="sect"><h2>${t}</h2>${href && html`<a href=${href}>Xem tất cả<${Icon} n="chev" size="16px" /></a>`}</div>`

  const noel = getTheme().startsWith('noel'), tet = getTheme() === 'tet'
  // Giao diện 3D: hàng bán chạy (có ảnh) đứng thành vòng xoay trưng bày
  const ring = getTheme() === '3d' ? (best.data || []).filter((p) => p.image_url).slice(0, 10).map((p) => ({ id: p.id, name: title(p), url: p.image_url, price: priceOf(p) })) : []
  return html`<div class="page home">
    <div class="home-top">
      <div class="row">
        <span class="logo-sm home-logo logo-fx"><img src="logo-nho.png" alt="" /><phao-hoa nho></phao-hoa></span>
        <div class="grow"><div class="hello">${first ? html`Xin chào, <b>${first}</b>` : 'Xin chào quý khách'}</div><div class="hello-sub">${tet ? 'Chúc mừng năm mới · Xuân Đinh Mùi' : noel ? 'Chúc bạn Giáng sinh an lành' : 'Hôm nay bạn muốn làm đẹp gì?'}</div></div>
        <${ChatLink} label=${false} />
        <${HelpBtn} />
      </div>
    </div>
    <button type="button" class="search fake home-search" onClick=${() => go('catalog')}><${Icon} n="search" /><span>Tìm son, kem chống nắng, thương hiệu…</span></button>
    ${groups.length > 0 && html`<div class="cats" role="list" aria-label="Danh mục">${groups.map((g) => html`<button type="button" role="listitem" key=${g.id} class="cat-tile" onClick=${() => openCat(g.id)}>
      <span class="c">${g.icon ? html`<span class="e">${g.icon}</span>` : html`<${Icon} n=${iconFor(g.name)} />`}</span><span class="l">${g.name}</span></button>`)}</div>`}
    ${noel && html`<${NoelCard} />`}
    <div class="wide2">
      ${notices.length > 0 && html`<${Notices} items=${notices} />`}
      ${st.session && html`<div class="col" style="gap:16px"><${CheckinCard} /></div>`}
    </div>
    <${FlashSale} deals=${deals.data} />
    ${(best.data || []).length > 0 && html`<div class="col" style="gap:10px">
      <${Sect} t="Bán chạy" href="#/catalog" />
      ${ring.length >= 5 ? html`<${Ring3D} items=${ring} />`
        : html`<div class="hscroll">${best.data.map((p) => html`<${Tile} key=${'b' + p.id} p=${p} rank=${p.sales_rank <= 10 ? p.sales_rank : null} />`)}</div>`}
    </div>`}
    ${(brands.data || []).length > 0 && html`<div class="col" style="gap:10px">
      <${Sect} t="Thương hiệu nổi bật" />
      <div class="brand-row">${brands.data.map((b) => html`<button type="button" key=${b.brand} class="brand-pill" onClick=${() => openBrand(b.brand)}>
        <b>${b.brand}</b><small>${b.product_count} sản phẩm</small></button>`)}</div>
    </div>`}
    ${(deals.data || []).some((d) => !d.flash) && html`<div class="col" style="gap:10px">
      <${Sect} t="Đang giảm giá" href="#/offers" />
      <div class="hscroll">${deals.data.filter((d) => !d.flash).slice(0, 10).map((d) => html`<${DealTile} key=${'d' + d.id} d=${d} />`)}</div>
    </div>`}
    <div class="col" style="gap:10px">
      <${Sect} t="Hàng mới về" href="#/catalog" />
      <${Loaded} st=${newest} empty="Chưa có sản phẩm">${(l) => html`<div class="hscroll">${l.map((p) => html`<${Tile} key=${p.id} p=${p} />`)}</div>`}<//>
    </div>
    <${InstallCard} />
    ${st.session && html`<${PushCard} compact />`}
    <${HomeTour} auto=${!MAN} />
  </div>`
}

/** Hàng "bán chạy" dùng làm gợi ý ở trang đang trống (Ưu đãi chưa có chương trình, giỏ trống) */
export function Suggest({ title = 'Đang bán chạy' }) {
  const best = useLoad(() => q(sb.from('v_best_sellers').select('*').order('sales_rank').limit(60)).then(withPhoto).catch(() => []))
  if (!(best.data || []).length) return null
  return html`<div class="col" style="gap:10px">
    <div class="sect"><h2>${title}</h2><a href="#/catalog">Xem tất cả<${Icon} n="chev" size="16px" /></a></div>
    <div class="hscroll">${best.data.map((p) => html`<${Tile} key=${'s' + p.id} p=${p} />`)}</div>
  </div>`
}

/** Mở mini game Tiến lên, tự đăng nhập bằng tài khoản khách (gửi mã truy cập ngắn hạn) */
export async function openGamePage() {
  try {
    let { data } = await sb.auth.getSession()
    let s = data?.session
    if (s && (s.expires_at || 0) * 1000 - Date.now() < 20 * 60000) { const r = await sb.auth.refreshSession(); s = r.data?.session || s }
    top.location.href = GAME_URL + (s ? '#app_token=' + encodeURIComponent(s.access_token) : '')
  } catch { top.location.href = GAME_URL }
}

// ===================== SẢN PHẨM =====================
// Nhớ bộ lọc, danh sách đã tải và vị trí cuộn: xem sản phẩm xong quay lại thì ở đúng chỗ cũ
const catState = { query: '', group: null, child: null, inStock: true, brand: null, sort: 0, saved: null, y: 0 }

export function Catalog({ id }) {
  useStore()
  // mở từ liên kết #/catalog/th-<thương hiệu> (vd chạm thẻ hãng trên bàn Thương hiệu trong shop 3D): lọc sẵn đúng hãng đó
  useMemo(() => {
    if (!id?.startsWith('th-')) return
    let b = id.slice(3); try { b = decodeURIComponent(b) } catch { /* giữ nguyên */ }
    Object.assign(catState, { query: '', group: null, child: null, brand: b, saved: null, y: 0 }); S.catalogGroup = null
  }, [])
  const [query, setQuery] = useState(catState.query)
  const [term, setTerm] = useState(catState.query)
  const [group, setGroup] = useState(S.catalogGroup ?? catState.group)
  const [child, setChild] = useState(S.catalogGroup != null ? null : catState.child)
  const [inStock, setInStock] = useState(catState.inStock)
  const [brand, setBrand] = useState(catState.brand)
  const [sort, setSort] = useState(catState.sort)
  const [menu, setMenu] = useState(null)       // 'brand' | 'sort'
  const cats = useLoad(loadCategories)
  const brands = useLoad(() => q(sb.from('v_brands').select('*').order('product_count', { ascending: false }).order('brand').limit(300)).catch(() => []))
  const tree = useMemo(() => catTree(cats.data), [cats.data])
  useEffect(() => { if (S.catalogGroup != null) { S.catalogGroup = null } }, [])
  useEffect(() => { const t = setTimeout(() => setTerm(query), 350); return () => clearTimeout(t) }, [query])
  useEffect(() => { Object.assign(catState, { query, group, child, inStock, brand, sort }) }, [query, group, child, inStock, brand, sort])
  useEffect(() => { if (!menu) return; const f = () => setMenu(null); setTimeout(() => window.addEventListener('click', f, { once: true })); return () => window.removeEventListener('click', f) }, [menu])

  // Danh sách: tải 40 sản phẩm mỗi lần, cuộn gần cuối thì tải tiếp
  const [list, setList] = useState({ rows: [], total: null, end: false, loading: false, error: null })
  const key = `${term}|${group}|${child}|${tree.groups.length}|${inStock}|${brand}|${sort}`
  const keyRef = useRef(key)
  const busy = useRef(false)
  const restore = useRef(true)      // lần đầu mở trang: dùng lại danh sách cũ nếu bộ lọc không đổi
  useEffect(() => { if (!restore.current) catState.saved = { key, list } }, [key, list])
  useEffect(() => {
    const f = () => { catState.y = window.scrollY }
    addEventListener('scroll', f, { passive: true })
    return () => removeEventListener('scroll', f)
  }, [])
  async function loadMore(reset) {
    if (busy.current && !reset) return
    const k = key
    busy.current = true
    setList((s) => ({ ...(reset ? { rows: [], total: null, end: false } : s), loading: true, error: null }))
    try {
      const offset = reset ? 0 : list.next ?? list.rows.length
      const t = clean(term)
      // Tìm theo chủ đề; không tải được danh sách thì tìm đúng chữ như trước
      const r = (t && await searchPage({ term: t, inStock, brand, sort, offset }).catch(() => null)) || await catalogPage({ ids: group != null ? tree.ids(group, child) : null, withOther: tree.isOther(group), term: clean(term), inStock, brand,
        order: SORTS[sort][1], offset })
      if (keyRef.current !== k) return
      setList((s) => {
        const base = reset ? [] : s.rows
        const seen = new Set(base.map((p) => p.id))
        return { rows: base.concat(r.rows.filter((p) => !seen.has(p.id))), total: r.total ?? s.total, next: r.next, end: r.end ?? r.rows.length < 40, loading: false, error: null }
      })
    } catch (e) {
      if (keyRef.current === k) setList((s) => ({ ...s, loading: false, error: e.message || 'Không tải được sản phẩm' }))
    } finally { if (keyRef.current === k) busy.current = false }
  }
  useEffect(() => {
    keyRef.current = key; busy.current = false
    if (!(cats.data || cats.error)) return
    const old = catState.saved
    if (restore.current && old?.key === key && old.list.rows.length && !old.list.error) {
      restore.current = false
      const y = catState.y
      setList({ ...old.list, loading: false })
      setTimeout(() => window.scrollTo(0, y), 0)
      return
    }
    restore.current = false
    loadMore(true)
  }, [key, !!(cats.data || cats.error)])
  // Danh mục đang chọn luôn nằm giữa hàng cuộn ngang
  const catRow = useRef()
  useEffect(() => {
    const row = catRow.current, el = row?.querySelector('.on')
    if (el && row.scrollWidth > row.clientWidth) row.scrollLeft = el.offsetLeft - (row.clientWidth - el.clientWidth) / 2
  }, [group, tree.groups.length])
  const sentinel = useRef()
  useEffect(() => {
    const el = sentinel.current
    if (!el) return
    const io = new IntersectionObserver((en) => { if (en[0].isIntersecting && !list.end && !list.loading && !list.error && list.rows.length) loadMore(false) }, { rootMargin: '600px' })
    io.observe(el)
    return () => io.disconnect()
  })

  const kids = group != null ? tree.children[group] || [] : []
  const direct = list.rows.filter((p) => !p.related), related = list.rows.filter((p) => p.related)
  const pickGroup = (g) => { setGroup(g); setChild(null) }
  const catIcon = (g) => (g.icon ? html`<span class="e">${g.icon}</span>` : html`<${Icon} n=${iconFor(g.name)} size="20px" />`)
  return html`<div>
    <${Header} title="Sản phẩm"><${HoldButton} /><//>
    <div class="page" style="padding-top:4px;gap:12px">
      <div class="cat-sticky">
        <label class="search"><${Icon} n="search" /><input type="search" placeholder="Tìm tên, thương hiệu, nhu cầu..." value=${query} onFocus=${() => { searchIndex().catch(() => {}) }} onInput=${(e) => setQuery(e.target.value)} /></label>
        ${!term.trim() && tree.groups.length > 0 && html`<div class="cat-grid" ref=${catRow}>
          <button type="button" class=${group == null ? 'on' : ''} aria-pressed=${group == null} onClick=${() => pickGroup(null)}><${Icon} n="grid" size="18px" /><span class="l">Tất cả</span></button>
          ${tree.groups.map((g) => html`<button type="button" key=${g.id} class=${group === g.id ? 'on' : ''} aria-pressed=${group === g.id} onClick=${() => pickGroup(g.id)}>${catIcon(g)}<span class="l">${g.name}</span></button>`)}
        </div>`}
      </div>
      ${!term.trim() && kids.length > 1 && html`<div class="chips">
        <button class=${'chip soft sm' + (child == null ? ' on' : '')} onClick=${() => setChild(null)}>Tất cả</button>
        ${kids.map((k) => html`<button key=${k.id} class=${'chip soft sm' + (child === k.id ? ' on' : '')} onClick=${() => setChild(k.id)}>${k.name}</button>`)}
      </div>`}
      <div class="row" style="gap:8px;flex-wrap:wrap">
        <button class=${'chip soft sm' + (inStock ? ' on' : '')} onClick=${() => setInStock(!inStock)}>${inStock ? '✓ Còn hàng' : 'Còn hàng'}</button>
        ${((brands.data || []).length > 0 || brand) && html`<div class="dropdown">
          <button class=${'chip soft sm' + (brand ? ' on' : '')} onClick=${(e) => { e.stopPropagation(); setMenu(menu === 'brand' ? null : 'brand') }}>${brand || 'Thương hiệu'} ▾</button>
          ${menu === 'brand' && html`<div class="menu">
            <button onClick=${() => setBrand(null)}>Tất cả thương hiệu</button>
            ${(brands.data || []).map((b) => html`<button key=${b.brand} class=${brand === b.brand ? 'on' : ''} onClick=${() => setBrand(b.brand)}>${b.brand} (${b.product_count})</button>`)}
          </div>`}
        </div>`}
        <div class="dropdown">
          <button class=${'chip soft sm' + (sort ? ' on' : '')} onClick=${(e) => { e.stopPropagation(); setMenu(menu === 'sort' ? null : 'sort') }}>${sort ? SORTS[sort][0] : 'Sắp xếp'} ▾</button>
          ${menu === 'sort' && html`<div class="menu">${SORTS.map((s, i) => html`<button key=${i} class=${sort === i ? 'on' : ''} onClick=${() => setSort(i)}>${s[0]}</button>`)}</div>`}
        </div>
      </div>
      ${list.rows.length === 0 ? (list.error ? html`<${ErrorBox} msg=${list.error} retry=${() => loadMore(true)} />`
        : list.loading || list.total == null ? html`<${Loading} />` : html`<${Empty}>Không tìm thấy sản phẩm phù hợp<//>`) : html`
        ${direct.length > 0 && html`<div class="grid">${direct.map((p) => html`<${ProductCard} key=${p.id} p=${p} />`)}</div>`}
        ${related.length > 0 && html`<div class="rel-head"><b>Sản phẩm liên quan</b>${direct.length === 0 && html`<span class="small muted">Chưa có sản phẩm khớp hẳn “${term.trim()}”, bạn xem thử các món gần nhất nhé</span>`}</div>
          <div class="grid">${related.map((p) => html`<${ProductCard} key=${p.id} p=${p} />`)}</div>`}
        <div ref=${sentinel} class="center" style="padding:12px">
          ${list.loading ? html`<div class="spin sm" style="margin:0 auto"></div>` : list.error ? html`<button class="link" onClick=${() => loadMore(false)}>Tải lại</button>`
            : list.end ? html`<span class="small muted">Đã xem hết sản phẩm</span>` : ''}
        </div>`}
    </div>
  </div>`
}

// ===================== CHI TIẾT SẢN PHẨM =====================
// ---------- Chi tiết sản phẩm (shop tạo bằng AI / tự viết trong web quản lý) ----------
const DETAIL_ROWS = [['summary', 'Giới thiệu'], ['uses', 'Công dụng'], ['ingredients', 'Thành phần nổi bật'], ['how_to_use', 'Cách dùng'],
  ['suitable_for', 'Phù hợp với'], ['specs', 'Quy cách'], ['origin', 'Thương hiệu / Xuất xứ'], ['notes', 'Lưu ý']]
function ProductDetails({ id }) {
  const r = useLoad(() => q(sb.from('v_product_details').select('details').eq('id', id)).then((x) => x[0]?.details || null).catch(() => null), [id])
  const [all, setAll] = useState(false)
  const d = r.data
  const rows = d ? DETAIL_ROWS.filter(([k]) => Array.isArray(d[k]) ? d[k].length : String(d[k] || '').trim()) : []
  if (!rows.length) return null
  const shown = all || rows.length <= 3 ? rows : rows.slice(0, 2)       // điện thoại: hiện Giới thiệu + Công dụng trước, bấm để xem hết
  return html`<div class="pdx">
    <div class="bold pdx-h">Chi tiết sản phẩm</div>
    ${shown.map(([k, label]) => html`<div class="pdx-row" key=${k}><div class="pdx-k">${label}</div>
      ${Array.isArray(d[k]) ? html`<ul class="pdx-v">${d[k].map((x) => html`<li>${x}</li>`)}</ul>` : html`<div class="pdx-v">${d[k]}</div>`}</div>`)}
    ${shown.length < rows.length ? html`<button type="button" class="pdx-more" aria-expanded="false" onClick=${() => setAll(true)}>Xem thêm: ${rows.slice(2).map(([, l]) => l.toLowerCase()).join(', ')} ▾</button>`
      : html`<div class="xs muted">Thông tin tham khảo, bao bì và thành phần thực tế có thể khác tùy lô hàng. Cần tư vấn thêm cứ bấm "Hỏi shop" nhé.</div>`}
  </div>`
}

// ---------- Sản phẩm đã xem gần đây (lưu trên máy) ----------
const SEEN_KEY = 'lp-daxem'
const seenIds = () => { try { return (JSON.parse(localStorage.getItem(SEEN_KEY) || '[]') || []).map(Number).filter(Boolean) } catch { return [] } }
function markSeen(id) {
  const l = [Number(id), ...seenIds().filter((x) => x !== Number(id))].slice(0, 20)
  try { localStorage.setItem(SEEN_KEY, JSON.stringify(l)) } catch { /* bỏ qua */ }
}
/** Sản phẩm bán chạy nhất trước; máy chủ chưa có cột sold_count thì xếp theo tên */
const bySold = (build) => q(build().order('sold_count', { ascending: false }).order('name').limit(12)).catch(() => q(build().order('name').limit(12))).catch(() => [])
function Shelf({ t, list }) {
  if (!list?.length) return null
  return html`<div class="col" style="gap:10px">
    <div class="sect"><h2>${t}</h2></div>
    <div class="hscroll">${list.map((s) => html`<${Tile} key=${s.id} p=${s} />`)}</div>
  </div>`
}

export function Product({ id }) {
  const st = useStore()
  const a = st.account
  const mine = useProductState(id)
  const prod = useLoad(async () => (await q(sb.from('v_catalog').select('*').eq('id', id)))[0] || null, [id])
  const p = prod.data
  const similar = useLoad(async () => (!p || p.category_id == null ? [] :
    bySold(() => sb.from('v_catalog').select('*').eq('category_id', p.category_id).eq('in_stock', true).neq('id', p.id))), [p?.id])
  const sameBrand = useLoad(async () => (!p || !p.brand ? [] :
    bySold(() => sb.from('v_catalog').select('*').eq('brand', p.brand).eq('in_stock', true).neq('id', p.id))), [p?.id])
  const seen = useLoad(async () => {
    const ids = seenIds().filter((x) => x !== Number(id)).slice(0, 12)
    if (!ids.length) return []
    const rows = await q(sb.from('v_catalog').select('*').in('id', ids)).catch(() => [])
    const by = new Map(rows.map((r) => [r.id, r]))
    return ids.map((x) => by.get(x)).filter(Boolean)
  }, [id])
  useEffect(() => { window.scrollTo(0, 0) }, [id])
  useEffect(() => { if (p) markSeen(p.id) }, [p?.id])

  if (!p) {
    return html`<div><${Header} title="Sản phẩm" onBack=${() => back('catalog')} />
      ${prod.error ? html`<${ErrorBox} msg=${prod.error} retry=${prod.reload} />` : prod.loading ? html`<${Loading} />` : html`<${Empty}>Sản phẩm không còn kinh doanh<//>`}</div>`
  }
  const deal = onDeal(p)
  const price = priceOf(p)
  const pts = a?.linked && a.loyalty_enabled !== false && a.earn_step > 0 ? Math.floor(price * (a.tier?.multiplier ?? 1) / a.earn_step) : 0
  // Hỏi shop: mở khung chat kèm sẵn sản phẩm này
  function ask() {
    S.chatProduct = { id: p.id, name: title(p), image_url: p.image_url, price }
    go('chat')
  }
  return html`<div style="background:var(--surface);min-height:100vh">
    <div class="pd">
      <div class="hero-wrap">
        <${Art} name=${p.name} url=${p.image_url} cls="hero" />
        <button class="iconbtn" style="left:12px" aria-label="Quay lại" onClick=${() => back('catalog')}><${Icon} n="back" /></button>
        <div class="hero-code"><${Barcode} code=${p.barcode} /></div>
        <div class="hero-act"><${FavButton} id=${p.id} st=${mine} /><span class="hero-btn"><${HoldButton} /></span></div>
      </div>
      <div class="col" style="padding:20px;gap:12px">
        <div>
          <div class="label-up">${[p.brand, p.origin].filter(Boolean).join(' · ')}</div>
          <h1 style="font-size:22px;margin-top:2px">${niceName(p.name)}</h1>
        </div>
        ${deal && html`<div class="row" style="flex-wrap:wrap;gap:8px">
          <span class="deal" style="position:static">${dealKindLabel(p.deal_kind)} -${percentOff(p)}%</span>
          <span class="small" style="color:var(--bad)">${[p.deal_title, p.deal_remaining != null ? `còn ${p.deal_remaining} suất` : null, p.deal_end_at ? 'đến ' + fmtDate(p.deal_end_at) : null].filter(Boolean).join(' · ')}</span>
        </div>`}
        <div class="price-row">
          <div class="col" style="gap:8px;align-items:flex-start">
            <${Price} price=${price} original=${deal ? p.sale_price : null} big />
            ${pts > 0 && html`<span class="pts"><${Icon} n="star" size="14px" /> +${pts} điểm${a.tier?.name ? ` (hạng ${a.tier.name})` : ''}</span>`}
          </div>
        </div>
        ${p.variant && html`<div>Phân loại: ${p.variant}${p.unit ? ' · ' + p.unit : ''}</div>`}
        <div class=${'stockbox ' + (p.in_stock ? 'ok' : 'no')}><${Icon} n="store" size="22px" />
          ${p.in_stock ? 'Còn hàng tại shop' : 'Tạm hết hàng'}${p.nearest_expiry ? ' · HSD đến ' + fmtDate(p.nearest_expiry) : ''}${soldText(p.sold_count) ? ' · ' + soldText(p.sold_count) : ''}</div>
        ${p.description && html`<div><div class="bold" style="margin-bottom:4px">Mô tả</div><div class="muted" style="white-space:pre-line;line-height:1.5">${p.description}</div></div>`}
        <${Reviews} p=${p} st=${mine} />
        <${ProductDetails} id=${p.id} />
        <div class="row pd-bar">
          <button class="btn out" style="flex:1" onClick=${ask}><${Icon} n="chat" /> Hỏi shop</button>
          ${p.in_stock || !mine.data ? html`<button class="btn" style="flex:1.4" disabled=${!p.in_stock} onClick=${() => holdOne(p)}><${Icon} n="bag" /> ${p.in_stock ? 'Thêm vào giỏ' : 'Tạm hết hàng'}</button>`
            : html`<${NotifyButton} id=${p.id} st=${mine} />`}
        </div>
      </div>
    </div>
    <div class="col pd-more">
      <${Shelf} t="Sản phẩm cùng loại" list=${similar.data} />
      <${Shelf} t=${'Cùng thương hiệu ' + p.brand} list=${(sameBrand.data || []).filter((x) => !(similar.data || []).some((s) => s.id === x.id))} />
      <${Shelf} t="Bạn đã xem gần đây" list=${seen.data} />
    </div>
  </div>`
}

// ===================== ƯU ĐÃI =====================
export function Offers() {
  const [kind, setKind] = useState(null)
  const deals = useLoad(() => loadDeals(kind), [kind])
  const promos = useLoad(loadPromos)
  const posts = useLoad(loadPosts)
  const [open, setOpen] = useState({})
  const now = Date.now()
  const none = kind == null && deals.data?.length === 0 && promos.data?.length === 0 && posts.data?.length === 0
  if (none) return html`<div>
    <${Header} title="Ưu đãi"><${HoldButton} /><//>
    <div class="page" style="padding-top:4px;gap:16px">
      <div class="card empty-offer">
        <div class="eo-ic"><${Icon} n="tag" /></div>
        <div class="grow col" style="gap:4px">
          <div class="bold">Shop đang chuẩn bị ưu đãi mới</div>
          <div class="small muted">Khi có khuyến mại, giảm giá hay voucher, shop sẽ đăng ở đây. Bật thông báo ở mục Thành viên để không bỏ lỡ.</div>
        </div>
      </div>
      <${Suggest} />
    </div>
  </div>`
  return html`<div>
    <${Header} title="Ưu đãi"><${HoldButton} /><//>
    <div class="page" style="padding-top:4px;gap:12px">
      <${VoucherShelf} posts=${posts.data} reload=${posts.reload} />
      <div class="label-up">Hàng khuyến mại, giảm giá, thanh lý</div>
      <div class="chips">${[[null, 'Tất cả'], ['SALE', 'Khuyến mại'], ['DISCOUNT', 'Giảm giá'], ['CLEARANCE', 'Thanh lý']].map(([k, l]) =>
        html`<button key=${l} class=${'chip soft' + (kind === k ? ' on' : '')} onClick=${() => setKind(k)}>${l}</button>`)}</div>
      <${Loaded} st=${deals} empty="Hiện chưa có hàng ưu đãi">${(l) => html`<div class="grid" style="grid-template-columns:repeat(auto-fill,minmax(min(100%,420px),1fr))">${l.map((d) => html`
        <div class="list-row" key=${'deal' + d.id} onClick=${() => go('product/' + d.product_id)}>
          <${Art} name=${d.name} url=${d.image_url}><${DealBadge} percent=${d.percent_off} style=${{ left: '4px', top: '4px' }} /><//>
          <div class="grow col" style="gap:3px">
            <div class="row" style="gap:6px">${d.flash && html`<${Tag} kind="bad">⚡ Flash sale<//>`}<${Tag} kind="bad">${dealKindLabel(d.kind)}<//></div>
            ${d.flash && html`<div class="xs bold" style="color:var(--bad)">Kết thúc sau <${Countdown} end=${d.end_at} /></div>`}
            <div class="bold clamp2" style="font-size:14px">${title(d)}</div>
            ${d.title && html`<div class="small" style="color:var(--bad)">${d.title}</div>`}
            ${d.remaining != null && html`<div class="xs bold" style="color:var(--bad)">Còn ${d.remaining} / ${d.quantity_limit ?? d.remaining} suất ưu đãi</div>`}
            <div class="xs muted">${d.in_stock ? 'Còn hàng' : 'Tạm hết'} · đến ${fmtDate(d.end_at)}${d.kind === 'CLEARANCE' && d.nearest_expiry ? ' · HSD ' + fmtDate(d.nearest_expiry) : ''}</div>
          </div>
          <${Price} price=${d.deal_price} original=${d.sale_price} />
        </div>`)}</div>`}<//>

      <div class="label-up" style="margin-top:8px">Tích điểm đang ưu đãi</div>
      <${Loaded} st=${promos} empty="Hiện chưa có chương trình tích điểm ưu đãi">${(l) => l.map((p) => {
        const running = now >= p.start_at && now <= p.end_at
        return html`<div class="card" key=${'p' + p.id}>
          <div class="row" style="gap:12px">
            <div style="width:52px;height:52px;border-radius:14px;background:var(--accent-soft);color:var(--accent);font-weight:800;font-size:17px;display:flex;align-items:center;justify-content:center;flex:none">
              ${p.multiplier > 1 ? 'x' + mult(p.multiplier) : '+' + p.bonus_points}</div>
            <div class="grow col" style="gap:3px">
              <div class="bold">${p.name}</div>
              <div class="small muted">${promoText(p)}</div>
              <div>${running ? html`<${Tag} kind="ok">Đang diễn ra · đến ${fmtDate(p.end_at)}<//>` : html`<${Tag} kind="warn">Sắp diễn ra · từ ${fmtDate(p.start_at)}<//>`}</div>
            </div>
          </div>
          ${p.note && html`<div class="small muted" style="margin-top:6px">${p.note}</div>`}
        </div>`
      })}<//>

      <div class="label-up" style="margin-top:8px">Tin & banner từ shop</div>
      <${Loaded} st=${posts} empty="Chưa có tin mới">${(l) => l.map((post) => html`
        <div class="card click" key=${'n' + post.id} onClick=${() => setOpen({ ...open, [post.id]: !open[post.id] })}>
          <div class="row"><span class="xs muted grow">${fmtDate(post.created_at)}</span>${post.kind === 'BANNER' && html`<${Tag} kind="acc">Banner<//>`}${post.personal && html`<${Tag} kind="acc">Dành riêng cho bạn<//>`}</div>
          <div class="bold" style="margin-top:4px">${post.title}</div>
          ${post.image_url && open[post.id] && html`<img src=${post.image_url} alt="" style="width:100%;border-radius:12px;margin-top:8px" />`}
          ${post.body && html`<div class=${'muted' + (open[post.id] ? '' : ' clamp3')} style="margin-top:4px;white-space:pre-line;line-height:1.5">${post.body}</div>
            <div class="link" style="margin-top:4px">${open[post.id] ? 'Thu gọn' : 'Xem chi tiết'}</div>`}
          ${post.link && open[post.id] && (post.link.startsWith('#/')
            ? html`<a href=${post.link} onClick=${(e) => e.stopPropagation()}>Xem sản phẩm ›</a>`
            : html`<a href=${post.link} target="_blank" rel="noopener" onClick=${(e) => e.stopPropagation()}>Mở liên kết ›</a>`)}
          ${post.voucher_enabled && html`<div class="card" style="margin-top:10px;background:var(--accent-soft);border-color:transparent" onClick=${(e) => e.stopPropagation()}>
            <div class="bold">🎟 Voucher ${post.voucher_discount_type === 'PERCENT' ? post.voucher_discount_value + '%' : vnd(post.voucher_discount_value)}</div>
            ${post.voucher_min_order > 0 && html`<div class="small">Áp dụng cho đơn từ ${vnd(post.voucher_min_order)}</div>`}
            <div class="small muted">Có hiệu lực ${post.voucher_days} ngày kể từ khi lưu. ${post.voucher_mode === 'SHARED' ? 'Mã QR này dùng chung cho nhiều khách; mỗi tài khoản đã lưu chỉ dùng được một lần.' : 'Mã QR riêng chỉ dành cho tài khoản của bạn và dùng một lần.'}</div>
            ${post.my_voucher_code
              ? html`<button class="btn light block" style="margin-top:8px" onClick=${() => go('vouchers')}>✓ Đã lưu voucher · Xem mã QR</button>`
              : html`<button class="btn primary block" style="margin-top:8px" onClick=${async () => {
                try { await rpc('save_post_voucher', { p_post_id: post.id }); toast('Đã lưu voucher vào Quà của tôi'); posts.reload() }
                catch (e) { toast(e.message || 'Không lưu được voucher', true) }
              }}>Lưu voucher của tôi</button>`}
          </div>`}
        </div>`)}<//>
    </div>
  </div>`
}

