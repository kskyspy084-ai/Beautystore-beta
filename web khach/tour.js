// Hướng dẫn làm quen (coach marks): lần đầu mở trang chủ sẽ làm nổi từng nút kèm lời giải thích, bấm "Tiếp" để qua nút khác.
// Xem lại bất cứ lúc nào ở Thành viên › "Xem hướng dẫn sử dụng".
import { html, useState, useEffect, useRef, Icon, go } from './core.js'

const DONE = 'lp-tour-done-v1'
export const tourDone = () => { try { return localStorage.getItem(DONE) === '1' } catch { return true } }
const markDone = () => { try { localStorage.setItem(DONE, '1') } catch { /* bỏ qua */ } }
/** Xem lại hướng dẫn: xoá cờ đã xem (để lần sau tự chạy lại) */
export const resetTour = () => { try { localStorage.removeItem(DONE) } catch { /* bỏ qua */ } }

// Người dùng bấm nút "?": mở hướng dẫn ngay (dù đã xem rồi). Nếu đang ở trang khác thì về trang chủ rồi chạy.
let yeuCau = false
export function startTour() {
  yeuCau = true
  const r = (location.hash || '').replace(/^#\/?/, '')
  if (r && r !== 'home') go('home')
  else window.dispatchEvent(new Event('lp-tour'))
}
/** Nút "?" xem hướng dẫn, đặt cạnh nút Hỏi shop */
export function HelpBtn() {
  return html`<button class="iconbtn help-link" aria-label="Xem hướng dẫn sử dụng" title="Xem hướng dẫn" onClick=${startTour}><${Icon} n="help" /></button>`
}

// Các bước trên TRANG CHỦ. sel: nút cần làm nổi; noi: đặt bảng chữ phía trên/dưới nút.
const BUOC = [
  { sel: '.home-search', icon: 'search', title: 'Tìm sản phẩm', text: 'Gõ tên son, kem chống nắng, thương hiệu… để tìm nhanh thứ bạn cần.', noi: 'duoi' },
  { sel: '.home-top .chat-link', icon: 'chat', title: 'Hỏi shop', text: 'Nhắn tin trực tiếp với shop để được tư vấn, hỏi giá hay nhờ giữ hàng.', noi: 'duoi' },
  { sel: '.lux-card', icon: 'gift', title: 'Thẻ thành viên', text: 'Đăng nhập để tích điểm mỗi lần mua, đổi quà và nhận ưu đãi riêng.', noi: 'duoi' },
  { sel: '.pc .plus', icon: 'bag', title: 'Thêm vào giỏ', text: 'Bấm dấu + ở góc ảnh để thêm nhanh sản phẩm vào giỏ giữ hàng.', noi: 'tren' },
  { sel: '.tabbar a:nth-child(2)', icon: 'grid', title: 'Sản phẩm', text: 'Xem toàn bộ sản phẩm, lọc theo danh mục và thương hiệu.', noi: 'tren' },
  { sel: '.tabbar a:nth-child(3)', icon: 'tag', title: 'Ưu đãi', text: 'Các chương trình giảm giá và flash sale đang diễn ra.', noi: 'tren' },
  { sel: '.tabbar a:nth-child(4)', icon: 'bag', title: 'Giỏ hàng', text: 'Sản phẩm bạn chọn giữ nằm ở đây; gửi đơn giữ hàng cho shop chỉ với vài chạm.', noi: 'tren' },
  { sel: '.tabbar a:nth-child(5)', icon: 'person', title: 'Thành viên', text: 'Điểm thưởng, quà của bạn, lịch sử mua hàng — và xem lại hướng dẫn này.', noi: 'tren' }
]

const PAD = 7
const timeout = (ms) => new Promise((r) => setTimeout(r, ms))

/** Hướng dẫn trang chủ. auto=true: tự chạy lần đầu (nếu là điện thoại và chưa xem). */
export function HomeTour({ auto }) {
  const [buoc, setBuoc] = useState(null)         // chỉ số bước đang xem; null = tắt
  const [o, setO] = useState(null)               // vị trí lỗ sáng + bảng chữ
  const steps = useRef([])
  const ketThuc = (xong) => { setBuoc(null); if (xong) markDone() }

  // Mở: lọc các bước có nút thật trên màn hình rồi bắt đầu từ bước 0
  async function moHuongDan() {
    steps.current = BUOC.filter((b) => document.querySelector(b.sel))
    if (!steps.current.length) return
    setBuoc(0)
  }

  // Tự chạy lần đầu (điện thoại): chờ nội dung và ảnh ổn định, tránh lúc đang có màn hình chào/cửa sổ khác
  useEffect(() => {
    let huy = false
    ;(async () => {
      const buoc1 = yeuCau; yeuCau = false      // bấm nút "?" lúc đang ở trang khác: về trang chủ rồi chạy ngay
      if (!buoc1) { if (!auto || tourDone() || window.innerWidth >= 900) return }
      for (let i = 0; i < 30 && !huy; i++) {
        if (!buoc1 && document.querySelector('.welcome, .overlay')) return   // đang có màn hình chào / cửa sổ: để lần sau
        if (document.querySelector('.home-search') && document.querySelector('.tabbar a')) break
        await timeout(150)
      }
      await timeout(buoc1 ? 150 : 500)
      if (!huy) moHuongDan()
    })()
    return () => { huy = true }
  }, [auto])

  // Bấm nút "?" khi đang ở trang chủ: mở ngay
  useEffect(() => {
    const mo = () => { yeuCau = false; moHuongDan() }
    window.addEventListener('lp-tour', mo)
    return () => window.removeEventListener('lp-tour', mo)
  }, [])

  // Đo vị trí nút của bước hiện tại (cuộn vào tầm nhìn trước), và đo lại khi xoay máy / cuộn
  useEffect(() => {
    if (buoc == null) return
    const b = steps.current[buoc]
    let huy = false
    const el = document.querySelector(b.sel)
    if (!el) { setBuoc((x) => (x + 1 < steps.current.length ? x + 1 : (markDone(), null))); return }
    const do2 = () => {
      const r = el.getBoundingClientRect()
      const vw = window.innerWidth, vh = window.innerHeight
      const hole = { left: r.left - PAD, top: r.top - PAD, w: r.width + PAD * 2, h: r.height + PAD * 2 }
      const tipW = Math.min(300, vw - 24)
      let left = r.left + r.width / 2 - tipW / 2
      left = Math.max(12, Math.min(left, vw - 12 - tipW))
      const tip = b.noi === 'tren'
        ? { left, bottom: vh - (r.top - PAD) + 12, w: tipW }
        : { left, top: r.bottom + PAD + 12, w: tipW }
      setO({ hole, tip })
    }
    const start = async () => {
      el.scrollIntoView({ block: 'center', behavior: 'smooth' })
      await timeout(260); if (!huy) do2()
    }
    start()
    const lai = () => do2()
    window.addEventListener('resize', lai); window.addEventListener('scroll', lai, true)
    return () => { huy = true; window.removeEventListener('resize', lai); window.removeEventListener('scroll', lai, true) }
  }, [buoc])

  // Khách không bấm "Tiếp": 5 giây tự chuyển bước sau; hết bước thì thoát hướng dẫn
  useEffect(() => {
    if (buoc == null) return
    const cuoi = buoc >= steps.current.length - 1
    const t = setTimeout(() => (cuoi ? ketThuc(true) : setBuoc((x) => x + 1)), 5000)
    return () => clearTimeout(t)
  }, [buoc])

  if (buoc == null || !o) return null
  const b = steps.current[buoc]
  const cuoi = buoc >= steps.current.length - 1
  const tipStyle = `left:${o.tip.left}px;width:${o.tip.w}px;` + (o.tip.top != null ? `top:${o.tip.top}px` : `bottom:${o.tip.bottom}px`)
  return html`
    <div class="tour-mask" onClick=${() => ketThuc(true)}></div>
    <div class="tour-hole" style=${`left:${o.hole.left}px;top:${o.hole.top}px;width:${o.hole.w}px;height:${o.hole.h}px`}></div>
    <div class="tour-tip" style=${tipStyle} onClick=${(e) => e.stopPropagation()}>
      <div class="tour-prog"><span key=${buoc}></span></div>
      <div class="tour-top"><span class="tour-ic"><${Icon} n=${b.icon} /></span><b>${b.title}</b></div>
      <div class="tour-text">${b.text}</div>
      <div class="tour-foot">
        <div class="tour-dots">${steps.current.map((_, i) => html`<span class=${'tour-dot' + (i === buoc ? ' on' : '')}></span>`)}</div>
        <div class="tour-btns">
          ${!cuoi && html`<button class="tour-skip" onClick=${() => ketThuc(true)}>Bỏ qua</button>`}
          <button class="tour-next" onClick=${() => (cuoi ? ketThuc(true) : setBuoc(buoc + 1))}>${cuoi ? 'Xong' : 'Tiếp'}</button>
        </div>
      </div>
    </div>`
}
