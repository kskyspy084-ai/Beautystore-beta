// Shop 3D: giao diện chính của web khách. Khách đi dạo trong cửa hàng 3D, cầm món lên xem, bỏ vào giỏ.
// Mỗi trang của web (sản phẩm, ưu đãi, giỏ hàng, thành viên, hỏi shop...) là một màn hình đặt ở đúng góc trong shop:
// chọn trang là shop đưa khách đi tới màn hình đó. Màn hình chạy chính web khách ở chế độ màn hình (index.html?man=1).
import { SUPABASE_URL as U, SUPABASE_ANON_KEY as K } from './config.js'
document.getElementById('app').outerHTML = `<div id="view"><div id="cam"><div id="world"></div></div></div>
<div class="vien-toi"></div>
<div class="dau">
  <img id="dau-logo" src="logo-nho.png" alt="">
  <div class="ten">Mỹ Phẩm Loan Phương<small>Cửa hàng 3D</small></div>
  <button class="nut-tron" id="nut-den" aria-label="Bật tắt đèn tối" style="margin-left:auto"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z"/></svg></button>
  <button class="nut-tron" id="nut-tim" aria-label="Tìm món hàng"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg></button>
  <div id="map" style="margin-left:0"><span id="toi"></span></div>
</div>
<div class="mo-nen" id="nen"></div>
<div class="bang" id="b-tim"><header><b>Tìm món trong shop</b><button class="x" data-dong>✕</button></header>
  <input id="o-tim" placeholder="Tên, hãng... vd: son, cocoon, kem chống nắng" autocomplete="off" enterkeyhint="search">
  <div class="ds" id="kq-tim"><div class="trong">Gõ tên món, shop sẽ dẫn bạn tới đúng kệ</div></div></div>
<div class="goi-y" id="goiy"><b>Mời bạn vào shop</b>Vuốt lên để bước tới · Vuốt ngang để nhìn quanh<br>Chạm vào món hàng để xem</div>
<div class="chan"><div class="di-toi" id="ditoi"></div></div>
<div class="the" id="the">
  <button class="dong" aria-label="Đóng" data-dong>✕</button>
  <img id="t-img" alt="">
  <div><div class="hang" id="t-hang"></div><h3 id="t-ten"></h3><div class="gia" id="t-gia"></div></div>
  <div class="cung" id="t-cung" hidden><div></div><nav></nav></div>
  <div class="nut"><a class="phu" id="t-link" target="_blank" rel="noopener">Xem chi tiết</a><button class="chinh" id="them-gio">Thêm vào giỏ</button></div>
</div>
<div id="toast"></div>
<div id="tour-cap"><small id="tc-so"></small><b id="tc-ten"></b><span id="tc-mo"></span><button id="tc-dung">Dừng</button></div>
<button class="nut-tron nut-chat" id="nut-chat" aria-label="Hỏi shop"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12a8 8 0 0 1-11.6 7.1L4 20l1.1-4.6A8 8 0 1 1 21 12z"/></svg><em id="chat-so"></em></button>
<nav class="thanh" id="thanh" aria-label="Các trang của shop"></nav>
`
document.getElementById('toasts')?.remove()
// mạng điện thoại hay chập chờn: hỏng thì thử lại 2 lần (cách 0,8s, 1,6s), tránh kệ trống
const get = (path, lan = 0) => fetch(`${U}/rest/v1/${path}`, { headers: { apikey: K, Authorization: 'Bearer ' + K } })
  .then((r) => { if (!r.ok && r.status >= 500) throw new Error(r.status); return r.json() })
  .catch((e) => { if (lan >= 2) throw e; return new Promise((x) => setTimeout(x, 800 * (lan + 1))).then(() => get(path, lan + 1)) })
const vnd = (n) => Number(n || 0).toLocaleString('vi-VN') + 'đ'
const $ = (id) => document.getElementById(id)
const world = $('world'), cam = $('cam'), view = $('view')

// ---------- kích thước tiệm (px, y hướng xuống; mắt ở y=0) ----------
const W = 700, D = 3000, SAN = 260, TRAN = -360, BAN = { x: 0, z: -2200, r: 190 }
const BAYS = [-520, -1180, -1840, -2500]
const KHU = [ // trái: 4 khu, phải: 4 khu (id nhóm danh mục thật)
  { id: 4, ten: 'Trang điểm' }, { id: 8, ten: 'Làm sạch' }, { id: 12, ten: 'Dưỡng da' }, { id: 20, ten: 'Nước hoa & xịt thơm' },
  { id: 21, ten: 'Cơ thể & tóc' }, { id: 24, ten: 'Phụ kiện & set' }, { id: 27, ten: 'Thực phẩm & TPCN' }, { id: 3, ten: 'Gia dụng' }]
KHU.forEach((k, i) => { k.ben = i < 4 ? -1 : 1; k.z = BAYS[i % 4] })

// Mặt có chữ (món hàng, biển, nút) vẽ to gấp đôi rồi thu nửa: trình duyệt vẽ mặt 3D ở độ phân giải thấp rồi phóng lên nên chữ mờ;
// vẽ gấp đôi thì chữ, giá, ảnh sắc nét (lớp x2 trong shop3d.css là kích thước gấp đôi)
const KHUAT = new Set()   // vật đặt thẳng trong tiệm: chế độ nhẹ ẩn khi nằm ngoài tầm nhìn (xem anNgoaiTam)
// Điện thoại/máy tính bảng (màn cảm ứng): chế độ nhẹ. Màn hình vốn nét gấp 2-3 nên thẻ hàng không cần vẽ gấp đôi;
// bỏ tia sáng/vũng sáng trong suốt chồng lớp và bóng mờ (chip đồ hoạ điện thoại phải vẽ đè nhiều lớp mỗi khung hình)
const NHE = matchMedia('(pointer: coarse)').matches || /[?&]nhe\b/.test(location.search)
if (NHE) document.body.classList.add('nhe')
// ?fps: bộ đếm khung hình ở góc màn hình, để đo độ mượt trên điện thoại thật
if (/[?&]fps\b/.test(location.search)) {
  const o = document.createElement('div')
  o.style.cssText = 'position:fixed;left:8px;top:72px;z-index:99;background:rgba(0,0,0,.72);color:#7CFC7C;font:600 13px/1.45 monospace;padding:5px 9px;border-radius:8px;pointer-events:none;white-space:pre'
  document.body.appendChild(o)
  let n = 0, kh = 0, t0 = performance.now(), tr = t0
  const dem = (t) => {
    n++; if (t - tr > 50) kh++; tr = t
    if (t - t0 >= 1000) {
      const anh = [...document.querySelectorAll('#world img')], nho = anh.filter((i) => i.src.startsWith('blob:')).length
      o.textContent = `${Math.round(n * 1000 / (t - t0))} khung/giây\n${kh} lần khựng\nảnh nhỏ ${nho}/${anh.length}\n${NHE ? 'chế độ nhẹ' : 'chế độ thường'} · dpr ${+devicePixelRatio.toFixed(2)}`
      n = 0; kh = 0; t0 = t
    }
    requestAnimationFrame(dem)
  }
  requestAnimationFrame(dem)
}
const X2 = NHE ? /^(dau-tuong|chu-ban)\b/ : /^(sp|hieu|bien-ke|bien-treo|bien-may|nut-them|dau-tuong|chu-ban)\b/
function dat(el, x, y, z, ry = 0, rx = 0, extra = '') {
  if (el.classList.contains('x2')) extra += ' scale(.5)'
  if (NHE && el.parentElement === world) { el.vt = [x, z]; KHUAT.add(el) }
  el.style.transform = `translate3d(${x}px,${y}px,${z}px) rotateY(${ry}deg) rotateX(${rx}deg) ${extra} translate(-50%,-50%)`
  return el
}
function tao(cls, html = '', cha = world) { const e = document.createElement('div'); e.className = 'o ' + cls + (X2.test(cls) ? ' x2' : ''); e.innerHTML = html; cha.appendChild(e); return e }

// ---------- dựng phòng ----------
const O = 250  // chia sàn/trần/tường thành ô 250px: mặt quá lớn cắt ngang sau mắt sẽ bị trình duyệt bỏ cả mặt
for (let z = -O / 2; z > -D; z -= O) {
  const i = Math.round(-z / O - 0.5)
  dat(tao('san' + (i % 3 === 1 ? ' den' : '')), 0, SAN, z, 0, 90)
  dat(tao('tran' + (i % 3 === 1 ? ' den' : '')), 0, TRAN, z, 0, -90)
  // chế độ nhẹ: thảm giữa và khay trần là tấm một màu riêng nằm sát sàn/trần (tấm dưới màu chỉ vàng rộng hơn 4px làm viền),
  // để mọi mặt lớn đều đặc một màu, không tốn bộ nhớ đồ hoạ (xem shop3d.css, "chế độ nhẹ")
  if (NHE) for (const [cls, y, rx] of [['tham chi', SAN - 0.5, 90], ['tham', SAN - 1, 90], ['khay chi', TRAN + 0.5, -90], ['khay', TRAN + 1, -90]])
    dat(tao('soc ' + cls + (i % 3 === 1 ? ' den' : '')), 0, y, z, 0, rx)
  dat(tao('tuong doc'), -W, (SAN + TRAN) / 2, z, 90)
  dat(tao('tuong doc'), W, (SAN + TRAN) / 2, z, -90)
  // chế độ nhẹ: chân tường là hai tấm một màu sát tường (tấm màu chỉ vàng cao hơn 3px lót dưới), mặt tường còn lại đặc một màu
  if (NHE) for (const ben of [-1, 1]) for (const [cls, lui, y] of [['chan-tuong', 0.5, SAN - 22], ['chan-tuong trong', 1, SAN - 20.5]])
    dat(tao(cls), ben * (W - lui), y, z, -ben * 90)
}
for (let z = O / 2; z < 900; z += O) for (const x of [-900, -300, 300, 900]) dat(tao('via-he'), x, SAN, z, 0, 90)
dat(tao('tuong-cuoi'), 0, (SAN + TRAN) / 2, -D)
dat(tao('dau-tuong', `<img src="logo.webp" alt=""><div><div class="neon">Loan Phương</div><div class="neon nho">MỸ PHẨM CHÍNH HÃNG</div></div>`), 0, -274, -D + 2)
// mặt tiền rộng hơn tiệm, chừa cửa 380px
const mt = (w, h, x, y) => { const e = tao('mat-tien hai-mat'); e.style.width = w + 'px'; e.style.height = h + 'px'; dat(e, x, y, 0) }
mt(1110, 860, -745, -170); mt(1110, 860, 745, -170); mt(380, 430, 0, -385)
dat(tao('bien', `<img src="logo.webp" alt=""><div class="neon">MỸ PHẨM LOAN PHƯƠNG</div>`), 0, -390, 6)
dat(tao('bien-trong', 'Cảm ơn quý khách ♥'), 0, -260, -4, 180)
const cuaT = tao('cua t hai-mat'), cuaP = tao('cua p hai-mat')
const datCua = (mo) => { dat(cuaT, mo ? -285 : -95, 45, 2); dat(cuaP, mo ? 285 : 95, 45, 2) }
datCua(false)

// kệ hai bên
function dungKe(k) {
  const x0 = k.ben * W, huong = -k.ben * 90, vao = -k.ben // vào trong tiệm theo trục x
  dat(tao('lung-ke'), x0 + vao * 2, -40, k.z, huong)
  // chế độ nhẹ: khung lưng kệ (viền, chỉ vàng, lòng kệ) là ba tấm một màu chồng nhau thay cho bóng đổ trong
  if (NHE) { dat(tao('lung-chi'), x0 + vao * 2.3, -40, k.z, huong); dat(tao('lung-trong'), x0 + vao * 2.6, -40, k.z, huong) }
  dat(tao('bien-ke', k.ten), x0 + vao * 3, -330, k.z, huong)
  for (const y of [-150, -10]) { dat(tao('tam-ke'), x0 + vao * 32, y, k.z, huong, 90); dat(tao('mep-ke'), x0 + vao * 64, y + 7, k.z, huong) }
  dat(tao('tam-ke'), x0 + vao * 32, 130, k.z, huong, 90)
  dat(tao('tu-duoi'), x0 + vao * 64, 195, k.z, huong)
  if (NHE) dat(tao('tu-chi'), x0 + vao * 64.5, 131.5, k.z, huong)   // chỉ vàng trên nóc tủ: tấm riêng, tủ đặc một màu
  k.cho = []  // 15 chỗ để hàng: 3 tầng x 5
  for (const y of [-150, -10, 130]) for (let i = 0; i < 5; i++) {
    const dz = (i - 2) * 112 * (k.ben < 0 ? -1 : 1)
    k.cho.push([x0 + vao * 34, y - 58, k.z + dz, huong])
  }
}
KHU.forEach(dungKe)

// bàn Thương hiệu: thẻ các hãng xoay vòng quanh mép bàn
dat(tao('mat-ban'), BAN.x, 110, BAN.z, 0, 90)
for (let k = 0; k < 24; k++) { const a = k * 15, r = BAN.r * Math.cos(Math.PI / 24) - 1
  dat(tao('chan-ban'), BAN.x + Math.sin(a * Math.PI / 180) * r, 185, BAN.z + Math.cos(a * Math.PI / 180) * r, a) }
