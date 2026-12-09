// Luật Tiến lên miền Nam - dùng chung cho chơi với máy và kiểm tra trước khi đánh online.
// Lá bài = số 0..51: hạng = c >> 2 (0 = 3, 1 = 4, ... 11 = A, 12 = 2), chất = c & 3 (0 ♠, 1 ♣, 2 ♦, 3 ♥).
// Lá lớn hơn = số lớn hơn (so hạng trước, cùng hạng so chất ♠ < ♣ < ♦ < ♥).
// Máy chủ (hàm game_classify trong schema.sql) dùng đúng quy tắc này.

export const RANKS = ['3', '4', '5', '6', '7', '8', '9', '10', 'J', 'Q', 'K', 'A', '2']
export const SUITS = ['♠', '♣', '♦', '♥']
export const rank = (c) => c >> 2
export const suit = (c) => c & 3
export const label = (c) => RANKS[rank(c)] + SUITS[suit(c)]
export const isRed = (c) => suit(c) >= 2
const TWO = 12

export function newDeck() { return Array.from({ length: 52 }, (_, i) => i) }
export function shuffle(a) {
  const r = new Uint32Array(a.length); crypto.getRandomValues(r)
  for (let i = a.length - 1; i > 0; i--) { const j = r[i] % (i + 1); [a[i], a[j]] = [a[j], a[i]] }
  return a
}
export function deal(n = 4) {
  const d = shuffle(newDeck())
  return Array.from({ length: n }, (_, p) => d.slice(p * 13, p * 13 + 13).sort((a, b) => a - b))
}

/**
 * Loại bộ bài -> { type, len, top } hoặc null nếu không hợp lệ.
 * type: single | pair | triple | quad (tứ quý) | straight (sảnh) | pairs (đôi thông)
 */
export function classify(cards) {
  const cs = [...cards].sort((a, b) => a - b)
  const n = cs.length
  if (!n) return null
  const rs = cs.map(rank)
  const top = cs[n - 1]
  const same = rs.every((r) => r === rs[0])
  if (n === 1) return { type: 'single', len: 1, top }
  if (same && n === 2) return { type: 'pair', len: 2, top }
  if (same && n === 3) return { type: 'triple', len: 3, top }
  if (same && n === 4) return { type: 'quad', len: 4, top }
  // Sảnh: từ 3 lá, hạng liên tiếp, không có 2
  if (n >= 3 && rs[n - 1] < TWO && rs.every((r, i) => i === 0 || r === rs[i - 1] + 1)) return { type: 'straight', len: n, top }
  // Đôi thông: từ 3 đôi liên tiếp, không có 2
  if (n >= 6 && n % 2 === 0 && rs[n - 1] < TWO) {
    let ok = true
    for (let i = 0; i < n; i += 2) {
      if (rs[i] !== rs[i + 1]) ok = false
      if (i > 0 && rs[i] !== rs[i - 2] + 1) ok = false
    }
    if (ok) return { type: 'pairs', len: n / 2, top }
  }
  return null
}

/** Bộ `play` có chặn được bộ `prev` đang trên bàn không */
export function beats(play, prev) {
  if (!play) return false
  if (!prev) return true
  // Cùng loại, cùng độ dài: lá cao nhất lớn hơn
  if (play.type === prev.type && play.len === prev.len) return play.top > prev.top
  const prevIsTwo = rank(prev.top) === TWO
  // Chặt heo
  if (prev.type === 'single' && prevIsTwo) return play.type === 'quad' || (play.type === 'pairs' && play.len >= 3)
  if (prev.type === 'pair' && prevIsTwo) return play.type === 'quad' || (play.type === 'pairs' && play.len >= 4)
  // Tứ quý chặt 3 đôi thông; 4 đôi thông chặt tứ quý / 3 đôi thông
  if (prev.type === 'pairs' && prev.len === 3) return play.type === 'quad' || (play.type === 'pairs' && play.len >= 4)
  if (prev.type === 'quad') return play.type === 'pairs' && play.len >= 4
  return false
}

export const TYPE_NAME = { single: 'Lá lẻ', pair: 'Đôi', triple: 'Sám cô', quad: 'Tứ quý', straight: 'Sảnh', pairs: 'đôi thông' }
export const describe = (c) => !c ? '' : c.type === 'pairs' ? `${c.len} đôi thông` : c.type === 'straight' ? `Sảnh ${c.len} lá` : TYPE_NAME[c.type]

