// Giao diện "Phòng trưng bày 3D": giọt serum trôi nhiều tầng sâu (nghiêng theo tay / con quay),
// thẻ sản phẩm nghiêng theo ngón tay, hàng bay theo đường cong 3D vào giỏ, vòng xoay trưng bày hàng bán chạy.
import { html, useEffect, useRef, useState, go, vnd } from './core.js'

const calm = () => matchMedia('(prefers-reduced-motion: reduce)').matches
const weak = () => (navigator.hardwareConcurrency || 4) <= 2 || navigator.connection?.saveData

// ---------- Nền: giọt serum 3 tầng ----------
let space = null, layers = [], raf = 0, want = [0, 0]
function buildSpace() {
  space = document.createElement('div')
  space.className = 'space3d'
  space.setAttribute('aria-hidden', 'true')
  layers = [0, 1, 2].map((k) => {
    const l = document.createElement('div')
    l.className = 'sp-layer'
    const n = weak() ? 2 : [4, 5, 6][k]
    for (let i = 0; i < n; i++) {
      const d = document.createElement('i'), s = [150, 74, 30][k] * (0.6 + Math.random() * 0.8)
      d.className = 'drop3d' + (k === 0 ? ' far' : '')
      Object.assign(d.style, { width: s + 'px', height: s + 'px', left: Math.random() * 100 + '%', top: Math.random() * 100 + '%', animationDelay: -Math.random() * 9 + 's' })
      l.appendChild(d)
    }
    space.appendChild(l)
    return l
  })
  document.body.appendChild(space)
}
function paint() {
  raf = 0
  const [x, y] = want
  layers.forEach((l, k) => { l.style.transform = `translate3d(${x * (k + 1) * 10}px, ${y * (k + 1) * 10}px, 0)` })
}
const aim = (x, y) => { want = [Math.max(-1, Math.min(1, x)), Math.max(-1, Math.min(1, y))]; if (!raf) raf = requestAnimationFrame(paint) }
const onMove = (e) => { if (e.pointerType === 'mouse') aim(e.clientX / innerWidth * 2 - 1, e.clientY / innerHeight * 2 - 1) }
const onTiltDevice = (e) => { if (e.gamma != null) aim(e.gamma / 30, (e.beta - 45) / 30) }

// ---------- Thẻ sản phẩm nghiêng theo ngón tay ----------
let held = null
function tilt(e) {
  const c = e.target.closest?.('.pc')
  if (held && held !== c) { held.style.transform = ''; held = null }
  if (!c) return
  const r = c.getBoundingClientRect(), x = (e.clientX - r.left) / r.width, y = (e.clientY - r.top) / r.height
  c.style.transform = `perspective(700px) rotateY(${(x - 0.5) * 18}deg) rotateX(${(0.5 - y) * 18}deg) translateZ(8px)`
  c.style.setProperty('--mx', (x * 100).toFixed(0) + '%'); c.style.setProperty('--my', (y * 100).toFixed(0) + '%')
  held = c
}
const untilt = () => { if (held) { held.style.transform = ''; held = null } }

// ---------- Bấm "+": ảnh sản phẩm bay xoay trong không gian rồi rơi vào giỏ ----------
const cartIcon = () => [...document.querySelectorAll('.tabbar a[href="#/hold"] .ic')].find((e) => e.offsetParent)
function onClick(e) {
  const b = e.target.closest?.('.plus')
  if (!b || calm()) return
  const img = b.closest('.pc, .art')?.querySelector('img'), to = cartIcon()
  if (!img || !to) return
  const a = img.getBoundingClientRect(), t = to.getBoundingClientRect()
  const g = img.cloneNode()
  g.className = 'bay3d'
  Object.assign(g.style, { left: a.left + 'px', top: a.top + 'px', width: a.width + 'px', height: a.height + 'px' })
  document.body.appendChild(g)
  const dx = t.left + t.width / 2 - (a.left + a.width / 2), dy = t.top + t.height / 2 - (a.top + a.height / 2)
  g.animate([
    { transform: 'perspective(600px) translate3d(0,0,0) rotateY(0) scale(1)' },
    { transform: `perspective(600px) translate3d(${dx * 0.35}px, ${Math.min(dy * 0.1, 0) - 130}px, 150px) rotateY(200deg) rotateX(18deg) scale(.75)`, offset: 0.45 },
    { transform: `perspective(600px) translate3d(${dx}px, ${dy}px, 0) rotateY(360deg) scale(.08)`, opacity: 0.5 }
  ], { duration: 880, easing: 'cubic-bezier(.4,0,.6,1)' }).onfinish = () => {
    g.remove()
    to.animate([{ transform: 'scale(1)' }, { transform: 'scale(1.3,.8) rotateX(30deg)' }, { transform: 'scale(.92,1.12)' }, { transform: 'scale(1)' }], { duration: 560, easing: 'cubic-bezier(.3,1.6,.5,1)' })
  }
}