const mam = tao('mam'); mam.style.transform = `translate3d(${BAN.x}px,110px,${BAN.z}px)`
const mamQuay = tao('mam-quay', '', mam)
for (const ry of [0, 180]) dat(tao('bien-treo', '<div class="neon">THƯƠNG HIỆU</div>'), BAN.x, -210, BAN.z, ry)
for (const dx of [-110, 110]) dat(tao('day-treo hai-mat'), BAN.x + dx, -305, BAN.z)
// chữ "MỸ PHẨM LOAN PHƯƠNG" phát sáng uốn theo chân bàn tròn (mỗi chữ cái một mặt, xếp theo cung), hai phía trước/sau
// đặt ngoài cả mép 24 mặt chân bàn (bán kính BAN.r): chữ cắt xuyên mặt bàn thì điện thoại xếp lớp sai, mất chữ
{ const rr = BAN.r + 2
  const rong = (ch) => 1.9 * (ch === ' ' ? 9 : /[MWƯ]/.test(ch) ? 21 : /[ĐNHGOƠ]/.test(ch) ? 18 : 15)   // bề ngang mỗi chữ (đơn vị shop)
  for (const giua of [0, 180]) for (const [dong, y] of [['MỸ PHẨM', 150], ['LOAN PHƯƠNG', 220]]) {
    let s = -[...dong].reduce((t, ch) => t + rong(ch), 0) / 2
    for (const ch of dong) {
      const w = rong(ch), a = giua + (s + w / 2) / rr * 180 / Math.PI, r = a * Math.PI / 180; s += w
      if (ch === ' ') continue
      dat(tao('chu-ban', ch), BAN.x + Math.sin(r) * rr, y, BAN.z + Math.cos(r) * rr, a)
    }
  }
}

// kệ "Hàng mới về" ốp vào mặt trong tường trước, bên trái cửa (không chắn lối đi, hàng xếp tầng không che nhau)
const MOI = { x: -445, w: 480 }
const keMoi = (cls, x, y, z, rx = 0) => { const e = dat(tao(cls), x, y, z, 180, rx); e.style.width = MOI.w * (e.classList.contains('x2') ? 2 : 1) + 'px'; return e }
keMoi('lung-ke', MOI.x, -40, -2)
if (NHE) { keMoi('lung-chi', MOI.x, -40, -2.3).style.width = MOI.w - 20 + 'px'; keMoi('lung-trong', MOI.x, -40, -2.6).style.width = MOI.w - 22 + 'px' }
keMoi('bien-ke', MOI.x, -330, -3).textContent = 'Hàng mới về'
for (const y of [-150, -10]) { keMoi('tam-ke', MOI.x, y, -32, 90); keMoi('mep-ke', MOI.x, y + 7, -64) }
keMoi('tam-ke', MOI.x, 130, -32, 90); keMoi('tu-duoi', MOI.x, 195, -64)
if (NHE) keMoi('tu-chi', MOI.x, 131.5, -64.5)
const CHO_MOI = []
for (const y of [-150, -10, 130]) for (let i = 0; i < 4; i++) CHO_MOI.push([MOI.x - (i - 1.5) * 112, y - 58, -34, 180])
const DUNG_MOI = { x: MOI.x, z: -560, yaw: 180 }

// quầy thu ngân góc cuối bên trái
const QUAY = { x: -400, z: -2870, w: 420, d: 120 }
const quayMat = dat(tao('quay-mat cham', '<span>THU NGÂN</span>'), QUAY.x, 180, QUAY.z + QUAY.d / 2)
quayMat.dataset.xz = QUAY.x + ',' + (QUAY.z + QUAY.d / 2); quayMat.dataset.act = 'khu:hold'
dat(tao('quay-tren'), QUAY.x, 100, QUAY.z, 0, 90)
dat(tao('quay-ben'), QUAY.x - QUAY.w / 2, 180, QUAY.z, -90); dat(tao('quay-ben'), QUAY.x + QUAY.w / 2, 180, QUAY.z, 90)
dat(tao('may-tinh', '<i></i>'), QUAY.x + 110, 55, QUAY.z - 20)

// quầy thành viên góc cuối bên phải (đối xứng quầy thu ngân)
const QUAY2 = { x: 400, z: -2870, w: 420, d: 120 }
const quayMat2 = dat(tao('quay-mat cham', '<span>THÀNH VIÊN</span>'), QUAY2.x, 180, QUAY2.z + QUAY2.d / 2)
quayMat2.dataset.xz = QUAY2.x + ',' + (QUAY2.z + QUAY2.d / 2); quayMat2.dataset.act = 'khu:member'
dat(tao('quay-tren'), QUAY2.x, 100, QUAY2.z, 0, 90)
dat(tao('quay-ben'), QUAY2.x - QUAY2.w / 2, 180, QUAY2.z, -90); dat(tao('quay-ben'), QUAY2.x + QUAY2.w / 2, 180, QUAY2.z, 90)
dat(tao('may-tinh', '<i></i>'), QUAY2.x - 110, 55, QUAY2.z - 20)
// bảng tin: bảng LED treo trần giữa lối đi, chữ ưu đãi/tin mới chạy ngang; chạm vào mở trang Bảng tin ngay trước mặt
const TIN = { x: 0, y: -300, z: -1000 }
const bangTin = dat(tao('bang-tin cham', `<div class="bt-nhan"><img src="logo-nho.png" alt=""><b>BẢNG TIN</b></div>
  <div class="bt-chay"><div class="bt-dai" id="bt-dai"></div></div><div class="bt-mo">Chạm xem ›</div>`), TIN.x, TIN.y, TIN.z, 0, 0, 'scale(.36)')
bangTin.dataset.act = 'khu:tin'; bangTin.dataset.xz = TIN.x + ',' + TIN.z
for (const dx of [-190, 190]) { const d = dat(tao('day-treo hai-mat'), TIN.x + dx, (TRAN + TIN.y - 45) / 2, TIN.z); d.style.height = (TIN.y - 45 - TRAN) + 'px' }
{ // mặt sau: tấm tối có logo (đi ngược lại vẫn thấy bảng)
  const sau = dat(tao('bang-tin-sau', '<img src="logo.webp" alt="">'), TIN.x, TIN.y, TIN.z - 3, 180, 0, 'scale(.36)') }
async function napBangTin() {
  const [km, gg, tin] = await Promise.all([
    get('v_promotions?select=*&limit=8').catch(() => []),
    get('v_deals?select=name,percent_off&order=percent_off.desc&limit=8').catch(() => []),
    get('v_posts?select=title&order=created_at.desc&limit=5').catch(() => [])])
  const dong = []
  for (const p of Array.isArray(km) ? km : []) { const t = p.name || p.title; if (t) dong.push(['km', t]) }
  for (const d of Array.isArray(gg) ? gg : []) if (d.name) dong.push(['gg', (d.percent_off ? `Giảm ${Math.round(d.percent_off)}% · ` : '') + d.name])
  for (const t of Array.isArray(tin) ? tin : []) if (t.title) dong.push(['tin', t.title])
  dong.push(['qua', 'Điểm danh mỗi ngày nhận điểm thưởng'], ['gio', 'Giữ hàng online, ghé shop lấy'], ['tin', 'Chạm vào bảng để xem tin mới và ưu đãi'])
  const esc = (t) => String(t).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c])
  const mot = dong.map(([k, t]) => `<span class="bt-${k}">${esc(t)}</span>`).join('<i>✦</i>') + '<i>✦</i>'
  const dai = $('bt-dai'); dai.innerHTML = mot + mot     // hai lượt nối nhau để chạy vòng liền mạch
  dai.style.animationDuration = Math.max(18, dai.scrollWidth / 2 / 90) + 's'
}
napBangTin()


