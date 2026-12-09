// Giáng sinh: chạm đâu lấp lánh đó, quả châu bay vào giỏ khi bấm "+", thẻ đếm ngược đêm Giáng sinh có hộp quà lời chúc
import { html, useState, useEffect } from './core.js'

const calm = () => matchMedia('(prefers-reduced-motion: reduce)').matches
const rnd = (a, b) => a + Math.random() * (b - a)

/** Bụi sao vàng + tuyết bung ra tại một điểm trên màn hình */
export function burst(x, y, n = 10, spread = 46) {
  if (calm()) return
  const box = document.createElement('div')
  box.className = 'lap-lanh'
  box.style.left = x + 'px'; box.style.top = y + 'px'
  for (let i = 0; i < n; i++) {
    const s = document.createElement('i'), a = (i / n) * Math.PI * 2 + rnd(-0.3, 0.3), d = rnd(spread * 0.5, spread)
    s.className = i % 3 === 2 ? 'tuyet' : 'sao'
    s.style.setProperty('--dx', Math.cos(a) * d + 'px')
    s.style.setProperty('--dy', Math.sin(a) * d - 10 + 'px')
    s.style.setProperty('--r', rnd(-160, 160) + 'deg')
    s.style.setProperty('--z', rnd(0.6, 1.25).toFixed(2))
    s.style.animationDelay = rnd(0, 60) + 'ms'
    box.appendChild(s)
  }
  document.body.appendChild(box)
  setTimeout(() => box.remove(), 1000)
}

const cartIcon = () => [...document.querySelectorAll('.tabbar a[href="#/hold"] .ic')].find((e) => e.offsetParent)

/** Quả châu đỏ bay theo đường cong từ nút "+" vào biểu tượng giỏ hàng */
function flyToCart(btn) {
  btn.animate([{ transform: 'rotate(0)' }, { transform: 'rotate(18deg)' }, { transform: 'rotate(-14deg)' }, { transform: 'rotate(8deg)' }, { transform: 'rotate(0)' }],
    { duration: 700, easing: 'ease-out' })
  const to = cartIcon()
  const a = btn.getBoundingClientRect()
  burst(a.left + a.width / 2, a.top + a.height / 2, 8, 34)
  if (!to) return
  const b = to.getBoundingClientRect()
  const x0 = a.left + a.width / 2, y0 = a.top + a.height / 2, x1 = b.left + b.width / 2, y1 = b.top + b.height / 2
  const cx = (x0 + x1) / 2 + (x1 > x0 ? -40 : 40), cy = Math.min(y0, y1) - 140
  const ball = document.createElement('div')
  ball.className = 'chau-bay'
  document.body.appendChild(ball)
  const frames = []
  for (let k = 0; k <= 12; k++) {
    const t = k / 12, u = 1 - t
    const x = u * u * x0 + 2 * u * t * cx + t * t * x1, y = u * u * y0 + 2 * u * t * cy + t * t * y1
    frames.push({ transform: `translate(${x - 12}px, ${y - 12}px) scale(${1 + Math.sin(t * Math.PI) * 0.35 - t * 0.45}) rotate(${t * 540}deg)`, opacity: t > 0.92 ? 0.4 : 1 })
  }
  ball.animate(frames, { duration: 820, easing: 'cubic-bezier(.45,.05,.55,1)' }).onfinish = () => {
    ball.remove()
    to.animate([{ transform: 'scale(1)' }, { transform: 'scale(1.32) rotate(-8deg)' }, { transform: 'scale(.92) rotate(5deg)' }, { transform: 'scale(1)' }], { duration: 520, easing: 'ease-out' })
    burst(x1, y1, 12, 40)
  }
}

let on = false, lastTap = 0
function onDown(e) {
  if (e.pointerType === 'mouse' && e.button !== 0) return
  const now = performance.now()
  if (now - lastTap < 110 || e.target.closest?.('input, textarea, .plus')) return
  lastTap = now
  burst(e.clientX, e.clientY, 9, 40)
}
function onClick(e) {
  const b = e.target.closest?.('.plus')
  if (b && !calm()) flyToCart(b)
}
/** Bật / tắt hiệu ứng chạm theo giao diện Giáng sinh */
export function noelFx(want) {
  if (want === on) return
  on = want
  const f = want ? addEventListener : removeEventListener
  f('pointerdown', onDown, { passive: true })
  f('click', onClick, true)
}

