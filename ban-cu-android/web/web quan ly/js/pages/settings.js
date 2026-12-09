import { html, useState, useRef, app, saveSetting, attempt, Field, MoneyInput, Chips, sb, q, toast, imageServer, importImageToServer, num } from '../lib.js'

export function Settings() {
  const s = app.settings
  const [info, setInfo] = useState({ ...s.store_info })
  const [bill, setBill] = useState({ ...s.bill })
  const [taxCfg, setTaxCfg] = useState({ ...s.tax })
  const [days, setDays] = useState(s.expiry_warning_days)
  const [pw, setPw] = useState('')
  const setI = (k) => (e) => setInfo({ ...info, [k]: e.target.value })

  async function saveAll() {
    const vat = Number(String(taxCfg.vat).replace(',', '.')), pit = Number(String(taxCfg.pit).replace(',', '.'))
    if (!(vat >= 0 && vat <= 100 && pit >= 0 && pit <= 100)) return toast('Tỷ lệ thuế không hợp lệ', true)
    await attempt(async () => {
      await saveSetting('store_info', { name: info.name.trim(), address: info.address.trim(), taxCode: info.taxCode.trim(), location: info.location.trim(), representative: info.representative.trim() })
      await saveSetting('bill', { phone: bill.phone.trim(), footer: bill.footer.trim() })
      await saveSetting('tax', { vat, pit, threshold: Number(taxCfg.threshold) || 0, methods: taxCfg.methods })
      await saveSetting('expiry_warning_days', String(days))
    }, 'Đã lưu. Các điện thoại sẽ nhận cài đặt mới trong vòng 15 giây.')
  }
  async function changePassword() {
    if (pw.length < 6) return toast('Mật khẩu tối thiểu 6 ký tự', true)
    const ok = await attempt(() => q(sb.auth.updateUser({ password: pw })), 'Đã đổi mật khẩu')
    if (ok !== undefined) setPw('')
  }
  return html`<div class="col" style="max-width:820px">
    <h1>Cài đặt cửa hàng</h1>
    <div class="card col"><h2 style="margin:0">Thông tin hộ kinh doanh (in trên hóa đơn và sổ thuế)</h2>
      <div class="grid g2">
        <${Field} label="Tên hộ / cửa hàng"><input value=${info.name} onInput=${setI('name')} /><//>
        <${Field} label="Mã số thuế"><input value=${info.taxCode} onInput=${setI('taxCode')} /><//>
        <${Field} label="Địa chỉ"><input value=${info.address} onInput=${setI('address')} /><//>
        <${Field} label="Địa điểm kinh doanh"><input value=${info.location} onInput=${setI('location')} /><//>
        <${Field} label="Người đại diện (ký sổ thuế)"><input value=${info.representative} onInput=${setI('representative')} /><//>
        <${Field} label="Số điện thoại cửa hàng"><input value=${bill.phone} onInput=${(e) => setBill({ ...bill, phone: e.target.value })} /><//>
      </div>
      <${Field} label="Lời cảm ơn cuối hóa đơn"><input value=${bill.footer} placeholder="VD: Cảm ơn quý khách! Đổi trả trong 7 ngày kèm hóa đơn." onInput=${(e) => setBill({ ...bill, footer: e.target.value })} /><//>
    </div>
    <div class="card col"><h2 style="margin:0">Thuế (sổ S2a-HKD)</h2>
      <div class="grid g3">
        <${Field} label="Thuế GTGT (%)"><input value=${taxCfg.vat} onInput=${(e) => setTaxCfg({ ...taxCfg, vat: e.target.value })} /><//>
        <${Field} label="Thuế TNCN (%)"><input value=${taxCfg.pit} onInput=${(e) => setTaxCfg({ ...taxCfg, pit: e.target.value })} /><//>
        <${Field} label="Ngưỡng doanh thu năm miễn TNCN"><${MoneyInput} value=${taxCfg.threshold} onChange=${(v) => setTaxCfg({ ...taxCfg, threshold: v })} /><//>
      </div>
      <div class="small muted">Hình thức thanh toán tính vào sổ thuế:</div>
      <div class="chips">${['Tiền mặt', 'Chuyển khoản', 'Quẹt thẻ', 'Ví điện tử'].map((m) => html`<button class=${'chip' + (taxCfg.methods.includes(m) ? ' on' : '')}
        onClick=${() => setTaxCfg({ ...taxCfg, methods: taxCfg.methods.includes(m) ? taxCfg.methods.filter((x) => x !== m) : [...taxCfg.methods, m] })}>${m}</button>`)}</div>
    </div>
    <div class="card col"><h2 style="margin:0">Cảnh báo hạn sử dụng</h2>
      <${Chips} items=${[30, 60, 90, 120, 180].map((d) => [d, d + ' ngày'])} value=${Number(days)} onChange=${setDays} /></div>
    <button class="big" onClick=${saveAll}>Lưu cài đặt</button>
    <${ImageServerCard} />
    <div class="card col"><h2 style="margin:0">Đổi mật khẩu của bạn</h2>
      <div class="row"><input type="password" class="grow" placeholder="Mật khẩu mới (tối thiểu 6 ký tự)" value=${pw} onInput=${(e) => setPw(e.target.value)} />
        <button onClick=${changePassword}>Đổi mật khẩu</button></div></div>
  </div>`
}

