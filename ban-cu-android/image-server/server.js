// =====================================================================
// BeautyStore - Máy chủ ảnh sản phẩm (đặt tại cửa hàng, ra Internet qua Cloudflare Tunnel)
//   GET  /i/<đường dẫn>    xem ảnh (công khai, cho phép Cloudflare giữ bản sao lâu dài)
//   POST /upload?name=...   tải ảnh lên (thân request = byte ảnh) - chỉ nhân viên đã đăng nhập
//   POST /import-url        chép ảnh từ link {url, name} (chuyển ảnh cũ) - chỉ nhân viên
//   GET  /health            kiểm tra máy chủ
// Xác minh nhân viên: token đăng nhập Supabase -> /auth/v1/user + hàm is_member()
// =====================================================================
import http from 'node:http'
import fs from 'node:fs/promises'
import { createReadStream } from 'node:fs'
import path from 'node:path'
import crypto from 'node:crypto'
import dns from 'node:dns/promises'
import net from 'node:net'
import sharp from 'sharp'

const PORT = Number(process.env.PORT || 8080)
const DATA = path.resolve(process.env.DATA_DIR || '/data/images')
const PUBLIC_URL = (process.env.PUBLIC_URL || '').replace(/\/+$/, '')
const SUPABASE_URL = (process.env.SUPABASE_URL || '').replace(/\/+$/, '')
const SUPABASE_ANON_KEY = process.env.SUPABASE_ANON_KEY || ''
const MAX_SIDE = Number(process.env.MAX_SIDE || 1000)          // cạnh dài tối đa (px)
const QUALITY = Number(process.env.JPEG_QUALITY || 82)
const MAX_BYTES = Number(process.env.MAX_UPLOAD_MB || 10) * 1024 * 1024
const ALLOW_PRIVATE = process.env.ALLOW_PRIVATE_IMPORT === '1'  // CHỈ để thử nghiệm
const VERSION = '1.0.0'

if (!SUPABASE_URL || !SUPABASE_ANON_KEY) {
  console.error('Thiếu SUPABASE_URL / SUPABASE_ANON_KEY trong file .env'); process.exit(1)
}
await fs.mkdir(DATA, { recursive: true })

// ---------- Tiện ích ----------
const CORS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
  'Access-Control-Allow-Headers': 'Authorization, Content-Type',
  'Access-Control-Max-Age': '86400'
}
function send(res, code, body, headers = {}) {
  const data = typeof body === 'string' ? body : JSON.stringify(body)
  res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', ...CORS, ...headers })
  res.end(data)
}
const fail = (res, code, msg, headers = {}) => send(res, code, { error: msg }, headers)

function readBody(req, limit) {
  return new Promise((resolve, reject) => {
    const chunks = []; let size = 0
    req.on('data', (c) => {
      size += c.length
      if (size > limit) {
        // bỏ phần còn lại (không cắt ngang kết nối) để trả được thông báo rõ ràng
        req.removeAllListeners('data'); req.resume()
        reject(Object.assign(new Error(`Ảnh quá lớn (tối đa ${Math.round(limit / 1048576)} MB)`), { code: 413 })); return
      }
      chunks.push(c)
    })
    req.on('end', () => resolve(Buffer.concat(chunks)))
    req.on('error', reject)
  })
}

function baseUrl(req) {
  if (PUBLIC_URL) return PUBLIC_URL
  const proto = req.headers['x-forwarded-proto'] || 'http'
  return `${proto}://${req.headers['x-forwarded-host'] || req.headers.host}`
}

const slug = (s) => String(s || 'sp').normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/gi, 'd')
  .toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 40) || 'sp'

