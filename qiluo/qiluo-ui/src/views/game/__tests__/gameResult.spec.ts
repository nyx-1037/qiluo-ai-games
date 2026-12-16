// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import GameResultOverlay from '@/components/game/GameResultOverlay.vue'
import { resultOutcome, shouldCelebrate, type ResultSnapshot } from '@/components/game/gameResult'
import type { GameState } from '@/types/game'

const snapshot = (change: Partial<ResultSnapshot> = {}): ResultSnapshot => ({ id: 'match-1', status: 'PLAYING', finished: false, ...change })
const state = (change: Partial<GameState> = {}): GameState => ({ type: 'GOMOKU', turn: 0, phase: 'PLAY', winner: -1, finished: true, ...change })

const cleanups: (() => void)[] = []

function mountOverlay(props: Partial<InstanceType<typeof GameResultOverlay>['$props']> = {}) {
  const wrapper = mount(GameResultOverlay, { props: { outcome: 'victory', reducedMotion: true, ...props } })
  cleanups.push(() => wrapper.unmount())
  return wrapper
}

beforeEach(() => {
  vi.stubGlobal('__VUE_DEVTOOLS_GLOBAL_HOOK__', { emit: vi.fn() })
})

afterEach(() => {
  cleanups.splice(0).forEach((cleanup) => cleanup())
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('结算触发判定', () => {
  it('只在同一局从未结束进入已结束时触发', () => {
    expect(shouldCelebrate(undefined, snapshot({ status: 'FINISHED', finished: true }))).toBe(false)
    expect(shouldCelebrate(snapshot(), snapshot({ status: 'FINISHED', finished: true }))).toBe(true)
    expect(shouldCelebrate(snapshot(), snapshot({ finished: true }))).toBe(true)
    expect(shouldCelebrate(snapshot({ id: 'match-0' }), snapshot({ status: 'FINISHED', finished: true }))).toBe(false)
    expect(shouldCelebrate(snapshot(), snapshot({ status: 'ABANDONED', finished: true }))).toBe(false)
    expect(shouldCelebrate(snapshot({ status: 'FINISHED', finished: true }), snapshot({ status: 'FINISHED', finished: true }))).toBe(false)
  })

  it('五子棋按 humanSeat 映射胜利、失败、平局', () => {
    expect(resultOutcome(state({ winner: 0 }), 0)).toBe('victory')
    expect(resultOutcome(state({ winner: 1 }), 0)).toBe('defeat')
    expect(resultOutcome(state({ winner: -1 }), 0)).toBe('draw')
    expect(resultOutcome(state({ winner: 0, finished: false }), 0, false)).toBeNull()
  })

  it('斗地主按地主与农民阵营映射', () => {
    expect(resultOutcome(state({ type: 'DOUDIZHU', winner: 0, landlord: 0 }), 0)).toBe('victory')
    expect(resultOutcome(state({ type: 'DOUDIZHU', winner: 0, landlord: 0 }), 1)).toBe('defeat')
    expect(resultOutcome(state({ type: 'DOUDIZHU', winner: 1, landlord: 0 }), 1)).toBe('victory')
    expect(resultOutcome(state({ type: 'DOUDIZHU', winner: 1, landlord: 0 }), 2)).toBe('victory')
    expect(resultOutcome(state({ type: 'DOUDIZHU', winner: 0, landlord: 0 }), 2)).toBe('defeat')
  })
})

describe('GameResultOverlay 视觉与生命周期', () => {
  it('胜利标题、副标题与无障碍属性完整且不阻塞交互', () => {
    const wrapper = mountOverlay({ outcome: 'victory', subtitle: '你获胜了' })
    const root = wrapper.get('.ql-result-fx')
    expect(root.attributes('data-outcome')).toBe('victory')
    expect(root.attributes('aria-hidden')).toBe('true')
    expect(root.attributes('data-motion')).toBe('off')
    expect(root.text()).toContain('游戏胜利')
    expect(root.text()).toContain('你获胜了')
    expect(wrapper.findAll('button')).toHaveLength(0)
  })

  it('失败显示红色 GAME OVER，平局显示中性标题', () => {
    const defeat = mountOverlay({ outcome: 'defeat' })
    expect(defeat.get('.ql-result-fx').classes()).toContain('ql-result-fx--defeat')
    expect(defeat.get('.ql-result-fx__title').text()).toBe('GAME OVER')
    const draw = mountOverlay({ outcome: 'draw' })
    expect(draw.get('.ql-result-fx__title').text()).toBe('平局')
  })

  it('指定时长后自动发出 done，卸载后不残留计时器', async () => {
    vi.useFakeTimers()
    const wrapper = mount(GameResultOverlay, { props: { outcome: 'victory', reducedMotion: true, duration: 1000 } })
    vi.advanceTimersByTime(1100)
    await wrapper.vm.$nextTick()
    expect(wrapper.emitted('done')).toHaveLength(1)
    wrapper.unmount()
    expect(vi.getTimerCount()).toBe(0)
  })

  it('提前卸载会停止计时与动画', () => {
    vi.useFakeTimers()
    const wrapper = mount(GameResultOverlay, { props: { outcome: 'defeat', reducedMotion: true, duration: 5000 } })
    expect(vi.getTimerCount()).toBeGreaterThan(0)
    wrapper.unmount()
    expect(vi.getTimerCount()).toBe(0)
    expect(wrapper.emitted('done')).toBeUndefined()
  })
})
