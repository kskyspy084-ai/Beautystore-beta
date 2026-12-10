// Tuyết Giáng sinh ở trang chủ: hạt rơi bám lại trên đầu chữ, biểu tượng và mép các ô.
// Tuyết đã bám vẽ trên các lớp nằm trong trang nên cuộn theo nội dung, không phải vẽ lại khi cuộn.
const FLOAT = '.overlay, .cm, .menu, #toasts, .bar-bottom, .tuyet-lop'
const BOXES = '.lux-bar, .search, .cat-tile .c, .tile .art, .tile .plus, .game-row, .game-row .gi, .notice .nb, .lux-tier, .install, .card'
const RUN = 60000, MORE = 40000      // rơi 60 giây, mỗi lần khách cuộn trang thì rơi thêm 40 giây rồi nghỉ (đỡ tốn pin)
const shapes = new Map()             // hình dáng chữ đã đo
const pad = document.createElement('canvas')

/** Mép trên của những gì đã vẽ trên canvas, theo từng cột 1px (NaN = cột trống) */
function skyline(c, w, h, k) {
  const d = c.getContext('2d').getImageData(0, 0, w * k, h * k).data, top = new Float32Array(w).fill(NaN)
  for (let x = 0; x < w * k; x++) for (let y = 0; y < h * k; y++) if (d[(y * w * k + x) * 4 + 3] > 110) {
    const i = x / k | 0, v = y / k
    if (!(top[i] <= v)) top[i] = v
    break
  }
  return top
}
function wordShape(word, font, w, h) {
  const key = font + '|' + word + '|' + w
  let s = shapes.get(key)
  if (s) return s
  const k = 2
  pad.width = w * k; pad.height = h * k
  const g = pad.getContext('2d', { willReadFrequently: true })
  g.scale(k, k); g.font = font; g.textBaseline = 'alphabetic'
  const m = g.measureText(word), a = m.fontBoundingBoxAscent || h * 0.8, b = m.fontBoundingBoxDescent || h * 0.2
  g.fillText(word, 0, a * h / (a + b))
  s = skyline(pad, w, h, k)
  if (shapes.size > 600) shapes.clear()
  shapes.set(key, s)
  return s
}
function iconShape(svg, r) {
  const key = svg.innerHTML + r.width
  if (shapes.has(key)) return shapes.get(key)
  const w = Math.ceil(r.width), top = new Float32Array(w).fill(NaN)
  for (const p of svg.querySelectorAll('path, circle, rect, line, polyline, polygon, ellipse')) {
    const m = p.getScreenCTM(), len = p.getTotalLength?.() || 0
    if (!m || !len) continue
    const half = (parseFloat(getComputedStyle(p).strokeWidth) || 1.5) * m.a / 2, n = Math.min(160, Math.ceil(len * m.a * 1.5))
    for (let i = 0; i <= n; i++) {
      const q = p.getPointAtLength(len * i / n), x = Math.round(q.x * m.a + m.e - r.left), y = q.y * m.d + m.f - r.top - half
      if (x >= 0 && x < w && !(top[x] <= y)) top[x] = y
    }
  }
  shapes.set(key, top)
  return top
}
function boxShape(el, r) {
  const w = Math.round(r.width), top = new Float32Array(w), c = getComputedStyle(el).borderTopLeftRadius
  const rad = Math.min(c.endsWith('%') ? w * parseFloat(c) / 100 : parseFloat(c) || 0, w / 2, r.height / 2)
  for (let i = 0; i < w; i++) {
    const d = Math.max(0, rad - Math.min(i + 0.5, w - i - 0.5))
    top[i] = d > rad * 0.8 ? NaN : rad - Math.sqrt(rad * rad - d * d) + 1.5
  }
  return top
}