// đèn thả pha lê giữa lối đi: dây vàng + quả cầu sáng (hai tấm chéo nhau để nhìn hướng nào cũng tròn)
// treo hai bên lối đi (không che bảng tin và biển Bán chạy giữa lối)
for (const z of [-620, -1600]) for (const x of [-300, 300]) {
  const d = dat(tao('day-treo hai-mat le-thuong'), x, (TRAN - 225) / 2, z); d.style.height = (-225 - TRAN) + 'px'
  for (const ry of [0, 90]) { dat(tao('den-chum hai-mat le-thuong', '<i></i>'), x, -190, z, ry) }
}
// ---------- trang trí lễ: dựng sẵn, CSS chỉ hiện theo giao diện đang chọn (.le-noel: Giáng sinh, .le-tet: Tết, .le-thuong: ngày thường) ----------
// Giáng sinh: chùm quả châu thật treo dọc hai mép khay trần, cành thông phủ tuyết ở hai góc bảng tin.
// Mỗi chùm (3 dây, 3 quả) là MỘT tấm phẳng luôn quay mặt về người xem (xem ve()). Trước đây mỗi quả là tấm riêng
// (lúc đầu còn là hai tấm cắt chéo): trình duyệt xếp sai trước/sau giữa các tấm sát nhau, quả này cắt khuyết quả kia.
// Gộp vào một tấm thì quả nào đè quả nào là thứ tự vẽ cố định trong tấm.
const CHAU = []
for (const z of [-380, -880, -1380, -1880, -2380]) for (const x of [-345, 345]) {
  const qua = [[-24, 46], [0, 96], [24, 66]].map(([dx, dai], i) => [dx, dai + (z / 20 % 2 ? 0 : i * 6)])
  const H = Math.max(...qua.map(([, d]) => d)) + 60
  const day = qua.map(([dx, d]) => `<b style="left:${49 + dx}px;height:${d}px"></b>`).join('')
  const anh = [0, 2, 1].map((i) => `<img src="noel-cau.webp" alt="" style="left:${30 + qua[i][0]}px;top:${qua[i][1]}px">`).join('')   // quả dây dài nhất vẽ sau cùng (nằm trước)
  const e = tao('chum-noel le-noel hai-mat', day + anh); e.style.height = H + 'px'
  e.p = [x, TRAN + H / 2, z]; dat(e, ...e.p); CHAU.push(e)
}
dat(tao('goc-noel le-noel', '<img src="noel-goc.webp" alt="">'), TIN.x - 196, TIN.y - 30, TIN.z + 2, 0, 0, 'scale(.38)')
dat(tao('goc-noel le-noel', '<img src="noel-goc-phai.webp" alt="">'), TIN.x + 196, TIN.y - 26, TIN.z + 2, 0, 0, 'scale(.62)')
// Tết: đèn lồng đỏ treo hai bên lối đi (thay đèn pha lê)
for (const z of [-380, -880, -1380, -1880, -2380]) for (const x of [-300, 300]) {
  const y = -215 + (z / 20 % 2 ? 0 : 18)
  const d = dat(tao('day-treo le-tet hai-mat'), x, (TRAN + y - 60) / 2, z); d.style.height = (y - 60 - TRAN) + 'px'
  for (const ry of [0, 90]) dat(tao('long-den le-tet hai-mat', '<i class="nap"></i><b></b><i class="nap duoi"></i><i class="tua"></i>'), x, y, z, ry)
}
// ---------- tuyết / hoa mai rơi thật ----------
// Giáng sinh: tuyết, Tết: cánh mai. Từng hạt có vị trí thật trong tiệm, rơi chậm và lả theo gió; vẽ lên một canvas phủ màn hình,
// chiếu đúng theo máy quay (cùng phép chiếu với CSS: perspective P, tâm màn hình). Hạt chạm mặt nào thì nằm lại đúng chỗ đó:
// được vẽ vào "tấm hứng" là canvas gắn phẳng trong tiệm (sàn, mặt bàn Thương hiệu, mặt quầy), hoặc dải đứng trên gờ kệ trên cùng
// và trên nóc biển treo / bảng tin (tuyết đùn thành gờ dày dần). Ngoài các hạt đang thấy, cả tiệm cũng được rắc đều như chỗ khuất
// vẫn có tuyết rơi, nên đi tới đâu cũng thấy đọng dày dần. Mỗi khung hình chỉ cập nhật một tấm hứng (điện thoại không phải tải lại
// cả chục ảnh lớn lên bộ nhớ đồ hoạ mỗi khung).
const LE = (() => {
  const PI2 = Math.PI * 2
  const kieuLe = () => { const t = document.documentElement.dataset.theme || ''; return t.startsWith('noel') ? 'tuyet' : t === 'tet' ? 'mai' : null }
  const itDong = matchMedia('(prefers-reduced-motion: reduce)')
  const KD = NHE ? 0.42 : 0.6               // độ mịn tấm hứng nằm ngang (điểm ảnh canvas / đơn vị tiệm)
  let kieu = null, mat = [], hat = [], cv = null, g = null, dpr = 1, rong = 0, cao = 0, truocT = 0, luc0 = 0, daRac = 0, vong = 0, tongS = 0
  const mau = {}
  const canvas = (w, h) => { const e = document.createElement('canvas'); e.width = w; e.height = h; return e }
  function taoMau() {
    // hạt tuyết đang rơi: chấm mềm (giao diện sáng: chấm đặc trắng xanh nhạt, trắng tinh thì lẫn vào tường trắng)
    for (const [ten, mauHat] of [['roi', ['#fff', 'rgba(255,255,255,.9)', 'rgba(255,255,255,.35)']], ['roiSang', ['#e9f0f8', 'rgba(196,212,232,.95)', 'rgba(170,190,215,.45)']]]) {
      const e = canvas(32, 32), x = e.getContext('2d'), r = x.createRadialGradient(16, 16, 0, 16, 16, 16)
      r.addColorStop(0, mauHat[0]); r.addColorStop(0.5, mauHat[1]); r.addColorStop(0.8, mauHat[2]); r.addColorStop(1, 'rgba(255,255,255,0)')
      x.fillStyle = r; x.fillRect(0, 0, 32, 32); mau[ten] = e
    }
    // hạt tuyết đã đọng: trắng, mép ngả xanh nhạt cho có khối
    const d = canvas(16, 16), y = d.getContext('2d'), r2 = y.createRadialGradient(7, 7, 0, 8, 8, 8)
    r2.addColorStop(0, 'rgba(255,255,255,1)'); r2.addColorStop(0.55, 'rgba(244,248,255,.8)'); r2.addColorStop(1, 'rgba(215,228,248,0)')
    y.fillStyle = r2; y.fillRect(0, 0, 16, 16); mau.dong = d
    // cánh mai: 3 sắc vàng, có gân giữa
    mau.canh = [['#fff3b0', '#f2b200'], ['#ffe680', '#e99f00'], ['#fff0a0', '#f7c21a']].map(([a, b]) => {
      const e = canvas(24, 14), z = e.getContext('2d'), r = z.createRadialGradient(9, 7, 1, 12, 7, 12)
      r.addColorStop(0, a); r.addColorStop(1, b); z.fillStyle = r
      z.beginPath(); z.moveTo(1, 7); z.bezierCurveTo(5, -1, 19, -1, 23, 6); z.bezierCurveTo(21, 14, 5, 15, 1, 7); z.fill()
      z.strokeStyle = 'rgba(180,110,0,.35)'; z.lineWidth = 0.8; z.beginPath(); z.moveTo(3, 7); z.lineTo(19, 6.5); z.stroke(); return e
    })
    // bông mai nguyên (thỉnh thoảng rụng cả bông)
    const h = canvas(44, 44), w = h.getContext('2d')
    for (let i = 0; i < 5; i++) { w.save(); w.translate(22, 22); w.rotate(i * PI2 / 5 - Math.PI / 2); w.drawImage(mau.canh[i % 3], 1, -6, 20, 12); w.restore() }
    w.fillStyle = '#d4561a'; w.beginPath(); w.arc(22, 22, 4, 0, PI2); w.fill()
    w.fillStyle = '#7a3208'; for (let i = 0; i < 11; i++) { const a = i * 0.57; w.beginPath(); w.arc(22 + Math.cos(a) * 7, 22 + Math.sin(a) * 7, 1.1, 0, PI2); w.fill() }
    mau.hoa = h
  }
  // ---- tấm hứng ----
  // Tấm hứng là chính canvas đặt thẳng trong tiệm (không bọc trong khung): canvas nằm trong một khung có biến hình 3D thì trình duyệt
  // phải dựng thêm lớp vẽ trung gian cho từng khung, điện thoại đứng yên tụt còn ~47 khung/giây.
  function tamCanvas(cls, w, h, k) {
    const e = canvas(Math.round(w * k), Math.round(h * k)); e.className = 'o ' + cls; e.style.width = w + 'px'; e.style.height = h + 'px'
    world.appendChild(e); return e
  }
  function tamNgang(cx, y, cz, w, d, tron = false) {
    const e = tamCanvas('mat-dong', w, d, KD), c2 = e; e.bk = Math.max(w, d) / 2 + 30
    dat(e, cx, y, cz, 0, 90)                                   // mặt nằm: trục ngang canvas = x, trục dọc canvas = z
    return { e, g: c2.getContext('2d'), cho: [], nhanh: false, cuoi: 0,
      uv: (x, z) => [(x - cx + w / 2) * KD, (z - cz + d / 2) * KD] }
  }
  // Điện thoại: thêm một tấm trong suốt phủ cả sàn thì chip đồ hoạ phải vẽ chồng (đo được: 6 tấm sàn trong tầm nhìn tụt 60 → 50 khung/giây).
  // Nên ở chế độ nhẹ, mỗi ô sàn chính là canvas: tự tô màu sàn + viền thảm + thảm (đọc đúng màu đang hiện của ô sàn gốc, kể cả lúc tối đèn),
  // rồi chồng lớp tuyết đọng (giữ ở canvas riêng không gắn vào trang). Ô sàn và thảm gốc ẩn đi (body.le-san trong shop3d.css).
  const KS = 0.6
  function tamSan(i, cz) {
    const w = 2 * W, d = O + 2, e = tamCanvas('mat-dong', w, d, KS); e.bk = w / 2 + 30
    dat(e, 0, SAN, cz, 0, 90)
    const lop = canvas(e.width, e.height), hien = e.getContext('2d')
    const goc = [document.querySelectorAll('.san')[i], document.querySelectorAll('.soc.tham.chi')[i], document.querySelectorAll('.soc.tham:not(.chi)')[i]]
    return { e, g: lop.getContext('2d'), cho: [], nhanh: false, cuoi: 0, ban: true,
      uv: (x, z) => [(x + W) * KS, (z - cz + d / 2) * KS],
      ghep() {
        const [san, chi, tham] = goc.map((el) => el && getComputedStyle(el).backgroundColor)
        hien.fillStyle = san || '#ccc'; hien.fillRect(0, 0, e.width, e.height)
        if (chi) { hien.fillStyle = chi; hien.fillRect((W - 204) * KS, 0, 408 * KS, e.height) }
        if (tham) { hien.fillStyle = tham; hien.fillRect((W - 200) * KS, 0, 400 * KS, e.height) }
        hien.drawImage(lop, 0, 0)
      } }
  }
  function tamDung(cx, yDay, cz, ry, w, H, hai = false) {
    const k = NHE ? 1 : 1.5, e = tamCanvas('dai-dong' + (hai ? ' hai-mat' : ''), w, H, k), c2 = e; e.bk = w / 2 + 30
    dat(e, cx, yDay - H / 2 + 1, cz, ry)                       // mép dưới phủ lên đỉnh vật 1 đơn vị
    const ax = Math.cos(ry * Math.PI / 180), az = -Math.sin(ry * Math.PI / 180)
    return { e, g: c2.getContext('2d'), cho: [], nhanh: false, cuoi: 0, dung: true, k, cot: new Float32Array(c2.width), cmax: (H - 2) * k,
      uv: (x, z) => [((x - cx) * ax + (z - cz) * az + w / 2) * k, 0] }
  }
  // mặt hứng: cao độ y, vùng hứng (x, z), tấm vẽ; diện tích để rắc đều theo tỉ lệ
  function hung(y, co, tam, dt) { mat.push({ y, co, tam, dt }) }
  function dung() {
    const SAN2 = SAN - 2   // nằm trên thảm (chế độ nhẹ thảm ở SAN - 1)
    let iSan = 0
    for (let z = -O / 2; z > -D; z -= O) { const t = NHE ? tamSan(iSan++, z) : tamNgang(0, SAN2, z, 2 * W, O), z0 = z
      if (t.ghep) { t.ghep(); t.ban = false }                  // tô ngay: ô sàn gốc đã ẩn, chờ tới lượt thì sàn trống mất vài khung
      hung(SAN, (x, zz) => Math.abs(x) <= W && Math.abs(zz - z0) <= O / 2, t, 2 * W * O) }
    const tb = tamNgang(BAN.x, 109, BAN.z, 2 * BAN.r, 2 * BAN.r, true)
    hung(110, (x, z) => Math.hypot(x - BAN.x, z - BAN.z) < BAN.r - 4, tb, Math.PI * BAN.r * BAN.r)
    for (const q of [QUAY, QUAY2]) { const t = tamNgang(q.x, 99, q.z, q.w + 20, q.d)
      hung(100, (x, z) => Math.abs(x - q.x) <= q.w / 2 + 10 && Math.abs(z - q.z) <= q.d / 2, t, (q.w + 20) * q.d) }
    // tầng kệ trên cùng: hứng cả mặt ván, tuyết đùn lên ở gờ trước
    for (const k of KHU) { const x0 = k.ben * W, vao = -k.ben, t = tamDung(x0 + vao * 64.6, -150, k.z, -k.ben * 90, 590, 22)
      hung(-150, (x, z) => Math.abs(x - (x0 + vao * 32)) <= 32 && Math.abs(z - k.z) <= 300, t, 600 * 64) }
    { const t = tamDung(MOI.x, -150, -64.6, 180, MOI.w - 10, 22); hung(-150, (x, z) => Math.abs(x - MOI.x) <= MOI.w / 2 && z >= -64 && z <= 0, t, MOI.w * 64) }
    // nóc biển "THƯƠNG HIỆU" treo trên bàn, nóc bảng tin
    { const t = tamDung(BAN.x, -245, BAN.z, 0, 296, 18, true); hung(-245, (x, z) => Math.abs(x - BAN.x) <= 150 && Math.abs(z - BAN.z) <= 12, t, 300 * 24) }
    { const t = tamDung(TIN.x, -345, TIN.z - 1.5, 0, 440, 14, true); hung(-345, (x, z) => Math.abs(x - TIN.x) <= 223 && Math.abs(z - TIN.z) <= 12, t, 446 * 24) }
    mat.sort((a, b) => a.y - b.y)                              // mặt cao (y nhỏ) đón hạt trước
    tongS = mat.reduce((s, m) => s + m.dt, 0)
    // tuyết đùn ở gờ: mỗi hạt đắp một gò nhỏ (rộng ~8 đơn vị), độ cao gò tính sao cho ~5 phút gờ dày ~10 đơn vị bất kể vùng hứng rộng hẹp
    for (const m of mat) if (m.tam.dung) { const N = 600 * 300 * m.dt / tongS; m.tam.cao = 10 * m.tam.cot.length / (N * 8 * 1.77) / m.tam.k }
  }
  // ---- ghi hạt đọng (vẽ dồn khi tới lượt tấm đó) ----
  function dong(m, x, z, thay) {
    const t = m.tam; t.cho.push(x, z); if (thay) t.nhanh = true
    if (t.cho.length > 4000) t.cho.splice(0, 2000)
  }
  function veTam(t) {
    veHat(t); t.ban = false; t.ghep?.()
  }
  function veHat(t) {
    const g2 = t.g, ds = t.cho; t.cho = []; t.nhanh = false; t.cuoi = performance.now()
    if (t.dung) {
      if (kieu === 'tuyet') {
        const c = t.cot, n = c.length, s = 8 * t.k
        for (let i = 0; i < ds.length; i += 2) { const u = t.uv(ds[i], ds[i + 1])[0]
          for (let j = Math.max(0, Math.floor(u - 2.5 * s)); j < Math.min(n, u + 2.5 * s); j++) c[j] = Math.min(t.cmax, c[j] + t.cao * t.k * Math.exp(-(((j - u) / s) ** 2))) }
        const H = g2.canvas.height; g2.clearRect(0, 0, n, H)
        if (!c.some((v) => v > 0.3)) return
        const r = g2.createLinearGradient(0, H - t.cmax, 0, H); r.addColorStop(0, '#fff'); r.addColorStop(1, '#d6e2f2')
        g2.fillStyle = r; g2.beginPath(); g2.moveTo(0, H)
        for (let j = 0; j < n; j += 3) g2.lineTo(j, H - c[j] - (c[j] > 0.5 ? Math.sin(j * 0.7) * 0.4 : 0))
        g2.lineTo(n, H); g2.closePath(); g2.fill()
      } else for (let i = 0; i < ds.length; i += 2) {   // cánh mai nằm dọc gờ
        const u = t.uv(ds[i], ds[i + 1])[0], H = g2.canvas.height, L = (7 + Math.random() * 4) * t.k
        g2.save(); g2.translate(u, H - 1.5 * t.k - Math.random() * 2 * t.k); g2.rotate((Math.random() - 0.5) * 0.7); g2.scale(1, 0.55)
        g2.drawImage(Math.random() < 0.08 ? mau.hoa : mau.canh[(Math.random() * 3) | 0], -L / 2, -L * 0.3, L, L * 0.6); g2.restore()
      }
      return
    }
    for (let i = 0; i < ds.length; i += 2) {
      const [u, v] = t.uv(ds[i], ds[i + 1])
      if (kieu === 'tuyet') { const R = (3 + Math.random() * 3.5) * KD; g2.globalAlpha = 0.28 + Math.random() * 0.3; g2.drawImage(mau.dong, u - R, v - R, 2 * R, 2 * R) }
      else { const L = (8 + Math.random() * 4) * KD, hoa = Math.random() < 0.06; g2.globalAlpha = 1; g2.save(); g2.translate(u, v); g2.rotate(Math.random() * PI2)
        if (hoa) g2.drawImage(mau.hoa, -L * 0.9, -L * 0.9, L * 1.8, L * 1.8); else g2.drawImage(mau.canh[(Math.random() * 3) | 0], -L / 2, -L * 0.3, L, L * 0.6); g2.restore() }
    }
    g2.globalAlpha = 1
  }
  // rắc đều cả tiệm (chỗ không nhìn tới vẫn có tuyết rơi)
  // mật độ trên sàn không đều: vạt dày vạt mỏng (nhiễu mịn ô 140 đơn vị), dồn nhiều hơn sát chân tủ hai bên
  const NO = 140, nhieu = Array.from({ length: Math.ceil(2 * W / NO) + 2 }, () => Array.from({ length: Math.ceil(D / NO) + 2 }, Math.random))
  function matDo(x, z) {
    const u = (x + W) / NO, v = -z / NO, i = Math.floor(u), j = Math.floor(v), fu = u - i, fv = v - j
    const a = nhieu[i][j] + (nhieu[i + 1][j] - nhieu[i][j]) * fu, b = nhieu[i][j + 1] + (nhieu[i + 1][j + 1] - nhieu[i][j + 1]) * fu
    const n = a + (b - a) * fv, sat = Math.max(0, (Math.abs(x) - (W - 190)) / 120)
    return Math.min(1, 0.2 + 0.8 * n * n + sat * 0.9)
  }
  function racDeu(n) {
    for (let i = 0; i < n; i++) { let r = Math.random() * tongS, m = mat[0]
      for (const mm of mat) { if (r < mm.dt) { m = mm; break } r -= mm.dt }
      for (let thu = 0; thu < 4; thu++) { const p = diemTrong(m); if (!p) break
        if (m.y !== SAN || Math.random() < matDo(p[0], p[1])) { dong(m, p[0], p[1]); break } }
    }
    daRac += n
  }
  function diemTrong(m) {   // điểm ngẫu nhiên trong vùng hứng nhỏ (bàn, quầy, ván kệ, nóc biển): thử quanh tâm của tấm
    const b = m.hop ??= hopCua(m)
    for (let i = 0; i < 12; i++) { const x = b[0] + Math.random() * (b[1] - b[0]), z = b[2] + Math.random() * (b[3] - b[2]); if (m.co(x, z)) return [x, z] }
    return null
  }
  function hopCua(m) {      // khung bao vùng hứng: dò thô một lần
    let x0 = Infinity, x1 = -Infinity, z0 = Infinity, z1 = -Infinity
    for (let x = -W; x <= W; x += 8) for (let z = -D; z <= 0; z += 8) if (m.co(x, z)) { x0 = Math.min(x0, x); x1 = Math.max(x1, x); z0 = Math.min(z0, z); z1 = Math.max(z1, z) }
    return [x0 - 8, x1 + 8, z0 - 8, z1 + 8]
  }
  // ---- hạt đang rơi ----
  const XA = NHE ? 1300 : 1800
  let nhip = NHE ? 3 : 1    // vẽ dồn tấm hứng mỗi mấy khung hình (điện thoại: tải ảnh lên bộ nhớ đồ hoạ thưa hơn)
  function datHat(p, tren) {
    const r = c.yaw * Math.PI / 180, cs = Math.cos(r), sn = Math.sin(r), T = rong / 2 / P + 0.15
    for (let i = 0; i < 6; i++) {
      const d = 40 + (XA - 40) * Math.sqrt(Math.random()), l = (Math.random() * 2 - 1) * (d * T + 20), zr = -d
      const x = c.x + l * cs - zr * sn, z = c.z + l * sn + zr * cs
      if (Math.abs(x) < W - 66 && z < -8 && z > -D + 8) { p.x = x; p.z = z; p.y = tren ? TRAN + 5 + Math.random() * 30 : TRAN + 5 + Math.random() * (SAN - TRAN - 10); p.an = false; return }
    }
    p.an = true
  }
  function taoHat() {
    const n = kieu === 'tuyet' ? (NHE ? 150 : 300) : (NHE ? 70 : 140)
    hat = Array.from({ length: n }, () => {
      const p = { v: kieu === 'tuyet' ? 55 + Math.random() * 45 : 38 + Math.random() * 26, r: kieu === 'tuyet' ? 1.4 + Math.random() * 1.8 : 11 + Math.random() * 5,
        a: 8 + Math.random() * 18, w: 0.6 + Math.random() * 1.4, ph: Math.random() * PI2, goc: Math.random() * PI2, vg: (Math.random() - 0.5) * 4, loai: (Math.random() * 3) | 0, hoa: Math.random() < 0.07 }
      datHat(p, false); return p
    })
  }
  function khung(t) {
    if (!kieu) return
    requestAnimationFrame(khung)
    const dt = Math.min(0.05, truocT ? (t - truocT) / 1000 : 0.016); truocT = t
    if (!P) return
    const w = innerWidth, h = innerHeight
    if (w !== rong || h !== cao) { rong = w; cao = h; dpr = Math.min(NHE ? 1.5 : 2, devicePixelRatio || 1); cv.width = Math.round(w * dpr); cv.height = Math.round(h * dpr) }
    const r = c.yaw * Math.PI / 180, cs = Math.cos(r), sn = Math.sin(r), T = w / 2 / P + 0.12
    g.setTransform(1, 0, 0, 1, 0, 0); g.clearRect(0, 0, cv.width, cv.height)
    const sang = document.documentElement.dataset.theme === 'noel-sang', anh = sang ? mau.roiSang : mau.roi
    const gio = Math.sin(t / 7000) * 10
    for (const p of hat) {
      if (p.an) { datHat(p, false); continue }
      const y0 = p.y; p.y += p.v * dt; p.ph += p.w * dt
      p.x += (Math.sin(p.ph) * p.a + gio) * dt; p.z += Math.cos(p.ph * 0.8) * p.a * 0.6 * dt; p.goc += p.vg * dt
      for (const m of mat) if (m.y > y0 && m.y <= p.y && m.co(p.x, p.z)) { dong(m, p.x, p.z, true); datHat(p, true); break }
      if (p.y >= SAN) { datHat(p, true); continue }
      const dx = p.x - c.x, dz = p.z - c.z, xr = dx * cs + dz * sn, sau = dx * sn - dz * cs
      if (sau < 18 || Math.abs(xr) > sau * T + 40 || sau > XA + 100) { datHat(p, false); continue }
      const f = P / sau, sx = (w / 2 + xr * f) * dpr, sy = (h / 2 + p.y * f) * dpr
      const mo = Math.min(1, 1.25 - sau / XA)
      if (kieu === 'tuyet') { const s = Math.max(1.2, p.r * 2 * f * dpr); g.globalAlpha = mo; g.drawImage(anh, sx - s / 2, sy - s / 2, s, s) }
      else {
        const s = p.r * f * dpr / 24, cl = Math.cos(p.ph * 1.7), lat = Math.sign(cl) * Math.max(0.35, Math.abs(cl))   // cánh lật lượn khi rơi
        g.globalAlpha = mo; g.setTransform(Math.cos(p.goc) * s, Math.sin(p.goc) * s, -Math.sin(p.goc) * s * lat, Math.cos(p.goc) * s * lat, sx, sy)
        if (p.hoa) g.drawImage(mau.hoa, -22, -22); else g.drawImage(mau.canh[p.loai], -12, -7)
        g.setTransform(1, 0, 0, 1, 0, 0)
      }
    }
    g.globalAlpha = 1
    // rắc đều: lúc đầu dày cho thấy ngay lớp mỏng, sau đó đều đều; đủ dày thì thôi (chỉ còn hạt đang thấy)
    const giay = (t - luc0) / 1000, MUC = kieu === 'tuyet' ? 1 : 0.4
    if (daRac < (kieu === 'tuyet' ? 420000 : 70000)) racDeu(Math.round((giay < 15 ? 2500 : 600) * MUC * dt))
    // mỗi khung vẽ dồn cho một tấm (máy tính: hai): ưu tiên tấm vừa có hạt rơi trúng trước mắt, rồi tấm lâu chưa vẽ
    if (++vong % nhip === 0) for (let lan = NHE ? 1 : 2; lan > 0; lan--) {
      let chon = null
      for (const m of mat) { const tt = m.tam; if (!tt.cho.length && !tt.ban) continue
        if (!chon || (tt.nhanh && !chon.nhanh) || (tt.nhanh === chon.nhanh && tt.cuoi < chon.cuoi)) chon = tt }
      if (!chon) break
      veTam(chon)
    }
  }
  function doi() {
    const k = itDong.matches ? null : kieuLe()
    if (k === kieu) return
    for (const m of mat) m.tam.e.remove()
    mat = []; hat = []; cv?.remove(); cv = null; kieu = k
    document.body.classList.toggle('le-san', !!k && NHE)
    if (!k) return
    if (!mau.dong) taoMau()
    cv = document.createElement('canvas'); cv.className = 'roi-le'; cv.setAttribute('aria-hidden', 'true'); document.body.appendChild(cv); g = cv.getContext('2d')
    rong = cao = 0; truocT = 0; luc0 = performance.now(); daRac = 0
    dung(); taoHat(); requestAnimationFrame(khung)
  }
  new MutationObserver(() => { doi(); for (const m of mat) if (m.tam.ghep) m.tam.ban = true }).observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] })
  new MutationObserver(() => { for (const m of mat) if (m.tam.ghep) m.tam.ban = true }).observe(document.body, { attributes: true, attributeFilter: ['class'] })   // tối/sáng đèn: tô lại màu sàn
  itDong.addEventListener?.('change', doi)
  setTimeout(doi)
  return { racDeu: (n) => racDeu(n), get mat() { return mat }, set nhip(v) { nhip = v }, get hat() { return hat } }
})()
// ---------- đèn rọi trần ----------
// chóa đèn gắn trần; luồng sáng là tấm mờ hình thang (chỉ hiện buổi tối), đặt chéo từ chóa xuống chỗ bày hàng
function chao(x, z) { dat(tao('den-tran'), x, TRAN + 1, z, 0, -90) }
// tia: tấm dọc, đỉnh nón ở mép trên (ax %), hướng 'huong' độ (180 = thẳng xuống), xoè 'xoe' độ; mép nón chuyển mềm
function tia(x, y, z, ry, w, h, ax, huong, xoe, m = 1) {
  if (NHE) return
  const e = dat(tao('roi hai-mat'), x, y, z, ry); e.style.width = w + 'px'; e.style.height = h + 'px'
  const a = xoe / 2
  const k = (v) => (v * m).toFixed(3)
  e.style.background = `conic-gradient(from ${huong - a * 2}deg at ${ax}% 0%, transparent 0deg, rgba(255,226,186,${k(.05)}) ${a * 0.7}deg,`
    + ` rgba(255,232,198,${k(.17)}) ${a * 1.4}deg, rgba(255,240,214,${k(.24)}) ${a * 2}deg, rgba(255,232,198,${k(.17)}) ${a * 2.6}deg, rgba(255,226,186,${k(.05)}) ${a * 3.3}deg, transparent ${a * 4}deg)`
}
function vung(x, y, z, w, d) { if (NHE) return; const e = dat(tao('vung'), x, y, z, 0, 90); e.style.width = w + 'px'; e.style.height = d + 'px' }
KHU.forEach((k) => {
  const x0 = k.ben * W, vao = -k.ben
  for (const dz of [-150, 150]) {
    chao(x0 + vao * 255, k.z + dz)
    // nhìn từ lối đi: tia chéo từ chóa xuống mặt kệ (đỉnh ở phía lối đi, ngả về phía tường)
    tia(x0 + vao * 160, -90, k.z + dz, 0, 320, 540, k.ben < 0 ? 78 : 22, k.ben < 0 ? 197 : 163, 22)
    vung(x0 + vao * 150, SAN - 1, k.z + dz, 260, 220)
  }
})
// bàn bán chạy: chóa ngay trên, nón sáng (3 tấm xoay 60° để nhìn hướng nào cũng tròn), vũng sáng trên mặt bàn
chao(BAN.x, BAN.z); for (const ry of [0, 60, 120]) tia(BAN.x, -125, BAN.z, ry, 460, 470, 50, 180, 34, 1.5)
vung(BAN.x, 108, BAN.z, 380, 380)
// kệ hàng mới (tường trước) và quầy thu ngân
for (const dx of [-120, 120]) { chao(MOI.x + dx, -255); tia(MOI.x + dx, -90, -160, 90, 320, 540, 78, 197, 22) }
for (const q of [QUAY, QUAY2]) {
  for (const dx of [-110, 110]) { chao(q.x + dx, q.z); for (const ry of [0, 60, 120]) tia(q.x + dx, -130, q.z, ry, 300, 460, 50, 180, 30) }
  vung(q.x, 98, q.z, 440, 130)
}

