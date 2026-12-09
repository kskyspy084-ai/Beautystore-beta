// Âm thanh game: giọng người thật (thu sẵn bằng giọng đọc tiếng Việt tự nhiên, 2 giọng nữ / nam theo ghế)
// + tiếng bài thật (Kenney Casino Audio, giấy phép CC0 - xem audio/sfx/LICENSE-Kenney-CC0.txt).
// File nằm trong game/audio: f/ (giọng nữ), m/ (giọng nam), sfx/ (tiếng bài). Phát bằng Web Audio để không trễ.
import { rank, suit } from './engine.js'

const BASE = new URL('./audio/', import.meta.url).href
const KEY = 'tl-sound'
let enabled = (() => { try { return localStorage.getItem(KEY) !== 'off' } catch { return true } })()
let ctx = null
const buffers = new Map()     // đường dẫn -> Promise<AudioBuffer>
let voiceUntil = 0            // giọng đang đọc tới lúc nào (để câu sau không đè câu trước)

export const soundOn = () => enabled
export function setSound(on) { enabled = on; try { localStorage.setItem(KEY, on ? 'on' : 'off') } catch { /* bỏ qua */ } }

function ac() {
  if (!ctx) ctx = new (window.AudioContext || window.webkitAudioContext)()
  if (ctx.state === 'suspended') ctx.resume()
  return ctx
}
function load(path) {
  if (!buffers.has(path)) {
    buffers.set(path, fetch(BASE + path).then((r) => { if (!r.ok) throw new Error(path); return r.arrayBuffer() })
      .then((b) => new Promise((res, rej) => ac().decodeAudioData(b, res, rej))).catch(() => { buffers.delete(path); return null }))
  }
  return buffers.get(path)
}
async function play(path, { at = 0, vol = 1, rate = 1 } = {}) {
  const buf = await load(path)
  if (!buf || !enabled) return 0
  const c = ac(); const src = c.createBufferSource(); const g = c.createGain()
  src.buffer = buf; src.playbackRate.value = rate; g.gain.value = vol
  src.connect(g).connect(c.destination)
  src.start(Math.max(c.currentTime, at))
  return buf.duration / rate
}

/** Lần chạm đầu tiên: mở khóa âm thanh (iPhone) và tải trước tiếng bài + các câu hay dùng */
export function unlock() {
  try { ac() } catch { return }
  if (unlock.done) return
  unlock.done = true
  const pre = ['sfx/place1', 'sfx/place2', 'sfx/place3', 'sfx/place4', 'sfx/shove1', 'sfx/shove2', 'sfx/slide', 'sfx/shuffle', 'sfx/chips', 'sfx/fan',
    'f/deal', 'f/first_me', 'f/turn_me', 'f/win', 'f/lose', 'f/me_1', 'f/me_2', 'f/me_3', 'f/me_4']
  for (const v of ['f', 'm']) for (let i = 1; i <= 5; i++) pre.push(`${v}/pass_${i}`)
  let i = 0
  const next = () => { if (i < pre.length) load(pre[i++] + '.mp3').then(next) }
  for (let k = 0; k < 4; k++) next()
}

/** Tiếng hiệu ứng: card | chop | pass | deal | win | turn */
export function sfx(kind) {
  if (!enabled) return
  const pick = (a) => a[Math.floor(Math.random() * a.length)]
  if (kind === 'card') play(`sfx/${pick(['place1', 'place2', 'place3', 'place4'])}.mp3`, { vol: 0.9, rate: 0.95 + Math.random() * 0.1 })
  else if (kind === 'chop') { play(`sfx/${pick(['shove1', 'shove2'])}.mp3`, { vol: 1 }); play('sfx/chips2.mp3', { vol: 0.6 }) }
  else if (kind === 'pass') play('sfx/slide.mp3', { vol: 0.35 })
  else if (kind === 'deal') play('sfx/shuffle.mp3', { vol: 0.8 })
  else if (kind === 'win') play('sfx/chips.mp3', { vol: 1 })
  else if (kind === 'turn') chime()
}
function chime() {
  try {
    const c = ac(); const t = c.currentTime
    ;[[880, 0], [1320, 0.11]].forEach(([f, d]) => {
      const o = c.createOscillator(); const g = c.createGain()
      o.type = 'sine'; o.frequency.value = f
      g.gain.setValueAtTime(0.0001, t + d); g.gain.exponentialRampToValueAtTime(0.12, t + d + 0.01); g.gain.exponentialRampToValueAtTime(0.0001, t + d + 0.35)
      o.connect(g).connect(c.destination); o.start(t + d); o.stop(t + d + 0.4)
    })
  } catch { /* bỏ qua */ }
}

/**
 * Đọc nối tiếp các câu thu sẵn. lines: [[giọng 'f' | 'm', mã câu], ...]
 * Câu mới bắt đầu sau câu đang đọc (tối đa chờ 1,2 giây, quá thì đọc chồng để không bị trễ so với bàn chơi).
 */
export async function speak(lines, delay = 0.12) {
  if (!enabled || !lines?.length) return
  const c = ac()
  let at = Math.max(c.currentTime + delay, Math.min(voiceUntil, c.currentTime + 1.2))
  for (const [v, key] of lines) {
    const buf = await load(`${v}/${key}.mp3`)
    if (!buf) continue
    at = Math.max(at, c.currentTime)
    await play(`${v}/${key}.mp3`, { at })
    at += buf.duration + 0.05
  }
  voiceUntil = at
}

/** Giọng theo ghế: ghế chẵn giọng nữ, ghế lẻ giọng nam */
export const voiceOf = (seat) => (seat % 2 === 0 ? 'f' : 'm')

/** Mã câu đọc khi đánh một bộ (combo: kết quả classify; prevCombo: bộ bị chặn nếu có) */
export function comboKey(combo, prevCombo) {
  const r = rank(combo.top)
  const chop = prevCombo && (combo.type === 'quad' || combo.type === 'pairs') && combo.type !== prevCombo.type
  if (chop) return rank(prevCombo.top) === 12 ? (prevCombo.type === 'pair' ? 'chop_doiheo' : 'chop_heo') : (Math.random() < 0.5 ? 'chop' : 'chop2')
  switch (combo.type) {
    case 'single': return `s_${r}_${suit(combo.top)}`
    case 'pair': return `p_${r}`
    case 'triple': return `t_${r}`
    case 'quad': return `q_${r}`
    case 'straight': return `st_${Math.min(combo.len, 12)}`
    case 'pairs': return `dt_${Math.min(combo.len, 6)}`
  }
  return null
}
export const passKey = () => `pass_${1 + Math.floor(Math.random() * 5)}`
export const isChop = (combo, prevCombo) => !!prevCombo && (combo.type === 'quad' || combo.type === 'pairs') && combo.type !== prevCombo.type