/** Hoa mai (vàng) và hoa đào (hồng) cho giao diện Tết: vẽ sẵn thành ảnh nhỏ */
const FLOWERS = [['#ffd43b', '#e8590c'], ['#ffd43b', '#e8590c'], ['#ffe066', '#d9480f'], ['#ffc2d1', '#d6336c']]
let sprites = null
function flowerSprites() {
  if (sprites) return sprites
  sprites = FLOWERS.map(([petal, mid]) => {
    const c = document.createElement('canvas'), z = 64
    c.width = c.height = z
    const g = c.getContext('2d')
    g.translate(z / 2, z / 2)
    for (let k = 0; k < 5; k++) {
      g.rotate(Math.PI * 2 / 5)
      g.beginPath(); g.ellipse(0, -z * 0.24, z * 0.16, z * 0.24, 0, 0, Math.PI * 2)
      g.fillStyle = petal; g.fill()
      g.strokeStyle = 'rgba(160,70,0,.25)'; g.lineWidth = 1.5; g.stroke()
    }
    g.beginPath(); g.arc(0, 0, z * 0.1, 0, Math.PI * 2); g.fillStyle = mid; g.fill()
    for (let k = 0; k < 6; k++) { const a = k * 1.05; g.beginPath(); g.arc(Math.cos(a) * z * 0.15, Math.sin(a) * z * 0.15, 1.8, 0, 7); g.fill() }
    return c
  })
  return sprites
}
function flower(g, x, y, r, rot, c, alpha = 1) {
  g.save(); g.globalAlpha = alpha; g.translate(x, y); g.rotate(rot)
  g.drawImage(flowerSprites()[c], -r, -r, r * 2, r * 2); g.restore()
}

/** Ảnh hạt tuyết vẽ sẵn: nền sáng thì có viền xanh nhạt cho thấy rõ trên nền trắng; bông tinh thể 6 cánh cho lớp gần */
const snowSprites = {}
function snowSprite(light) {
  if (snowSprites[light]) return snowSprites[light]
  const c = document.createElement('canvas'), z = 32
  c.width = c.height = z
  const g = c.getContext('2d'), gr = g.createRadialGradient(z / 2, z / 2, 0, z / 2, z / 2, z / 2)
  if (light) { gr.addColorStop(0, '#fff'); gr.addColorStop(0.38, '#fff'); gr.addColorStop(0.55, 'rgba(170,198,222,.42)'); gr.addColorStop(1, 'rgba(170,198,222,0)') }
  else { gr.addColorStop(0, '#fff'); gr.addColorStop(0.55, 'rgba(255,255,255,.9)'); gr.addColorStop(1, 'rgba(255,255,255,0)') }
  g.fillStyle = gr; g.fillRect(0, 0, z, z)
  return (snowSprites[light] = c)
}
const crystals = {}
function crystalSprite(light) {
  if (crystals[light]) return crystals[light]
  const c = document.createElement('canvas'), z = 96, r = z * 0.42
  c.width = c.height = z
  const g = c.getContext('2d')
  g.translate(z / 2, z / 2); g.lineCap = 'round'
  const arms = () => {
    for (let k = 0; k < 6; k++) {
      g.save(); g.rotate(k * Math.PI / 3)
      g.beginPath(); g.moveTo(0, 0); g.lineTo(0, -r)
      for (const [at, len] of [[0.38, 0.26], [0.62, 0.2], [0.82, 0.12]]) {
        g.moveTo(0, -r * at); g.lineTo(-r * len, -r * (at + len * 0.8))
        g.moveTo(0, -r * at); g.lineTo(r * len, -r * (at + len * 0.8))
      }
      g.stroke(); g.restore()
    }
    g.beginPath(); g.arc(0, 0, r * 0.12, 0, 7); g.stroke()
  }
  if (light) { g.strokeStyle = 'rgba(110,150,190,.7)'; g.lineWidth = 7; arms() }
  g.strokeStyle = '#fff'; g.lineWidth = 3.6; arms()
  return (crystals[light] = c)
}