// ---------- hàng thật ----------
const SP = new Map()
world.addEventListener('error', (e) => { if (e.target.tagName === 'IMG') e.target.style.visibility = 'hidden' }, true)
function theSP(p, cha = world, moi = false) {
  const e = tao('sp', `${moi ? '<span class="the-moi">MỚI</span>' : ''}<img alt=""><b>${vnd(p.deal_price || p.sale_price)}</b>`, cha)
  napAnh(e.querySelector('img'), p.image_url)
  e.dataset.id = p.id; SP.set(String(p.id), p); return e
}
// ---------- ảnh thu nhỏ ----------
// Ảnh hàng gốc tới 1500×1500 mà thẻ trên kệ chỉ ~90px: giải nén cả trăm ảnh gốc tốn gần 1GB bộ nhớ đồ hoạ, điện thoại giật/vẽ thiếu.
// Thu nhỏ ngay trên máy khách (4 ảnh một lúc), lưu bản nhỏ vào bộ nhớ đệm trình duyệt để lần sau dùng luôn.
// Máy chủ ảnh không cho đọc (CORS) thì dùng ảnh gốc như cũ.
const CO_NHO = NHE ? 240 : 320, KHO_NHO = 'anh-nho-v1'
const daNho = new Map(), choNho = []
let dangNho = 0
function anhNho(url) {
  if (!daNho.has(url)) daNho.set(url, new Promise((xong) => { choNho.push([url, xong]); chayNho() }))
  return daNho.get(url)
}
function chayNho() {
  while (dangNho < 4 && choNho.length) {
    const [url, xong] = choNho.shift(); dangNho++
    lamNho(url).catch(() => url).then((u) => { xong(u); dangNho--; chayNho() })
  }
}
async function lamNho(url) {
  const kho = 'caches' in self ? await caches.open(KHO_NHO).catch(() => null) : null
  const khoa = location.origin + '/__anh-nho/' + CO_NHO + '?u=' + encodeURIComponent(url)
  const co = await kho?.match(khoa).catch(() => null)
  if (co) return URL.createObjectURL(await co.blob())
  const img = new Image(); img.crossOrigin = 'anonymous'; img.decoding = 'async'; img.src = url
  await img.decode()
  const k = CO_NHO / Math.max(img.naturalWidth, img.naturalHeight)
  if (!(k < 1)) return url
  const cv = document.createElement('canvas'); cv.width = Math.round(img.naturalWidth * k); cv.height = Math.round(img.naturalHeight * k)
  const g = cv.getContext('2d'); g.imageSmoothingQuality = 'high'; g.drawImage(img, 0, 0, cv.width, cv.height)
  img.src = ''
  const blob = await new Promise((xong) => cv.toBlob(xong, 'image/webp', 0.86))
  if (!blob) return url
  kho?.put(khoa, new Response(blob, { headers: { 'Content-Type': blob.type } })).catch(() => {})
  return URL.createObjectURL(blob)
}
function napAnh(img, url) { if (img && url) anhNho(url).then((u) => { img.src = u }) }
const R_BAN = 172   // bán kính vòng thẻ thương hiệu trên bàn (mép bàn 190); vòng xoay bằng hoạt hình CSS (.mam-quay)
const COT = 'id,name,variant,brand,origin,unit,sale_price,deal_price,deal_id,deal_remaining,stock_hint,image_url,category_id,category_parent_id'
const CO_ANH = 'in_stock=eq.true&image_url=not.is.null&image_url=neq.'
// Thẻ cùng một tầng kệ gộp vào một tấm phẳng (transform-style: flat): trình duyệt chỉ phải sắp xếp 1 mặt 3D thay vì 4-5
// mỗi khung hình. Mỗi tầng một tấm riêng, nằm gọn giữa hai tấm ván: tấm cắt ngang ván thì điện thoại xếp lớp sai, mất cả tầng hàng.
function matKe(k, y) {
  k.mat ??= {}
  if (k.mat[y]) return k.mat[y]
  const n = k.cho.length, cx = k.cho.reduce((t, q) => t + q[0], 0) / n, cz = k.cho.reduce((t, q) => t + q[2], 0) / n, ry = k.cho[0][3]
  const m = dat(tao('mat-ke'), cx, y, cz, ry); m.tam = [cx, cz, ry * Math.PI / 180]
  m.bk = Math.max(...k.cho.map((q) => Math.hypot(q[0] - cx, q[2] - cz))) + 60   // tấm rộng 0×0, bán kính tính theo các ô hàng
  return (k.mat[y] = m)
}
function bayLen(p, cho, moi, k) {
  const [x, y, z] = cho, mat = matKe(k, y), [cx, cz, a] = mat.tam
  const lx = (x - cx) * Math.cos(a) - (z - cz) * Math.sin(a)      // vị trí trên mặt kệ (đổi từ toạ độ tiệm)
  const el = theSP(p, mat, moi)
  el.style.transform = `translate(${lx.toFixed(1)}px,0)${el.classList.contains('x2') ? ' scale(.5)' : ''} translate(-50%,-50%)`
  el.dataset.xz = x + ',' + z; el.cho = cho; return el
}
// mỗi kệ bày một "trang" hàng; nút Xem thêm dưới kệ đổi sang trang kế tiếp (hết thì quay lại đầu)
async function bayKe(k) {
  const n = k.cho.length
  let ds = await get(`v_catalog?select=${COT}&${CO_ANH}&${k.loc}&limit=${n}&offset=${k.off}`)
  if ((!Array.isArray(ds) || !ds.length) && k.off) { k.off = 0; ds = await get(`v_catalog?select=${COT}&${CO_ANH}&${k.loc}&limit=${n}&offset=0`) }
  if (!Array.isArray(ds)) return
  for (const e of k.the || []) e.remove()
  k.the = ds.map((p, i) => bayLen(p, k.cho[i], k.moi, k))
  k.the.forEach((e, i) => { e.style.animation = `len-ke .5s ${i * 0.03}s both`; e.addEventListener("animationend", () => { e.style.animation = "" }, { once: true }) })
  k.het = ds.length < n
}
function doiHang(k) {
  if (!k || k.dang) return
  k.dang = true; k.off = k.het ? 0 : k.off + k.cho.length
  bayKe(k).finally(() => { k.dang = false })
}
function nutThem(k, x, y, z, ry) {
  const b = dat(tao('nut-them cham', '<span>Xem thêm hàng</span><i>›</i>'), x, y, z, ry)
  b.dataset.act = 'them:' + (k.ten || 'moi'); b.dataset.xz = x + ',' + z; b.ke = k
}
KHU.forEach((k) => {
  k.loc = `or=(category_id.eq.${k.id},category_parent_id.eq.${k.id})&order=sold_count.desc.nullslast`; k.off = 0
  const x0 = k.ben * W, vao = -k.ben, huong = -k.ben * 90
  nutThem(k, x0 + vao * 66, 168, k.z, huong)
  bayKe(k)
})
const KE_MOI = { cho: CHO_MOI, moi: true, off: 0, loc: 'order=created_at.desc' }
nutThem(KE_MOI, MOI.x, 168, -66, 180)
bayKe(KE_MOI)
// Thương hiệu: 10 hãng nhiều hàng nhất; mỗi thẻ là ảnh thật món bán chạy nhất của hãng + tên hãng (shop chưa có logo hãng).
// Thẻ quay mặt ra ngoài quanh mép bàn, cả vòng xoay chậm (xem lap); chạm thẻ mở trang Sản phẩm lọc sẵn hãng đó.
get('v_brands?select=brand,product_count&order=product_count.desc&limit=20').then(async (ds) => {
  const hang = (Array.isArray(ds) ? ds : []).filter((b) => b.brand && b.brand !== 'Khác').slice(0, 10)
  if (!hang.length) return
  const ds2 = await get(`v_catalog?select=brand,image_url&${CO_ANH}&brand=in.(${hang.map((b) => encodeURIComponent('"' + b.brand.replace(/"/g, '') + '"')).join(',')})&order=sold_count.desc.nullslast&limit=500`)
  const anh = {}; for (const p of Array.isArray(ds2) ? ds2 : []) anh[p.brand] ??= p.image_url
  hang.forEach((b, i) => {
    const goc = i * 360 / hang.length
    const cho = tao('hop', '', mamQuay); cho.style.transform = `rotateY(${goc}deg) translateZ(${R_BAN}px)`
    const e = tao('hieu cham', `<img alt=""><b></b><small>${b.product_count} sản phẩm</small>`, cho)
    e.querySelector('b').textContent = b.brand
    if (anh[b.brand]) napAnh(e.querySelector('img'), anh[b.brand])
    else { const i = document.createElement('i'); i.textContent = b.brand; e.querySelector('img').replaceWith(i) }   // hãng chưa có món nào có ảnh: tên hãng thay ảnh
    e.goc = goc; e.dataset.act = 'hieu:' + b.brand
  })
})

