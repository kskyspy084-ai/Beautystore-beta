window.addEventListener('message', async (event) => {
  if (event.source !== window || event.origin !== location.origin) return
  const message = event.data
  if (message?.type === 'BSTORE_KV_PREFLIGHT') {
    try {
      const result = await chrome.runtime.sendMessage({ type: 'PREFLIGHT', quiet: !!message.quiet })
      window.postMessage({ type: 'BSTORE_KV_PREFLIGHT_RESULT', requestId: message.requestId, ready: !!result?.ready, installed: true, error: result?.error || '' }, location.origin)
    } catch (error) {
      // Tiện ích vừa được tải lại / cập nhật: mã cũ trên trang này mất kết nối -> cần tải lại trang
      const stale = /context invalidated|Receiving end does not exist/i.test(error?.message || '')
      window.postMessage({ type: 'BSTORE_KV_PREFLIGHT_RESULT', requestId: message.requestId, ready: false, installed: true,
        error: stale ? 'Tiện ích Chrome vừa được cập nhật hoặc tải lại. Hãy tải lại trang BeautyStore này (F5) rồi thử lại.' : 'Không kết nối được tiện ích Chrome: ' + (error?.message || 'lỗi không rõ') }, location.origin)
    }
  }
  if (message?.type === 'BSTORE_KV_QUEUE_ORDERS') {
    try {
      const result = await chrome.runtime.sendMessage({ type: 'QUEUE_ORDERS', orders: message.orders, autoStart: !!message.autoStart })
      window.postMessage({ type: 'BSTORE_KV_QUEUE_RESULT', requestId: message.requestId, ...result }, location.origin)
    } catch (error) {
      window.postMessage({ type: 'BSTORE_KV_QUEUE_RESULT', requestId: message.requestId, ok: false, error: error.message || 'Không gửi được sang tiện ích Chrome' }, location.origin)
    }
  }
  // Trang "Hóa đơn chuyển KiotViet" mở ra: gửi lại các kết quả chưa ghi được về máy chủ
  if (message?.type === 'BSTORE_KV_REQUEST_RESULTS') {
    try {
      const r = await chrome.runtime.sendMessage({ type: 'GET_PENDING_RESULTS' })
      for (const result of r?.results || []) window.postMessage({ type: 'BSTORE_KV_RESULT', result }, location.origin)
      const e = await chrome.runtime.sendMessage({ type: 'GET_PENDING_ERRORS' })
      for (const result of e?.errors || []) window.postMessage({ type: 'BSTORE_KV_ERROR', result }, location.origin)
      const h = await chrome.runtime.sendMessage({ type: 'GET_UI_HEALTH' })
      if (h?.health) window.postMessage({ type: 'BSTORE_KV_HEALTH', health: h.health }, location.origin)
    } catch { /* tiện ích chưa sẵn sàng */ }
  }
  // Trang đã ghi lỗi lên máy chủ -> xóa khỏi danh sách lỗi chờ ghi
  if (message?.type === 'BSTORE_KV_ERROR_ACK' && message.orderId != null) {
    try { await chrome.runtime.sendMessage({ type: 'ACK_ERROR', orderId: message.orderId }) } catch { /* bỏ qua */ }
  }
  // Trang đã ghi kết quả lên máy chủ -> xóa khỏi danh sách chờ của tiện ích
  if (message?.type === 'BSTORE_KV_ACK' && message.orderId != null) {
    try { await chrome.runtime.sendMessage({ type: 'ACK_RESULT', orderId: message.orderId }) } catch { /* bỏ qua */ }
  }
  // Trang hỏi trạng thái "máy trạm tự xuất nền" (có đăng nhập / đang bật) để nhường việc cho tiện ích
  if (message?.type === 'BSTORE_KV_STATION_STATUS') {
    try {
      const r = await chrome.runtime.sendMessage({ type: 'STATION_STATUS' })
      window.postMessage({ type: 'BSTORE_KV_STATION_STATUS_RESULT', requestId: message.requestId, ...(r || {}) }, location.origin)
    } catch {
      window.postMessage({ type: 'BSTORE_KV_STATION_STATUS_RESULT', requestId: message.requestId, loggedIn: false, enabled: false }, location.origin)
    }
  }
  // Trang thấy có hóa đơn mới điện thoại gửi (Realtime) -> nhắc tiện ích chạy ngay (gần như tức thì khi web mở)
  if (message?.type === 'BSTORE_KV_STATION_NUDGE') {
    try { await chrome.runtime.sendMessage({ type: 'STATION_NUDGE' }) } catch { /* tiện ích chưa sẵn sàng */ }
  }
  // Trang yêu cầu hủy phiên chuyển đang kẹt trong tiện ích (để nhận hóa đơn mới)
  if (message?.type === 'BSTORE_KV_CLEAR_QUEUE') {
    try {
      const r = await chrome.runtime.sendMessage({ type: 'CLEAR_QUEUE' })
      window.postMessage({ type: 'BSTORE_KV_CLEAR_QUEUE_RESULT', requestId: message.requestId, ...(r || {}) }, location.origin)
    } catch (e) {
      window.postMessage({ type: 'BSTORE_KV_CLEAR_QUEUE_RESULT', requestId: message.requestId, ok: false, error: e.message || 'Không hủy được phiên trong tiện ích' }, location.origin)
    }
  }
})

chrome.runtime.onMessage.addListener((message) => {
  if (message?.type === 'TRANSFER_RESULT') window.postMessage({ type: 'BSTORE_KV_RESULT', result: message.result }, location.origin)
  if (message?.type === 'TRANSFER_ERROR') window.postMessage({ type: 'BSTORE_KV_ERROR', result: message.result }, location.origin)
  if (message?.type === 'UI_HEALTH') window.postMessage({ type: 'BSTORE_KV_HEALTH', health: message.health }, location.origin)
})
