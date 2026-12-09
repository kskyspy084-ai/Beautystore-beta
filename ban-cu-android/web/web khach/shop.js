// Trang chủ, Sản phẩm, Chi tiết sản phẩm, Ưu đãi, Hỏi shop, Mini game
import {
  html, useState, useEffect, useRef, useMemo, sb, q, rpc, S, useStore, go, back, useLoad, Loaded, toast, Icon, Header, HoldButton, Art, Price,
  DealBadge, TierChip, Tag, Loading, Empty, ErrorBox, vnd, num, fmtDate, mult, norm, title, onDeal, priceOf, percentOff, dealKindLabel,
  accountPoints, accountName, addToHold, refreshAccount, zaloUrl, telUrl, emit, GAME_URL
} from './core.js'
import { InstallCard } from './install.js'
import { PushCard } from './push.js'

// ---------- Dữ liệu ----------
const SORTS = [
  ['Phù hợp', 'in_stock.desc,name.asc'],
  ['Giá thấp → cao', 'in_stock.desc,sale_price.asc,name.asc'],
  ['Giá cao → thấp', 'in_stock.desc,sale_price.desc,name.asc'],
  ['Mới nhất', 'in_stock.desc,created_at.desc']
]
const applyOrder = (b, order) => order.split(',').reduce((x, o) => { const [c, d] = o.split('.'); return x.order(c, { ascending: d !== 'desc' }) }, b)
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
const loadPosts = async () => (await rpc('my_posts') || []).sort((a, b) => (b.personal ? 1 : 0) - (a.personal ? 1 : 0))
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
function Tile({ p, rank, onClick }) {
  return html`<div class="tile" onClick=${onClick}>
    <${Art} name=${p.name} url=${p.image_url} style=${{ width: '150px', height: '150px' }}>
      <${DealBadge} percent=${percentOff(p)} />
      ${rank && html`<span class=${'rank' + (rank <= 3 ? ' top' : '')}>#${rank}</span>`}
    <//>
    <div class="name clamp2">${title(p)}</div>
    <${Price} price=${priceOf(p)} original=${onDeal(p) ? p.sale_price : null} />
  </div>`
}
function DealTile({ d }) {
  return html`<div class="tile" onClick=${() => go('product/' + d.product_id)}>
    <${Art} name=${d.name} url=${d.image_url} style=${{ width: '150px', height: '150px' }}><${DealBadge} percent=${d.percent_off} kind=${dealKindLabel(d.kind)} /><//>
    <div class="name clamp2">${title(d)}</div>
    ${d.title && html`<div class="xs" style="color:var(--bad)">${d.title}</div>`}
    ${d.remaining != null && html`<div class="xs bold" style="color:var(--bad)">Còn ${d.remaining} suất</div>`}
    <${Price} price=${d.deal_price} original=${d.sale_price} />
  </div>`
}
const stockText = (p) => (!p.in_stock ? 'Hết hàng' : p.stock_hint <= 3 ? 'Còn ' + p.stock_hint : 'Còn hàng')
function ProductCard({ p }) {
  return html`<div class="pcard" onClick=${() => go('product/' + p.id)}>
    <${Art} name=${p.name} url=${p.image_url}><${DealBadge} percent=${percentOff(p)} kind=${onDeal(p) ? dealKindLabel(p.deal_kind) : null} /><//>
    ${p.brand && html`<div class="brand">${p.brand}</div>`}
    <div class="name clamp2">${title(p)}</div>
    <div class="row" style="align-items:flex-end">
      <div class="grow"><${Price} price=${priceOf(p)} original=${onDeal(p) ? p.sale_price : null} /></div>
      <span class=${!p.in_stock || p.stock_hint <= 3 ? 'stock-low' : 'stock-ok'}>${stockText(p)}</span>
    </div>
  </div>`
}

// ---------- Thẻ thành viên (trang chủ) ----------
function MemberCard({ a }) {
  return html`<div class="dark" style="cursor:pointer" onClick=${() => go('member')}>
    <div class="row"><span class="label-up sub grow" style="color:var(--on-dark)">Thẻ thành viên</span>${a?.linked && html`<${TierChip} name=${a.tier?.name} multiplier=${a.tier?.multiplier} />`}</div>
    <div style="margin-top:12px">
      ${!a ? html`<span class="sub">Đang tải...</span>` : !a.linked ? html`
        <div class="bold" style="font-size:17px">Xác minh tài khoản tại shop</div>
        <div class="sub small" style="margin-top:4px">Đưa mã xác minh cho nhân viên lần tới mua hàng để xem điểm và đổi quà</div>` : html`
        <div class="row" style="align-items:baseline;gap:8px">
          <span style="font-size:36px;font-weight:800">${num(accountPoints(a))}</span>
          <span class="sub">điểm ≈ ${vnd(accountPoints(a) * (a.point_value || 1000))}</span>
        </div>
        ${a.next_tier && a.next_tier.min_spend > 0 && html`
          <div class="progress" style="margin-top:12px"><div style=${{ width: Math.min(100, (a.spend || 0) * 100 / a.next_tier.min_spend) + '%' }}></div></div>
          <div class="sub small" style="margin-top:8px">Còn ${vnd(a.to_next)} để lên hạng ${a.next_tier.name}</div>`}`}
    </div>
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
    <div class=${'notice' + (n.personal ? ' mine' : '')} onClick=${() => go('offers')}>
      <div class="grow">
        <div class="xs bold" style="color:var(--accent)">${n.label}</div>
        <div class="bold" style="font-size:16px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${n.title}</div>
        <div class="small muted clamp2">${n.body}</div>
      </div>
      <div class="nb">${n.badge}</div>
    </div>
    ${items.length > 1 && html`<div class="dots">${items.map((_, k) => html`<i class=${k === i % items.length ? 'on' : ''} onClick=${() => setI(k)}></i>`)}</div>`}
  </div>`
}

// ===================== TRANG CHỦ =====================
export function Home() {
  const st = useStore()
  const a = st.account
  const newest = useLoad(() => q(sb.from('v_catalog').select('*').eq('in_stock', true).order('created_at', { ascending: false }).limit(12)))
  const best = useLoad(() => q(sb.from('v_best_sellers').select('*').order('sales_rank').limit(12)).catch(() => []))
  const cats = useLoad(loadCategories)
  const promos = useLoad(loadPromos)
  const banners = useLoad(async () => (await loadPosts()).filter((b) => b.personal || b.kind === 'BANNER'))
  const deals = useLoad(() => loadDeals(null))
  const gifts = useLoad(loadGifts)
  const groups = useMemo(() => catTree(cats.data).groups, [cats.data])
  useEffect(() => { refreshAccount().catch(() => {}) }, [])

  const now = Date.now()
  const notices = [
    ...(banners.data || []).map((b) => ({ label: b.personal ? 'DÀNH RIÊNG CHO BẠN' : 'ĐANG DIỄN RA', title: b.title || '', body: (b.body || '').slice(0, 120), badge: b.personal ? '🎁' : 'Mới', personal: b.personal })),
    ...(promos.data || []).filter((p) => now >= p.start_at && now <= p.end_at).map((p) => ({ label: 'ĐANG DIỄN RA', title: p.name || '', body: promoText(p), badge: p.multiplier > 1 ? 'x' + mult(p.multiplier) : '+' + p.bonus_points, personal: false }))
  ]
  const openGame = () => openGamePage()

  return html`<div class="page">
    <div class="row">
      <div class="grow"><div class="muted small">Xin chào,</div><h1 style="font-size:22px">${accountName(a) || 'Quý khách'}</h1></div>
      <${HoldButton} />
    </div>
    <${InstallCard} />
    <${PushCard} compact />
    <div class="wide2">
      <${MemberCard} a=${a} />
      <div class="col" style="gap:18px">
        <div class="quick">
          ${(gifts.data || []).length > 0
            ? html`<button onClick=${() => go('gifts')}><span class="qi"><${Icon} n="gift" /></span>Đổi quà</button>`
            : html`<button onClick=${() => go('orders')}><span class="qi"><${Icon} n="receipt" /></span>Đơn hàng</button>`}
          <button onClick=${() => go('offers')}><span class="qi"><${Icon} n="tag" /></span>Ưu đãi</button>
          <button onClick=${() => go('member')}><span class="qi"><${Icon} n="qr" /></span>Mã thẻ</button>
          <button onClick=${() => go('chat')}><span class="qi"><${Icon} n="chat" /></span>Hỏi shop</button>
        </div>
        <div class="game-card" onClick=${openGame}>
          <span style="font-size:30px">🃏</span>
          <div class="grow"><div class="bold">Mini game Tiến lên</div><div class="small muted">Chơi với máy hoặc mời bạn bè • bảng xếp hạng tuần</div></div>
          <span class="bold" style="color:var(--accent)">Chơi ›</span>
        </div>
      </div>
    </div>
    ${groups.length > 0 && html`<div class="col" style="gap:10px">
      <div class="sect"><h2>Danh mục</h2><a href="#/catalog">Xem tất cả</a></div>
      <div class="hscroll">${groups.map((g) => html`<div class="cat-circle" key=${g.id} onClick=${() => { S.catalogGroup = g.id; go('catalog') }}>
        <div class="c">${g.icon || (g.name || '').slice(0, 1)}</div><span>${g.name}</span></div>`)}</div>
    </div>`}
    ${notices.length > 0 && html`<${Notices} items=${notices} />`}
    ${(deals.data || []).length > 0 && html`<div class="col" style="gap:10px">
      <div class="sect"><h2>Đang giảm giá</h2><a href="#/offers">Xem tất cả</a></div>
      <div class="hscroll">${deals.data.slice(0, 10).map((d) => html`<${DealTile} key=${'d' + d.id} d=${d} />`)}</div>
    </div>`}
    ${(best.data || []).length > 0 && html`<div class="col" style="gap:10px">
      <div class="sect"><h2>🔥 Bán chạy</h2><a href="#/catalog">Xem tất cả</a></div>
      <div class="hscroll">${best.data.map((p, i) => html`<${Tile} key=${'b' + p.id} p=${p} rank=${i + 1} onClick=${() => go('product/' + p.id)} />`)}</div>
    </div>`}
    <div class="col" style="gap:10px">
      <div class="sect"><h2>✨ Sản phẩm mới về</h2><a href="#/catalog">Xem tất cả</a></div>
      <${Loaded} st=${newest} empty="Chưa có sản phẩm">${(l) => html`<div class="hscroll">${l.map((p) => html`<${Tile} key=${p.id} p=${p} onClick=${() => go('product/' + p.id)} />`)}</div>`}<//>
    </div>
  </div>`
}

/** Mở mini game Tiến lên, tự đăng nhập bằng tài khoản khách (gửi mã truy cập ngắn hạn) */
export async function openGamePage() {
  try {
    let { data } = await sb.auth.getSession()
    let s = data?.session
    if (s && (s.expires_at || 0) * 1000 - Date.now() < 20 * 60000) { const r = await sb.auth.refreshSession(); s = r.data?.session || s }
    location.href = GAME_URL + (s ? '#app_token=' + encodeURIComponent(s.access_token) : '')
  } catch { location.href = GAME_URL }
}

// ===================== SẢN PHẨM =====================
const catState = { query: '', group: null, child: null, inStock: true, brand: null, sort: 0 }   // nhớ bộ lọc khi quay lại

export function Catalog() {
  useStore()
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
  async function loadMore(reset) {
    if (busy.current && !reset) return
    const k = key
    busy.current = true
    setList((s) => ({ ...(reset ? { rows: [], total: null, end: false } : s), loading: true, error: null }))
    try {
      const offset = reset ? 0 : list.rows.length
      const r = await catalogPage({ ids: group != null ? tree.ids(group, child) : null, withOther: tree.isOther(group), term: clean(term), inStock, brand,
        order: SORTS[sort][1], offset })
      if (keyRef.current !== k) return
      setList((s) => {
        const base = reset ? [] : s.rows
        const seen = new Set(base.map((p) => p.id))
        return { rows: base.concat(r.rows.filter((p) => !seen.has(p.id))), total: r.total ?? s.total, end: r.rows.length < 40, loading: false, error: null }
      })
    } catch (e) {
      if (keyRef.current === k) setList((s) => ({ ...s, loading: false, error: e.message || 'Không tải được sản phẩm' }))
    } finally { if (keyRef.current === k) busy.current = false }
  }
  useEffect(() => { keyRef.current = key; busy.current = false; if (cats.data || cats.error) loadMore(true) }, [key, !!(cats.data || cats.error)])
  const sentinel = useRef()
  useEffect(() => {
    const el = sentinel.current
    if (!el) return
    const io = new IntersectionObserver((en) => { if (en[0].isIntersecting && !list.end && !list.loading && !list.error && list.rows.length) loadMore(false) }, { rootMargin: '600px' })
    io.observe(el)
    return () => io.disconnect()
  })

  const kids = group != null ? tree.children[group] || [] : []
  const pickGroup = (g) => { setGroup(g); setChild(null) }
  return html`<div>
    <${Header} title="Sản phẩm"><${HoldButton} /><//>
    <div class="page" style="padding-top:4px;gap:12px">
      <label class="search"><${Icon} n="search" /><input type="search" placeholder="Tìm tên, thương hiệu..." value=${query} onInput=${(e) => setQuery(e.target.value)} /></label>
      ${!term.trim() && html`<div class="chips">
        <button class=${'chip' + (group == null ? ' on' : '')} onClick=${() => pickGroup(null)}>Tất cả</button>
        ${tree.groups.map((g) => html`<button key=${g.id} class=${'chip' + (group === g.id ? ' on' : '')} onClick=${() => pickGroup(g.id)}>${g.icon && html`<span>${g.icon}</span>`}${g.name}</button>`)}
      </div>`}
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
        <div class="small muted">${num(list.total ?? list.rows.length)} sản phẩm</div>
        <div class="grid">${list.rows.map((p) => html`<${ProductCard} key=${p.id} p=${p} />`)}</div>
        <div ref=${sentinel} class="center" style="padding:12px">
          ${list.loading ? html`<div class="spin sm" style="margin:0 auto"></div>` : list.error ? html`<button class="link" onClick=${() => loadMore(false)}>Tải lại</button>`
            : list.end ? html`<span class="small muted">Đã xem hết ${num(list.rows.length)} sản phẩm</span>` : ''}
        </div>`}
    </div>
  </div>`
}