/** Thu nhỏ (cạnh dài <= MAX_SIDE), xoay theo EXIF, bỏ thông tin ẩn, nén JPEG -> lưu -> đường dẫn công khai */
async function store(buffer, name, req) {
  let meta
  try { meta = await sharp(buffer).metadata() } catch { throw Object.assign(new Error('File không phải ảnh hợp lệ'), { code: 415 }) }
  if (!meta.width || !meta.height) throw Object.assign(new Error('File không phải ảnh hợp lệ'), { code: 415 })
  const out = await sharp(buffer, { failOn: 'none' }).rotate()
    .resize({ width: MAX_SIDE, height: MAX_SIDE, fit: 'inside', withoutEnlargement: true })
    .flatten({ background: '#ffffff' })
    .jpeg({ quality: QUALITY, mozjpeg: true }).toBuffer()
  const d = new Date()
  const dir = `${d.getFullYear()}/${String(d.getMonth() + 1).padStart(2, '0')}`
  const file = `${slug(name)}-${Date.now().toString(36)}${crypto.randomBytes(3).toString('hex')}.jpg`
  await fs.mkdir(path.join(DATA, dir), { recursive: true })
  await fs.writeFile(path.join(DATA, dir, file), out)
  return { url: `${baseUrl(req)}/i/${dir}/${file}`, bytes: out.length }
}