let on = false
/** Bật / tắt hiệu ứng theo giao diện 3D */
export function fx3d(wanted) {
  if (wanted === on) return
  on = wanted
  if (wanted) {
    if (!calm()) buildSpace()
    addEventListener('pointermove', onMove, { passive: true })
    addEventListener('deviceorientation', onTiltDevice, { passive: true })
    addEventListener('pointermove', tilt, { passive: true })
    addEventListener('pointerdown', tilt, { passive: true })
    for (const ev of ['pointerup', 'pointercancel', 'scroll']) addEventListener(ev, untilt, { passive: true })
    addEventListener('click', onClick, true)
  } else {
    space?.remove(); space = null; layers = []
    removeEventListener('pointermove', onMove)
    removeEventListener('deviceorientation', onTiltDevice)
    removeEventListener('pointermove', tilt)
    removeEventListener('pointerdown', tilt)
    for (const ev of ['pointerup', 'pointercancel', 'scroll']) removeEventListener(ev, untilt)
    removeEventListener('click', onClick, true)
    untilt()
  }
}

// ---------- Vòng xoay trưng bày ----------
/** items: [{ id, name, url, price }] (nên có ảnh). Kéo ngang để quay, chạm món phía trước để mở. */
export function Ring3D({ items }) {
  const ring = useRef(null), stage = useRef(null)
  const [front, setFront] = useState(0)
  const N = items.length, W = 128, R = Math.round(W / 2 / Math.tan(Math.PI / N)) + 34
  useEffect(() => {
    let ang = 0, vel = calm() ? 0 : -0.1, drag = null, f = -1, id = 0, seen = true
    const base = calm() ? 0 : -0.1
    const io = new IntersectionObserver(([e]) => { seen = e.isIntersecting }, { threshold: 0 })
    io.observe(stage.current)
    const loop = () => {
      id = requestAnimationFrame(loop)
      if (!seen || document.hidden) return             // khuất màn hình: không vẽ, đỡ tốn pin
      if (!drag) { ang += vel; vel += (base - vel) * 0.02 }
      ring.current.style.transform = `translateZ(${-R}px) rotateX(-8deg) rotateY(${ang}deg)`
      const k = ((Math.round(-ang / (360 / N)) % N) + N) % N
      if (k !== f) { f = k; setFront(k) }
    }
    loop()
    const el = stage.current
    const down = (e) => { drag = { x: e.clientX, y: e.clientY, a: ang, t: performance.now(), moved: false, horiz: null } }
    const move = (e) => {
      if (!drag) return
      const dx = e.clientX - drag.x, dy = e.clientY - drag.y
      if (drag.horiz == null && (Math.abs(dx) > 6 || Math.abs(dy) > 6)) drag.horiz = Math.abs(dx) > Math.abs(dy)
      if (!drag.horiz) return
      drag.moved = true
      const now = performance.now(), next = drag.a + dx * 0.45
      vel = (next - ang) / Math.max(1, (now - drag.t) / 16); ang = next; drag.t = now; drag.a = ang; drag.x = e.clientX
    }
    const up = () => { if (drag && !drag.moved && drag.horiz == null) go('product/' + items[f].id); drag = null }
    el.addEventListener('pointerdown', down); el.addEventListener('pointermove', move); el.addEventListener('pointerup', up)
    el.addEventListener('pointercancel', () => { drag = null })
    return () => { cancelAnimationFrame(id); io.disconnect(); el.removeEventListener('pointerdown', down); el.removeEventListener('pointermove', move); el.removeEventListener('pointerup', up) }
  }, [N])
  const p = items[front] || items[0]
  return html`<div class="ring3d" ref=${stage}>
    <div class="r3-ring" ref=${ring}>${items.map((it, i) => html`<div key=${it.id} class="r3-slot" style=${{ transform: `rotateY(${i * 360 / N}deg) translateZ(${R}px)` }}>
      <div class="r3-pic"><img src=${it.url} alt="" loading="lazy" draggable="false" /></div>
      <div class="r3-ref"><img src=${it.url} alt="" loading="lazy" draggable="false" /></div><div class="r3-base"></div></div>`)}</div>
    <div class="r3-label"><b class="clamp2">${p.name}</b><span>${vnd(p.price)}</span></div>
  </div>`
}