// ---------- máy quay ----------
// Mượt: tay chỉ đặt "đích" (hướng nhìn, tốc độ đi); mỗi khung hình máy quay tiến dần về đích theo thời gian thật (dt),
// nên dù sự kiện chạm đến lộn xộn hay khung hình dài ngắn khác nhau thì chuyển động vẫn đều. Không nhún đầu.
let P = 0
const c = { x: 0, z: 760, yaw: 0 }                 // máy quay đang ở
let yawMuc = 0                                       // hướng muốn nhìn
let v = 0, vMuc = 0                                  // tốc độ đi hiện tại / mong muốn (px/giây)
let dich = { pts: [{ x: 0, z: -90 }], yaw: 0 }   // đường đang tự lướt (null = đi bằng tay)
let cuaMo = false
const goc = (a) => ((a + 540) % 360) - 180
const mem = (dt, k) => 1 - Math.exp(-dt * k)        // hệ số tiến về đích, không phụ thuộc số khung hình

function giuTrongTiem(p) {
  if (p.z > -60) p.x = Math.max(-140, Math.min(140, p.x))      // qua cửa
  else p.x = Math.max(-W + 140, Math.min(W - 140, p.x))
  p.z = Math.max(-D + 160, Math.min(900, p.z))
  const dx = p.x - BAN.x, dz = p.z - BAN.z, d = Math.hypot(dx, dz), min = BAN.r + 90
  if (d < min) { p.x = BAN.x + dx / d * min; p.z = BAN.z + dz / d * min }
  for (const h of HOP) {   // đẩy ra khỏi bàn/quầy theo cạnh gần nhất
    const l = h.x - h.w / 2 - 90, r = h.x + h.w / 2 + 90, t = h.z - h.d / 2 - 90, b = h.z + h.d / 2 + 90
    if (p.x > l && p.x < r && p.z > t && p.z < b) {
      const m = Math.min(p.x - l, r - p.x, p.z - t, b - p.z)
      if (m === p.x - l) p.x = l; else if (m === r - p.x) p.x = r; else if (m === p.z - t) p.z = t; else p.z = b
    }
  }
}
const HOP = [QUAY, QUAY2]
// có vướng bàn/quầy không (để vạch đường lướt vòng qua)
function vuong(x, z) {
  if (Math.hypot(x - BAN.x, z - BAN.z) < BAN.r + 80) return { x: BAN.x, z: BAN.z, r: BAN.r + 140 }
  for (const h of HOP) if (Math.abs(x - h.x) < h.w / 2 + 70 && Math.abs(z - h.z) < h.d / 2 + 70) return { x: h.x, z: h.z, r: h.w / 2 + 150 }
  return null
}
function vachDuong(tu, den) {
  const pts = [], cur = { ...tu }
  for (let lan = 0; lan < 3; lan++) {
    const L = Math.hypot(den.x - cur.x, den.z - cur.z), n = Math.ceil(L / 30)
    let vat = null
    for (let i = 1; i < n && !vat; i++) vat = vuong(cur.x + (den.x - cur.x) * i / n, cur.z + (den.z - cur.z) * i / n)
    if (!vat) break
    const ben = (den.x + cur.x) / 2 >= vat.x ? 1 : -1                    // đi vòng phía gần đích
    const qua = { x: vat.x + ben * vat.r, z: vat.z }
    pts.push(qua); Object.assign(cur, qua)
  }
  pts.push({ x: den.x, z: den.z }); return pts
}
function diToi(den, xong) {
  const cua = c.z > -60 && den.z < -60 && Math.abs(c.x) > 120 || c.z > 40   // đang ở ngoài/sát cửa: đi qua giữa cửa trước
  const pts = cua ? [{ x: 0, z: -150 }, ...vachDuong({ x: 0, z: -150 }, den)] : vachDuong(c, den)
  dich = { pts, yaw: c.yaw + goc(den.yaw - c.yaw), xong }; v = vMuc = 0
}
let khiDoiKhung = null, rongTruoc = 0, caoTruoc = 0
function coKhung() {
  if (document.activeElement?.tagName === 'IFRAME' && innerWidth === rongTruoc) return   // bàn phím bật lên khi gõ trong màn hình: giữ nguyên
  rongTruoc = innerWidth; caoTruoc = innerHeight
  P = Math.round(Math.min(innerWidth, innerHeight) * 0.92); view.style.perspective = P + 'px'
  khiDoiKhung?.()
}
coKhung(); addEventListener('resize', coKhung)
const toi = $('toi'), mapEl = $('map')
let sx = 0, sz = 0
// Lúc máy quay đang chạy: báo trình duyệt (will-change) để khung hình mượt, nhưng khi đó trình duyệt giữ nguyên độ phân giải đã vẽ
// (chữ vẽ lúc đứng xa sẽ mờ khi lại gần). Đứng yên một chút thì bỏ báo: trình duyệt vẽ lại mọi chữ đúng độ nét màn hình.
let tfCam = '', lucDoi = 0
function ve() {
  const tf = `translateZ(${P}px) rotateY(${c.yaw.toFixed(3)}deg) translate3d(${(-c.x).toFixed(2)}px,0,${(-c.z).toFixed(2)}px)`
  if (tf === tfCam) return
  tfCam = tf; lucDoi = performance.now()
  if (cam.style.willChange !== 'transform') cam.style.willChange = 'transform'
  cam.style.transform = tf
  if (document.documentElement.dataset.theme?.startsWith('noel')) for (const e of CHAU) dat(e, e.p[0], e.p[1], e.p[2], -c.yaw)   // quả châu quay mặt theo người xem
  if (!sx) { sx = mapEl.clientWidth / (2 * W); sz = (mapEl.clientHeight - 16) / D }
  toi.style.transform = `translate(${((c.x + W) * sx).toFixed(1)}px,${(8 + Math.min(D, -c.z) * sz).toFixed(1)}px) rotate(${c.yaw.toFixed(1)}deg)`
}
// Vòng thương hiệu xoay và chữ chạy trên bảng tin: có hoạt hình trong không gian 3D thì mỗi khung hình trình duyệt phải sắp xếp lại cả tiệm
// (điện thoại đứng yên cũng chỉ còn ~55 khung/giây). Chỉ cho chạy khi đứng gần và đang nhìn về phía nó.
let demKhung = 0
// Chế độ nhẹ: ẩn vật nằm sau lưng hoặc ngoài hai mép khung nhìn (chừa rộng ~18° mỗi bên cho lúc quay nhanh).
// Điện thoại vẫn phải vẽ và giữ bộ nhớ cho cả những mặt không thấy (tường, kệ sát hai bên lối vào...) đến mức vượt bộ nhớ đồ hoạ.
let cuoiKhuat = ''
function anNgoaiTam() {
  const khoa = `${Math.round(c.x / 20)},${Math.round(c.z / 20)},${Math.round(c.yaw)},${innerWidth}`
  if (khoa === cuoiKhuat) return
  cuoiKhuat = khoa
  const r = c.yaw * Math.PI / 180, fx = Math.sin(r), fz = -Math.cos(r)
  const T = Math.tan(Math.min(80, Math.atan(innerWidth / 2 / P) * 180 / Math.PI + 18) * Math.PI / 180)
  for (const el of KHUAT) {
    const R = el.bk ??= Math.max(el.offsetWidth, el.offsetHeight) * (el.classList.contains('x2') ? 0.25 : 0.5) + 30
    const dx = el.vt[0] - c.x, dz = el.vt[1] - c.z, doc = dx * fx + dz * fz, ngang = Math.abs(dx * fz - dz * fx)
    const an = doc < -R || ngang > doc * T + R * 1.4
    if (an !== !!el.an) { el.an = an; el.style.visibility = an ? 'hidden' : '' }
  }
}
function hoatHinhGan() {
  const r = c.yaw * Math.PI / 180, fx = Math.sin(r), fz = -Math.cos(r)
  const thay = (x, z, xa) => { const dx = x - c.x, dz = z - c.z, d = Math.hypot(dx, dz); return d < xa && (d < 260 || (dx * fx + dz * fz) / d > 0.35) }
  const dat1 = (el, on) => { const v = on ? 'running' : 'paused'; if (el && el.style.animationPlayState !== v) el.style.animationPlayState = v }
  dat1($('bt-dai'), thay(TIN.x, TIN.z, 1500))
  dat1(mamQuay, thay(BAN.x, BAN.z, 1400))
}
let truoc = 0
function lap(t) {
  if (innerWidth !== rongTruoc || innerHeight !== caoTruoc) coKhung()
  buoc(Math.min(0.05, truoc ? (t - truoc) / 1000 : 0.016)); truoc = t
  // dừng lại thì vẽ lại cả tiệm theo đúng khoảng cách đang đứng (máy tính: cho chữ nét).
  // Điện thoại cũng phải làm: lúc còn báo will-change, trình duyệt chỉ tăng độ nét khi lại gần mà không bao giờ giảm khi đi xa,
  // nên đứng sát màn hình quầy/bảng tin rồi quay ra lối vào thì các mặt đó vẫn giữ độ nét cao, ngốn hết bộ nhớ đồ hoạ:
  // điện thoại vẽ thiếu (mất màn hình quầy, bảng tin chỉ còn một nửa)
  if (cam.style.willChange === 'transform' && performance.now() - lucDoi > (NHE ? 400 : 220)) cam.style.willChange = 'auto'
  if (++demKhung % 12 === 0) hoatHinhGan()
  if (NHE && demKhung % 3 === 0) anNgoaiTam()
  requestAnimationFrame(lap)
}
function buoc(dt) {
  if (dich) {
    // lướt theo đường cong tăng tốc - giảm tốc (không giật lúc bắt đầu như kiểu "đuổi theo đích")
    if (!dich.tu) {
      dich.tu = { ...c }; dich.t = 0; const ds = [dich.tu, ...dich.pts]
      dich.doan = dich.pts.map((q, i) => Math.hypot(q.x - ds[i].x, q.z - ds[i].z)); dich.L = dich.doan.reduce((a, b) => a + b, 0)
      dich.dai = Math.min(4.2, Math.max(0.9, dich.L / 420 + Math.abs(dich.yaw - c.yaw) / 150))
    }
    dich.t = Math.min(1, dich.t + dt / dich.dai)
    const e = dich.t < 0.5 ? 4 * dich.t ** 3 : 1 - (-2 * dich.t + 2) ** 3 / 2
    let con = e * dich.L, a = dich.tu, i = 0                     // vị trí theo quãng đường trên đường gấp khúc
    while (i < dich.pts.length - 1 && con > dich.doan[i]) { con -= dich.doan[i]; a = dich.pts[i]; i++ }
    const b = dich.pts[i], f = dich.doan[i] ? Math.min(1, con / dich.doan[i]) : 1
    c.x = a.x + (b.x - a.x) * f; c.z = a.z + (b.z - a.z) * f
    c.yaw = dich.tu.yaw + (dich.yaw - dich.tu.yaw) * e; yawMuc = c.yaw
    if (dich.t >= 1) { const xong = dich.xong; dich = null; xong?.() }
  } else {
    c.yaw += goc(yawMuc - c.yaw) * mem(dt, 12)      // nhìn theo tay nhưng êm
    v += (vMuc - v) * mem(dt, 6)                     // tăng/giảm tốc êm như bước chân
    if (!keo && !phimDi) vMuc *= Math.exp(-dt * 5)   // buông tay: dừng dần
    if (Math.abs(v) > 0.5) {
      const r = c.yaw * Math.PI / 180, p = { x: c.x + Math.sin(r) * v * dt, z: c.z - Math.cos(r) * v * dt }
      giuTrongTiem(p); c.x = p.x; c.z = p.z
    }
  }
  if (!cuaMo && c.z < 600) { cuaMo = true; datCua(true) }
  ve()
}
window.__buoc = (n, dt = 1 / 60) => { const out = []; for (let i = 0; i < n; i++) { buoc(dt); out.push([c.x, c.z, c.yaw]) } return out }  // để thử