// ===================== CHI TIẾT SẢN PHẨM =====================
export function Product({ id }) {
  const st = useStore()
  const a = st.account
  const prod = useLoad(async () => (await q(sb.from('v_catalog').select('*').eq('id', id)))[0] || null, [id])
  const p = prod.data
  const similar = useLoad(async () => (!p || p.category_id == null ? [] :
    q(sb.from('v_catalog').select('*').eq('category_id', p.category_id).eq('in_stock', true).neq('id', p.id).order('name').limit(10)).catch(() => [])), [p?.id])
  useEffect(() => { window.scrollTo(0, 0) }, [id])

  if (!p) {
    return html`<div><${Header} title="Sản phẩm" onBack=${() => back('catalog')} />
      ${prod.error ? html`<${ErrorBox} msg=${prod.error} retry=${prod.reload} />` : prod.loading ? html`<${Loading} />` : html`<${Empty}>Sản phẩm không còn kinh doanh<//>`}</div>`
  }
  const deal = onDeal(p)
  const price = priceOf(p)
  const pts = a?.linked && a.loyalty_enabled !== false && a.earn_step > 0 ? Math.floor(price * (a.tier?.multiplier ?? 1) / a.earn_step) : 0
  function addHold() {
    const stockMax = Math.max(1, p.stock_hint || 0)
    const max = deal ? Math.min(stockMax, p.deal_remaining ?? stockMax) : stockMax
    const ok = addToHold({ productId: p.id, name: title(p), price, originalPrice: p.sale_price, dealId: deal ? p.deal_id : null, quantity: 1, max, imageUrl: p.image_url })
    toast(ok ? 'Đã thêm vào giỏ giữ hàng' : 'Đã đạt số lượng tối đa có thể giữ')
  }
  async function ask() {
    const phone = (S.store.phone || '').replace(/\D/g, '')
    if (!phone) { go('chat'); return }
    try { await navigator.clipboard.writeText('Shop ơi, tư vấn giúp mình sản phẩm: ' + title(p)); toast('Đã chép tên sản phẩm, dán vào tin nhắn Zalo') } catch { /* bỏ qua */ }
    window.open(zaloUrl(phone), '_blank', 'noopener')
  }
  return html`<div style="background:#fff;min-height:100vh">
    <div class="pd">
      <div class="hero-wrap">
        <${Art} name=${p.name} url=${p.image_url} cls="hero" />
        <button class="iconbtn" style="left:12px" aria-label="Quay lại" onClick=${() => back('catalog')}><${Icon} n="back" /></button>
        <div style="position:absolute;top:12px;right:12px;background:#fff;border-radius:50%;box-shadow:0 1px 4px rgba(0,0,0,.08)"><${HoldButton} /></div>
      </div>
      <div class="col" style="padding:20px;gap:12px">
        <div>
          <div class="label-up">${[p.brand, p.origin].filter(Boolean).join(' · ')}</div>
          <h1 style="font-size:22px;margin-top:2px">${p.name}</h1>
        </div>
        ${deal && html`<div class="row" style="flex-wrap:wrap;gap:8px">
          <span class="deal" style="position:static">${dealKindLabel(p.deal_kind)} -${percentOff(p)}%</span>
          <span class="small" style="color:var(--bad)">${[p.deal_title, p.deal_remaining != null ? `còn ${p.deal_remaining} suất` : null, p.deal_end_at ? 'đến ' + fmtDate(p.deal_end_at) : null].filter(Boolean).join(' · ')}</span>
        </div>`}
        <div class="row" style="flex-wrap:wrap">
          <${Price} price=${price} original=${deal ? p.sale_price : null} big />
          ${pts > 0 && html`<span class="pts"><${Icon} n="star" size="14px" /> +${pts} điểm${a.tier?.name ? ` (hạng ${a.tier.name})` : ''}</span>`}
        </div>
        ${p.variant && html`<div>Phân loại: ${p.variant}${p.unit ? ' · ' + p.unit : ''}</div>`}
        <div class=${'stockbox ' + (p.in_stock ? 'ok' : 'no')}><${Icon} n="store" size="22px" />
          ${p.in_stock ? 'Còn hàng tại shop' : 'Tạm hết hàng'}${p.nearest_expiry ? ' · HSD đến ' + fmtDate(p.nearest_expiry) : ''}</div>
        ${p.description && html`<div><div class="bold" style="margin-bottom:4px">Mô tả</div><div class="muted" style="white-space:pre-line;line-height:1.5">${p.description}</div></div>`}
        <div class="row" style="gap:10px;margin-top:6px">
          <button class="btn out" style="flex:1" onClick=${ask}><${Icon} n="chat" /> Hỏi shop</button>
          <button class="btn" style="flex:1.4" disabled=${!p.in_stock} onClick=${addHold}><${Icon} n="bag" /> ${p.in_stock ? 'Thêm vào giỏ giữ hàng' : 'Tạm hết hàng'}</button>
        </div>
      </div>
    </div>
    ${(similar.data || []).length > 0 && html`<div class="col" style="padding:8px 20px 28px;gap:10px">
      <div class="sect"><h2>Sản phẩm cùng loại</h2></div>
      <div class="hscroll">${similar.data.map((s) => html`<${Tile} key=${s.id} p=${s} onClick=${() => go('product/' + s.id)} />`)}</div>
    </div>`}
  </div>`
}