/** kind: 'snow' tuyết bám thành lớp (Giáng sinh) | 'mai' hoa mai, hoa đào rơi và đậu lại từng bông (Tết) */
export function startSnow(page, kind = 'snow') {
  const MAI = kind === 'mai', LIGHT = document.documentElement.dataset.theme === 'noel-sang'
  const BODY = LIGHT ? '#f4f9fd' : '#e3f2fd', EDGE = '#a9c1d6'
  if (!page || matchMedia('(prefers-reduced-motion: reduce)').matches) return () => {}
  const dpr = Math.min(2, devicePixelRatio || 1)
  const findBar = () => [...document.querySelectorAll('.pd-bar, .tabbar')].find((b) => b.offsetHeight)
  let bar = findBar(), head = page.querySelector('.home-top')
  const kept = new Map()               // độ dày tuyết đã bám, giữ lại khi trang vẽ lại
  const keptP = new Map()              // các bông hoa đã đậu
  let hosts = [], scanY = 0, timer = 0, raf = 0, lastScroll = 0, until = performance.now() + RUN, dead = false

  // ---- lớp tuyết đã bám ----
  const layers = new Map()
  function layer(el, w, h) {
    const k = Math.min(dpr, Math.sqrt(6e6 / (w * h || 1)))      // trang rất dài: giảm độ nét để không tốn bộ nhớ
    let c = layers.get(el)
    if (!c || !c.isConnected) {
      c = document.createElement('canvas')
      c.className = 'tuyet-lop' + (el.matches('.tabbar, .pd-bar') ? ' duoi' : '')
      c.setAttribute('aria-hidden', 'true')
      ;(el.matches('.tabbar, .pd-bar') ? document.body : el).appendChild(c)
      layers.set(el, c)
    }
    c.width = Math.round(w * k); c.height = Math.round(h * k)
    c.style.width = w + 'px'; c.style.height = h + 'px'
    const g = c.getContext('2d')
    g.scale(k, k); g.fillStyle = BODY      // hơi xanh để tách khỏi chữ trắng
    return g
  }
  const perch = (s, q) => flower(s.host.g, s.x + q.i, s.y + s.top[q.i] - q.r * 0.45, q.r, q.rot, q.c)
  const column = (s, i) => {
    const d = s.dep[i]
    if (d <= 0.15) return
    const g = s.host.g, x = s.x + i, y = s.y + s.top[i] - d
    g.fillRect(x, y, 1, d + 0.7)
    if (LIGHT) { g.fillStyle = EDGE; g.fillRect(x, y, 1, 0.8); g.fillStyle = BODY }      // nền trắng: viền mép để thấy lớp tuyết
  }

  function scan() {
    if (dead) return
    if (performance.now() - lastScroll < 200) return later()
    bar = findBar()      // thanh nút dưới có thể hiện ra sau (trang chi tiết sản phẩm)
    for (const [el, c] of layers) if (!el.isConnected) { c.remove(); layers.delete(el) }
    const els = [page, head, ...page.querySelectorAll('.hscroll'), ...(bar ? [bar] : [])].filter(Boolean)
    hosts = els.map((el) => {
      const w = el.classList.contains('hscroll') ? Math.min(el.scrollWidth, el.clientWidth * 2) : el.clientWidth, pre = el === bar ? 8 : 0
      const r = el.getBoundingClientRect()
      return { el, w, pre, left: r.left - el.scrollLeft, up: r.top - pre, h: Math.min(el.clientHeight, 16000) + pre, cols: Array.from({ length: w }, () => null), g: null }
    })
    for (const h of hosts) h.g = layer(h.el, h.w, h.h)
    scanY = scrollY
    fill(bar && !page.contains(bar) ? [page, bar] : [page])
  }

  /** Đo hình chữ, biểu tượng, ô trong các vùng này rồi vẽ lại tuyết đã bám */
  function fill(roots) {
    const hostOf = (n) => { const e = n.closest('.hscroll, .home-top, .tabbar, .pd-bar') || page; return hosts.find((h) => h.el === e) }
    const seen = new Map()
    const add = (el, r, top, name, max, p) => {
      const host = hostOf(el)
      if (!host) return
      const x = Math.round(r.left - host.left), y = r.top - host.up
      if (x < 0 || x + top.length > host.w + 2 || y < 0 || y + 8 > host.h) return
      const ad = !!el.closest('.notice')
      if (ad) name = 'b' + name
      const n = seen.get(name) || 0, key = name + '|' + top.length + '|' + n
      seen.set(name, n + 1)
      let dep = kept.get(key)
      if (!dep) kept.set(key, dep = new Float32Array(top.length))
      if (!keptP.has(key)) keptP.set(key, [])
      const s = { host, x, y, top, dep, max, p, ad, pet: keptP.get(key) }
      if (MAI) s.pet.forEach((q) => perch(s, q))
      for (let i = 0; i < top.length; i++) if (top[i] === top[i]) { (host.cols[x + i] ||= []).push([s, i]); column(s, i) }
    }
    const H = innerHeight
    // bỏ qua: món ở xa trong hàng vuốt ngang, phần cách màn hình quá xa (đo lại khi cuộn tới), hộp thoại và thanh nổi
    const far = (el, r) => { const h = hostOf(el); return !h || r.left - h.left > h.w || r.bottom < -H * 0.6 || r.top > H * 1.8 || (h.el === page && !!el.closest(FLOAT)) }
    for (const root of roots) {
      for (const el of root.querySelectorAll(BOXES)) {
        const r = el.getBoundingClientRect()
        if (r.width > 12 && !far(el, r)) add(el, r, boxShape(el, r), 'o' + el.className, r.width > 120 ? 4.5 : 3.5, 0.5)
      }
      for (const el of root.querySelectorAll('svg')) {
        const r = el.getBoundingClientRect()
        if (r.width > 12 && r.width < 60 && !el.closest('.art') && !far(el, r)) add(el, r, iconShape(el, r), 'i', 2.6, 0.6)
      }
      const walk = document.createTreeWalker(root, NodeFilter.SHOW_TEXT), range = document.createRange()
      for (let t; (t = walk.nextNode());) {
        const el = t.parentElement
        if (!t.data.trim() || el.closest('.art, .badge, phao-hoa, .noel-card')) continue
        const st = getComputedStyle(el), size = parseFloat(st.fontSize), thin = size < 15 || /\d[.,]\d{3}/.test(t.data),      // chữ nhỏ và giá tiền: tuyết mỏng cho dễ đọc
           box = el.getBoundingClientRect()
        if (!box.width || far(el, box)) continue
        const font = `${st.fontStyle} ${st.fontWeight} ${st.fontSize} ${st.fontFamily}`
        for (const m of t.data.matchAll(/\S+/g)) {
          range.setStart(t, m.index); range.setEnd(t, m.index + m[0].length)
          const r = range.getClientRects()[0]
          if (!r || r.width < 2 || (st.overflow === 'hidden' && r.top > box.bottom - 4)) continue
          const word = st.textTransform === 'uppercase' ? m[0].toUpperCase() : m[0]
          if ((MAI || LIGHT) && thin) continue      // chữ nhỏ: không cho hoa đậu / tuyết trắng che dấu chữ
          add(el, r, wordShape(word, font, Math.ceil(r.width), Math.ceil(r.height)), 't' + word + size, thin ? 1.1 : Math.min(3.2, size * 0.14), thin ? 0.25 : 0.6)
        }
      }
    }
  }
  function later() { clearTimeout(timer); timer = setTimeout(scan, 160) }

  // ---- hạt đang rơi ----
  const sky = document.createElement('canvas')
  sky.className = 'tuyet-roi'; sky.setAttribute('aria-hidden', 'true')
  document.body.appendChild(sky)
  const g = sky.getContext('2d')
  let W = 0, H = 0
  const fit = () => { W = innerWidth; H = innerHeight; sky.width = W * dpr; sky.height = H * dpr; g.scale(dpr, dpr); g.fillStyle = '#fff' }
  fit()
  const fresh = (f, first) => {
    const z = Math.random()
    if (MAI) { f.r = 4 + z * 3.5; f.v = 26 + z * 30; f.rot = Math.random() * 6.3; f.vr = (Math.random() - 0.5) * 2.4; f.c = Math.random() * FLOWERS.length | 0 }
    else { f.r = (LIGHT ? 1.5 : 1) + z * (LIGHT ? 1.6 : 1.9); f.v = 45 + z * 55 }
    f.z = z
    f.x = Math.random() * W; f.y = first ? -Math.random() * H : -6
    f.a = Math.random() * 6.3; f.s = (MAI ? 16 : 8) + Math.random() * 14; f.from = Math.random() * H * 0.95; f.o = 0.55 + z * 0.4; f.on = true
    return f
  }
  // bông tuyết tinh thể to ở lớp gần: rơi chậm, xoay, không bám lại
  const big = MAI ? [] : Array.from({ length: Math.max(6, Math.min(14, W / 40 | 0)) }, () => ({}))
  const freshBig = (f, first) => Object.assign(f, { x: Math.random() * W, y: first ? -Math.random() * H : -20, r: 6 + Math.random() * 7, v: 22 + Math.random() * 22,
    a: Math.random() * 6.3, s: 10 + Math.random() * 16, rot: Math.random() * 6.3, vr: (Math.random() - 0.5) * 1.2, o: 0.75 + Math.random() * 0.25, z: 1, on: true })
  big.forEach((f) => freshBig(f, true))
  let wind = 0, lift = 0, prevY = scrollY
  const flakes = Array.from({ length: MAI ? Math.max(26, Math.min(70, W * 0.075 | 0)) : Math.max(90, Math.min(220, W * 0.24 | 0)) }, () => fresh({}, true))

  function land(s, i, r) {
    const R = Math.ceil(r * 2.2), y = s.top[i]
    for (let k = -R; k <= R; k++) {
      const j = i + k, t = s.top[j]
      if (!(Math.abs(t - y) < 3)) continue
      const edge = Math.min(1, (Math.min(j, s.top.length - 1 - j) + 1) / 3)
      s.dep[j] = Math.min(s.max * edge, s.dep[j] + r * 0.7 * (1 - (k / (R + 1)) ** 2))
      column(s, j)
    }
  }
  function hit(f, y0) {
    const top = head && getTop.head, low = getTop.bar
    for (const h of hosts) {
      if (h.el !== head && h.el !== bar && (f.y < top || f.y > low)) continue
      if (f.x < h.r.left || f.x >= h.r.right) continue
      const col = h.cols[(f.x - h.r.left + h.sx) | 0]
      if (!col) continue
      const oy = h.r.top - h.pre
      for (const [s, i] of col) {
        if (MAI) {      // hoa đậu từng bông, cách nhau, mỗi chỗ một ít
          const y = oy + s.y + s.top[i]
          if (y > y0 && y <= f.y && s.pet.length < s.top.length / 16 && !s.pet.some((q) => Math.abs(q.i - i) < 10) && Math.random() < s.p * 0.6) {
            const q = { i, r: Math.min(f.r, s.max > 3 ? 6 : 4.5), rot: f.rot, c: f.c }
            s.pet.push(q); perch(s, q); return true
          }
          continue
        }
        const y = oy + s.y + s.top[i] - s.dep[i]
        if (y > y0 && y <= f.y && s.dep[i] < s.max * 0.9 && Math.random() < s.p) { land(s, i, f.r); return true }
      }
    }
    return false
  }
  const getTop = { head: 0, bar: 1e9 }
  let last = 0
  function frame(now) {
    raf = 0
    const dt = Math.min(0.05, (now - last) / 1000 || 0.016)
    last = now
    for (const h of hosts) { h.r = h.el.getBoundingClientRect(); h.sx = h.el.scrollLeft }
    const hr = hosts.find((h) => h.el === head)?.r
    getTop.head = hr && hr.top <= 1 ? hr.bottom : -1e9
    getTop.bar = hosts.find((h) => h.el === bar)?.r.top ?? 1e9
    g.clearRect(0, 0, W, H)
    wind *= Math.pow(0.9, dt * 60)
    const up = lift; lift = 0
    let live = 0
    for (const f of flakes) {
      if (!f.on) { if (now < until) fresh(f); else continue }
      live++
      const y0 = f.y
      f.y += f.v * dt - up * (0.12 + 0.3 * f.z); f.a += dt; f.x += (Math.sin(f.a) * f.s + wind * (0.5 + f.z)) * dt
      if (f.x < -10) f.x += W + 20; else if (f.x > W + 10) f.x -= W + 20
      // mỗi hạt chỉ bám từ một độ cao riêng, để tuyết phủ đều cả màn hình
      if (f.y > H + 6 || (f.y > f.from && hit(f, y0))) { f.on = false; continue }
      if (f.y < -4) continue
      if (MAI) { f.rot += f.vr * dt; flower(g, f.x, f.y, f.r, f.rot, f.c, 0.95); continue }
      g.globalAlpha = f.o
      const sp = snowSprite(LIGHT), R = f.r * 1.9
      g.drawImage(sp, f.x - R, f.y - R, R * 2, R * 2)
    }
    const cs = big.length && crystalSprite(LIGHT)
    for (const f of big) {
      if (!f.on) { if (now < until) freshBig(f); else continue }
      live++
      f.y += f.v * dt - up * 0.55; f.a += dt * 0.7; f.rot += f.vr * dt; f.x += (Math.sin(f.a) * f.s + wind * 1.6) * dt
      if (f.x < -20) f.x += W + 40; else if (f.x > W + 20) f.x -= W + 40
      if (f.y > H + 20) { f.on = false; continue }
      g.save(); g.globalAlpha = f.o; g.translate(f.x, f.y); g.rotate(f.rot); g.drawImage(cs, -f.r, -f.r, f.r * 2, f.r * 2); g.restore()
    }
    g.globalAlpha = 1
    if (live || now < until) raf = requestAnimationFrame(frame)
  }
  const wake = () => { if (!raf && !dead) { last = performance.now(); raf = requestAnimationFrame(frame) } }
  const onScroll = () => {
    const dy = scrollY - prevY; prevY = scrollY
    lift += dy; wind = Math.max(-90, Math.min(90, wind + dy * 0.6))      // cuộn trang: tuyết trôi theo, có gió
    lastScroll = performance.now(); if (Math.abs(scrollY - scanY) > innerHeight * 0.6) later(); until = Math.max(until, lastScroll + MORE); wake() }
  const onSize = () => { fit(); later() }

  /** Banner tự đổi chữ 5 giây một lần: chỉ đo lại riêng banner */
  function notice(el) {
    const h = hosts.find((x) => x.el === page)
    if (!h) return
    const r = el.getBoundingClientRect(), o = page.getBoundingClientRect()
    h.up = o.top; h.left = o.left
    h.g.clearRect(r.left - o.left, r.top - o.top, r.width, r.height)
    h.cols.forEach((c, x) => { if (c) h.cols[x] = c.filter(([s]) => !s.ad) })
    fill([el])
  }

  const mo = new MutationObserver((list) => {
    let real = false, ad = null
    for (const m of list) {
      const t = m.target.nodeType === 1 ? m.target : m.target.parentElement
      if (!t || t.closest('phao-hoa, .noel-card')) continue      // đồng hồ đếm ngược nhảy số mỗi giây: không đo lại cả trang (thẻ đổi cỡ thì ResizeObserver lo)
      const nodes = [...m.addedNodes, ...m.removedNodes]
      if (nodes.length && nodes.every((n) => n.className === 'tuyet-lop')) continue
      if (t.closest('.notice')) ad = t.closest('.notice'); else real = true
    }
    if (ad) notice(ad)
    if (real) later()
  })
  mo.observe(page, { childList: true, characterData: true, subtree: true })
  const ro = new ResizeObserver(later)
  ro.observe(page)
  addEventListener('scroll', onScroll, { passive: true })
  addEventListener('resize', onSize)
  document.fonts?.ready.then(later)
  later(); wake()

  return () => {
    dead = true
    clearTimeout(timer); cancelAnimationFrame(raf); mo.disconnect(); ro.disconnect()
    removeEventListener('scroll', onScroll); removeEventListener('resize', onSize)
    sky.remove(); layers.forEach((c) => c.remove())
  }
}