// ---------- điều khiển: giữ và kéo lên = đi (kéo càng xa đi càng nhanh), kéo ngang = quay nhìn; chạm hàng để xem ----------
let keo = null, phimDi = false
const TOC = 520   // px/giây khi kéo hết cỡ
view.addEventListener('pointerdown', (e) => {
  keo = { x0: e.clientX, y0: e.clientY, yaw0: yawMuc, t: performance.now(), di: false }
  view.classList.add('keo'); try { view.setPointerCapture(e.pointerId) } catch {}
})
view.addEventListener('pointermove', (e) => {
  if (!keo) return
  const dx = e.clientX - keo.x0, dy = e.clientY - keo.y0
  if (!keo.di && Math.hypot(dx, dy) < 8) return
  if (!keo.di) { keo.di = true; dich = null; dungTour(); roiKhu(); yawMuc = c.yaw; keo.yaw0 = c.yaw; anGoiY() }
  yawMuc = keo.yaw0 + dx * 0.3
  const doc = -dy, vung = 14                          // vùng chết để kéo ngang không bị trôi
  vMuc = Math.abs(doc) < vung ? 0 : Math.sign(doc) * Math.min(1, (Math.abs(doc) - vung) / 110) * TOC
})
view.addEventListener('pointerup', (e) => {
  view.classList.remove('keo')
  const k = keo; keo = null
  if (!k || k.di || performance.now() - k.t > 400) return
  // tự chọn món: trong các món có khung chứa điểm chạm và nằm trước mặt, lấy món gần mắt nhất
  const r = c.yaw * Math.PI / 180, fx = Math.sin(r), fz = -Math.cos(r)
  let tot = null, gan = Infinity
  const tq = getComputedStyle(mamQuay).transform, mq = tq && tq !== 'none' ? new DOMMatrix(tq) : new DOMMatrix()
  const gocQuay = Math.atan2(mq.m31, mq.m11) * 180 / Math.PI   // vòng thương hiệu đang xoay tới góc nào
  for (const el of document.querySelectorAll('.sp, .cham')) {
    if (el.an || el.parentElement.an) continue   // đang ẩn vì ngoài tầm nhìn
    const b = el.getBoundingClientRect()
    if (e.clientX < b.left || e.clientX > b.right || e.clientY < b.top || e.clientY > b.bottom) continue
    if (b.width > innerWidth * 1.5 || b.height > innerHeight * 1.5) continue   // mặt phẳng nghiêng sát mắt: khung tính ra méo khổng lồ
    let [x, z] = (el.dataset.xz || `${BAN.x},${BAN.z}`).split(',').map(Number)
    if (el.goc != null) { const t = (el.goc + gocQuay) * Math.PI / 180; x = BAN.x + Math.sin(t) * R_BAN; z = BAN.z + Math.cos(t) * R_BAN }   // thẻ trên vòng thương hiệu (đang xoay)
    const dx = x - c.x, dz = z - c.z, d = dx * fx + dz * fz
    const ngang = dx * Math.cos(r) + dz * Math.sin(r)
    if (Math.abs(ngang) > d * 1.3) continue                                       // nằm lệch hẳn sang bên, ngoài tầm nhìn
    if (d > 20 && d < gan) { gan = d; tot = el }
  }
  if (tot?.dataset.act?.startsWith('them:')) doiHang(tot.ke)
  else if (tot?.dataset.act?.startsWith('khu:')) moTrang(tot.dataset.act.slice(4))
  else if (tot?.dataset.act?.startsWith('hieu:')) di('#/catalog/th-' + encodeURIComponent(tot.dataset.act.slice(5)))
  else if (tot && !document.body.classList.contains('xem')) moThe(SP.get(tot.dataset.id), tot)   // đang xem màn hình: không nhấc hàng bên cạnh
})
view.addEventListener('pointercancel', () => { keo = null; view.classList.remove('keo') })
const phim = {}
function theoPhim() {
  const len = phim.ArrowUp || phim.w, lui = phim.ArrowDown || phim.s
  phimDi = !!(len || lui); if (phimDi) { dich = null; roiKhu(); vMuc = len ? TOC * 0.7 : -TOC * 0.5 }
}
addEventListener('keydown', (e) => { if (e.target.closest?.('input, textarea')) return; phim[e.key] = true; theoPhim() }); addEventListener('keyup', (e) => { phim[e.key] = false; theoPhim() })
setInterval(() => { const q = (phim.ArrowRight || phim.d ? 1 : 0) - (phim.ArrowLeft || phim.a ? 1 : 0); if (q) { dich = null; yawMuc += q * 2 } }, 16)

// ---------- nút đi tới ----------
const DUNG_QUAY = { x: QUAY.x, z: QUAY.z + 400, yaw: 0 }
// không có nút "Lối vào": nút Trang chủ ở thanh dưới đã đưa khách về lối vào
const DIEM = [['Hàng mới về', DUNG_MOI], ['Thương hiệu', { x: 0, z: BAN.z + 560, yaw: 0 }],
  ...KHU.map((k) => [k.ten, { x: k.ben * (W - 600), z: k.z, yaw: k.ben * 90 }]), ['Thu ngân', DUNG_QUAY]]
$('ditoi').innerHTML = '<button class="dao" data-dao>Dạo một vòng</button>' + DIEM.map(([t], i) => `<button data-i="${i}">${t}</button>`).join('')
$('ditoi').addEventListener('click', (e) => {
  const b = e.target.closest('button'); if (!b) return
  if (b.dataset.dao !== undefined) { daoMotVong(); return }
  dungTour(); diToi(DIEM[b.dataset.i][1]); anGoiY()
  document.querySelectorAll('.di-toi button').forEach((x) => x.classList.toggle('on', x === b))
})
// bản đồ nhỏ
const m = $('map')
KHU.forEach((k) => { const i = document.createElement('i'); i.style.cssText = `width:5px;height:${600 / D * 134}px;top:${8 + (-k.z - 300) / D * 134}px;${k.ben < 0 ? 'left:2px' : 'right:2px'}`; m.appendChild(i) })
{ const i = document.createElement('i'); i.style.cssText = `height:4px;width:${MOI.w / (2 * W) * 74}px;left:${(MOI.x - MOI.w / 2 + W) / (2 * W) * 74}px;top:6px;background:#2fb37a`; m.appendChild(i) }
for (const h of HOP) { const i = document.createElement('i'); i.style.cssText = `background:#c9a24a;width:${h.w / 2 / W * 70}px;height:${Math.max(4, h.d / D * 134)}px;left:${(h.x - h.w / 2 + W) / (2 * W) * 74}px;top:${8 + -h.z / D * 134 - 3}px`; m.appendChild(i) }
const bm = document.createElement('i'); bm.className = 'ban'; bm.style.cssText = `width:16px;height:16px;left:29px;top:${8 + -BAN.z / D * 134 - 8}px`; m.appendChild(bm)

// ---------- nhấc món khỏi kệ ----------
// Ảnh món bay từ đúng chỗ trên kệ ra giữa màn hình, xoay một vòng trong tay rồi mới hiện thẻ; đóng thẻ thì đặt lại kệ.
let dangXem = null, nhac = null, theGoc = null
const nen = $('nen'), toast = (t) => { const e = $('toast'); e.textContent = t; e.classList.add('hien'); clearTimeout(e.h); e.h = setTimeout(() => e.classList.remove('hien'), 2200) }
// chỗ đặt món đang cầm: giữa khoảng trống phía trên bảng thông tin món (điện thoại màn thấp: thu nhỏ cho khỏi bị bảng che mép dưới và dòng gợi ý)
function oGiua() {
  const t = $('the'), bang = (t.offsetHeight || innerHeight * 0.45) + ($('t-cung').hidden ? 100 : 0)   // phần "cùng hãng" có thể hiện ra sau
  const tren = 64, cao = Math.max(110, innerHeight - bang - tren - 44)                                 // 44: chỗ cho dòng gợi ý dưới món
  const w = Math.min(200, innerWidth * 0.5, cao / 112 * 86)
  return { x: innerWidth / 2 - 43, y: Math.min(innerHeight * 0.31, tren + cao / 2) - 56, s: w / 86 }
}
const matNhac = (p) => `<div class="mt"><img src="${p.image_url}" alt=""></div><div class="ms"><small>${p.brand || 'Loan Phương'}</small><b>${p.name}</b>`
  + `<span>${[p.origin && 'Xuất xứ: ' + p.origin, p.unit && 'Quy cách: ' + p.unit].filter(Boolean).join('<br>') || 'Hàng chính hãng tại shop'}</span><em>${vnd(p.deal_price || p.sale_price)}</em><i></i></div>`
