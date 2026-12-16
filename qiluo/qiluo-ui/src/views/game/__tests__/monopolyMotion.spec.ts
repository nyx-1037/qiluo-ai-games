import { describe, expect, it } from 'vitest'
import { MOTION, motionStepMs, moveSegments } from '@/components/game/monopolyMotion'
import type { MonopolyEffect } from '@/types/game'

const effect = (kind: string, extra: Partial<MonopolyEffect> = {}): MonopolyEffect => ({ kind, text: kind, ...extra })

describe('大富翁移动路径推导', () => {
  it('前进跨过出发港时逐格环绕', () => {
    const segments = moveSegments([effect('MOVE', { seat: 0, from: 38, to: 2 })], [38], [2])
    expect(segments).toHaveLength(1)
    expect(segments[0]).toMatchObject({ seat: 0, kind: 'walk', from: 38, to: 2 })
    expect(segments[0]!.cells).toEqual([39, 0, 1, 2])
  })

  it('机会卡 3 后退三格', () => {
    const segments = moveSegments([
      effect('CARD', { seat: 0, cardId: 'CHANCE_3' }),
      effect('MOVE', { seat: 0, from: 5, to: 2 }),
    ], [5], [2])
    expect(segments[0]!.cells).toEqual([4, 3, 2])
  })

  it('远距离前进按方向采样且终点精确', () => {
    const segments = moveSegments([effect('MOVE', { seat: 0, from: 0, to: 24 })], [0], [24])
    const cells = segments[0]!.cells
    expect(cells.length).toBeLessThanOrEqual(6)
    expect(cells.at(-1)).toBe(24)
    expect(cells.every((cell, index) => index === 0 || cell > cells[index - 1]!)).toBe(true)
  })

  it('前往监狱先走到落点再跳转', () => {
    const segments = moveSegments([
      effect('MOVE', { seat: 0, from: 28, to: 30 }),
      effect('JAIL', { seat: 0, to: 10 }),
    ], [28], [10])
    expect(segments).toHaveLength(2)
    expect(segments[1]).toMatchObject({ kind: 'jump', from: 30, to: 10 })
  })

  it('同一快照多段 MOVE 串联，PAYMENT 的席位索引被忽略', () => {
    const segments = moveSegments([
      effect('MOVE', { seat: 0, from: 0, to: 5 }),
      effect('CARD', { seat: 0, cardId: 'CHANCE_4' }),
      effect('MOVE', { seat: 0, from: 5, to: 8 }),
      effect('PAYMENT', { seat: 0, from: 1, to: 2 }),
    ], [0], [8])
    expect(segments).toHaveLength(2)
    expect(segments[1]!.from).toBe(5)
    expect(segments[1]!.to).toBe(8)
  })

  it('相同落点不产段，最终位置不一致时补跳转', () => {
    expect(moveSegments([effect('MOVE', { seat: 0, from: 0, to: 0 })], [0], [0])).toHaveLength(0)
    const segments = moveSegments([effect('MOVE', { seat: 0, from: 0, to: 5 })], [0], [10])
    expect(segments.at(-1)).toMatchObject({ kind: 'jump', to: 10 })
  })

  it('步长按预算收敛在 80–150ms', () => {
    expect(motionStepMs(1, true)).toBe(MOTION.stepMax)
    expect(motionStepMs(40, true)).toBe(MOTION.stepMin)
    expect(motionStepMs(5, false)).toBe(150)
  })
})
