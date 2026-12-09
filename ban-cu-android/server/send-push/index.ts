// Edge Function "send-push": gửi thông báo đẩy của 1 bài đăng lên điện thoại khách (Web Push).
// Được cơ sở dữ liệu gọi (trigger / lịch 5 phút, xem server/thong_bao_day.sql) với { post_id }.
// Mỗi bài chỉ gửi 1 lần: hàm "nhận" bài bằng cách ghi pushed_at trước khi gửi.
// Khóa VAPID tự tạo lần đầu và lưu trong bảng push_keys (không cần nhập khóa bằng tay).
// Triển khai: Supabase > Edge Functions > send-push, TẮT "Verify JWT" (hàm không làm gì ngoài gửi bài đến hạn).
import webpush from 'npm:web-push@3.6.7'
import { createClient } from 'npm:@supabase/supabase-js@2.45.4'

const SUBJECT = 'https://mploanphuong.netlify.app'
const json = (o: unknown, status = 200) => new Response(JSON.stringify(o), { status, headers: { 'Content-Type': 'application/json' } })

Deno.serve(async (req) => {
  let postId = 0
  try { postId = Number((await req.json())?.post_id) } catch { /* bỏ qua */ }
  if (!Number.isInteger(postId) || postId <= 0) return json({ error: 'post_id?' }, 400)

  const sb = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!, { auth: { persistSession: false } })
  const now = Date.now()

  // Khóa VAPID (tạo lần đầu)
  let { data: keys } = await sb.from('push_keys').select('public_key,private_key').eq('id', 1).maybeSingle()
  if (!keys) {
    const k = webpush.generateVAPIDKeys()
    await sb.from('push_keys').upsert({ id: 1, public_key: k.publicKey, private_key: k.privateKey }, { onConflict: 'id', ignoreDuplicates: true })
    keys = (await sb.from('push_keys').select('public_key,private_key').eq('id', 1).single()).data
  }
  webpush.setVapidDetails(SUBJECT, keys!.public_key, keys!.private_key)

  // Nhận bài (chỉ bài đang hiển thị, cần gửi, chưa gửi)
  const { data: cur } = await sb.from('posts').select('start_at,end_at').eq('id', postId).maybeSingle()
  if (!cur || (cur.start_at && cur.start_at > now) || (cur.end_at && cur.end_at < now)) return json({ skipped: true })
  const { data: claimed, error } = await sb.from('posts').update({ pushed_at: now })
    .eq('id', postId).is('pushed_at', null).eq('push', true).eq('published', true)
    .select('id,kind,title,body,customer_ids')
  if (error) return json({ error: error.message }, 500)
  const post = claimed?.[0]
  if (!post) return json({ skipped: true })

  // Người nhận
  let subsQ = sb.from('push_subscriptions').select('endpoint,p256dh,auth')
  const ids: number[] = post.customer_ids || []
  if (ids.length) {
    const { data: accs } = await sb.from('customer_accounts').select('auth_id').in('customer_id', ids)
    const authIds = (accs || []).map((a) => a.auth_id)
    if (!authIds.length) {
      await sb.from('posts').update({ push_result: { total: 0, sent: 0, failed: 0, removed: 0, at: now } }).eq('id', post.id)
      return json({ total: 0 })
    }
    subsQ = subsQ.in('auth_id', authIds)
  }
  const { data: subs } = await subsQ

  const body = String(post.body || '').replace(/\s+/g, ' ').trim()
  const payload = JSON.stringify({
    title: post.title,
    body: body.length > 180 ? body.slice(0, 177) + '...' : body,
    tag: 'post-' + post.id,
    url: ids.length ? '#/home' : '#/offers'
  })

  let sent = 0, failed = 0, removed = 0
  const list = subs || []
  for (let i = 0; i < list.length; i += 25) {
    await Promise.all(list.slice(i, i + 25).map(async (s) => {
      try {
        await webpush.sendNotification({ endpoint: s.endpoint, keys: { p256dh: s.p256dh, auth: s.auth } }, payload, { TTL: 3 * 86400, urgency: 'normal' })
        sent++
        await sb.from('push_subscriptions').update({ last_ok_at: Date.now() }).eq('endpoint', s.endpoint)
      } catch (e) {
        const code = (e as { statusCode?: number })?.statusCode
        if (code === 404 || code === 410) { removed++; await sb.from('push_subscriptions').delete().eq('endpoint', s.endpoint) } else failed++
      }
    }))
  }
  const result = { total: list.length, sent, failed, removed, at: now }
  await sb.from('posts').update({ push_result: result }).eq('id', post.id)
  return json(result)
})