/** Máy chủ ảnh riêng (Cloudflare Worker + kho R2): địa chỉ, kiểm tra kết nối, chuyển ảnh cũ sang */
function ImageServerCard() {
  const [url, setUrl] = useState(imageServer())
  const [status, setStatus] = useState('')
  const [mig, setMig] = useState(null)        // { total, done, failed: [], running }
  const stopRef = useRef(false)
  const saved = imageServer()

  async function test() {
    const u = url.trim().replace(/\/+$/, '')
    if (!/^https:\/\//i.test(u)) return setStatus('❌ Địa chỉ phải bắt đầu bằng https://')
    setStatus('Đang kiểm tra...')
    try {
      const r = await fetch(u + '/health', { cache: 'no-store' })
      const j = await r.json()
      setStatus(j.ok && j.service === 'beautystore-image-server' ? `✅ Kết nối được máy chủ ảnh${j.kind === 'cloudflare-r2' ? ' Cloudflare R2' : ''} (phiên bản ${j.version})`
        : j.error ? '❌ ' + j.error : '❌ Địa chỉ trả lời nhưng không phải máy chủ ảnh BeautyStore')
    } catch { setStatus('❌ Không kết nối được. Kiểm tra Worker đã Deploy, địa chỉ đúng, và đã liên kết kho R2 (BUCKET) cùng biến SUPABASE_URL, SUPABASE_ANON_KEY.') }
  }
  async function save(value) {
    const v = value.trim().replace(/\/+$/, '')
    if (v && !/^https:\/\//i.test(v)) return toast('Địa chỉ phải bắt đầu bằng https://', true)
    await attempt(() => saveSetting('image_server', v), v ? 'Đã lưu: ảnh mới sẽ tải lên máy chủ ảnh riêng' : 'Đã tắt: ảnh mới tải lên kho ảnh Supabase')
    setUrl(v)
  }
  async function migrate() {
    const base = imageServer()
    if (!base) return
    setMig({ total: 0, done: 0, failed: [], running: true, phase: 'Đang tìm sản phẩm có ảnh...' })
    stopRef.current = false
    const list = []
    for (let from = 0; ; from += 1000) {
      const page = await q(sb.from('products').select('id,sku,name,image_url').neq('image_url', '').order('id').range(from, from + 999))
      list.push(...page.filter((p) => p.image_url && !p.image_url.startsWith(base + '/')))
      if (page.length < 1000) break
    }
    const failed = []; let done = 0
    setMig({ total: list.length, done: 0, failed, running: true })
    // 4 ảnh cùng lúc: đủ nhanh mà không làm nghẽn mạng của cửa hàng
    let idx = 0
    async function worker() {
      while (idx < list.length && !stopRef.current) {
        const p = list[idx++]
        try {
          const newUrl = await importImageToServer(p.image_url, p.sku || p.name)
          await q(sb.from('products').update({ image_url: newUrl }).eq('id', p.id))
        } catch (e) { failed.push([p.sku, e.message]) }
        done++
        // 5 ảnh đầu đều lỗi cùng một kiểu -> lỗi cấu hình chung: dừng sớm, không tốn lượt
        if (done >= 5 && failed.length === done && new Set(failed.map((f) => f[1])).size === 1 && !stopRef.current) {
          stopRef.current = true
          toast(`Đã dừng sớm: các ảnh đầu đều lỗi "${failed[0][1]}". Sửa lỗi này rồi chạy lại.`, true)
        }
        if (done % 5 === 0 || done === list.length) setMig({ total: list.length, done, failed: [...failed], running: true })
      }
    }
    await Promise.all([worker(), worker(), worker(), worker()])
    setMig({ total: list.length, done, failed: [...failed], running: false, stopped: stopRef.current })
    toast(stopRef.current ? `Đã dừng: chuyển được ${done - failed.length} ảnh` : `Xong: chuyển ${done - failed.length}/${list.length} ảnh${failed.length ? `, lỗi ${failed.length}` : ''}`, failed.length > 0)
  }

  return html`<div class="card col"><h2 style="margin:0">Máy chủ ảnh riêng (Cloudflare R2)</h2>
    <div class="small muted">Khi bật, ảnh sản phẩm tải lên từ web và app quản lý được lưu ở kho ảnh Cloudflare R2 (miễn phí 10 GB, không tính phí lượt xem) thay vì kho ảnh Supabase.
      Nhập địa chỉ <b>Worker</b> (dạng https://beautystore-anh.&lt;tên&gt;.workers.dev). Để trống để dùng kho ảnh Supabase. Hướng dẫn: thư mục <b>cloudflare-r2</b> trong bộ mã nguồn.</div>
    <${Field} label="Địa chỉ máy chủ ảnh"><input placeholder="https://beautystore-anh.ten-cua-ban.workers.dev" value=${url} onInput=${(e) => setUrl(e.target.value)} /><//>
    ${status && html`<div class="small">${status}</div>`}
    <div class="row"><button class="soft" onClick=${test}>Kiểm tra kết nối</button>
      <button onClick=${() => save(url)}>Lưu</button>
      ${saved && html`<button class="ghost" onClick=${() => save('')}>Tắt (dùng Supabase)</button>`}</div>
    ${saved && html`<div class="col card" style="padding:10px">
      <b>Chuyển ảnh cũ sang máy chủ ảnh</b>
      <div class="small muted">Chép mọi ảnh sản phẩm đang ở nơi khác (kho ảnh Supabase, link KiotViet...) sang kho ảnh Cloudflare R2 rồi đổi đường dẫn.
        Nên chạy khi ít khách, giữ trang này mở tới khi xong. Chạy lại bao nhiêu lần cũng được: ảnh đã chuyển sẽ bỏ qua.</div>
      ${mig && html`<div>${mig.phase || `Đã xử lý ${num(mig.done)} / ${num(mig.total)} ảnh${mig.failed.length ? ` • lỗi ${mig.failed.length}` : ''}${!mig.running ? (mig.stopped ? ' • đã dừng' : ' • xong') : ''}`}</div>
        ${mig.total > 0 && html`<div style="height:8px;background:var(--line);border-radius:8px;overflow:hidden"><div style=${`height:100%;width:${Math.round(mig.done * 100 / mig.total)}%;background:var(--pri)`}></div></div>`}
        ${mig.failed.length > 0 && html`<details><summary class="small">Ảnh chưa chuyển được (${mig.failed.length})</summary>
          <div style="max-height:200px;overflow:auto">${mig.failed.map(([sku, e]) => html`<div class="small"><b>${sku}</b>: ${e}</div>`)}</div></details>`}`}
      <div class="row">${mig?.running ? html`<button class="ghost" onClick=${() => { stopRef.current = true }}>Dừng</button>`
        : html`<button onClick=${migrate}>Bắt đầu chuyển ảnh</button>`}</div>
    </div>`}
  </div>`
}
