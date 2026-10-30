/** 只基于玩家可见手牌给出建议，提交动作仍由服务端权威校验。 */
export const cardRank = (card: number) => card >= 52 ? card - 39 : Math.floor(card / 4)
type Pattern = { name: string; kind: string; rank: number; size: number }
const validCards = (cards: number[]) => cards.length <= 20
  && cards.every((card) => Number.isInteger(card) && card >= 0 && card <= 53)
  && new Set(cards).size === cards.length

export function cardPattern(cards: number[]): Pattern | undefined {
  if (!cards.length || !validCards(cards)) return undefined
  const ranks = cards.map(cardRank).sort((a, b) => a - b)
  const groups = new Map<number, number>()
  ranks.forEach((rank) => groups.set(rank, (groups.get(rank) ?? 0) + 1))
  const entries = [...groups].sort((a, b) => a[0] - b[0])
  const size = cards.length
  const result = (name: string, kind: string, rank: number): Pattern => ({ name, kind, rank, size })
  if (size === 2 && cards.includes(52) && cards.includes(53)) return result('王炸', 'rocket', 14)
  if (entries.length === 1) {
    const labels = ['', '单张', '对子', '三张', '炸弹']
    if (size <= 4) return result(labels[size]!, size === 4 ? 'bomb' : `same${size}`, ranks[0]!)
  }
  const triple = entries.find(([, count]) => count === 3)
  if (triple && (size === 4 || (size === 5 && entries.length === 2))) return result(size === 4 ? '三带一' : '三带对', `triple${size}`, triple[0])
  const sequence = (values: number[]) => values.length > 1 && values.at(-1)! < 12 && values.every((value, index) => index === 0 || value === values[index - 1]! + 1)
  const distinct = entries.map(([rank]) => rank)
  if (size >= 5 && entries.every(([, count]) => count === 1) && sequence(distinct)) return result('顺子', 'straight', ranks.at(-1)!)
  if (size >= 6 && entries.every(([, count]) => count === 2) && sequence(distinct)) return result('连对', 'pairs', ranks.at(-1)!)
  const four = entries.find(([, count]) => count === 4)
  if (four && size === 6) return result('四带二', 'four2', four[0])
  if (four && size === 8 && entries.length === 3 && entries.filter(([, count]) => count === 2).length === 2) return result('四带两对', 'four4', four[0])
  // 单翅可同点数，但不能与连续三张的主体点数重叠。
  for (const unit of [3, 4, 5]) {
    const length = size / unit
    if (!Number.isInteger(length) || length < 2) continue
    for (let start = 0; start + length <= 12; start += 1) {
      const body = Array.from({ length }, (_, index) => start + index)
      if (!body.every((rank) => groups.get(rank) === 3)) continue
      const wings = entries.filter(([rank]) => !body.includes(rank))
      const wingCount = wings.reduce((total, [, count]) => total + count, 0)
      if ((unit === 3 && wingCount === 0) || (unit === 4 && wingCount === length) || (unit === 5 && wings.length === length && wings.every(([, count]) => count === 2))) {
        return result(unit === 3 ? '飞机' : unit === 4 ? '飞机带单' : '飞机带对', `plane${unit}`, start + length - 1)
      }
    }
  }
  return undefined
}
function beatsPattern(next: Pattern | undefined, last: Pattern | undefined) {
  if (!next) return false
  if (!last) return true
  if (last.kind === 'rocket') return false
  if (next.kind === 'rocket') return true
  if (next.kind === 'bomb' && last.kind !== 'bomb') return true
  return next.kind === last.kind && next.size === last.size && next.rank > last.rank
}
export function beats(candidate: number[], previous: number[]) {
  if (previous.length && !cardPattern(previous)) return false
  return beatsPattern(cardPattern(candidate), cardPattern(previous))
}

export function suggestCards(hand: number[], previous: number[]): number[] {
  if (!validCards(hand) || !hand.length) return []
  const sorted = [...hand].sort((a, b) => cardRank(a) - cardRank(b) || a - b)
  if (!previous.length) return [sorted[0]!]
  const last = cardPattern(previous)
  if (!last || last.kind === 'rocket') return []
  const groups = new Map<number, number[]>()
  sorted.forEach((card) => {
    const rank = cardRank(card)
    groups.set(rank, [...(groups.get(rank) ?? []), card])
  })
  const entries = [...groups]
  const accept = (cards: number[]) => beatsPattern(cardPattern(cards), last)
  // 按点数组合构造牌型，避免枚举 C(20, 10) 种花色组合。
  // 二十张手牌最多十五个点数组和十二个顺序起点。
  const attach = (body: number[], bodyRanks: number[], count: number, paired: boolean) => {
    const rest = entries.filter(([rank]) => !bodyRanks.includes(rank))
    const wings = paired
      ? rest.filter(([, cards]) => cards.length >= 2).slice(0, count).flatMap(([, cards]) => cards.slice(0, 2))
      : rest.flatMap(([, cards]) => cards).slice(0, count)
    if (wings.length !== count * (paired ? 2 : 1)) return []
    const candidate = [...body, ...wings]
    return accept(candidate) ? candidate : []
  }
  if (['same1', 'same2', 'same3', 'bomb', 'triple4', 'triple5', 'four2', 'four4'].includes(last.kind)) {
    const bodySize = last.kind.startsWith('triple') ? 3 : last.kind.startsWith('four') ? 4 : last.size
    for (const [rank, cards] of entries) {
      if (rank <= last.rank || cards.length < bodySize) continue
      const body = cards.slice(0, bodySize)
      if (last.kind === 'triple4' || last.kind === 'triple5' || last.kind === 'four2' || last.kind === 'four4') {
        const count = last.kind.startsWith('triple') ? 1 : 2
        const candidate = attach(body, [rank], count, last.kind === 'triple5' || last.kind === 'four4')
        if (candidate.length) return candidate
      } else if (accept(body)) return body
    }
  } else {
    const copies = last.kind === 'straight' ? 1 : last.kind === 'pairs' ? 2 : 3
    const unit = last.kind === 'plane4' ? 4 : last.kind === 'plane5' ? 5 : copies
    const length = last.size / unit
    for (let start = 0; start + length <= 12; start += 1) {
      if (start + length - 1 <= last.rank) continue
      const ranks = Array.from({ length }, (_, index) => start + index)
      if (!ranks.every((rank) => (groups.get(rank)?.length ?? 0) >= copies)) continue
      const body = ranks.flatMap((rank) => groups.get(rank)!.slice(0, copies))
      if (unit > copies) {
        const candidate = attach(body, ranks, length, unit === 5)
        if (candidate.length) return candidate
      } else if (accept(body)) return body
    }
  }
  for (const [, cards] of entries) {
    if (cards.length === 4 && accept(cards)) return [...cards]
  }
  return groups.has(13) && groups.has(14) ? [52, 53] : []
}
