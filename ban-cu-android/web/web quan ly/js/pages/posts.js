import { html, useState, useEffect, useAsync, q, rpc, sb, fmtDate, fmtDateTime, dayStart, DAY, toast, attempt, Modal, Field, Loading, Chips, Tag, DateInput } from '../lib.js'

const thisMonth = () => new Date().getMonth() + 1
/** Kết quả gửi thông báo đẩy của bài */
const pushInfo = (p) => !p.pushed_at ? (p.push === false ? ' • không gửi thông báo' : '') : p.push_result ? ` • 🔔 đã gửi ${p.push_result.sent}/${p.push_result.total} điện thoại` : ' • 🔔 đang gửi'

/** Tin / banner hiển thị trên app khách hàng */
export function Posts() {
  const { data, loading, reload } = useAsync(() => q(sb.from('posts').select('*').order('created_at', { ascending: false }).limit(200)))
  const [editing, setEditing] = useState(null)
  const stats = useAsync(() => rpc('push_stats').catch(() => null))
  const now = Date.now()
  async function remove(p) {
    if (!confirm(`Xóa "${p.title}"? Bài sẽ không còn hiện trên app khách.`)) return
    if (await attempt(() => q(sb.from('posts').delete().eq('id', p.id)), 'Đã xóa') !== undefined) reload()
  }
  return html`<div class="col">
    <div class="row"><h1 class="grow" style="margin:0">Bài đăng & banner</h1><button onClick=${() => setEditing({ kind: 'NEWS', title: '', body: '', published: true, push: true, start_at: null, end_at: null, customer_ids: [] })}>+ Bài mới</button></div>
    <div class="small muted">Banner hiện ở trang chủ app khách; tin hiện ở mục "Tin từ shop" trong tab Ưu đãi.
      ${stats.data && html` 🔔 ${stats.data.devices} điện thoại (${stats.data.customers} khách đã xác minh) đang nhận thông báo.`}</div>
    ${loading && !data ? html`<${Loading} />` : !data.length ? html`<div class="muted">Chưa có bài đăng.</div>` : data.map((p) => {
      const showing = p.published && (!p.start_at || p.start_at <= now) && (!p.end_at || p.end_at >= now)
      return html`<div class="card row"><div class="grow">
        <${Tag} cls="pri">${p.kind === 'BANNER' ? 'Banner' : 'Tin'}<//> <${Tag} cls=${showing ? 'ok' : ''}>${showing ? 'Đang hiển thị' : 'Không hiển thị'}<//>
        <${Tag} cls=${(p.customer_ids || []).length ? 'warn' : ''}>${(p.customer_ids || []).length ? `Gửi riêng ${p.customer_ids.length} khách` : 'Tất cả khách'}<//>
        <div><b>${p.title}</b></div><div class="small muted" style="white-space:pre-line">${(p.body || '').slice(0, 200)}</div>
        <div class="small muted">${fmtDate(p.created_at)}${p.end_at ? ' • đến ' + fmtDate(p.end_at) : ''}${pushInfo(p)}</div></div>
        <button class="ghost sm" onClick=${() => setEditing(p)}>Sửa</button><button class="ghost sm" onClick=${() => remove(p)}>Xóa</button></div>`
    })}
    ${editing && html`<${PostForm} p=${editing} onClose=${() => setEditing(null)} onSaved=${() => { setEditing(null); reload() }} />`}
  </div>`
}

