// Edge Function "send-chat-push": báo tin nhắn mới lên điện thoại (Web Push).
// Cơ sở dữ liệu gọi với { message_id } mỗi khi có tin mới (xem server/thong_bao_tin_nhan.sql).
//   khách nhắn  -> mọi máy nhân viên đã bật thông báo trên web quản lý
//   shop trả lời -> các máy của khách đó đã bật thông báo trên trang khách
import webpush from 'npm:web-push@3.6.7'
import { createClient } from 'npm:@supabase/supabase-js@2.45.4'

const SUBJECT = 'https://mploanphuong.netlify.app'
const json = (o: unknown, status = 200) => new Response(JSON.stringify(o), { status, headers: { 'Content-Type': 'application/json' } })

Deno.serve(async (req) => {
  let id = 0
  try { id = Number((await req.json())?.message_id) } catch { /* bỏ qua */ }
  if (!Number.isInteger(id) || id <= 0) return json({ error: 'message_id?' }, 400)

  const sb = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!, { auth: { persistSession: false } })

  // Nhận tin (mỗi tin báo 1 lần, chỉ tin trong 10 phút gần đây)
  const { data: claimed, error } = await sb.from('chat_messages').update({ pushed_at: Date.now() })
    .eq('id', id).is('pushed_at', null).gte('created_at', Date.now() - 10 * 60000)
    .select('id,thread_id,sender,body,image_url,product,created_at')
  if (error) return json({ error: error.message }, 500)
  const m = claimed?.[0]
  if (!m) return json({ skipped: 'đã báo hoặc tin cũ' })

  // Chờ một chút: gửi liền nhiều ảnh thì chỉ báo tin cuối; khách đang mở khung chat thì đã xem rồi, khỏi báo
  await new Promise((r) => setTimeout(r, 2500))
  const { data: newer } = await sb.from('chat_messages').select('id').eq('thread_id', m.thread_id).eq('sender', m.sender).gt('id', m.id).limit(1)
  if (newer?.length) return json({ skipped: 'có tin mới hơn' })
  const { data: t } = await sb.from('chat_threads').select('id,auth_id,name,customer_read_at').eq('id', m.thread_id).maybeSingle()
  if (!t) return json({ skipped: 'không có cuộc trò chuyện' })
  const toStaff = m.sender === 'customer'
  if (!toStaff && t.customer_read_at && t.customer_read_at >= m.created_at) return json({ skipped: 'khách đã xem' })

  // Người nhận
  const table = toStaff ? 'staff_push_subscriptions' : 'push_subscriptions'
  let authIds = [t.auth_id]
  if (toStaff) {
    const { data: staff } = await sb.from('users').select('auth_id').eq('active', true)
    authIds = (staff || []).map((u) => u.auth_id).filter(Boolean)
  }
  const { data: subs, error: e2 } = await sb.from(table).select('endpoint,p256dh,auth').in('auth_id', authIds)
  if (e2) return json({ error: e2.message }, 500)
  if (!subs?.length) return json({ total: 0 })

  const { data: keys } = await sb.from('push_keys').select('public_key,private_key').eq('id', 1).maybeSingle()
  if (!keys) return json({ error: 'Chưa có khóa thông báo (push_keys)' }, 500)
  webpush.setVapidDetails(SUBJECT, keys.public_key, keys.private_key)

  const text = String(m.body || '').replace(/\s+/g, ' ').trim()
  const body = text || (m.image_url ? '📷 Đã gửi ảnh' : m.product?.name ? 'Hỏi sản phẩm: ' + m.product.name : 'Tin nhắn mới')
  const payload = JSON.stringify({
    title: toStaff ? '💬 ' + (t.name || 'Khách') : '💬 Shop trả lời bạn',
    body: body.length > 160 ? body.slice(0, 157) + '...' : body,
    tag: 'chat-' + t.id,
    renotify: true,
    url: toStaff ? '#/chat/' + t.id : '#/chat'
  })

  let sent = 0, failed = 0, removed = 0
  await Promise.all(subs.map(async (s) => {
    try {
      await webpush.sendNotification({ endpoint: s.endpoint, keys: { p256dh: s.p256dh, auth: s.auth } }, payload, { TTL: 86400, urgency: 'high' })
      sent++
      await sb.from(table).update({ last_ok_at: Date.now() }).eq('endpoint', s.endpoint)
    } catch (e) {
      const code = (e as { statusCode?: number })?.statusCode
      if (code === 404 || code === 410) { removed++; await sb.from(table).delete().eq('endpoint', s.endpoint) }
      else { failed++; console.error('push', code, (e as Error)?.message) }
    }
  }))
  return json({ total: subs.length, sent, failed, removed })
})
