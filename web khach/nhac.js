// Nhạc nền nhẹ cho giao diện lễ, tự tạo bằng Web Audio (không cần tải file nhạc).
// Giáng sinh: "Jingle Bells" (năm 1857, không còn bản quyền), tiếng hộp nhạc.
// Tết: giai điệu ngũ cung vui tươi tự soạn, tiếng gảy như đàn tranh.
// Trình duyệt chỉ cho phát sau khi khách chạm vào trang.
const N = { F2: 87.31, G2: 98, A2: 110, C3: 130.81, D3: 146.83, F3: 174.61, G3: 196,
  C5: 523.25, D5: 587.33, E5: 659.25, F5: 698.46, G5: 783.99, A5: 880, C6: 1046.5, D6: 1174.66, E6: 1318.51 }
const notes = (list) => list.split(/\s*,\s*/).map((x) => x.split(' ')).map(([n, d]) => [N[n], +d])
const SONGS = {
  noel: {
    beat: 0.42, bar: 4, rest: 4, tone: 'bell',
    melody: notes('E5 1, E5 1, E5 2, E5 1, E5 1, E5 2, E5 1, G5 1, C5 1.5, D5 .5, E5 4,' +
      'F5 1, F5 1, F5 1.5, F5 .5, F5 1, E5 1, E5 1, E5 .5, E5 .5, E5 1, D5 1, D5 1, E5 1, D5 2, G5 2,' +
      'E5 1, E5 1, E5 2, E5 1, E5 1, E5 2, E5 1, G5 1, C5 1.5, D5 .5, E5 4,' +
      'F5 1, F5 1, F5 1.5, F5 .5, F5 1, E5 1, E5 1, E5 .5, E5 .5, G5 1, G5 1, F5 1, D5 1, C5 4'),
    bass: 'C3 C3 C3 C3 F3 C3 G3 G3 C3 C3 C3 C3 F3 C3 G3 C3'
  },
  tet: {
    beat: 0.34, bar: 2, rest: 2, tone: 'pluck',
    melody: notes('G5 .5, A5 .5, C6 1, A5 .5, G5 .5, E5 1, G5 .5, E5 .5, D5 .5, E5 .5, G5 2,' +
      'C6 .5, A5 .5, G5 .5, A5 .5, C6 1, D6 1, E6 .5, D6 .5, C6 .5, A5 .5, G5 2,' +
      'E5 .5, G5 .5, A5 1, G5 .5, E5 .5, D5 1, C5 .5, D5 .5, E5 .5, G5 .5, A5 2,' +
      'C6 .5, A5 .5, G5 .5, E5 .5, D5 1, E5 1, G5 .5, E5 .5, D5 .5, D5 .5, C5 2'),
    bass: 'C3 A2 C3 G2 C3 F2 A2 G2 C3 G2 C3 A2 F2 G2 G2 C3'
  }
}

let ctx = null, out = null, timer = 0, on = null

function voice(f, t, vol, len, tone) {
  const env = ctx.createGain()
  env.gain.setValueAtTime(0.0001, t)
  env.gain.exponentialRampToValueAtTime(vol, t + (tone === 'pluck' ? 0.004 : 0.006))
  env.gain.exponentialRampToValueAtTime(0.0001, t + len)
  env.connect(out)
  const parts = tone === 'pluck' ? [[1, 1, 'triangle'], [2, 0.35, 'sine'], [3, 0.12, 'sine']] : [[1, 1, 'sine'], [2, 0.28, 'sine'], [4.2, 0.07, 'sine']]
  parts.forEach(([k, v, type]) => {
    const o = ctx.createOscillator(), g = ctx.createGain()
    o.type = type; o.frequency.value = f * k; g.gain.value = v
    if (tone === 'pluck' && k === 1) { o.frequency.setValueAtTime(f * 1.012, t); o.frequency.exponentialRampToValueAtTime(f, t + 0.08) }      // nhấn nhá như gảy đàn
    o.connect(g); g.connect(env)
    o.start(t); o.stop(t + len + 0.05)
  })
}
function loop(song, t0) {
  const S = SONGS[song], B = S.beat
  let t = t0
  for (const [f, d] of S.melody) { voice(f, t, 0.5, S.tone === 'pluck' ? 0.9 : 1.5, S.tone); t += d * B }
  S.bass.split(' ').forEach((n, i) => voice(N[n], t0 + i * S.bar * B, 0.22, S.bar * B * 1.2, S.tone))      // nốt trầm nhẹ đầu mỗi ô nhịp
  const next = t + S.rest * B
  timer = setTimeout(() => on === song && loop(song, next), (next - ctx.currentTime - 1) * 1000)
}

export function playMusic(song = 'noel') {
  if (on === song) return
  if (on) stopNow()
  on = song
  ctx = new (window.AudioContext || window.webkitAudioContext)()
  out = ctx.createGain(); out.gain.value = 0.09                    // nhỏ, chỉ làm nền
  const echo = ctx.createDelay(); echo.delayTime.value = 0.24
  const fb = ctx.createGain(); fb.gain.value = 0.28
  const wet = ctx.createGain(); wet.gain.value = 0.3
  out.connect(ctx.destination); out.connect(echo); echo.connect(fb); fb.connect(echo); echo.connect(wet); wet.connect(ctx.destination)
  ctx.resume().catch(() => {})
  loop(song, ctx.currentTime + 0.1)
}
function stopNow() { on = null; clearTimeout(timer); ctx?.close().catch(() => {}); ctx = null }
export function stopMusic() {
  if (!on) return
  on = null
  clearTimeout(timer)
  out.gain.setTargetAtTime(0, ctx.currentTime, 0.15)      // nhỏ dần rồi đóng (bỏ luôn các nốt đã hẹn)
  const old = ctx
  setTimeout(() => { old.close().catch(() => {}); if (ctx === old) ctx = null }, 700)
}
export const musicOn = () => !!on