function PostForm({ p, onClose, onSaved }) {
  const [f, setF] = useState({ ...p, limited: !!(p.start_at || p.end_at), start_day: dayStart(p.start_at ? new Date(p.start_at) : new Date()),
    end_day: dayStart(p.end_at ? new Date(p.end_at) : new Date(Date.now() + 7 * DAY)) })
  const set = (k, v) => setF((o) => ({ ...o, [k]: v }))
  // ----- Đối tượng: tất cả khách / khách được chọn -----
  const [selectedOnly, setSelectedOnly] = useState((p.customer_ids || []).length > 0)
  const [picked, setPicked] = useState([])          // [{ id, name, phone }]
  const [term, setTerm] = useState('')
  const [found, setFound] = useState([])
  useEffect(() => {
    const ids = p.customer_ids || []
    if (!ids.length) return
    q(sb.from('customers').select('id,name,phone').in('id', ids))
      .then((rows) => setPicked(ids.map((id) => rows.find((r) => r.id === id) || { id, name: 'Khách #' + id, phone: '' }))).catch(() => {})
  }, [])
  useEffect(() => {
    const t = term.trim()
    if (t.length < 2) { setFound([]); return }
    const h = setTimeout(() => q(sb.from('customers').select('id,name,phone').or(`name.ilike.%${t}%,phone.ilike.%${t}%`).limit(8))
      .then(setFound).catch(() => {}), 300)
    return () => clearTimeout(h)
  }, [term])
  async function save() {
    if (!f.title.trim()) return toast('Vui lòng nhập tiêu đề', true)
    if (selectedOnly && !picked.length) return toast('Hãy chọn ít nhất một khách hoặc chọn Tất cả khách', true)
    if (f.limited && f.end_day < f.start_day) return toast('Ngày kết thúc phải sau ngày bắt đầu', true)
    const row = { kind: f.kind, title: f.title.trim(), body: (f.body || '').trim(), published: f.published, push: f.push !== false,
      start_at: f.limited ? f.start_day : null, end_at: f.limited ? f.end_day + DAY - 1 : null,
      customer_ids: selectedOnly ? picked.map((c) => c.id) : [] }
    const r = await attempt(() => f.id ? q(sb.from('posts').update(row).eq('id', f.id)) : q(sb.from('posts').insert(row)), 'Đã lưu bài đăng')
    if (r !== undefined) onSaved()
  }
  return html`<${Modal} title=${f.id ? 'Sửa bài đăng' : 'Bài mới'} onClose=${onClose}><div class="col">
    <${Chips} items=${[['BANNER', 'Banner trang chủ'], ['NEWS', 'Tin từ shop']]} value=${f.kind} onChange=${(v) => set('kind', v)} />
    <${Field} label="Tiêu đề"><input value=${f.title} onInput=${(e) => set('title', e.target.value)} /><//>
    <${Field} label="Nội dung"><textarea rows="5" value=${f.body} onInput=${(e) => set('body', e.target.value)}></textarea><//>
    <label class="row"><input type="checkbox" checked=${f.published} onChange=${(e) => set('published', e.target.checked)} style="width:auto" />Hiển thị trên app khách</label>
    ${f.pushed_at ? html`<div class="small muted">🔔 Đã gửi thông báo lên điện thoại lúc ${fmtDateTime(f.pushed_at)}${pushInfo(f)}</div>`
      : html`<label class="row"><input type="checkbox" checked=${f.push !== false} onChange=${(e) => set('push', e.target.checked)} style="width:auto" />🔔 Gửi thông báo lên điện thoại khách khi bài bắt đầu hiển thị</label>`}
    <${Field} label="Ai thấy bài này"><${Chips} items=${[[false, 'Tất cả khách'], [true, 'Khách được chọn']]} value=${selectedOnly} onChange=${setSelectedOnly} /><//>
    ${selectedOnly && html`<div class="col card" style="padding:10px">
      <div class="small muted">Chỉ khách đã xác minh tài khoản app mới thấy bài riêng.</div>
      <div><button class="soft sm" onClick=${async () => {
        const mm = String(thisMonth()).padStart(2, '0')
        const rows = await q(sb.from('customers').select('id,name,phone').like('birthday', `%-${mm}-%`).limit(2000)).catch(() => [])
        if (!rows.length) return toast('Chưa có khách nào sinh nhật tháng ' + thisMonth())
        setPicked((l) => [...l, ...rows.filter((r) => !l.some((x) => x.id === r.id))])
        toast(`Đã thêm ${rows.length} khách sinh nhật tháng ${thisMonth()}`)
      }}>🎂 Thêm khách sinh nhật tháng ${thisMonth()}</button></div>
      <input placeholder="Tìm khách (tên hoặc số điện thoại)" value=${term} onInput=${(e) => setTerm(e.target.value)} />
      ${found.filter((c) => !picked.some((x) => x.id === c.id)).map((c) => html`<div class="row click" style="padding:6px;border-bottom:1px solid var(--line);cursor:pointer"
        onClick=${() => { setPicked((l) => [...l, c]); setTerm('') }}><span class="grow">${c.name} • ${c.phone}</span><span class="small">+ Chọn</span></div>`)}
      ${picked.length ? html`<b class="small">Đã chọn ${picked.length} khách</b>
        <div class="chips">${picked.map((c) => html`<span class="chip on">${c.name}${c.phone ? ' • ' + c.phone : ''}
          <a style="margin-left:6px;cursor:pointer" onClick=${() => setPicked((l) => l.filter((x) => x.id !== c.id))}>×</a></span>`)}</div>`
        : html`<div class="small" style="color:#b42318">Chưa chọn khách nào</div>`}
    </div>`}
    <label class="row"><input type="checkbox" checked=${f.limited} onChange=${(e) => set('limited', e.target.checked)} style="width:auto" />Chỉ hiện trong khoảng thời gian</label>
    ${f.limited && html`<div class="grid g2"><${Field} label="Từ ngày"><${DateInput} value=${f.start_day} onChange=${(v) => set('start_day', v)} /><//>
      <${Field} label="Đến hết ngày"><${DateInput} value=${f.end_day} onChange=${(v) => set('end_day', v)} /><//></div>`}
    <div class="row"><div class="grow"></div><button class="ghost" onClick=${onClose}>Hủy</button><button onClick=${save}>Lưu</button></div>
  </div><//>`
}