// ---------- Xác minh nhân viên qua Supabase (nhớ kết quả 5 phút) ----------
const authCache = new Map()
async function requireStaff(req) {
  const m = /^Bearer\s+(.+)$/i.exec(req.headers.authorization || '')
  if (!m) throw Object.assign(new Error('Chưa đăng nhập'), { code: 401 })
  const token = m[1]
  const hit = authCache.get(token)
  if (hit && hit.until > Date.now()) { if (hit.ok) return; throw Object.assign(new Error('Tài khoản không có quyền'), { code: 403 }) }
  const headers = { apikey: SUPABASE_ANON_KEY, Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' }
  const u = await fetch(`${SUPABASE_URL}/auth/v1/user`, { headers, signal: AbortSignal.timeout(10000) })
  if (u.status === 401 || u.status === 403) throw Object.assign(new Error('Phiên đăng nhập hết hạn, hãy đăng nhập lại'), { code: 401 })
  if (!u.ok) throw Object.assign(new Error('Không kiểm tra được tài khoản với Supabase'), { code: 502 })
  const r = await fetch(`${SUPABASE_URL}/rest/v1/rpc/is_member`, { method: 'POST', headers, body: '{}', signal: AbortSignal.timeout(10000) })
  const ok = r.ok && (await r.json()) === true
  authCache.set(token, { ok, until: Date.now() + 5 * 60 * 1000 })
  if (authCache.size > 500) authCache.delete(authCache.keys().next().value)
  if (!ok) throw Object.assign(new Error('Tài khoản không có quyền (chỉ nhân viên cửa hàng)'), { code: 403 })
}

// ---------- Chống truy cập mạng nội bộ khi chép ảnh từ link ----------
function isPrivate(ip) {
  if (net.isIPv4(ip)) {
    const [a, b] = ip.split('.').map(Number)
    return a === 10 || a === 127 || a === 0 || (a === 169 && b === 254) || (a === 172 && b >= 16 && b <= 31) ||
      (a === 192 && b === 168) || (a === 100 && b >= 64 && b <= 127) || a >= 224
  }
  const v = ip.toLowerCase()
  if (v.startsWith('::ffff:')) return isPrivate(v.slice(7))
  return v === '::1' || v === '::' || v.startsWith('fc') || v.startsWith('fd') || v.startsWith('fe80')
}
async function assertPublicUrl(raw) {
  let u
  try { u = new URL(raw) } catch { throw Object.assign(new Error('Đường dẫn không hợp lệ'), { code: 400 }) }
  if (!/^https?:$/.test(u.protocol)) throw Object.assign(new Error('Chỉ nhận đường dẫn http/https'), { code: 400 })
  if (ALLOW_PRIVATE) return u
  const addrs = net.isIP(u.hostname) ? [u.hostname] : (await dns.lookup(u.hostname, { all: true })).map((a) => a.address)
  if (!addrs.length || addrs.some(isPrivate)) throw Object.assign(new Error('Không được chép ảnh từ địa chỉ mạng nội bộ'), { code: 400 })
  return u
}
async function download(raw) {
  let url = raw
  for (let i = 0; i < 4; i++) {          // tự theo chuyển hướng, kiểm tra lại từng bước
    await assertPublicUrl(url)
    const r = await fetch(url, { redirect: 'manual', signal: AbortSignal.timeout(20000), headers: { 'User-Agent': 'BeautyStore-ImageServer/1.0' } })
    if (r.status >= 300 && r.status < 400 && r.headers.get('location')) { url = new URL(r.headers.get('location'), url).toString(); continue }
    if (!r.ok) throw Object.assign(new Error(`Không tải được ảnh (mã ${r.status})`), { code: 502 })
    const len = Number(r.headers.get('content-length') || 0)
    if (len > MAX_BYTES) throw Object.assign(new Error('Ảnh nguồn quá lớn'), { code: 413 })
    const buf = Buffer.from(await r.arrayBuffer())
    if (buf.length > MAX_BYTES) throw Object.assign(new Error('Ảnh nguồn quá lớn'), { code: 413 })
    return buf
  }
  throw Object.assign(new Error('Chuyển hướng quá nhiều lần'), { code: 502 })
}

// ---------- Máy chủ ----------
const server = http.createServer(async (req, res) => {
  try {
    const u = new URL(req.url, 'http://x')
    if (req.method === 'OPTIONS') { res.writeHead(204, CORS); return res.end() }

    if (req.method === 'GET' && u.pathname === '/health') {
      return send(res, 200, { ok: true, service: 'beautystore-image-server', version: VERSION })
    }

    if ((req.method === 'GET' || req.method === 'HEAD') && u.pathname.startsWith('/i/')) {
      const rel = decodeURIComponent(u.pathname.slice(3))
      const file = path.resolve(DATA, rel)
      if (!file.startsWith(DATA + path.sep) || !/\.(jpe?g|png|webp)$/i.test(file)) return fail(res, 404, 'Không có ảnh')
      let st
      try { st = await fs.stat(file) } catch { return fail(res, 404, 'Không có ảnh') }
      const etag = `"${st.size.toString(36)}-${st.mtimeMs.toString(36)}"`
      const headers = {
        ...CORS, 'Content-Type': /\.png$/i.test(file) ? 'image/png' : /\.webp$/i.test(file) ? 'image/webp' : 'image/jpeg',
        'Content-Length': st.size, 'Cache-Control': 'public, max-age=31536000, immutable', ETag: etag
      }
      if (req.headers['if-none-match'] === etag) { res.writeHead(304, headers); return res.end() }
      res.writeHead(200, headers)
      if (req.method === 'HEAD') return res.end()
      return createReadStream(file).pipe(res)
    }

    if (req.method === 'POST' && u.pathname === '/upload') {
      await requireStaff(req)
      const body = await readBody(req, MAX_BYTES)
      if (!body.length) return fail(res, 400, 'Chưa có dữ liệu ảnh')
      return send(res, 200, await store(body, u.searchParams.get('name'), req))
    }

    if (req.method === 'POST' && u.pathname === '/import-url') {
      await requireStaff(req)
      let p
      try { p = JSON.parse((await readBody(req, 64 * 1024)).toString('utf8')) } catch { return fail(res, 400, 'Dữ liệu không hợp lệ') }
      if (!p?.url) return fail(res, 400, 'Thiếu đường dẫn ảnh')
      return send(res, 200, await store(await download(p.url), p.name, req))
    }

    return fail(res, 404, 'Không tìm thấy')
  } catch (e) {
    const code = Number(e.code) >= 400 && Number(e.code) < 600 ? Number(e.code) : 500
    if (code >= 500) console.error(new Date().toISOString(), req.method, req.url, e)
    if (!res.headersSent) fail(res, code, e.message || 'Lỗi máy chủ ảnh', code === 413 ? { Connection: 'close' } : {})
  }
})
server.requestTimeout = 120000
server.listen(PORT, () => console.log(`Máy chủ ảnh BeautyStore ${VERSION} chạy ở cổng ${PORT}, lưu ảnh tại ${DATA}`))
