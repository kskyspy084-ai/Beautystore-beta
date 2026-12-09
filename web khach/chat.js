// Hỏi shop: chat trực tiếp với shop (kiểu Messenger / Zalo). Shop trả lời từ mục "Tin nhắn" của web quản lý.
import { html, useState, useEffect, useRef, sb, S, emit, rpc, q, useStore, back, go, Icon, Art, vnd, fmtDate, zaloUrl, telUrl, toast, friendly, uploadChatImage } from './core.js'
import { PushCard } from './push.js'
import { Tile } from './shop.js'

const pad = (n) => String(n).padStart(2, '0')
const hm = (ms) => { const d = new Date(Number(ms)); return pad(d.getHours()) + ':' + pad(d.getMinutes()) }
const sameDay = (a, b) => new Date(Number(a)).toDateString() === new Date(Number(b)).toDateString()
function stamp(ms) {
  const now = Date.now()
  if (sameDay(ms, now)) return hm(ms)
  if (sameDay(ms, now - 86400000)) return 'Hôm qua ' + hm(ms)
  return hm(ms) + ' ' + fmtDate(ms)
}
const QUICK = ['Shop còn hàng sản phẩm này không ạ?', 'Tư vấn giúp mình sản phẩm hợp với da mình', 'Shop giữ hàng giúp mình nhé', 'Shop mở cửa đến mấy giờ ạ?']

/** Số tin shop gửi mà khách chưa xem (cho chấm đỏ ở "Hỏi shop"); gọi 1 lần khi đã đăng nhập */
let unreadCh = null
export async function watchChatUnread() {
  const uid = S.session?.user?.id
  if (!uid || unreadCh) return
  const load = async () => {
    try {
      const r = await q(sb.from('chat_threads').select('unread_customer').eq('auth_id', uid))
      S.chatUnread = r?.[0]?.unread_customer || 0; emit()
    } catch { /* chưa chạy SQL chat: bỏ qua */ }
  }
  await load()
  unreadCh = sb.channel('chat-unread-' + uid)
    .on('postgres_changes', { event: '*', schema: 'public', table: 'chat_threads', filter: 'auth_id=eq.' + uid }, (p) => {
      if (p.new && 'unread_customer' in p.new) { S.chatUnread = p.new.unread_customer || 0; emit() }
    })
    .subscribe()
  document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') load() })
}

function ProductBubble({ p, shop }) {
  return html`<button class="cm-prod" onClick=${() => p.id && go('product/' + p.id)}>
    <${Art} name=${p.name} url=${p.image_url} cls="cm-prod-img" />
    <div class="grow"><div class="cm-prod-name clamp2">${p.name}</div>${p.price > 0 && html`<div class="price small">${vnd(p.price)}</div>`}
      ${shop && p.id && html`<div class="cm-prod-cta">Xem & mua ›</div>`}</div>
  </button>`
}

/** Thẻ sản phẩm shop gửi (trợ lý ảo gợi ý): chỉ có sản phẩm, không chữ, không ảnh */
const isCard = (m) => m && m.sender !== 'customer' && m.product?.id && !m.body && !m.image_url
const catalogCache = new Map()      // id -> dòng v_catalog (giá, còn hàng, ưu đãi mới nhất)
/** Các thẻ sản phẩm liền nhau: hiện thành hàng ngang giống trang shop, có nút "Thêm vào giỏ" */
function ChatCards({ list }) {
  const ids = list.map((m) => m.product.id)
  const [, setN] = useState(0)
  useEffect(() => {
    const need = ids.filter((id) => !catalogCache.has(id))
    if (!need.length) return
    q(sb.from('v_catalog').select('*').in('id', need))
      .then((rows) => { rows.forEach((r) => catalogCache.set(r.id, r)); need.forEach((id) => catalogCache.has(id) || catalogCache.set(id, null)); setN((x) => x + 1) })
      .catch(() => {})
  }, [ids.join(',')])
  return html`<div class="cm-cards hscroll">${list.map((m) => {
    const row = catalogCache.get(m.product.id)
    return row ? html`<${Tile} key=${m.id} p=${row} />`
      : html`<div key=${m.id} class="cm-card-lite"><${ProductBubble} p=${m.product} shop=${row !== null} /></div>`
  })}</div>`
}

