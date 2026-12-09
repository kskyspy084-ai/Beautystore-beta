// Service worker: giúp điện thoại cho phép "Thêm vào màn hình chính / Cài đặt ứng dụng" và nhận thông báo đẩy từ shop.
// Không lưu bộ nhớ đệm: luôn lấy bản mới nhất từ mạng (đăng web mới là khách thấy ngay).
self.addEventListener('install', () => self.skipWaiting())
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()))
self.addEventListener('fetch', () => { /* để trình duyệt tự tải như bình thường */ })

// Thông báo từ shop (bài đăng, quà, ưu đãi)
self.addEventListener('push', (e) => {
  let d = {}
  try { d = e.data ? e.data.json() : {} } catch { d = { body: e.data ? e.data.text() : '' } }
  const scope = self.registration.scope
  e.waitUntil(self.registration.showNotification(d.title || 'BeautyStore', {
    body: d.body || '',
    icon: scope + 'icon-192.png',
    badge: scope + 'icon-192.png',
    tag: d.tag || undefined,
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
