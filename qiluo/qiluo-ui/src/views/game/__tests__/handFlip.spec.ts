import { describe, expect, it } from 'vitest'
import { flipDelta, measurable, type FlipBox } from '@/components/game/handFlip'

const box = (left: number, top: number, width: number, height: number): FlipBox => ({ left, top, width, height })

describe('手牌 FLIP 计算', () => {
  it('相同矩形不产生位移与缩放', () => {
    expect(flipDelta(box(10, 20, 68, 96), box(10, 20, 68, 96))).toEqual({ x: 0, y: 0, scale: 1 })
  })

  it('宽高变化时按中心差补偿并保持视觉尺寸', () => {
    const delta = flipDelta(box(100, 100, 68, 96), box(100, 116, 56, 80))
    expect(delta.x).toBeCloseTo(6)
    expect(delta.y).toBeCloseTo(-8)
    expect(delta.scale).toBeCloseTo(68 / 56)
  })

  it('目标宽为零时不产生 NaN 并限制缩放', () => {
    const delta = flipDelta(box(0, 0, 68, 96), box(0, 0, 0, 0))
    expect(delta.scale).toBe(1)
    expect(Number.isFinite(delta.x)).toBe(true)
    expect(Number.isFinite(delta.y)).toBe(true)
    expect(flipDelta(box(0, 0, 400, 96), box(0, 0, 1, 96)).scale).toBe(2)
  })

  it('零尺寸或无效坐标视为不可测', () => {
    expect(measurable(box(0, 0, 0, 0), 100)).toBe(false)
    expect(measurable(box(0, 0, Infinity, 10), 100)).toBe(false)
    expect(measurable(box(0, 0, 10, 10), 0)).toBe(false)
    expect(measurable(box(0, 0, 10, 10), 100)).toBe(true)
  })
})
