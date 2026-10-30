import { describe, expect, it } from 'vitest'
import type { GameType } from '../src/types/game'
import { applyAction, chooseAiAction, flightDestination, initialPosition, publicState, type Position } from '../src/mocks/engine'

const random = () => 0.5
const initial = (type: GameType = 'AEROPLANE') => initialPosition(type, type === 'DOUDIZHU' ? 3 : 2, 0, 0, 'normal', random)
const moving = (progress: number, dice: number) => {
  const position = initial()
  Object.assign(position.state, { phase: 'MOVE', dice, movablePieces: [0] })
  position.state.pieces![0]![0] = progress
  return position
}

describe('飞行棋精确相对航程规则', () => {
  it.each([
    [-1, 6, 0], [-1, 5, -1], [0, 3, 7], [10, 1, 15], [14, 4, 30],
    [46, 1, 51], [47, 4, 51], [50, 1, 51], [51, 1, 52], [56, 1, 57], [56, 4, 54], [57, 6, 57],
  ])('航程 %i 加 %i 点到 %i，不连跳', (progress, dice, expected) => {
    expect(flightDestination(progress!, dice!)).toBe(expected)
  })

  it('只撞跳跃后的最终格；中途格、私有航道和机场不受影响', () => {
    const position = moving(0, 3)
    position.state.pieces![1] = [42, 46, 52, -1]
    const next = applyAction(position, { type: 'MOVE', piece: 0 }, random).position
    expect(next.state.pieces![0]![0]).toBe(7)
    expect(next.state.pieces![1]).toEqual([42, -1, 52, -1])
    expect(position.state.pieces![1]![1]).toBe(46)
  })

  it('捷径只撞三十格；同一最终格的多架敌机一起回机场', () => {
    const position = moving(14, 4)
    position.state.pieces![1] = [5, 17, 17, 57]
    const next = applyAction(position, { type: 'MOVE', piece: 0 }, random).position
    expect(next.state.pieces![0]![0]).toBe(30)
    expect(next.state.pieces![1]).toEqual([5, -1, -1, 57])
  })

  it('六点起飞零，奖励掷骰，连续三次六点结束本回合', () => {
    let position = applyAction(initial(), { type: 'ROLL' }, () => 0.99).position
    expect(position.state).toMatchObject({ dice: 6, phase: 'MOVE', consecutiveSixes: 1, movablePieces: [0, 1, 2, 3] })
    position = applyAction(position, { type: 'MOVE', piece: 0 }, random).position
    expect(position.state.pieces![0]![0]).toBe(0)
    expect(position.state).toMatchObject({ turn: 0, phase: 'ROLL' })
    position = applyAction(position, { type: 'ROLL' }, () => 0.99).position
    position = applyAction(position, { type: 'MOVE', piece: 0 }, random).position
    position = applyAction(position, { type: 'ROLL' }, () => 0.99).position
    expect(position.state).toMatchObject({ turn: 1, phase: 'ROLL', consecutiveSixes: 0, movablePieces: [] })
    expect(position.state.pieces![0]![0]).toBe(6)
  })

  it('非六点不能起飞；不能重复掷骰、越界选飞机或注入点数和胜负', () => {
    const start = initial()
    const rolled = applyAction(start, { type: 'ROLL' }, random).position
    expect(rolled.state).toMatchObject({ turn: 1, phase: 'ROLL', movablePieces: [] })
    const position = moving(0, 3)
    for (const action of [{ type: 'MOVE', piece: 4 }, { type: 'MOVE', piece: 1 }, { type: 'ROLL' }, { type: 'MOVE', piece: 0, winner: 0 }]) {
      expect(() => applyAction(position, action, random)).toThrow()
    }
    expect(() => applyAction(start, { type: 'ROLL', dice: 6 }, random)).toThrow()
    expect(() => flightDestination(58, 1)).toThrow()
  })

  it('进入私有航道不碰撞，抵达终点不能再动，全部抵达才获胜', () => {
    let position = moving(51, 1)
    position.state.pieces![1] = [39, 52, -1, -1]
    position = applyAction(position, { type: 'MOVE', piece: 0 }, random).position
    expect(position.state.pieces![1]).toEqual([39, 52, -1, -1])
    expect(position.state.finished).toBe(false)
    position = moving(56, 1)
    position.state.pieces![0] = [56, 57, 57, 57]
    expect(applyAction(position, { type: 'MOVE', piece: 0 }, random).position.state).toMatchObject({ finished: true, winner: 0 })
  })
})