const tfNhac = (g, r) => `translate(${g.x}px,${g.y}px) perspective(700px) rotateY(${r}deg) scale(${g.s})`
// kéo ngang món đang cầm để xoay 360°, buông tay thì xoay tiếp theo đà rồi dừng ở mặt trước hoặc mặt sau
let goiXoay = null
function camXoay(n) {
  const g = oGiua(); n.r = 0; n.classList.add('cam-duoc'); n.style.transform = tfNhac(g, 0)
  goiXoay?.remove(); goiXoay = Object.assign(document.createElement('div'), { className: 'goi-xoay', textContent: 'Kéo ngang để xoay, xem mặt sau' })
  goiXoay.style.top = (g.y + 56 + 56 * g.s + 10) + 'px'; document.body.appendChild(goiXoay)
  let k = null, quay = 0
  n.addEventListener('pointerdown', (e) => { cancelAnimationFrame(quay); k = { x: e.clientX, r: n.r, t: performance.now(), v: 0 }; try { n.setPointerCapture(e.pointerId) } catch {} ; e.stopPropagation() })
  n.addEventListener('pointermove', (e) => {
    if (!k) return
    const r = k.r + (e.clientX - k.x) * 0.9, now = performance.now()
    k.v = Math.max(-18, Math.min(18, (r - n.r) / Math.max(16, now - k.t) * 16)); k.t = now; n.r = r; n.style.transform = tfNhac(oGiua(), r)
    if (goiXoay) goiXoay.style.opacity = 0
  })
  const tha = () => {
    if (!k) return
    let v = k.v; k = null
    const dich = Math.round((n.r + v * 10) / 180) * 180           // dừng ở mặt gần nhất theo đà (đà tối đa ~1 vòng)
    const chay = () => { const d = dich - n.r; if (Math.abs(d) < 0.3) { n.r = dich; n.style.transform = tfNhac(oGiua(), dich); return }
      n.r += d * 0.14; n.style.transform = tfNhac(oGiua(), n.r); quay = requestAnimationFrame(chay) }
    quay = requestAnimationFrame(chay)
  }
  n.addEventListener('pointerup', tha); n.addEventListener('pointercancel', tha)
}
function boGoiXoay() { goiXoay?.remove(); goiXoay = null }
function moThe(p, el) {
  if (!p) return
  dangXem = p; theGoc = el || null
  $('t-img').src = p.image_url; $('t-hang').textContent = p.brand || ''; $('t-ten').textContent = p.name
  $('t-gia').textContent = vnd(p.deal_price || p.sale_price); $('t-link').dataset.id = p.id
  nen.classList.add('hien'); nen.luc = performance.now(); nhac?.remove(); nhac = null; boGoiXoay(); cungHang(p)
  if (el) {
    const b = el.getBoundingClientRect(), g = oGiua()
    const n = nhac = document.createElement('div'); n.className = 'nhac'; n.innerHTML = matNhac(p); document.body.appendChild(n)
    const s0 = b.width / 86
    const a = n.animate([
      { transform: `translate(${b.left}px,${b.top}px) perspective(700px) rotateY(${c.yaw > 0 ? 40 : -40}deg) scale(${s0})` },
      { transform: `translate(${g.x}px,${g.y - 40}px) perspective(700px) rotateY(200deg) scale(${g.s * 0.9})`, offset: 0.6 },
      { transform: `translate(${g.x}px,${g.y}px) perspective(700px) rotateY(360deg) scale(${g.s})` }],
      { duration: 900, easing: 'cubic-bezier(.3,.7,.2,1)', fill: 'forwards' })
    a.finished.then(() => { if (nhac === n) { a.cancel(); camXoay(n) } })
    el.style.visibility = 'hidden'
    setTimeout(() => $('the').classList.add('mo'), 450)
  } else $('the').classList.add('mo')
}
// gợi ý cùng hãng đang có trong shop; chạm là được dẫn tới kệ có món đó
let hoiCung = 0
async function cungHang(p) {
  const box = $('t-cung'), id = ++hoiCung; box.hidden = true
  if (!p.brand) return
  const ds = await get(`v_catalog?select=${COT}&${CO_ANH}&brand=eq.${encodeURIComponent(p.brand)}&id=neq.${p.id}&order=sold_count.desc.nullslast&limit=8`)
  if (id !== hoiCung || !Array.isArray(ds) || !ds.length) return
  ds.forEach((x) => SP.set(String(x.id), { ...SP.get(String(x.id)), ...x }))
  box.firstElementChild.textContent = `Cùng hãng ${p.brand} trong shop`
  box.lastElementChild.innerHTML = ds.map((x) => `<button data-cung="${x.id}"><img src="${x.image_url}" alt="">${vnd(x.deal_price || x.sale_price)}</button>`).join('')
  box.hidden = false
}
$('t-link').addEventListener('click', (e) => { const id = e.currentTarget.dataset.id; dongHet(); di('#/product/' + id) })
$('t-cung').addEventListener('click', (e) => { const b = e.target.closest('[data-cung]'); if (!b) return; const p = SP.get(b.dataset.cung); dongHet(); setTimeout(() => danToi(p), 300) })
function datLaiKe() {
  if (!nhac) return
  const el = theGoc, n = nhac; nhac = null
  const b = el?.getBoundingClientRect(), g = oGiua()
  const ve = el && b.width > 4 && b.right > 0 && b.left < innerWidth
  boGoiXoay(); n.classList.remove('cam-duoc'); const r0 = Math.round((n.r || 0) / 360) * 360
  n.animate([{ transform: tfNhac(g, n.r || 0), opacity: 1 },
    ve ? { transform: `translate(${b.left}px,${b.top}px) perspective(700px) rotateY(${r0}deg) scale(${b.width / 86})`, opacity: 1 }
       : { transform: `translate(${g.x}px,${g.y + 80}px) scale(${g.s * 0.6})`, opacity: 0 }],
    { duration: 520, easing: 'cubic-bezier(.5,0,.3,1)', fill: 'forwards' }).finished.then(() => { if (el) el.style.visibility = ''; n.remove() })
}
function dongHet() {
  $('the').classList.remove('mo'); $('b-tim').classList.remove('mo'); nen.classList.remove('hien')
  datLaiKe(); $('o-tim').blur()
}
document.querySelectorAll('[data-dong]').forEach((b) => b.addEventListener('click', dongHet))
// Chạm trên điện thoại: món được mở lúc nhấc tay (pointerup), rồi ~50ms sau trình duyệt mới phát "click" tại đúng chỗ đó,
// lúc này lớp nền vừa hiện đã nằm dưới ngón tay nên nhận cú click và đóng ngay, món chưa kịp lật. Bỏ qua click sát lúc mở.
nen.addEventListener('click', () => { if (performance.now() - (nen.luc || 0) > 500) dongHet() })

// ---------- giỏ: chính là giỏ giữ hàng của web (cùng khoá, cùng dạng món) ----------
const GIO_KEY = 'bs-khach-hold'
const docGio = () => { try { return JSON.parse(localStorage.getItem(GIO_KEY) || '[]') } catch { return [] } }
const coDeal = (p) => p.deal_price != null && p.deal_price > 0 && p.deal_price < p.sale_price
const tenSp = (p) => p.name + (p.variant ? ` (${p.variant})` : '')
const soGio = () => datSo('hold', docGio().reduce((a, x) => a + (x.quantity || 0), 0))
addEventListener('storage', (e) => { if (e.key === GIO_KEY) soGio() })
$('them-gio').addEventListener('click', () => {
  const p = dangXem; if (!p) return
  const gio = docGio()
  const deal = coDeal(p), ton = Math.max(1, p.stock_hint || 0), max = deal ? Math.min(ton, p.deal_remaining ?? ton) : ton
  const dealId = deal ? p.deal_id : null
  const co = gio.find((x) => x.productId === p.id && (x.dealId || null) === dealId)
  if (co && co.quantity >= co.max) { toast('Đã đạt số lượng tối đa có thể giữ'); return }
  if (co) co.quantity++
  else gio.push({ productId: p.id, name: tenSp(p), price: deal ? p.deal_price : p.sale_price, originalPrice: p.sale_price, dealId, quantity: 1, max, imageUrl: p.image_url })
  localStorage.setItem(GIO_KEY, JSON.stringify(gio))      // màn hình trong shop nhận tin đổi giỏ và cập nhật theo
  $('the').classList.remove('mo'); nen.classList.remove('hien')
  // món bay vòng cung xuống nút Giỏ hàng, nút "nuốt" rồi món trên kệ hiện lại
  const n = nhac, el = theGoc; nhac = null
  const gi = $('tab-hold'), gb = gi.getBoundingClientRect(), g = oGiua()
  const fly = n || Object.assign(document.createElement('div'), { className: 'nhac', innerHTML: matNhac(p) })
  if (!n) document.body.appendChild(fly)
  boGoiXoay(); fly.classList.remove('cam-duoc')
  const tx = gb.left + gb.width / 2 - 43, ty = gb.top + gb.height / 2 - 56
  fly.animate([
    { transform: tfNhac(g, fly.r || 0) },
    { transform: `translate(${(g.x + tx) / 2 + 40}px,${g.y - 60}px) perspective(600px) rotateY(-30deg) rotateZ(-20deg) scale(${g.s * 0.6})`, offset: 0.4 },
    { transform: `translate(${tx}px,${ty}px) perspective(600px) rotateZ(-40deg) scale(.15)`, opacity: 0.6 }],
    { duration: 780, easing: 'cubic-bezier(.45,0,.4,1)', fill: 'forwards' }).finished.then(() => {
      fly.remove(); if (el) el.style.visibility = ''
      gi.classList.remove('nuot'); void gi.offsetWidth; gi.classList.add('nuot'); soGio()
    })
  toast('Đã bỏ vào giỏ: ' + p.name)
})

// ---------- tìm và dẫn đường ----------
const boDau = (t) => t.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd').trim()
let hen = 0, danhDau = null
$('nut-tim').addEventListener('click', () => { dungTour(); roiKhu(); dongHet(); $('b-tim').classList.add('mo'); nen.classList.add('hien'); setTimeout(() => $('o-tim').focus(), 350) })
$('o-tim').addEventListener('input', (e) => {
  clearTimeout(hen); const q = boDau(e.target.value)
  if (q.length < 2) { $('kq-tim').innerHTML = '<div class="trong">Gõ tên món, shop sẽ dẫn bạn tới đúng kệ</div>'; return }
  hen = setTimeout(async () => {
    const ds = await get(`v_catalog?select=${COT}&${CO_ANH}&search_text=ilike.*${encodeURIComponent(q)}*&order=sold_count.desc.nullslast&limit=12`)
    if (boDau($('o-tim').value) !== q) return
    const list = Array.isArray(ds) ? ds : []
    list.forEach((p) => SP.set(String(p.id), { ...SP.get(String(p.id)), ...p }))
    $('kq-tim').innerHTML = list.length ? list.map((p) => {
      const k = khuCua(p)
      return `<button class="dong-sp" data-tim="${p.id}"><img src="${p.image_url}" alt=""><div class="tn">${p.name}<small>${k ? 'Kệ ' + k.ten : 'Kệ hàng mới về'}</small></div><span class="gia">${vnd(p.deal_price || p.sale_price)}</span></button>`
    }).join('') : '<div class="trong">Không thấy món nào. Thử gõ ngắn hơn nhé.</div>'
  }, 280)
})
const khuCua = (p) => KHU.find((k) => k.id === (p.category_parent_id ?? p.category_id))
$('kq-tim').addEventListener('click', (e) => {
  const b = e.target.closest('[data-tim]'); if (!b) return
  const p = SP.get(b.dataset.tim); dongHet(); danToi(p)
})
function danToi(p) {
  // món đã có trên kệ thì dùng luôn; chưa có thì shop "bày" nó vào ô cuối kệ đúng danh mục (hoặc bàn hàng mới)
  let el = [...document.querySelectorAll('#world .mat-ke > .sp')].find((x) => x.dataset.id === String(p.id))
  if (!el) {
    const k = khuCua(p), cu = k ? k.the?.[k.cho.length - 1] || null : null
    const cho = k ? k.cho[k.cho.length - 1] : CHO_MOI[CHO_MOI.length - 1]
    const old = [...document.querySelectorAll('#world .mat-ke > .sp')].find((x) => x.cho === cho)
    old?.remove(); el = bayLen(p, cho, !k, k || KE_MOI); if (k?.the) k.the[k.cho.length - 1] = el
  }
  danhDau?.el.classList.remove('chi')
  const [x, , z] = el.cho
  el.classList.add('chi')
  danhDau = { el }
  const k = khuCua(p), daoMoi = CHO_MOI.includes(el.cho)
  const dung = daoMoi ? DUNG_MOI : { x: k.ben * (W - 450), z, yaw: k.ben * 90 }
  toast('Đi theo shop tới ' + (daoMoi ? 'kệ hàng mới về' : 'kệ ' + k.ten) + '…')
  diToi(dung, () => toast('Món bạn tìm đây, đang sáng hồng trên kệ!'))
  setTimeout(() => { if (danhDau?.el === el) { el.classList.remove('chi'); danhDau = null } }, 15000)
}

