// Mini game Tiến lên miền Nam cho khách hàng BeautyStore.
// - Chơi với máy: chạy hoàn toàn trên trình duyệt, không cần đăng nhập.
// - Chơi với người: đăng nhập bằng tài khoản app khách (số điện thoại + mật khẩu), bàn chơi lưu trên Supabase (hàm game_* trong server/tienlen.sql).
// - Bảng xếp hạng: chỉ tính các ván chơi với người. Chơi vui, không cược.
import { h, render, useState, useEffect, useRef } from '../js/vendor/preact.js'
import htm from '../js/vendor/htm.js'
import { createClient } from '../js/vendor/supabase.js'
import { SUPABASE_URL, SUPABASE_ANON_KEY } from '../config.js'
import { label, isRed, rank, suit, RANKS, SUITS, classify, beats, botMove, describe, deal } from './engine.js'
import { sfx, speak, setSound, soundOn, unlock, comboKey, passKey, voiceOf, isChop } from './sound.js'

const html = htm.bind(h)
// Phiên đăng nhập riêng của trang game (không lẫn với phiên quản lý của web BeautyStore)
// Mở từ app khách BeautyStore: app gửi kèm mã đăng nhập (#app_token=...) -> tự đăng nhập đúng tài khoản app, không phải nhập lại.
// Chỉ dùng mã truy cập ngắn hạn (không dùng mã làm mới của app) nên không làm app bị đăng xuất.
function jwtPayload(t) {
  try { const b = t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'); return JSON.parse(decodeURIComponent(escape(atob(b + '==='.slice((b.length + 3) % 4))))) } catch { return null }
}
const APP = (() => {
  const h = new URLSearchParams(location.hash.slice(1))
  let tok = h.get('app_token')
  if (tok) { try { sessionStorage.setItem('bs-game-app-token', tok) } catch { /* bỏ qua */ } history.replaceState(null, '', location.pathname + location.search) }
  else { try { tok = sessionStorage.getItem('bs-game-app-token') } catch { tok = null } }
  const info = tok && jwtPayload(tok)
  if (!info || !info.exp || info.exp * 1000 < Date.now() + 30000) return null
  return { token: tok, email: info.email || '', exp: info.exp * 1000 }
})()
const sb = APP
  ? createClient(SUPABASE_URL, SUPABASE_ANON_KEY, { accessToken: async () => APP.token })
  : createClient(SUPABASE_URL, SUPABASE_ANON_KEY, { auth: { persistSession: true, autoRefreshToken: true, storageKey: 'bs-game-auth' } })
const normalizePhone = (raw) => {
  let d = String(raw || '').replace(/\D/g, '')
  if (d.startsWith('84') && d.length === 11) d = '0' + d.slice(2)
  if (d.length === 9 && !d.startsWith('0')) d = '0' + d
  return d
}
const emailOf = (phone) => normalizePhone(phone) + '@khach.beautystore.app'
const rpc = async (fn, args = {}) => { const { data, error } = await sb.rpc(fn, args); if (error) throw new Error(friendly(error.message)); return data }
function friendly(m = '') {
  if (/Invalid login credentials/i.test(m)) return 'Sai số điện thoại hoặc mật khẩu'
  if (/Failed to fetch|NetworkError/i.test(m)) return 'Mất kết nối mạng, thử lại'
  if (/JWT|not authenticated/i.test(m)) return APP ? 'Phiên chơi đã hết hạn, hãy đóng game rồi mở lại từ app BeautyStore' : 'Phiên đăng nhập đã hết, hãy đăng nhập lại'
  return m
}
function toast(msg, bad = false) {
  const box = document.getElementById('toasts'); const t = document.createElement('div')
  t.className = 'toast' + (bad ? ' bad' : ''); t.textContent = msg; box.appendChild(t); setTimeout(() => t.remove(), 3200)
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const PLACE = ['Nhất', 'Nhì', 'Ba', 'Bét']

// ---------- Lá bài, bàn chơi (dùng chung 2 chế độ) ----------
function Card({ c, sel, must, onClick }) {
  return html`<div class=${'pc' + (isRed(c) ? ' red' : '') + (sel ? ' sel' : '') + (must ? ' must' : '')} onClick=${onClick} title=${label(c)}>
    <span>${RANKS[rank(c)]}</span><span class="s">${SUITS[suit(c)]}</span><span class="big">${SUITS[suit(c)]}</span></div>`
}
function Seat({ p, pos }) {
  if (!p) return html`<div class=${'seat seat-' + pos} style="opacity:.35"><div class="nm">Ghế trống</div></div>`
  return html`<div class=${'seat seat-' + pos + (p.turn ? ' turn' : '')}>
    <div class="nm">${p.name}${p.host ? ' 👑' : ''}</div>
    ${p.place ? html`<div><span class="tag ok">Về ${PLACE[p.place - 1]}</span></div>`
      : html`<div class="backs">${Array.from({ length: Math.min(p.count, 13) }, () => html`<span></span>`)}</div><div class="small">${p.count} lá</div>`}
    ${p.passed && !p.place ? html`<div class="small">Bỏ lượt</div>` : ''}
    ${p.spts != null ? html`<div class="small" title="Điểm giải đấu">🏆 ${p.spts}</div>` : ''}
    ${p.left ? html`<div class="small">Đã rời bàn</div>` : p.offline ? html`<div class="small">Mất kết nối</div>` : ''}
  </div>`
}

/**
 * Bàn chơi. players: mảng theo ghế, mỗi phần tử {name, count, turn, passed, place, host, left}; me: ghế của mình.
 * prev: {cards, type...} bộ đang trên bàn; hand: bài của mình.
 */
function Table({ players, me, prev, hand, must, myTurn, canPass, onPlay, onPass, log, timer, center, busy }) {
  const [sel, setSel] = useState([])
  useEffect(() => { setSel((s) => s.filter((c) => hand.includes(c))) }, [hand.join(',')])
  const n = players.length
  const at = (k) => players[(me + k) % n]
  // 2 người: đối thủ ngồi trên; 3 người: phải + trên; 4 người: phải, trên, trái
  const right = n >= 3 ? at(1) : null, top = n === 2 ? at(1) : n === 3 ? at(2) : at(2), left = n === 4 ? at(3) : null
  const combo = sel.length ? classify(sel) : null
  const prevCombo = prev ? classify(prev.cards) : null
  const valid = combo && beats(combo, prevCombo) && (must == null || sel.includes(must))
  const toggle = (c) => setSel((s) => s.includes(c) ? s.filter((x) => x !== c) : [...s, c])
  const hint = () => {
    const mv = botMove(hand, prevCombo, { mustInclude: must, others: players.map((p) => p?.count || 0) })
    if (mv) setSel(mv); else toast('Không có bộ nào chặn được, hãy bỏ lượt')
  }
  const play = async () => { const cs = sel; setSel([]); await onPlay(cs) }
  const mine = players[me]
  return html`<div class="col" style="gap:8px">
    <div class="table">
      <${Seat} p=${top} pos="top" />
      ${n >= 3 ? html`<${Seat} p=${right} pos="right" />` : ''}
      ${n === 4 ? html`<${Seat} p=${left} pos="left" />` : ''}
      <div class="mid">
        ${center || (prev ? html`<div class="what">${players[prev.seat]?.name || ''} • ${describe(prevCombo)}</div>
          <div class="played">${prev.cards.map((c) => html`<${Card} key=${c} c=${c} />`)}</div>`
          : html`<div class="what">${myTurn ? 'Bạn được đánh tự do' : 'Chờ đánh...'}</div>`)}
        ${log && html`<div class="log">${log}</div>`}
      </div>
      <div class="me-bar">
        <span><b>${mine?.name || 'Bạn'}</b>${mine?.place ? ` • về ${PLACE[mine.place - 1]}` : ''}${mine?.spts != null ? ` • 🏆 ${mine.spts} điểm giải` : ''}</span>
        <span class="timer">${myTurn ? html`<b style="color:#ffd43b">Tới lượt bạn${timer != null ? ` • ${timer}s` : ''}</b>` : timer != null ? `${timer}s` : ''}</span>
      </div>
    </div>
    <div class="hand">${hand.map((c) => html`<${Card} key=${c} c=${c} sel=${sel.includes(c)} must=${must === c} onClick=${() => toggle(c)} />`)}</div>
    ${hand.length > 0 && html`<div class="actions">
      <button disabled=${!myTurn || !valid || busy} onClick=${play}>Đánh${combo ? ` (${describe(combo)})` : ''}</button>
      <button class="ghost" disabled=${!myTurn || !canPass || busy} onClick=${() => { setSel([]); onPass() }}>Bỏ lượt</button>
      <button class="soft" disabled=${!myTurn || busy} onClick=${hint}>Gợi ý</button>
      ${sel.length > 0 && html`<button class="ghost" onClick=${() => setSel([])}>Bỏ chọn</button>`}
    </div>`}
    ${myTurn && sel.length > 0 && !valid && html`<div class="small center muted">${!combo ? 'Bộ này không hợp lệ' : must != null && !sel.includes(must) ? 'Ván đầu phải đánh kèm lá ' + label(must) : 'Bộ này không chặn được bài trên bàn'}</div>`}
  </div>`
}

// ---------- Chơi với máy ----------
function BotGame({ onExit }) {
  const [g, setG] = useState(() => newBotGame(null))
  const gRef = useRef(g); gRef.current = g
  function newBotGame(lastWinner) {
    const hands = deal(4)
    const first = lastWinner ?? hands.findIndex((hd) => hd.includes(0))
    return { dealId: Math.random(), hands, names: ['Bạn', 'Máy 1', 'Máy 2', 'Máy 3'], turn: first, lead: null, prev: null, passed: [], finished: [],
      must: lastWinner == null ? 0 : null, log: lastWinner == null ? 'Ai có 3♠ đi trước' : 'Người về nhất ván trước đi trước', over: false }
  }
  // Áp dụng nước đi (cards = null là bỏ lượt) -> trạng thái mới
  function apply(s, seat, cards) {
    const t = { ...s, hands: s.hands.map((x) => x.slice()), passed: s.passed.slice(), finished: s.finished.slice() }
    const evId = (s.ev?.id || 0) + 1
    if (cards) {
      const c = classify(cards)
      const prevC = s.prev ? classify(s.prev.cards) : null
      const chop = prevC && (c.type === 'quad' || c.type === 'pairs') && c.type !== prevC.type
      t.hands[seat] = t.hands[seat].filter((x) => !cards.includes(x))
      t.prev = { cards, seat }; t.lead = seat; t.must = null
      t.log = `${t.names[seat]} ${chop ? 'CHẶT!' : 'đánh ' + describe(c)}`
      const v = voiceOf(seat), left = t.hands[seat].length
      t.ev = { id: evId, fx: chop ? 'chop' : 'card', lines: [[v, comboKey(c, prevC)]] }
      if (!left) {
        t.finished.push(seat); t.log = `${t.names[seat]} về ${PLACE[t.finished.length - 1]}!`
        if (t.finished.length <= 3) t.ev.lines.push(seat === 0 ? ['f', 'me_' + t.finished.length] : [v, 've_' + t.finished.length])
      } else if (left <= 2 && seat !== 0) t.ev.lines.push([v, 'last' + left])
    } else { t.passed.push(seat); t.log = `${t.names[seat]} bỏ lượt`; t.ev = { id: evId, fx: 'pass', lines: [[voiceOf(seat), passKey()]] } }
    const left = [0, 1, 2, 3].filter((p) => !t.finished.includes(p))
    if (left.length <= 1) {
      t.finished.push(...left); t.over = true; t.turn = null
      const myPlace = t.finished.indexOf(0)
      t.ev = { id: evId, fx: myPlace === 0 ? 'win' : t.ev.fx, lines: [...t.ev.lines.filter(([, k]) => !/^me_/.test(k)), ['f', myPlace === 0 ? 'win' : 'me_' + (myPlace + 1)], ...(myPlace === 0 ? [] : [['f', 'lose']])] }
      return t
    }
    const nextFrom = (from, skipPassed) => { for (let k = 1; k <= 4; k++) { const p = (from + k) % 4; if (!t.finished.includes(p) && (!skipPassed || !t.passed.includes(p))) return p } return null }
    let nx = nextFrom(seat, true)
    if (nx == null || (nx === t.lead && t.prev)) {
      t.prev = null; t.passed = []
      nx = t.finished.includes(t.lead) ? nextFrom(t.lead, false) : t.lead
    }
    t.turn = nx
    return t
  }
  // Âm thanh: đọc nước vừa đánh, chuông khi tới lượt mình
  useEffect(() => {
    if (g.ev) { sfx(g.ev.fx); speak(g.ev.lines) }
    if (!g.over && g.turn === 0 && g.ev) setTimeout(() => sfx('turn'), 250)
  }, [g.ev?.id])
  useEffect(() => { sfx('deal'); speak([['f', 'deal'], ['f', g.turn === 0 ? 'first_me' : 'first_other']], 0.6) }, [g.dealId])
  // Lượt của máy
  useEffect(() => {
    if (g.over || g.turn === 0) return
    const timer = setTimeout(() => {
      const s = gRef.current
      if (s.over || s.turn === 0) return
      const prevC = s.prev ? classify(s.prev.cards) : null
      const mv = botMove(s.hands[s.turn], prevC, { mustInclude: s.must, others: s.hands.map((x, i) => i === s.turn ? 0 : x.length) })
      setG(apply(s, s.turn, mv && mv.length ? mv : (prevC ? null : [s.hands[s.turn][0]])))
    }, 800 + Math.random() * 500)
    return () => clearTimeout(timer)
  }, [g])
  const players = g.names.map((name, i) => ({ name, count: g.hands[i].length, turn: g.turn === i, passed: g.passed.includes(i),
    place: g.finished.includes(i) ? g.finished.indexOf(i) + 1 : 0 }))
  const center = g.over && html`<div class="result"><b>Kết quả ván</b>
    ${g.finished.map((p, i) => html`<div class="r"><span>${PLACE[i]}</span><b>${g.names[p]}</b></div>`)}
    <button class="big" style="margin-top:8px" onClick=${() => setG(newBotGame(g.finished[0]))}>Ván mới</button></div>`
  return html`<div class="col">
    <div class="row"><button class="ghost sm" onClick=${onExit}>← Menu</button><b class="grow">Chơi với máy</b>
      <button class="ghost sm" onClick=${() => confirm('Chia lại ván mới?') && setG(newBotGame(null))}>Chia lại</button></div>
    <${Table} players=${players} me=${0} prev=${g.prev} hand=${g.hands[0]} must=${g.must} myTurn=${!g.over && g.turn === 0}
      canPass=${!!g.prev} log=${g.log} center=${center}
      onPlay=${async (cs) => setG(apply(gRef.current, 0, cs))} onPass=${async () => setG(apply(gRef.current, 0, null))} />
  </div>`
}

// ---------- Đăng nhập (tài khoản app khách) ----------
function Login({ onDone, onBack }) {
  const [phone, setPhone] = useState(''); const [pw, setPw] = useState(''); const [busy, setBusy] = useState(false)
  async function go(e) {
    e.preventDefault(); setBusy(true)
    try {
      const { error } = await sb.auth.signInWithPassword({ email: emailOf(phone), password: pw })
      if (error) throw new Error(friendly(error.message))
      onDone()
    } catch (err) { toast(err.message, true) } finally { setBusy(false) }
  }
  return html`<form class="card col" style="max-width:420px;margin:0 auto" onSubmit=${go}>
    <h2>Đăng nhập để chơi với người khác</h2>
    <div class="small muted">Dùng số điện thoại và mật khẩu của <b>app khách hàng BeautyStore</b>. Chưa có tài khoản? Tải app BeautyStore và đăng ký miễn phí.</div>
    <label class="f">Số điện thoại<input inputmode="tel" value=${phone} onInput=${(e) => setPhone(e.target.value)} required /></label>
    <label class="f">Mật khẩu<input type="password" value=${pw} onInput=${(e) => setPw(e.target.value)} required /></label>
    <button class="big" disabled=${busy}>${busy ? 'Đang đăng nhập...' : 'Đăng nhập'}</button>
    <button type="button" class="ghost" onClick=${onBack}>← Quay lại</button>
  </form>`
}

// ---------- Sảnh chơi với người ----------
function Lobby({ onEnter, onExit, user }) {
  const [rooms, setRooms] = useState(null); const [code, setCode] = useState(''); const [busy, setBusy] = useState(false)
  const load = () => rpc('game_open_rooms').then(setRooms).catch((e) => toast(e.message, true))
  useEffect(() => { load(); const t = setInterval(load, 5000); return () => clearInterval(t) }, [])
  const act = async (fn) => { setBusy(true); try { await fn() } catch (e) { toast(e.message, true) } finally { setBusy(false) } }
  const create = () => act(async () => { const c = await rpc('game_create_room'); onEnter(await rpc('game_join', { p_code: c })) })
  const join = (c) => act(async () => onEnter(await rpc('game_join', { p_code: String(c).trim() })))
  return html`<div class="col">
    <div class="row"><button class="ghost sm" onClick=${onExit}>← Menu</button><b class="grow">Chơi với người</b>
      <span class="small muted">${user}</span>${!APP && html`<button class="ghost sm" onClick=${async () => { await sb.auth.signOut(); onExit() }}>Đăng xuất</button>`}</div>
    <div class="card col">
      <button class="big" disabled=${busy} onClick=${create}>➕ Tạo bàn mới</button>
      <div class="small muted">Tạo bàn rồi gửi <b>mã bàn</b> cho bạn bè (2–4 người). Chủ bàn bấm Bắt đầu khi đủ người.</div>
      <form class="row" onSubmit=${(e) => { e.preventDefault(); code && join(code) }}>
        <input class="grow" inputmode="numeric" placeholder="Nhập mã bàn 6 số" value=${code} onInput=${(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 6))} style="width:auto" />
        <button disabled=${busy || code.length !== 6}>Vào bàn</button>
      </form>
    </div>
    <div class="card col">
      <b>Bàn đang chờ người</b>
      ${rooms == null ? html`<div class="muted">Đang tải...</div>` : !rooms.length ? html`<div class="muted">Chưa có bàn nào. Hãy tạo bàn mới!</div>`
        : rooms.map((r) => html`<div class="row" style="border-top:1px solid var(--line);padding-top:8px">
          <div class="grow"><b>Bàn ${r.code}</b> ${r.mine ? html`<span class="tag pri">Bàn của bạn</span>` : ''}<div class="small muted">${(r.players || []).join(', ')} • ${(r.players || []).length}/4</div></div>
          <button class="sm" disabled=${busy} onClick=${() => join(r.code)}>${r.mine ? 'Quay lại' : 'Vào'}</button></div>`)}
    </div>
  </div>`
}

// ---------- Bàn chơi online ----------
function OnlineRoom({ roomId, onLeave }) {
  const [st, setSt] = useState(null); const [busy, setBusy] = useState(false); const [now, setNow] = useState(Date.now())
  const recvAt = useRef(Date.now())
  const lastSt = useRef(null)
  // Âm thanh khi bàn thay đổi (so với lần đọc trước)
  useEffect(() => {
    const o = lastSt.current; lastSt.current = st
    if (!st || !o || o.version === st.version) return
    const nameOf = (seat) => st.players.find((p) => p.seat === seat)?.name || ''
    if (o.status !== 'playing' && st.status === 'playing') { sfx('deal'); speak([['f', 'deal'], ['f', st.turn === st.me ? 'first_me' : 'first_other']], 0.6); return }
    const lines = []; let fx = null
    const sameCards = (a, b) => JSON.stringify(a?.cards || null) === JSON.stringify(b?.cards || null)
    if (st.prev && !sameCards(st.prev, o.prev)) {
      const c = classify(st.prev.cards), pc = o.prev ? classify(o.prev.cards) : null
      lines.push([voiceOf(st.prev.seat), comboKey(c, pc)]); fx = isChop(c, pc) ? 'chop' : 'card'
      const pl = st.players.find((p) => p.seat === st.prev.seat)
      if (pl && pl.count > 0 && pl.count <= 2 && st.prev.seat !== st.me) lines.push([voiceOf(st.prev.seat), 'last' + pl.count])
    } else if ((st.passed || []).length > (o.passed || []).length) { lines.push([voiceOf(st.passed[st.passed.length - 1]), passKey()]); fx = 'pass' }
    const fin = st.finished || [], ofin = o.finished || []
    if (st.status === 'playing' && fin.length > ofin.length && fin.length <= 3) { const s2 = fin[fin.length - 1]; lines.push(s2 === st.me ? ['f', 'me_' + fin.length] : [voiceOf(s2), 've_' + fin.length]) }
    if (st.status === 'finished' && o.status === 'playing') {
      const me = fin.indexOf(st.me)
      fx = me === 0 ? 'win' : fx || 'card'
      lines.push(['f', me === 0 ? 'win' : 'me_' + (me + 1)]); if (me !== 0) lines.push(['f', 'lose'])
    }
    if (fx) sfx(fx)
    speak(lines)
    if (st.status === 'playing' && st.turn === st.me && o.turn !== st.me) setTimeout(() => sfx('turn'), 300)
  }, [st?.version])
  const load = async () => { try { const s = await rpc('game_state', { p_room: roomId }); recvAt.current = Date.now(); setSt(s) } catch (e) { toast(e.message, true); if (/không ở bàn/i.test(e.message)) onLeave() } }
  useEffect(() => { load(); const t = setInterval(load, 1500); const c = setInterval(() => setNow(Date.now()), 500); return () => { clearInterval(t); clearInterval(c) } }, [roomId])
  if (!st) return html`<div class="card">Đang vào bàn...</div>`
  const act = async (fn) => { setBusy(true); try { await fn(); await load() } catch (e) { toast(e.message, true) } finally { setBusy(false) } }
  const n = st.players.length
  const players = st.players.map((p) => ({ ...p, turn: st.status === 'playing' && st.turn === p.seat, passed: (st.passed || []).includes(p.seat),
    place: (st.finished || []).includes(p.seat) ? st.finished.indexOf(p.seat) + 1 : 0, offline: !p.online }))
  // ghế theo thứ tự trong mảng (ghế có thể không liên tục khi có người rời)
  const meIdx = st.players.findIndex((p) => p.seat === st.me)
  const prev = st.prev ? { cards: st.prev.cards, seat: st.players.findIndex((p) => p.seat === st.prev.seat) } : null
  const timer = st.deadline_in != null && st.status === 'playing' ? Math.max(0, Math.ceil((st.deadline_in - (now - recvAt.current)) / 1000)) : null
  const share = async () => {
    const url = location.origin + location.pathname + '?ban=' + st.code
    try { if (navigator.share) await navigator.share({ title: 'Chơi Tiến lên với mình', text: 'Vào bàn ' + st.code, url }); else { await navigator.clipboard.writeText(url); toast('Đã chép link mời') } } catch { /* bỏ qua */ }
  }
  const waiting = st.status !== 'playing'
  const center = waiting && html`<div class="result">
    ${st.results ? html`<b>Kết quả ván ${st.hand_no}</b>${st.results.map((r) => html`<div class="r"><span>${PLACE[r.place - 1] || r.place}</span><b>${r.name}</b><span>+${r.points}</span></div>`)}` : html`<b>Bàn ${st.code}</b><div class="small">Đang chờ người chơi (${n}/4)</div>`}
    ${st.is_host ? html`<button class="big" style="margin-top:8px" disabled=${busy || n < 2} onClick=${() => act(() => rpc('game_start', { p_room: roomId }))}>${n < 2 ? 'Cần ít nhất 2 người' : st.hand_no ? 'Ván mới' : 'Bắt đầu'}</button>`
      : html`<div class="small" style="margin-top:6px">Chờ chủ bàn bắt đầu...</div>`}
  </div>`
  return html`<div class="col">
    <div class="row"><button class="ghost sm" disabled=${busy} onClick=${() => (st.status !== 'playing' || confirm('Rời bàn khi đang chơi? Máy sẽ tự bỏ lượt thay bạn đến hết ván.')) && act(async () => { await rpc('game_leave', { p_room: roomId }); onLeave() })}>← Rời bàn</button>
      <b class="grow">Bàn ${st.code}</b><button class="soft sm" onClick=${share}>📨 Mời bạn</button></div>
    <${Table} players=${players} me=${meIdx} prev=${prev} hand=${st.hand || []} must=${st.must_card} myTurn=${st.status === 'playing' && st.turn === st.me}
      canPass=${!!st.prev} log=${st.last_action} timer=${timer} center=${center} busy=${busy}
      onPlay=${(cs) => act(() => rpc('game_play', { p_room: roomId, p_cards: cs }))} onPass=${() => act(() => rpc('game_pass', { p_room: roomId }))} />
  </div>`
}

// ---------- Bảng xếp hạng ----------
// ---------- Giải đấu (do shop thiết lập trong trang quản lý) ----------
const dmy = (ms) => { const d = new Date(ms); return `${d.getDate()}/${d.getMonth() + 1}` }
const signed = (n) => (n > 0 ? '+' : '') + n
function SeasonCard({ season, onOpen }) {
  if (!season) return null
  const me = season.me
  const left = me ? Math.max(0, season.max_hands - me.hands) : season.max_hands
  return html`<div class="card col" style="border-color:var(--pri2);cursor:pointer" onClick=${onOpen}>
    <div class="row"><b class="grow">🏆 ${season.name}</b><span class=${'tag ' + (season.running ? 'ok' : 'pri')}>${season.running ? `${dmy(season.start_at)} – ${dmy(season.end_at)}` : season.awarded ? 'Đã trao giải' : 'Đã kết thúc'}</span></div>
    ${me ? html`<div>Điểm giải của bạn: <b>${me.points}</b>${me.rank ? ` • hạng ${me.rank}` : ''} • còn ${left}/${season.max_hands} ván tính điểm${!me.eligible && season.min_hands ? ` • cần chơi đủ ${season.min_hands} ván để xét giải` : ''}</div>`
      : html`<div class="small muted">Đăng nhập (chơi trong app BeautyStore) và chơi với người để tham gia giải. Mỗi người có ${season.start_points} điểm khởi đầu.</div>`}
    ${season.prizes?.length > 0 && html`<div class="small">${season.prizes.map((p) => html`<div>🎁 ${p.from === p.to ? `Hạng ${p.from}` : `Hạng ${p.from}–${p.to}`}: <b>${p.title}</b></div>`)}</div>`}
    <div class="small pri">Xem bảng điểm giải ›</div>
  </div>`
}
function SeasonBoard({ season }) {
  return html`<div class="card col">
    <b>🏆 ${season.name}</b>
    <div class="small muted">${dmy(season.start_at)} – ${dmy(season.end_at)} • ${season.players} người tham gia. Mỗi người bắt đầu với <b>${season.start_points}</b> điểm, tính tối đa <b>${season.max_hands}</b> ván chơi với người.
      Mỗi ván: Nhất ${signed(season.pts[0])}, Nhì ${signed(season.pts[1])}, Ba ${signed(season.pts[2])}, Bét ${signed(season.pts[3])} điểm.
      ${season.chop ? `Trong ván, bị chặt mất điểm ngay, người chặt được cộng: heo đen ${season.chop[0]}, heo đỏ ${season.chop[1]}, tứ quý / đôi thông ${season.chop[2]} điểm (chặt đôi heo tính cả 2 lá).` : ''} Hết điểm thì dừng tính.
      ${season.min_hands ? ` Phải chơi đủ ${season.min_hands} ván mới được xét giải.` : ''} Điểm giải là điểm trong game, không mua bán hay đổi được.</div>
    ${season.prizes?.length > 0 && html`<div class="small">${season.prizes.map((p) => html`<div>🎁 ${p.from === p.to ? `Hạng ${p.from}` : `Hạng ${p.from}–${p.to}`}: <b>${p.title}</b>${p.detail ? ` – ${p.detail}` : ''}</div>`)}</div>`}
    ${season.note && html`<div class="small">${season.note}</div>`}
    ${!season.top?.length ? html`<div class="muted">Chưa có ai tham gia.</div>` : html`<div class="table-wrap"><table class="lb"><thead><tr><th>#</th><th>Người chơi</th><th class="right">Điểm</th><th class="right">Nhất</th><th class="right">Ván</th></tr></thead>
      <tbody>${season.top.map((r) => html`<tr class=${r.me ? 'me' : ''}><td>${r.rank <= 3 ? ['🥇', '🥈', '🥉'][r.rank - 1] : r.rank}</td><td>${r.name}${!r.eligible ? html` <span class="small muted">(chưa đủ ván)</span>` : ''}</td><td class="right"><b>${r.points}</b></td><td class="right">${r.wins}</td><td class="right">${r.hands}</td></tr>`)}</tbody></table></div>`}
  </div>`
}

function Leaderboard({ onExit, season }) {
  const [period, setPeriod] = useState(season ? 'season' : 'week'); const [rows, setRows] = useState(null)
  useEffect(() => { if (period === 'season') return; setRows(null); rpc('game_leaderboard', { p_period: period }).then(setRows).catch((e) => { toast(e.message, true); setRows([]) }) }, [period])
  return html`<div class="col">
    <div class="row"><button class="ghost sm" onClick=${onExit}>← Menu</button><b class="grow">🏆 Bảng xếp hạng</b></div>
    <div class="chips">${[...(season ? [['season', '🏆 Giải đấu']] : []), ['week', 'Tuần này'], ['month', 'Tháng này'], ['all', 'Tất cả']].map(([k, l]) => html`<button class=${'chip' + (period === k ? ' on' : '')} onClick=${() => setPeriod(k)}>${l}</button>`)}</div>
    ${period === 'season' ? html`<${SeasonBoard} season=${season} />` : html`<div class="card"><div class="small muted" style="margin-bottom:8px">Chỉ tính ván chơi với người. Mỗi ván: về Nhất được (số người − 1) điểm, Nhì ít hơn 1 điểm..., Bét 0 điểm. Chơi vui, không cược.</div>
      ${rows == null ? html`<div class="muted">Đang tải...</div>` : !rows.length ? html`<div class="muted">Chưa có ván nào trong kỳ này.</div>`
        : html`<div class="table-wrap"><table class="lb"><thead><tr><th>#</th><th>Người chơi</th><th class="right">Điểm</th><th class="right">Nhất</th><th class="right">Ván</th></tr></thead>
          <tbody>${rows.map((r, i) => html`<tr class=${r.me ? 'me' : ''}><td>${i < 3 ? ['🥇', '🥈', '🥉'][i] : i + 1}</td><td>${r.name}</td><td class="right"><b>${r.points}</b></td><td class="right">${r.wins}</td><td class="right">${r.games}</td></tr>`)}</tbody></table></div>`}
    </div>`}
  </div>`
}

// ---------- Ứng dụng ----------
function App() {
  const [view, setView] = useState('menu')
  const [season, setSeason] = useState(null)
  const [session, setSession] = useState(undefined)
  const [room, setRoom] = useState(null)
  const [sound, setSoundState] = useState(soundOn())
  useEffect(() => { const f = () => unlock(); document.addEventListener('pointerdown', f, { once: true }); return () => document.removeEventListener('pointerdown', f) }, [])
  const toggleSound = () => {
    const on = !sound; setSound(on); setSoundState(on); unlock()
    if (on) speak([['f', 'sound_on']], 0)
  }
  const invite = new URLSearchParams(location.search).get('ban')
  useEffect(() => {
    if (APP) { setSession({ user: { email: APP.email } }); return }
    sb.auth.getSession().then(({ data }) => setSession(data.session))
    const { data } = sb.auth.onAuthStateChange((_e, s) => setSession(s))
    return () => data.subscription.unsubscribe()
  }, [])
  // Link mời ?ban=123456: đăng nhập xong tự vào bàn
  useEffect(() => {
    if (!invite || session === undefined) return
    if (!session) { setView('login'); return }
    rpc('game_join', { p_code: invite }).then((id) => { setRoom(id); setView('room'); history.replaceState(null, '', location.pathname) }).catch((e) => toast(e.message, true))
  }, [session])
  useEffect(() => { if (session === undefined) return; rpc('game_season_current').then(setSeason).catch(() => setSeason(null)) }, [session, view])
  const user = session?.user?.email ? session.user.email.split('@')[0] : ''
  const online = () => setView(session ? 'lobby' : 'login')
  let body
  if (view === 'bot') body = html`<${BotGame} onExit=${() => setView('menu')} />`
  else if (view === 'login') body = html`<${Login} onBack=${() => setView('menu')} onDone=${() => setView(invite ? 'menu' : 'lobby')} />`
  else if (view === 'lobby') body = session ? html`<${Lobby} user=${user} onExit=${() => setView('menu')} onEnter=${(id) => { setRoom(id); setView('room') }} />` : html`<${Login} onBack=${() => setView('menu')} onDone=${() => setView('lobby')} />`
  else if (view === 'room' && room) body = html`<${OnlineRoom} roomId=${room} onLeave=${() => { setRoom(null); setView('lobby') }} />`
  else if (view === 'rank') body = html`<${Leaderboard} season=${season} onExit=${() => setView('menu')} />`
  else body = html`<div class="col">
    <div class="card hero"><b style="font-size:17px">Tiến lên miền Nam</b><div class="small muted">Mini game giải trí dành cho khách hàng BeautyStore. Chơi vui, không cược.</div></div>
    <${SeasonCard} season=${season} onOpen=${() => setView('rank')} />
    <div class="menu">
      <div class="card col" onClick=${() => setView('bot')}><div class="ico">🤖</div><b>Chơi với máy</b><div class="small muted">Chơi ngay, không cần đăng nhập</div></div>
      <div class="card col" onClick=${online}><div class="ico">👥</div><b>Chơi với người</b><div class="small muted">Tạo bàn, mời bạn bè là khách hàng BeautyStore</div></div>
      <div class="card col" onClick=${() => setView('rank')}><div class="ico">🏆</div><b>Bảng xếp hạng</b><div class="small muted">Top người chơi tuần / tháng</div></div>
    </div>
    <details class="card"><summary><b>Luật chơi</b></summary><div class="small" style="line-height:1.6">
      Mỗi người 13 lá. Thứ tự lá: 3 &lt; 4 &lt; ... &lt; K &lt; A &lt; 2; cùng số so chất ♠ &lt; ♣ &lt; ♦ &lt; ♥.<br />
      Bộ đánh được: lá lẻ, đôi, sám cô (3 lá), tứ quý, sảnh (từ 3 lá liên tiếp, không có 2), đôi thông (từ 3 đôi liên tiếp, không có 2).<br />
      Chặn bằng bộ cùng loại, cùng số lá và lá cao nhất lớn hơn. Đã bỏ lượt thì chờ vòng sau.<br />
      Chặt heo: 3 đôi thông hoặc tứ quý chặt 1 heo; tứ quý hoặc 4 đôi thông chặt đôi heo; tứ quý chặt 3 đôi thông; 4 đôi thông chặt tứ quý.<br />
      Ván đầu, ai có lá nhỏ nhất đi trước và phải đánh kèm lá đó; ván sau người về nhất đi trước. Mỗi lượt 30 giây, hết giờ tự bỏ lượt.
    </div></details>
  </div>`
  return html`<div class="gwrap">
    <div class="gtop"><div class="logo">🃏</div><h1 class="grow">Tiến lên • BeautyStore</h1>
      <button class="ghost sm" title=${sound ? 'Tắt âm thanh' : 'Bật âm thanh'} onClick=${toggleSound}>${sound ? '🔊 Âm thanh' : '🔇 Tắt tiếng'}</button></div>
    ${body}
  </div>`
}

render(html`<${App} />`, document.getElementById('app'))