// ===================== ƯU ĐÃI =====================
export function Offers() {
  const [kind, setKind] = useState(null)
  const deals = useLoad(() => loadDeals(kind), [kind])
  const promos = useLoad(loadPromos)
  const posts = useLoad(async () => (await loadPosts()).filter((x) => x.kind !== 'BANNER'))
  const [open, setOpen] = useState({})
  const now = Date.now()
  return html`<div>
    <${Header} title="Ưu đãi"><${HoldButton} /><//>
    <div class="page" style="padding-top:4px;gap:12px">
      <div class="label-up">Hàng khuyến mại, giảm giá, thanh lý</div>
      <div class="chips">${[[null, 'Tất cả'], ['SALE', 'Khuyến mại'], ['DISCOUNT', 'Giảm giá'], ['CLEARANCE', 'Thanh lý']].map(([k, l]) =>
        html`<button key=${l} class=${'chip soft' + (kind === k ? ' on' : '')} onClick=${() => setKind(k)}>${l}</button>`)}</div>
      <${Loaded} st=${deals} empty="Hiện chưa có hàng ưu đãi">${(l) => html`<div class="grid" style="grid-template-columns:repeat(auto-fill,minmax(min(100%,420px),1fr))">${l.map((d) => html`
        <div class="list-row" key=${'deal' + d.id} onClick=${() => go('product/' + d.product_id)}>
          <${Art} name=${d.name} url=${d.image_url}><${DealBadge} percent=${d.percent_off} style=${{ left: '4px', top: '4px' }} /><//>
          <div class="grow col" style="gap:3px">
            <div><${Tag} kind="bad">${dealKindLabel(d.kind)}<//></div>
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

      <div class="label-up" style="margin-top:8px">Tin từ shop</div>
      <${Loaded} st=${posts} empty="Chưa có tin mới">${(l) => l.map((post) => html`
        <div class="card click" key=${'n' + post.id} onClick=${() => setOpen({ ...open, [post.id]: !open[post.id] })}>
          <div class="row"><span class="xs muted grow">${fmtDate(post.created_at)}</span>${post.personal && html`<${Tag} kind="acc">Dành riêng cho bạn<//>`}</div>
          <div class="bold" style="margin-top:4px">${post.title}</div>
          ${post.image_url && open[post.id] && html`<img src=${post.image_url} alt="" style="width:100%;border-radius:12px;margin-top:8px" />`}
          ${post.body && html`<div class=${'muted' + (open[post.id] ? '' : ' clamp3')} style="margin-top:4px;white-space:pre-line;line-height:1.5">${post.body}</div>
            <div class="link" style="margin-top:4px">${open[post.id] ? 'Thu gọn' : 'Xem chi tiết'}</div>`}
          ${post.link && open[post.id] && html`<a href=${post.link} target="_blank" rel="noopener" onClick=${(e) => e.stopPropagation()}>Mở liên kết ›</a>`}
        </div>`)}<//>
    </div>
  </div>`
}

// ===================== HỎI SHOP =====================
export function Chat() {
  const st = useStore()
  const s = st.store
  const phone = (s.phone || '').replace(/\D/g, '')
  return html`<div>
    <div class="head" style="background:#fff">
      <button class="iconbtn" aria-label="Quay lại" onClick=${() => back('home')}><${Icon} n="back" /></button>
      <div style="width:42px;height:42px;border-radius:50%;background:var(--accent-soft);color:var(--accent);display:flex;align-items:center;justify-content:center"><${Icon} n="store" size="22px" /></div>
      <div class="grow"><div class="bold" style="font-size:17px">${s.name || 'Shop'}</div>${s.address && html`<div class="small muted">${s.address}</div>`}</div>
    </div>
    <div class="page" style="max-width:560px">
      <div class="card">
        <div class="bold">Hỏi shop về sản phẩm, giữ hàng, tư vấn chăm sóc da</div>
        <div class="muted" style="margin-top:4px">Bạn có thể nhắn Zalo hoặc gọi cho shop:</div>
      </div>
      ${phone ? html`
        <a class="btn block" href=${zaloUrl(phone)} target="_blank" rel="noopener"><${Icon} n="chat" /> Nhắn Zalo cho shop</a>
        <a class="btn out block" href=${telUrl(phone)}><${Icon} n="phone" /> Gọi ${s.phone}</a>`
        : html`<div class="muted center">Shop chưa cập nhật số điện thoại</div>`}
    </div>
  </div>`
}
