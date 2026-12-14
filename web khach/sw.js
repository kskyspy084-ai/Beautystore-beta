// Service worker: giúp điện thoại cho phép "Thêm vào màn hình chính / Cài đặt ứng dụng" và nhận thông báo đẩy từ shop.
self.addEventListener('install', () => self.skipWaiting())
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()))
self.addEventListener('fetch', (e) => { layFile(e) })

// Mở nhanh: trang, mã và ảnh của web lấy từ bản lưu trên máy, đồng thời kiểm tra bản mới ở nền.
// Có bản mới: lưu đủ bộ rồi mới thay (không lẫn file cũ và mới), và báo cho trang để tự tải lại.
const KHO = 'web-luu'
const THU = self.location.hostname === 'localhost'      // đang sửa web trên máy tính: luôn lấy file mới
const laTrang = (r) => r.mode === 'navigate'
// trang chính (gốc, index.html) dùng chung một khoá; trang riêng (dao-shop.html) giữ đúng địa chỉ của nó
const goc = (r) => { const u = new URL(r.url); return u.pathname === new URL(self.registration.scope).pathname || u.pathname.endsWith('/index.html') }
const khoa = (r) => (laTrang(r) && goc(r) ? new URL('./', self.registration.scope).href : r.url.split('#')[0])
const tinh = (url) => url.origin === self.location.origin && /(\/|\.(html|js|css|png|webp|svg|json|ico))$/.test(url.pathname) && !url.pathname.endsWith('/sw.js')

function layFile(e) {
  const r = e.request, url = new URL(r.url)
  if (THU || r.method !== 'GET' || !tinh(url) || (!laTrang(r) && ['reload', 'no-store', 'no-cache'].includes(r.cache))) return false
  e.respondWith((async () => {
    let kho = null, co = null
    try { kho = await caches.open(KHO); co = await kho.match(khoa(r)) } catch { /* không dùng được kho lưu */ }
    if (co) { if (laTrang(r)) e.waitUntil(capNhat(e.resultingClientId)); return co }
    const moi = await fetch(r)
    if (kho && moi.ok && moi.type === 'basic' && !moi.redirected) { const ban = moi.clone(); e.waitUntil(kho.put(khoa(r), ban).catch(() => {})) }
    return moi
  })())
  return true
}

let dangCapNhat = null
function capNhat(clientId) {
  dangCapNhat = dangCapNhat || (async () => {
    const kho = await caches.open(KHO), moi = [], bo = []
    for (const r of await kho.keys()) moi.push((async () => {
      const cu = await kho.match(r), m = await fetch(r.url, { cache: 'no-cache' })
      if (m.status === 404) { bo.push(r); return null }
      if (!m.ok) throw new Error('mạng')
      const [a, b] = await Promise.all([cu.arrayBuffer(), m.clone().arrayBuffer()])
      const x = new Uint8Array(a), y = new Uint8Array(b)
      return x.length === y.length && x.every((v, i) => v === y[i]) ? null : [r, m]
    })())
    const doi = (await Promise.all(moi)).filter(Boolean)      // lỗi mạng giữa chừng: giữ nguyên bản cũ
    for (const r of bo) await kho.delete(r)
    for (const [r, m] of doi) await kho.put(r, m)
    return doi.some(([r]) => !/\.(png|webp|svg|ico)(\?|$)/.test(r.url))
  })().catch(() => false).finally(() => { dangCapNhat = null })
  return dangCapNhat.then(async (co) => {
    if (!co) return
    const c = clientId && await self.clients.get(clientId)
    if (c) c.postMessage({ type: 'ban-moi' })
  })
}

// Thông báo từ shop (bài đăng, quà, ưu đãi)
self.addEventListener('push', (e) => {
  let d = {}
  try { d = e.data ? e.data.json() : {} } catch { d = { body: e.data ? e.data.text() : '' } }
  const scope = self.registration.scope
  e.waitUntil(self.registration.showNotification(d.title || 'Mỹ Phẩm Loan Phương', {
    body: d.body || '',
    icon: scope + 'icon-192.png',
    badge: scope + 'icon-192.png',
    tag: d.tag || undefined,
    renotify: !!(d.tag && d.renotify),      // tin nhắn: tin sau vẫn rung / kêu
    data: { url: scope + (d.url || '#/offers') }
  }))
})

// Chạm thông báo: mở trang khách (đang mở thì chuyển tới)
self.addEventListener('notificationclick', (e) => {
  e.notification.close()
  const url = e.notification.data?.url || self.registration.scope
  e.waitUntil((async () => {
    const list = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
    for (const c of list) {
      if (c.url.startsWith(self.registration.scope)) { await c.focus(); try { await c.navigate(url) } catch { /* bỏ qua */ } return }
    }
    await self.clients.openWindow(url)
  })())
})