/** Xem ảnh to (chạm ra ngoài / nút X để đóng) */
export function Lightbox({ url, onClose }) {
  useEffect(() => {
    const k = (e) => { if (e.key === 'Escape') onClose() }
    window.addEventListener('keydown', k); return () => window.removeEventListener('keydown', k)
  }, [])
  return html`<div class="cm-zoom" onClick=${onClose}>
    <img src=${url} alt="Ảnh" onClick=${(e) => e.stopPropagation()} />
    <button class="cm-zoom-x" aria-label="Đóng" onClick=${onClose}><${Icon} n="close" /></button>
  </div>`
}

/** Đã xem tin: chỉ tính khi khách thật sự đang nhìn màn hình (không thì máy chủ sẽ gửi thông báo) */
function markRead(threadId) {
  if (document.visibilityState !== 'visible') return
  rpc('chat_mark_read').catch(() => {})
  navigator.serviceWorker?.getRegistration('./').then((r) => r?.getNotifications({ tag: 'chat-' + threadId }))
    .then((xs) => xs?.forEach((n) => n.close())).catch(() => {})
}

export function Chat() {
  const st = useStore()
  const s = st.store
  const phone = (s.phone || '').replace(/\D/g, '')
  const [thread, setThread] = useState(null)     // {id, shop_read_at, ...}
  const [msgs, setMsgs] = useState(null)
  const [err, setErr] = useState('')
  const [text, setText] = useState('')
  const [sending, setSending] = useState(false)
  const [product, setProduct] = useState(() => S.chatProduct)
  const [pending, setPending] = useState([])    // ảnh đang gửi: [{key, preview, caption}]
  const [drafts, setDrafts] = useState([])      // ảnh đã chọn, chờ bấm Gửi: [{key, file, preview}]
  const [zoom, setZoom] = useState(null)
  const listRef = useRef(null)
  const inputRef = useRef(null)
  const stick = useRef(true)
  const [bot, setBot] = useState(null)          // trợ lý ảo: {enabled, name}
  const [botTyping, setBotTyping] = useState(false)
  const botTimer = useRef(0)

  const scrollDown = (smooth) => requestAnimationFrame(() => {
    const el = listRef.current
    if (el) el.scrollTo({ top: el.scrollHeight, behavior: smooth ? 'smooth' : 'auto' })
  })
  const add = (m) => setMsgs((xs) => (xs || []).some((x) => x.id === m.id) ? xs : [...(xs || []), m].sort((a, b) => a.id - b.id))

  async function load() {
    try {
      const id = await rpc('chat_my_thread')
      const [t] = await q(sb.from('chat_threads').select('*').eq('id', id))
      const rows = await q(sb.from('chat_messages').select('*').eq('thread_id', id).order('id', { ascending: false }).limit(200))
      setThread(t); setMsgs((rows || []).reverse()); setErr('')
      stick.current = true; scrollDown(false)
      markRead(id)
      return id
    } catch (e) { setErr(friendly(e)); return null }
  }

  useEffect(() => {
    rpc('ai_bot_status').then((b) => setBot(b?.enabled ? b : null)).catch(() => {})   // chưa chạy SQL trợ lý: bỏ qua
    return () => clearTimeout(botTimer.current)
  }, [])

  // Trợ lý ảo trả lời: đợi khách ngừng gõ một chút (gửi dồn nhiều tin thì trả lời một lần)
  function askBot() {
    if (!bot?.enabled || !s.imageServer) return
    clearTimeout(botTimer.current)
    botTimer.current = setTimeout(async () => {
      setBotTyping(true); scrollDown(true)
      try {
        const { data } = await sb.auth.getSession()
        const token = data.session?.access_token
        if (!token) return
        const r = await fetch(s.imageServer + '/ai-reply', { method: 'POST', headers: { Authorization: 'Bearer ' + token } })
        const j = await r.json().catch(() => ({}))
        if (!r.ok) { console.warn('Trợ lý ảo:', j.error || r.status); return }
        for (const m of j.messages || []) add(m)
        if (j.messages?.length) { stick.current = true; scrollDown(true) }
      } catch (e) { console.warn('Trợ lý ảo:', e) } finally { setBotTyping(false) }
    }, 1200)
  }

  useEffect(() => {
    let ch = null, alive = true
    load().then((id) => {
      if (!id || !alive) return
      ch = sb.channel('chat-' + id)
        .on('postgres_changes', { event: 'INSERT', schema: 'public', table: 'chat_messages', filter: 'thread_id=eq.' + id }, (p) => {
          add(p.new)
          if (p.new.bot && p.new.body) setBotTyping(false)
          if (p.new.sender === 'shop') markRead(id)
          if (stick.current || p.new.sender === 'customer') scrollDown(true)
        })
        .on('postgres_changes', { event: 'UPDATE', schema: 'public', table: 'chat_threads', filter: 'id=eq.' + id }, (p) => setThread(p.new))
        .subscribe()
    })
    // mở lại trang (điện thoại khóa màn hình / chuyển app) -> tải lại cho chắc đủ tin
    const onVis = () => { if (document.visibilityState === 'visible') load() }
    document.addEventListener('visibilitychange', onVis)
    return () => { alive = false; if (ch) sb.removeChannel(ch); document.removeEventListener('visibilitychange', onVis) }
  }, [])

  // Bàn phím điện thoại bật lên: khung chat co theo phần màn hình còn thấy (iPhone), giữ tin mới nhất trong tầm nhìn
  const boxRef = useRef(null)
  useEffect(() => {
    const vv = window.visualViewport
    if (!vv) return
    const f = () => {
      const el = boxRef.current
      if (el && innerWidth < 900) { el.style.height = vv.height + 'px'; el.style.top = vv.offsetTop + 'px' }
      else if (el) { el.style.height = ''; el.style.top = '' }
      if (stick.current) scrollDown(false)
    }
    f()
    vv.addEventListener('resize', f); vv.addEventListener('scroll', f)
    return () => { vv.removeEventListener('resize', f); vv.removeEventListener('scroll', f) }
  }, [])

  // Gửi: ảnh đang chờ (nếu có) + chữ + sản phẩm. Mỗi ảnh một tin; chữ đi kèm ảnh cuối, sản phẩm đi kèm tin đầu.
  async function send(body = text) {
    const b = body.trim()
    const imgs = drafts
    if ((!b && !product && !imgs.length) || sending) return
    setSending(true)
    const keepText = text
    setText(''); setDrafts([]); if (inputRef.current) inputRef.current.style.height = ''
    stick.current = true
    let prod = product?.id || null
    const failed = []
    try {
      if (!imgs.length) {
        add(await rpc('chat_send', { p_body: b, p_product_id: prod }))
        prod = null
      } else {
        setPending(imgs.map((d, i) => ({ ...d, caption: i === imgs.length - 1 ? b : '' }))); scrollDown(true)
        for (let i = 0; i < imgs.length; i++) {
          const d = imgs[i]
          try {
            const url = await uploadChatImage(d.file)
            add(await rpc('chat_send', { p_body: i === imgs.length - 1 ? b : '', p_product_id: prod, p_image: url }))
            prod = null
            URL.revokeObjectURL(d.preview)
          } catch (e) { failed.push(d); toast(friendly(e)) }
          setPending((xs) => xs.filter((x) => x.key !== d.key)); scrollDown(true)
        }
      }
      if (!prod) { setProduct(null); S.chatProduct = null }
      if (failed.length) { setDrafts(failed); setText(keepText) }   // ảnh lỗi: giữ lại để gửi lại
      if (failed.length < imgs.length || !imgs.length) askBot()
    } catch (e) { toast(friendly(e)); setDrafts(imgs); setText(keepText) } finally {
      setPending([]); setSending(false); scrollDown(true); inputRef.current?.focus()
    }
  }

  // Chọn / dán ảnh: vào hàng chờ phía trên ô nhắn tin, gõ thêm chữ rồi bấm Gửi
  function addDrafts(files) {
    const fs = [...(files || [])].filter((x) => x.type?.startsWith('image/'))
    if (!fs.length) return
    setDrafts((xs) => {
      const room = 6 - xs.length
      if (fs.length > room) toast('Mỗi lần gửi tối đa 6 ảnh')
      return [...xs, ...fs.slice(0, Math.max(0, room)).map((file) => ({ key: Math.random().toString(36).slice(2), file, preview: URL.createObjectURL(file) }))]
    })
    setTimeout(() => inputRef.current?.focus(), 50)
  }
  const dropDraft = (k) => setDrafts((xs) => xs.filter((x) => { if (x.key === k) URL.revokeObjectURL(x.preview); return x.key !== k }))
  const onPaste = (e) => {
    const fs = [...(e.clipboardData?.files || [])].filter((x) => x.type.startsWith('image/'))
    if (fs.length && s.imageServer) { e.preventDefault(); addDrafts(fs) }
  }
  const onImgLoad = () => { if (stick.current) scrollDown(false) }

  const onKey = (e) => { if (e.key === 'Enter' && !e.shiftKey && !e.isComposing && matchMedia('(pointer: fine)').matches) { e.preventDefault(); send() } }
  const grow = (e) => { const el = e.target; setText(el.value); el.style.height = ''; el.style.height = Math.min(120, el.scrollHeight) + 'px' }
  const onScroll = () => { const el = listRef.current; if (el) stick.current = el.scrollHeight - el.scrollTop - el.clientHeight < 80 }

  // Tin cuối của khách đã được shop xem chưa
  const lastMine = msgs ? [...msgs].reverse().find((m) => m.sender === 'customer') : null
  const lastIsMine = !!msgs?.length && msgs[msgs.length - 1].sender === 'customer'
  const seen = lastIsMine && thread?.shop_read_at && thread.shop_read_at >= lastMine.created_at
  const lastBot = !!msgs?.length && !!msgs[msgs.length - 1].bot && !botTyping

  return html`<div class="cm" ref=${boxRef}>
    <div class="cm-head">
      <button class="iconbtn" aria-label="Quay lại" onClick=${() => back('home')}><${Icon} n="back" /></button>
      <div class="cm-ava"><${Icon} n="store" size="22px" /><span class="cm-dot"></span></div>
      <div class="grow"><div class="bold nowrap" style="overflow:hidden;text-overflow:ellipsis">${s.name || 'Mỹ Phẩm Loan Phương'}</div>
        <div class="xs muted">${bot ? `${bot.name || 'Trợ lý ảo'} trả lời ngay · nhân viên hỗ trợ trong giờ mở cửa` : 'Shop trả lời trong giờ mở cửa'}</div></div>
      ${phone && html`<a class="iconbtn" aria-label="Gọi cho shop" href=${telUrl(phone)}><${Icon} n="phone" /></a>`}
      ${phone && html`<a class="iconbtn cm-zalo" aria-label="Nhắn Zalo" href=${zaloUrl(phone)} target="_blank" rel="noopener">Zalo</a>`}
    </div>

    <div class="cm-push"><${PushCard} compact chat /></div>
    <div class="cm-list" ref=${listRef} onScroll=${onScroll}>
      ${err ? html`<div class="cm-empty"><div class="bad">${err}</div><button class="btn out sm" onClick=${load}>Thử lại</button></div>`
        : !msgs ? html`<div class="cm-empty muted">Đang tải...</div>`
        : !msgs.length ? html`<div class="cm-empty">
            <div class="cm-ava big"><${Icon} n="chat" size="30px" /></div>
            <div class="bold">Chào bạn! Shop có thể giúp gì ạ?</div>
            <div class="small muted">${bot ? `${bot.name || 'Trợ lý ảo'} trả lời ngay về sản phẩm, giá, ưu đãi, cách chăm sóc da. Cần gặp nhân viên cứ nhắn nhé.` : 'Hỏi về sản phẩm, giữ hàng, tư vấn chăm sóc da… Shop sẽ trả lời ngay tại đây.'}</div>
            <div class="cm-quick">${QUICK.map((t) => html`<button onClick=${() => send(t)} disabled=${sending}>${t}</button>`)}</div>
          </div>`
        : msgs.map((m, i) => {
            const prev = msgs[i - 1], next = msgs[i + 1]
            // Nhiều thẻ sản phẩm liền nhau: gom thành một hàng ngang (vẽ ở thẻ đầu, bỏ qua các thẻ sau)
            if (isCard(m) && isCard(prev) && m.created_at - prev.created_at < 5 * 60000) return null
            if (isCard(m)) {
              const run = [m]
              for (let j = i + 1; isCard(msgs[j]) && msgs[j].created_at - msgs[j - 1].created_at < 5 * 60000; j++) run.push(msgs[j])
              const gap = !prev || m.created_at - prev.created_at > 30 * 60000 || !sameDay(m.created_at, prev.created_at)
              return html`<div key=${m.id}>${gap && html`<div class="cm-time">${stamp(m.created_at)}</div>`}<${ChatCards} list=${run} /></div>`
            }
            const gap = !prev || m.created_at - prev.created_at > 30 * 60000 || !sameDay(m.created_at, prev.created_at)
            const mine = m.sender === 'customer'
            const first = gap || prev.sender !== m.sender
            const last = !next || next.sender !== m.sender || next.created_at - m.created_at > 30 * 60000
            return html`<div key=${m.id}>
              ${gap && html`<div class="cm-time">${stamp(m.created_at)}</div>`}
              ${!mine && first && m.staff_name && html`<div class="cm-who">${m.staff_name}</div>`}
              <div class=${'cm-row' + (mine ? ' me' : '') + (last ? ' last' : '')}>
                <div class=${'cm-bub' + (m.image_url && !m.body && !m.product ? ' img-only' : '')} title=${stamp(m.created_at)}>
                  ${m.product && html`<${ProductBubble} p=${m.product} shop=${!mine} />`}
                  ${m.image_url && html`<button class="cm-img" onClick=${() => setZoom(m.image_url)}><img src=${m.image_url} alt="Ảnh" loading="lazy" onLoad=${onImgLoad} /></button>`}
                  ${m.body && html`<div class="cm-text">${m.body}</div>`}
                </div>
              </div>
            </div>`
          })}
      ${pending.map((p) => html`<div key=${p.key} class="cm-row me last"><div class=${'cm-bub' + (p.caption ? '' : ' img-only')}><div class="cm-img sending"><img src=${p.preview} alt="" onLoad=${onImgLoad} /><span class="spin"></span></div>${p.caption && html`<div class="cm-text">${p.caption}</div>`}</div></div>`)}
      ${lastIsMine && !pending.length && !botTyping && html`<div class="cm-seen">${seen ? 'Shop đã xem' : 'Đã gửi'}</div>`}
      ${botTyping && html`<div class="cm-row last"><div class="cm-bub cm-typing" aria-label="Đang trả lời"><span></span><span></span><span></span></div></div>`}
      ${lastBot && !sending && html`<div class="cm-quick cm-staff"><button onClick=${() => send('Cho mình gặp nhân viên ạ')}>Gặp nhân viên</button></div>`}
    </div>

    <div class="cm-foot">
      ${product && html`<div class="cm-attach">
        <${Art} name=${product.name} url=${product.image_url} cls="cm-prod-img" />
        <div class="grow"><div class="xs muted">Hỏi về sản phẩm</div><div class="small bold clamp2">${product.name}</div></div>
        <button class="iconbtn" aria-label="Bỏ sản phẩm" onClick=${() => { setProduct(null); S.chatProduct = null }}><${Icon} n="close" /></button>
      </div>`}
      ${drafts.length > 0 && html`<div class="cm-drafts">
        ${drafts.map((d) => html`<div key=${d.key} class="cm-draft"><img src=${d.preview} alt="" />
          <button aria-label="Bỏ ảnh" onClick=${() => dropDraft(d.key)}><${Icon} n="close" /></button></div>`)}
        ${drafts.length < 6 && html`<label class="cm-draft add" aria-label="Thêm ảnh"><span>+</span>
          <input type="file" accept="image/*" multiple hidden onChange=${(e) => { addDrafts(e.target.files); e.target.value = '' }} /></label>`}
      </div>`}
      <div class="cm-compose">
        ${s.imageServer && !err && html`<label class="cm-pick" aria-label="Gửi ảnh"><${Icon} n="image" />
          <input type="file" accept="image/*" multiple hidden onChange=${(e) => { addDrafts(e.target.files); e.target.value = '' }} /></label>`}
        <textarea ref=${inputRef} rows="1" placeholder=${drafts.length ? 'Thêm lời nhắn cho ảnh...' : 'Nhắn tin cho shop...'} value=${text} onInput=${grow} onKeyDown=${onKey} onPaste=${onPaste}
          onFocus=${() => { stick.current = true; setTimeout(() => scrollDown(false), 300) }} maxlength="2000"></textarea>
        <button class="cm-send" aria-label="Gửi" disabled=${sending || (!text.trim() && !product && !drafts.length) || !!err} onClick=${() => send()}><${Icon} n="send" /></button>
      </div>
    </div>
    ${zoom && html`<${Lightbox} url=${zoom} onClose=${() => setZoom(null)} />`}
  </div>`
}