// ---------- Thẻ đếm ngược ----------
const WISHES = [
  'Chúc bạn một mùa Giáng sinh rạng rỡ như làn da vừa đắp mặt nạ!',
  'Giáng sinh này, nụ cười của bạn là món mỹ phẩm đẹp nhất.',
  'Ông già Noel nhắn: mùa đông vẫn nhớ thoa kem chống nắng nhé!',
  'Chúc bạn nhận thật nhiều quà, thật nhiều yêu thương.',
  'Mong bạn luôn xinh đẹp, ấm áp và bình an.',
  'Tuyết rơi nhẹ, chúc bạn mọi điều ngọt ngào như kẹo gậy.',
  'Chúc bạn đêm Giáng sinh an lành bên người thương.',
  'Năm mới da khỏe, lòng vui, ví lúc nào cũng đầy.',
  'Chúc bạn tỏa sáng lung linh như cây thông đêm Noel.',
  'Một chút son đỏ, một chút yêu thương: Giáng sinh thật vui nhé!'
]
const pad = (n) => String(n).padStart(2, '0')

/** Mốc đang đếm: đêm Giáng sinh 24/12 19:00, qua Giáng sinh thì đếm tới năm mới */
function target(now) {
  const y = now.getFullYear()
  const eve = new Date(y, 11, 24, 19), xmasEnd = new Date(y, 11, 26)
  if (now < eve) return { at: eve, title: 'Đếm ngược đêm Giáng sinh', sub: 'Tối 24/12' }
  if (now < xmasEnd) return { at: null, title: 'Giáng sinh an lành!', sub: 'Merry Christmas từ Loan Phương' }
  return { at: new Date(y + 1, 0, 1), title: 'Đếm ngược năm mới ' + (y + 1), sub: 'Còn ít ngày nữa thôi' }
}

export function NoelCard() {
  const [now, setNow] = useState(() => new Date())
  const [wish, setWish] = useState(null)
  const [open, setOpen] = useState(0)
  useEffect(() => { const t = setInterval(() => setNow(new Date()), 1000); return () => clearInterval(t) }, [])
  const t = target(now)
  const left = t.at ? Math.max(0, t.at - now) : 0
  const parts = [[Math.floor(left / 864e5), 'Ngày'], [Math.floor(left / 36e5) % 24, 'Giờ'], [Math.floor(left / 6e4) % 60, 'Phút'], [Math.floor(left / 1e3) % 60, 'Giây']]
  const openGift = (e) => {
    const r = e.currentTarget.getBoundingClientRect()
    burst(r.left + r.width / 2, r.top + r.height * 0.35, 16, 70)
    let w
    do w = WISHES[Math.random() * WISHES.length | 0]; while (w === wish && WISHES.length > 1)
    setWish(w); setOpen((n) => n + 1)
  }
  return html`<section class="noel-card" aria-label=${t.title}>
    <div class="nc-main">
      <div class="nc-t">${t.title}</div>
      <div class="nc-s">${t.sub}</div>
      ${t.at ? html`<div class="nc-clock">${parts.map(([v, l]) => html`<div class="nc-d"><b key=${l + v}>${l === 'Ngày' ? v : pad(v)}</b><span>${l}</span></div>`)}</div>`
        : html`<div class="nc-merry">🎄 Chúc bạn và gia đình một mùa lễ thật ấm áp</div>`}
      <a class="nc-go" href="#/offers">Xem ưu đãi Noel<span aria-hidden="true">›</span></a>
    </div>
    <button type="button" class=${'qua' + (open ? ' mo' : '')} key=${'q' + open} onClick=${openGift} aria-label="Mở hộp quà nhận lời chúc">
      <span class="qua-nap"><i></i></span><span class="qua-than"></span><span class="qua-no"></span>
    </button>
    ${wish && html`<div class="nc-wish" key=${wish} role="status">${wish}</div>`}
    ${!wish && html`<div class="nc-hint" aria-hidden="true">Chạm hộp quà ›</div>`}
  </section>`
}
