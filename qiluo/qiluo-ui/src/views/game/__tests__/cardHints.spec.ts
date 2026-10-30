import { describe, expect, it } from 'vitest'
import { beats, cardPattern, suggestCards } from '../cardHints'

// 使用契约中的牌面编码：点数从 3 到 2，每组四种花色，最后为大小王。
const cards = (...groups: [number, number][]) => groups.flatMap(([rank, count]) => Array.from({ length: count }, (_, suit) => rank * 4 + suit))

describe('玩家可见手牌提示', () => {
  it.each([
    [cards([0, 1]), '单张'],
    [cards([0, 2]), '对子'],
    [cards([0, 3]), '三张'],
    [cards([0, 4]), '炸弹'],
    [[52, 53], '王炸'],
    [cards([0, 3], [2, 1]), '三带一'],
    [cards([0, 3], [2, 2]), '三带对'],
    [cards([0, 1], [1, 1], [2, 1], [3, 1], [4, 1]), '顺子'],
    [cards([0, 2], [1, 2], [2, 2]), '连对'],
    [cards([0, 3], [1, 3]), '飞机'],
    [cards([0, 3], [1, 3], [5, 2]), '飞机带单'],
    [cards([0, 3], [1, 3], [5, 2], [6, 2]), '飞机带对'],
    [cards([0, 4], [5, 2]), '四带二'],
    [cards([0, 4], [5, 2], [6, 2]), '四带两对'],
  ])('将 %j 识别为 %s', (hand, name) => {
    expect(cardPattern(hand as number[])?.name).toBe(name)
  })

  const invalidHands = [
    [], [0, 0], [-1], [54], [NaN], [1.5],
    cards([0, 4], [1, 3], [5, 1]),
    cards([0, 3], [1, 3], [5, 4]),
    cards([8, 1], [9, 1], [10, 1], [11, 1], [12, 1]),
  ]
  // 每行使用对象，避免 it.each 将一手牌展开成多个参数。
  it.each(invalidHands.map((hand) => ({ hand })))('拒绝无效牌或组合 $hand', ({ hand }) => {
    expect(cardPattern(hand)).toBeUndefined()
  })

  it('炸弹与王炸正确比较，并拒绝非法的上一手牌', () => {
    expect(beats(cards([0, 4]), cards([12, 1]))).toBe(true)
    expect(beats([52, 53], cards([12, 4]))).toBe(true)
    expect(beats(cards([12, 4]), [52, 53])).toBe(false)
    expect(beats(cards([1, 2]), cards([0, 1]))).toBe(false)
    expect(beats(cards([1, 1]), [99])).toBe(false)
  })

  it.each([
    [cards([1, 2], [5, 1]), cards([0, 2])],
    [cards([1, 3], [5, 1]), cards([0, 3], [4, 1])],
    [cards([1, 3], [5, 2]), cards([0, 3], [4, 2])],
    [cards([1, 1], [2, 1], [3, 1], [4, 1], [5, 1]), cards([0, 1], [1, 1], [2, 1], [3, 1], [4, 1])],
    [cards([1, 2], [2, 2], [3, 2]), cards([0, 2], [1, 2], [2, 2])],
    [cards([1, 3], [2, 3]), cards([0, 3], [1, 3])],
    [cards([1, 3], [2, 3], [6, 2]), cards([0, 3], [1, 3], [5, 2])],
    [cards([1, 3], [2, 3], [6, 2], [7, 2]), cards([0, 3], [1, 3], [5, 2], [6, 2])],
    [cards([1, 4], [6, 2]), cards([0, 4], [5, 2])],
    [cards([1, 4], [6, 2], [7, 2]), cards([0, 4], [5, 2], [6, 2])],
    [[...cards([0, 4]), 52, 53], cards([12, 2])],
  ])('返回可压过对手的子集，不修改原手牌', (hand, previous) => {
    const before = [...hand]
    const hint = suggestCards(hand, previous)
    expect(hint.length).toBeGreaterThan(0)
    expect(hint.every((card) => hand.includes(card))).toBe(true)
    expect(beats(hint, previous)).toBe(true)
    expect(hand).toEqual(before)
  })

  it('只剩炸弹时仍给出可用提示，而非误报不出', () => {
    expect(suggestCards(cards([0, 4]), cards([12, 2]))).toEqual(cards([0, 4]))
    expect(suggestCards([52, 53], cards([12, 4]))).toEqual([52, 53])
    expect(suggestCards(cards([0, 4]), [52, 53])).toEqual([])
  })

  it('最坏情况按点数组合搜索，避免花色子集指数枚举', () => {
    const hand = cards([0, 4], [2, 4], [4, 4], [6, 4], [8, 4])
    const previous = cards([7, 2], [8, 2], [9, 2], [10, 2], [11, 2])
    for (let sample = 0; sample < 1000; sample += 1) {
      expect(suggestCards(hand, previous)).toEqual(cards([0, 4]))
    }
  })
})