/** Mọi bộ hợp lệ có thể đánh từ bài trên tay (dùng cho máy và gợi ý) */
export function allCombos(hand) {
  const h = [...hand].sort((a, b) => a - b)
  const byRank = new Map()
  h.forEach((c) => { const r = rank(c); if (!byRank.has(r)) byRank.set(r, []); byRank.get(r).push(c) })
  const out = []
  for (const c of h) out.push([c])
  for (const [, cs] of byRank) {
    for (let i = 0; i < cs.length; i++) for (let j = i + 1; j < cs.length; j++) out.push([cs[i], cs[j]])
    if (cs.length === 3) out.push(cs.slice())
    if (cs.length === 4) { for (let k = 0; k < 4; k++) out.push(cs.filter((_, x) => x !== k)); out.push(cs.slice()) }
  }
  // Sảnh: chọn lá lớn nhất của mỗi hạng (đủ để so), độ dài 3..12
  const ranks = [...byRank.keys()].filter((r) => r < TWO).sort((a, b) => a - b)
  for (let i = 0; i < ranks.length; i++) {
    let j = i
    while (j + 1 < ranks.length && ranks[j + 1] === ranks[j] + 1) j++
    for (let s = i; s <= j; s++) for (let e = s + 2; e <= j; e++) {
      const seq = []
      for (let r = ranks[s]; r <= ranks[e]; r++) { const cs = byRank.get(r); seq.push(r === ranks[e] ? cs[cs.length - 1] : cs[0]) }
      out.push(seq)
    }
    i = j
  }
  // Đôi thông
  const pr = ranks.filter((r) => byRank.get(r).length >= 2)
  for (let i = 0; i < pr.length; i++) {
    let j = i
    while (j + 1 < pr.length && pr[j + 1] === pr[j] + 1) j++
    for (let s = i; s <= j; s++) for (let e = s + 2; e <= j; e++) {
      const seq = []
      for (let r = pr[s]; r <= pr[e]; r++) { const cs = byRank.get(r); seq.push(cs[0], cs[cs.length - 1]) }
      out.push(seq)
    }
    i = j
  }
  return out.map((cs) => ({ cards: cs.sort((a, b) => a - b), combo: classify(cs) })).filter((x) => x.combo)
}

/**
 * Máy chọn nước đi -> mảng lá bài, hoặc null = bỏ lượt.
 * prev: bộ đang trên bàn (null nếu được đánh tự do); mustInclude: lá bắt buộc (ván đầu có 3♠); others: số lá của đối thủ.
 */
export function botMove(hand, prev, { mustInclude = null, others = [] } = {}) {
  let opts = allCombos(hand).filter((o) => beats(o.combo, prev))
  if (mustInclude != null) opts = opts.filter((o) => o.cards.includes(mustInclude))
  if (!opts.length) return null
  const danger = others.some((n) => n > 0 && n <= 2)
  const bomb = (o) => o.combo.type === 'quad' || o.combo.type === 'pairs'
  const hasTwo = (o) => o.cards.some((c) => rank(c) === TWO)
  // Còn ít lá: đánh được hết thì đánh
  const all = opts.find((o) => o.cards.length === hand.length)
  if (all) return all.cards
  if (!prev) {
    // Đánh tự do: ưu tiên bộ dài chứa lá nhỏ nhất, giữ heo và bom
    const low = mustInclude ?? hand[0]
    const cand = opts.filter((o) => o.cards.includes(low) && !bomb(o) && !hasTwo(o))
    const pool = cand.length ? cand : opts.filter((o) => !bomb(o)).length ? opts.filter((o) => !bomb(o)) : opts
    pool.sort((a, b) => b.cards.length - a.cards.length || a.combo.top - b.combo.top)
    // Đối thủ sắp hết bài: đánh bộ / lá lớn để chặn
    if (danger) { const singles = pool.filter((o) => o.cards.length === 1); if (pool[0].cards.length === 1 && singles.length) return singles[singles.length - 1].cards }
    return pool[0].cards
  }
  // Chặn: bộ nhỏ nhất đủ chặn; chỉ dùng heo / bom khi cần
  opts.sort((a, b) => a.combo.top - b.combo.top)
  const cheap = opts.filter((o) => !bomb(o) && !hasTwo(o))
  if (cheap.length) return cheap[0].cards
  const twos = opts.filter((o) => !bomb(o))
  if (twos.length && (danger || hand.length <= 6 || Math.random() < 0.5)) return twos[0].cards
  const bombs = opts.filter(bomb)
  if (bombs.length && (danger || rank(prev.top) === TWO)) return bombs[0].cards
  return null
}

/** Sắp xếp bài trên tay: theo hạng (mặc định) */
export const sortHand = (h) => [...h].sort((a, b) => a - b)
