// Edge Function "einvoice-issue": xuất các hóa đơn điện tử đang chờ (bảng einvoices, xem server/hoa_don_dien_tu.sql).
// Được gọi khi: web bấm "Xuất HĐĐT" / "Thử lại", hoặc bán xong khi bật tự động (cơ sở dữ liệu gọi qua pg_net).
// Gọi nhiều lần cùng lúc không sao: mỗi hóa đơn được "nhận" (PENDING -> ISSUING) đúng 1 lần.
//
// Nhà cung cấp (store_settings.einvoice_config.provider, đã chụp vào từng hóa đơn lúc tạo):
//   'thu'     CHẾ ĐỘ THỬ — tạo số giả THU…, không gửi đi đâu cả.
//   'viettel' Viettel S-Invoice — CHƯA TÍCH HỢP: hàm viettelIssue bên dưới sẽ được bổ sung khi có tài khoản API.
//             Tài khoản để ở Supabase › Edge Functions › Secrets: VIETTEL_SINVOICE_URL, VIETTEL_SINVOICE_USER,
//             VIETTEL_SINVOICE_PASS, VIETTEL_SINVOICE_TAX_CODE (không bao giờ để trong mã hay trong cơ sở dữ liệu).
import { createClient } from 'npm:@supabase/supabase-js@2.45.4'

const json = (o: unknown, status = 200) => new Response(JSON.stringify(o), {
  status, headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': 'authorization, apikey, content-type, x-client-info' }
})

type Item = { name: string; unit: string; quantity: number; price: number; amount: number }
type Invoice = {
  id: number; order_id: number; order_code: string; provider: string; buyer: Record<string, string>; items: Item[]
  subtotal: number; discount: number; total: number; payment_method: string; order_at: number
  template_code: string; series: string; attempts: number; log: unknown[]
}
type Config = { provider?: string; template_code?: string; series?: string; seller?: Record<string, string> }
type Issued = { invoice_no: string; lookup_code: string; template_code?: string; series?: string }

/** CHẾ ĐỘ THỬ: không gửi đi đâu, chỉ tạo số giả để chạy thử quy trình trên web */
function thuIssue(inv: Invoice): Issued {
  return {
    invoice_no: 'THU' + String(inv.id).padStart(7, '0'),
    lookup_code: crypto.randomUUID().replace(/-/g, '').slice(0, 10).toUpperCase(),
    template_code: inv.template_code || 'THỬ', series: inv.series || 'THỬ'
  }
}

/** Viettel S-Invoice: sẽ bổ sung (gọi API tạo hóa đơn bằng tài khoản trong Secrets, trả số hóa đơn + mã tra cứu) */
async function viettelIssue(_inv: Invoice, _cfg: Config): Promise<Issued> {
  const need = ['VIETTEL_SINVOICE_URL', 'VIETTEL_SINVOICE_USER', 'VIETTEL_SINVOICE_PASS', 'VIETTEL_SINVOICE_TAX_CODE'].filter((k) => !Deno.env.get(k))
  if (need.length) throw new Error('Chưa cấu hình tài khoản API Viettel S-Invoice (thiếu ' + need.join(', ') + ' trong Secrets).')
  throw new Error('Chưa tích hợp API Viettel S-Invoice. Chuyển về chế độ Thử hoặc chờ bản cập nhật.')
}

const errText = (e: unknown) => String((e as Error)?.message || e || 'Lỗi không rõ').slice(0, 1000)

Deno.serve(async (req) => {
  if (req.method === 'OPTIONS') return json({ ok: true })
  const sb = createClient(Deno.env.get('SUPABASE_URL')!, Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')!, { auth: { persistSession: false } })

  const { data: st } = await sb.from('store_settings').select('value').eq('key', 'einvoice_config').maybeSingle()
  let cfg: Config = {}
  try { cfg = typeof st?.value === 'string' ? JSON.parse(st.value || '{}') : (st?.value || {}) } catch { cfg = {} }

  // Nhận tối đa 20 hóa đơn chờ, cũ nhất trước
  const { data: waiting, error: e1 } = await sb.from('einvoices').select('id').eq('status', 'PENDING').order('requested_at', { ascending: true }).limit(20)
  if (e1) return json({ error: e1.message }, 500)
  const results: unknown[] = []
  for (const w of waiting || []) {
    const now = Date.now()
    const { data: claimed } = await sb.from('einvoices').update({ status: 'ISSUING', issuing_at: now })
      .eq('id', w.id).eq('status', 'PENDING').select('*')
    const inv = claimed?.[0] as Invoice | undefined
    if (!inv) continue                                   // lần gọi khác đã nhận
    try {
      const r = inv.provider === 'viettel' ? await viettelIssue(inv, cfg) : thuIssue(inv)
      await sb.from('einvoices').update({
        status: 'ISSUED', invoice_no: r.invoice_no, lookup_code: r.lookup_code, issued_at: Date.now(), error: '',
        template_code: r.template_code ?? inv.template_code, series: r.series ?? inv.series, attempts: inv.attempts + 1,
        log: [...(inv.log || []), { at: Date.now(), result: 'ISSUED', invoice_no: r.invoice_no, provider: inv.provider }]
      }).eq('id', inv.id)
      results.push({ id: inv.id, ok: true, invoice_no: r.invoice_no })
    } catch (e) {
      const msg = errText(e)
      await sb.from('einvoices').update({
        status: 'ERROR', error: msg, attempts: inv.attempts + 1,
        log: [...(inv.log || []), { at: Date.now(), result: 'ERROR', error: msg, provider: inv.provider }]
      }).eq('id', inv.id)
      results.push({ id: inv.id, ok: false, error: msg })
    }
  }
  return json({ processed: results.length, results })
})