// ---------- dạo một vòng có thuyết minh ----------
let tour = 0
const cho = (ms) => new Promise((r) => setTimeout(r, ms))
const toiP = (den) => new Promise((r) => diToi(den, r))
function capTour(so, ten, mo) { $('tc-so').textContent = so; $('tc-ten').textContent = ten; $('tc-mo').textContent = mo; $('tour-cap').classList.add('hien') }
function dungTour() { tour++; $('tour-cap').classList.remove('hien') }
async function daoMotVong() {
  const id = ++tour; roiKhu(); dongHet(); anGoiY()
  const trai = KHU.filter((k) => k.ben < 0), phai = KHU.filter((k) => k.ben > 0).reverse()
  const dem = (k) => (k.the?.length || 0)
  const cac = [
    [DUNG_MOI, 'Kệ hàng mới về', 'Những món vừa về shop, gắn nhãn MỚI'],
    ...trai.map((k) => [{ x: -(W - 600), z: k.z, yaw: -90 }, 'Kệ ' + k.ten, `${dem(k)} món bán chạy nhất. Chạm vào món để cầm lên xem`]),
    [DUNG_QUAY, 'Quầy thu ngân', 'Chọn xong thì mang giỏ ra đây để giữ hàng'],
    [{ x: 0, z: BAN.z + 560, yaw: 0 }, 'Bàn bán chạy', 'Những món khách mua nhiều nhất, bày trên mâm xoay'],
    ...phai.map((k) => [{ x: W - 600, z: k.z, yaw: 90 }, 'Kệ ' + k.ten, `${dem(k)} món bán chạy nhất trong nhóm này`]),
    [{ x: 0, z: -90, yaw: 180 }, 'Hết một vòng rồi', 'Bạn có thể tự đi tiếp, hoặc tìm món bằng kính lúp']]
  for (let i = 0; i < cac.length; i++) {
    const [den, ten, mo] = cac[i]
    capTour(`DẠO MỘT VÒNG · ${i + 1}/${cac.length}`, ten, 'Đang đi tới…')
    await toiP(den); if (id !== tour) return
    capTour(`DẠO MỘT VÒNG · ${i + 1}/${cac.length}`, ten, mo)
    await cho(i === cac.length - 1 ? 3200 : 2600); if (id !== tour) return
  }
  $('tour-cap').classList.remove('hien')
}
$('tc-dung').addEventListener('click', () => { dungTour(); dich = null })
// đèn tối: tự bật từ 17h đến 6h sáng. Bấm nút mặt trăng để đổi tay; lựa chọn tay giữ tới mốc đổi đèn kế tiếp (17h hoặc 6h)
const TOI_TU = 17, SANG_TU = 6
const gioToi = (d = new Date()) => d.getHours() >= TOI_TU || d.getHours() < SANG_TU
function mocKe(d = new Date()) {
  const m = new Date(d); m.setMinutes(0, 0, 0)
  if (d.getHours() >= TOI_TU) { m.setDate(m.getDate() + 1); m.setHours(SANG_TU) } else if (d.getHours() < SANG_TU) m.setHours(SANG_TU); else m.setHours(TOI_TU)
  return +m
}
function denNen() {
  const tay = JSON.parse(localStorage.getItem('dao-shop-dem') || 'null')
  if (tay && tay.het > Date.now()) return tay.on
  localStorage.removeItem('dao-shop-dem'); return gioToi()
}
const datDen = (on) => document.body.classList.toggle('dem', on)
datDen(denNen())
setInterval(() => { const on = denNen(); if (on !== document.body.classList.contains('dem')) { datDen(on); toast(on ? 'Đã 17h, shop bật đèn buổi tối' : 'Trời sáng rồi, shop bật đèn ban ngày') } }, 30000)
$('nut-den').addEventListener('click', () => {
  const on = !document.body.classList.contains('dem'); datDen(on)
  localStorage.setItem('dao-shop-dem', JSON.stringify({ on, het: mocKe() }))
  toast(on ? 'Đã bật đèn tối (tự về đèn sáng lúc 6h)' : 'Đã bật đèn sáng (tự bật đèn tối lúc 17h)')
})

let daAn = false
function anGoiY() { if (!daAn) { daAn = true; $('goiy').classList.add('an') } }
setTimeout(anGoiY, 6000)

// ---------- màn hình: mỗi trang của web là một màn hình đặt ở một góc trong shop ----------
// Chỉ có một màn hình thật (khung chạy web khách ở chế độ màn hình); nó dời tới góc của trang đang mở.
// Các góc khác là máy đang chờ: chạm vào là mở trang đó. Sản phẩm và Hỏi shop hiện ngay trước mặt khách.
const ICON = {
  home: 'M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z', grid: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z',
  tag: 'M20.6 13.4l-7.2 7.2a2 2 0 0 1-2.8 0L3 13V3h10l7.6 7.6a2 2 0 0 1 0 2.8zM7.5 7.5h.01', bag: 'M5 8h14l-1 12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1L5 8zM9 8V6a3 3 0 0 1 6 0v2',
  person: 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21a8 8 0 0 1 16 0' }
const GOC = {
  catalog: { x: 0, z: -D + 6, ry: 0, ten: 'SẢN PHẨM', mo: 'Tìm và xem mọi món đang bán', khongBien: true },   // tường cuối đã có biển tên shop
  offers: { x: 445, z: -40, ry: 180, ten: 'ƯU ĐÃI', mo: 'Khuyến mãi, giảm giá, mã voucher' },
  hold: { x: QUAY.x, z: QUAY.z + QUAY.d / 2 + 50, ry: 0, ten: 'GIỎ HÀNG', mo: 'Giữ hàng rồi ghé shop lấy', dung: true },
  member: { x: QUAY2.x, z: QUAY2.z + QUAY2.d / 2 + 50, ry: 0, ten: 'THÀNH VIÊN', mo: 'Điểm, quà tặng, đơn hàng của bạn', dung: true }
}
// trang nào nằm ở góc nào (các trang tài khoản: quầy thành viên)
const GOC_CUA = { home: 'home', tin: 'noi', catalog: 'catalog', offers: 'offers', hold: 'hold', reservations: 'hold', reservation: 'hold', product: 'noi', chat: 'noi' }
const gocCua = (r) => GOC_CUA[r] || 'member'
for (const [r, g] of Object.entries(GOC)) {
  g.may = tao('may cham', `<div class="may-man"><img src="logo-nho.png" alt=""><b>${g.ten}</b><span>${g.mo}</span><em>Chạm để mở</em></div>`)
  g.may.dataset.act = 'khu:' + r; g.may.dataset.xz = g.x + ',' + g.z
  if (!g.khongBien) g.bien = tao('bien-may', `<div class="neon">${g.ten}</div>`)
  if (g.dung) { g.lung = tao('lung-may', '<img src="logo.webp" alt="">'); g.chan = tao('chan-may'); dat(tao('de-may'), g.x, SAN - 1, g.z, 0, 90) }
}
// Trình duyệt không nhận chạm vào trang đặt trong không gian 3D, nên trang web nằm trên một lớp phẳng (#man) đặt khít đúng chỗ
// màn hình hiện ra khi khách đã đứng trước nó (lúc đó màn hình nhìn thẳng, đúng cỡ thật). Trong không gian 3D chỉ có khung máy:
// máy ở mỗi góc, còn trang hiện trước mặt (sản phẩm, hỏi shop) thì có một khung màn hình nổi (khungNoi).
const khungNoi = tao('khung-noi')
const man = document.createElement('div'); man.id = 'man'; document.body.appendChild(man)
const ifr = document.createElement('iframe')
ifr.title = 'Trang của shop'; ifr.allow = 'clipboard-write; web-share'
ifr.src = './?man=1' + (location.hash.startsWith('#/') ? location.hash : '#/home'); man.appendChild(ifr)

// cỡ màn hình theo cửa sổ: lúc đứng trước màn hình, nó vừa khít khoảng giữa đầu trang và thanh dưới, chữ đúng cỡ thật (không mờ)
let M = null, manO = null
const dungTruoc = (o) => { const r = -o.ry * Math.PI / 180, fx = Math.sin(r), fz = -Math.cos(r); return { x: o.x - fx * M.kc, z: o.z - fz * M.kc, yaw: -o.ry } }
function doKhung() {
  const tren = $('dau-logo').getBoundingClientRect().bottom + 10
  const duoi = innerHeight - $('thanh').getBoundingClientRect().top + 10
  const cw = Math.min(innerWidth - 16, 520), hv = Math.max(320, innerHeight - tren - duoi)
  const s = 380 / hv     // màn hình cao 380 trong shop
  M = { cw, hv, s, kc: P * s, y: (tren - duoi) / 2 * s }
  const day = M.y + 190, dinh = M.y - 190
  for (const g of Object.values(GOC)) {
    g.may.style.width = cw + 'px'; g.may.style.height = hv + 'px'; dat(g.may, g.x, M.y, g.z, g.ry, 0, `scale(${s})`)
    const a0 = g.ry * Math.PI / 180
    if (g.bien) dat(g.bien, g.x + Math.sin(a0) * 12, dinh - 52, g.z + Math.cos(a0) * 12, g.ry)   // biển nhô ra trước máy một chút
    if (g.dung) {
      const a = g.ry * Math.PI / 180, nx = -Math.sin(a), nz = -Math.cos(a)     // hướng ra phía sau máy
      g.lung.style.width = cw + 'px'; g.lung.style.height = hv + 'px'; dat(g.lung, g.x + nx * 3, M.y, g.z + nz * 3, g.ry + 180, 0, `scale(${s})`)
      g.chan.style.height = (SAN - day) + 'px'; dat(g.chan, g.x + nx * 6, (SAN + day) / 2, g.z + nz * 6, g.ry)
    }
    g.dung_ = dungTruoc(g)
  }
  khungNoi.style.width = cw + 'px'; khungNoi.style.height = hv + 'px'
  Object.assign(man.style, { width: cw + 'px', height: hv + 'px', left: (innerWidth - cw) / 2 + 'px', top: (innerHeight + tren - duoi - hv) / 2 + 'px' })
  if (manO) datMan(manO)
  if (manO && khu !== 'home' && !dich) { const d = dungTruoc(manO); Object.assign(c, d); yawMuc = d.yaw; ve() }   // đổi cỡ lúc đang xem: đứng lại cho khít
}
function datMan(o) {
  manO = o; const a = o.ry * Math.PI / 180
  // quay đúng 180° thì trình duyệt tính sai phần bị màn hình che và giấu luôn biển phía trên: lệch đi 0,3° (mắt không thấy)
  const ry = Math.abs((((o.ry % 360) + 360) % 360) - 180) < 0.01 ? o.ry - 0.3 : o.ry
  dat(khungNoi, o.x + Math.sin(a) * 2, M.y, o.z + Math.cos(a) * 2, ry, 0, `scale(${M.s})`)
}
function hienMan() { man.classList.add('hien'); document.body.classList.add('xem') }
function anMan() { man.classList.remove('hien'); document.body.classList.remove('xem') }
// chỗ đặt màn hình hiện ngay trước mặt (sản phẩm, hỏi shop); sát tường thì lùi lại cho vừa
function choNoi() {
  const b = c.z > -150 ? { x: 0, z: -300, yaw: 0 } : c, r = b.yaw * Math.PI / 180
  const x = Math.max(-W + 130, Math.min(W - 130, b.x + Math.sin(r) * M.kc)), z = Math.max(-D + 40, Math.min(-60, b.z - Math.cos(r) * M.kc))
  return { x, z, ry: -b.yaw }
}

// ---------- đổi trang ----------
// Màn hình giữ lịch sử trang (nút quay lại của điện thoại đi lùi trong màn hình); shop nghe màn hình báo trang mới rồi đưa khách tới.
let khu = null, boQuaHome = false, dauTien = true, daSan = false
function vaoTrang(hash) {
  const r = (hash || '').replace(/^#\/?/, '').split('?')[0].split('/')[0] || 'home'
  try { history.replaceState(null, '', location.pathname + (r === 'home' ? '' : hash)) } catch { /* bỏ qua */ }
  const k = gocCua(r)
  for (const b of $('thanh').children) b.classList.toggle('on', b.dataset.r === (r === 'tin' ? 'home' : k))
  if (k === 'home') {
    anMan(); khungNoi.classList.remove('hien'); const boQua = boQuaHome; boQuaHome = false
    if (!boQua && !dauTien) { dungTour(); diToi(LOI_VAO) }
    khu = 'home'; dauTien = false; return
  }
  dauTien = false; dongHet(); dungTour(); anGoiY()
  if (k === 'noi') {
    if (man.classList.contains('hien')) return            // đang xem một màn hình: trang mới hiện ngay trên đó
    khu = 'noi'; const o = choNoi(); khungNoi.classList.add('hien'); datMan(o); diToi(dungTruoc(o), hienMan); return
  }
  if (k === khu) { if (!dich) hienMan(); return }
  khu = k; anMan(); khungNoi.classList.remove('hien'); datMan(GOC[k]); diToi(GOC[k].dung_, hienMan)
}
// mở một trang: đổi trang trong màn hình (màn hình báo lại, shop đưa khách đi)
function di(hash) {
  let cur = null
  try { cur = daSan ? ifr.contentWindow.location.hash || '#/home' : null } catch { /* bỏ qua */ }
  if (!daSan) { ifr.src = './?man=1' + hash; return }
  if (cur === hash) { vaoTrang(hash); return }
  ifr.contentWindow.location.hash = hash
}
const moTrang = (r) => di('#/' + r)
// khách tự đi chỗ khác: rời màn hình, về chế độ dạo (không kéo khách về cửa)
function roiKhu() { if (!khu || khu === 'home') return; anMan(); khu = 'home'; boQuaHome = true; di('#/home') }
const LOI_VAO = { x: 0, z: -90, yaw: 0 }
// mở web bằng một liên kết khác khi đang mở sẵn (vd bấm thông báo): mở đúng trang đó
addEventListener('hashchange', () => { if (location.hash.startsWith('#/')) di(location.hash) })
addEventListener('message', (e) => {
  if (e.source !== ifr.contentWindow || e.origin !== location.origin) return
  const d = e.data || {}
  if (d.t === 'doi') { daSan = true; vaoTrang(d.hash) }
  else if (d.t === 'dem') { datSo('hold', d.gio); datSo('chat', d.chat) }
})
function datSo(r, n) { const e = r === 'chat' ? $('chat-so') : $('tab-' + r)?.querySelector('em'); if (e) e.textContent = n > 0 ? (n > 99 ? '99+' : n) : '' }

// thanh dưới: 5 trang chính
$('thanh').innerHTML = [['home', 'Trang chủ', 'home'], ['catalog', 'Sản phẩm', 'grid'], ['offers', 'Ưu đãi', 'tag'], ['hold', 'Giỏ hàng', 'bag'], ['member', 'Thành viên', 'person']]
  .map(([r, t, i]) => `<button id="tab-${r}" data-r="${r}"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="${ICON[i]}"/></svg><span>${t}</span><em></em></button>`).join('')
$('thanh').addEventListener('click', (e) => { const b = e.target.closest('[data-r]'); if (b) moTrang(b.dataset.r) })
$('nut-chat').addEventListener('click', () => moTrang('chat'))
soGio()
khiDoiKhung = doKhung; doKhung()

window.__dan = (id) => danToi(SP.get(String(id)))
window.__le = LE   // để thử: __le.racDeu(n) rắc nhanh n hạt
window.__den = (x, z, yaw) => { Object.assign(c, { x, z, yaw }); yawMuc = yaw; v = vMuc = 0; dich = null; if (z < 600 && !cuaMo) { cuaMo = true; datCua(true) } ve(); if (NHE) anNgoaiTam() }  // để thử
requestAnimationFrame(lap)