describe('五子棋与斗地主', () => {
  it.each([[1, 0], [0, 1], [1, 1], [1, -1]])('五子棋方向 %i,%i 连五获胜，棋盘始终十五乘十五', (dr, dc) => {
    const position = initial('GOMOKU')
    for (let i = 0; i < 4; i += 1) position.state.board![3 + dr! * i]![7 + dc! * i] = 1
    const done = applyAction(position, { type: 'PLACE', row: 3 + dr! * 4, col: 7 + dc! * 4 }, random).position
    expect(done.state).toMatchObject({ finished: true, winner: 0 })
    expect(done.state.winningLine).toHaveLength(5)
    expect(done.state.board).toHaveLength(15)
    expect(done.state.board!.every((line) => line.length === 15)).toBe(true)
  })

  it('非法动作原子拒绝，不改变输入局面', () => {
    const position = initial('GOMOKU')
    position.state.board![0]![0] = 1
    const copy = structuredClone(position)
    for (const action of [{ type: 'PLACE', row: -1, col: 0 }, { type: 'PLACE', row: 0, col: 15 }, { type: 'PLACE', row: 0, col: 0 }, { type: 'BID', score: 3 }, null]) {
      expect(() => applyAction(position, action, random)).toThrow()
      expect(position).toEqual(copy)
    }
  })

  it('发牌五十四张不重叠，全不叫重新发牌，最高叫分确定地主', () => {
    let position = initial('DOUDIZHU')
    expect(new Set([...position.state.hands!.flat(), ...position.state.bottom!]).size).toBe(54)
    for (let i = 0; i < 3; i += 1) position = applyAction(position, { type: 'BID', score: 0 }, random).position
    expect(position.state.phase).toBe('BID')
    expect(position.bidCount).toBe(0)
    expect(new Set([...position.state.hands!.flat(), ...position.state.bottom!]).size).toBe(54)
    position = applyAction(position, { type: 'BID', score: 1 }, random).position
    expect(() => applyAction(position, { type: 'BID', score: 1 }, random)).toThrow()
    position = applyAction(position, { type: 'BID', score: 2 }, random).position
    position = applyAction(position, { type: 'BID', score: 0 }, random).position
    expect(position.state.phase).toBe('PLAY')
    expect(position.state.hands![position.state.landlord!]).toHaveLength(20)
    expect(publicState(position.state, 0).hands!.slice(1)).toEqual([[], []])
  })

  function cardPosition(): Position {
    const position = initial('DOUDIZHU')
    Object.assign(position.state, { phase: 'PLAY', landlord: 0, hands: [[0, 1, 2, 3, 52, 53], [4, 5], [8, 9]], handCounts: [6, 2, 2] })
    return position
  }

  it('炸弹翻倍、两家不出后领出，王炸结算；拒绝重复牌、越权手牌和非法牌型', () => {
    let position = cardPosition()
    for (const action of [{ type: 'PLAY', cards: [0, 0] }, { type: 'PLAY', cards: [4] }, { type: 'PLAY', cards: [0, 52] }, { type: 'PASS' }]) expect(() => applyAction(position, action, random)).toThrow()
    position = applyAction(position, { type: 'PLAY', cards: [0, 1, 2, 3] }, random).position
    expect(position.state.multiplier).toBe(2)
    expect(() => applyAction(position, { type: 'PLAY', cards: [4, 5] }, random)).toThrow()
    position = applyAction(position, { type: 'PASS' }, random).position
    position = applyAction(position, { type: 'PASS' }, random).position
    expect(position.state).toMatchObject({ turn: 0, lastCards: [], passes: 0 })
    position = applyAction(position, { type: 'PLAY', cards: [52, 53] }, random).position
    expect(position.state).toMatchObject({ finished: true, winner: 0, multiplier: 4 })
  })
})

describe('完整正常对局可终止', () => {
  it.each<GameType>(['GOMOKU', 'DOUDIZHU', 'AEROPLANE'])('%s 从普通初始局面执行合法动作直到结算', (type) => {
    let seed = 12345
    const rng = () => { seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0; return seed / 4294967296 }
    let position = initialPosition(type, type === 'DOUDIZHU' ? 3 : 2, 0, 0, 'normal', rng)
    let steps = 0
    while (!position.state.finished && steps < 5000) {
      position = applyAction(position, chooseAiAction(position), rng).position
      steps += 1
    }
    expect(steps).toBeLessThan(5000)
    expect(position.state.finished).toBe(true)
    expect(position.state.phase).toBe('FINISHED')
  })
})
