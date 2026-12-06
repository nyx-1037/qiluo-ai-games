// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import GameResultOverlay from '@/components/game/GameResultOverlay.vue'
import ModelActivity from '@/components/game/ModelActivity.vue'
import MonopolyDice from '@/components/game/MonopolyDice.vue'
import { resultOutcome, resultTexts } from '@/components/game/gameResult'
import { startResultFx, stopResultFx } from '@/components/game/gameResultFx'
import { diceMotionDuration, diceRotation } from '@/components/game/diceMotion'
import { monopolyPath, monopolyStepDelay } from '@/components/game/monopolyMotion'
import type { GameMatch, GameMove, GameState } from '@/types/game'

/** 仅构造冻结契约的公开快照；胜负、点数与任务来源全部由测试显式声明，不引入规则引擎或网络请求。 */
const seats = [
  { seat: 0, name: '我', avatar: '', human: true, personality: '' },
  { seat: 1, name: '棋灵', avatar: '', human: false, personality: '稳健' },
]
const state = (winner: number): GameState => ({ type: 'GOMOKU', turn: 0, phase: 'END', winner, finished: true })
const move = (seq: number, source: string): GameMove => ({
  seq, seat: seq % 2, text: `第 ${seq} 手`, action: { type: 'PLACE', row: 0, col: seq }, source, createdAt: '2026-12-06T10:00:00.000Z',
})
function makeMatch(overrides: Partial<GameMatch> = {}): GameMatch {
  return {
    id: 'match-1', gameType: 'GOMOKU', ruleVersion: '1.0.0', status: 'FINISHED', version: 3, humanSeat: 0, seats,
    state: state(0), canConfigure: false, createdAt: '2026-12-06T10:00:00.000Z', updatedAt: '2026-12-06T10:05:00.000Z',
    moves: [], job: null, mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false, ...overrides,
  }
}
const cleanups: (() => void)[] = []
afterEach(() => cleanups.splice(0).forEach((cleanup) => cleanup()))

/** happy-dom 不实现 2D 画布；特效测试用最小替身验证帧回调与释放，不依赖真实绘制。 */
function fakeCanvas(): HTMLCanvasElement {
  const context = new Proxy({}, { get: () => () => undefined, set: () => true }) as CanvasRenderingContext2D
  return {
    width: 0, height: 0, style: {},
    getContext: () => context,
    getBoundingClientRect: () => ({ width: 320, height: 240, top: 0, left: 0, right: 320, bottom: 240, x: 0, y: 0, toJSON: () => ({}) }),
  } as unknown as HTMLCanvasElement
}
/** 仅模拟主题令牌已被浏览器解析的取值，供画布读取；不参与任何界面着色。 */
const THEME_TOKENS = ['--ql-primary', '--ql-primary-hover', '--ql-warning', '--ql-success', '--ql-danger', '--ql-text', '--ql-text-secondary', '--ql-text-muted']
function seedTheme() {
  for (const name of THEME_TOKENS) document.documentElement.style.setProperty(name, 'rgb(1 2 3)')
  cleanups.push(() => THEME_TOKENS.forEach((name) => document.documentElement.style.removeProperty(name)))
}

describe('结算结果类型与文案', () => {
  it('胜利、失败、平局、放弃四种情形给出对应类型', () => {
    expect(resultOutcome(makeMatch())).toBe('win')
    expect(resultOutcome(makeMatch({ state: state(1) }))).toBe('loss')
    expect(resultOutcome(makeMatch({ state: state(-1) }))).toBe('draw')
    expect(resultOutcome(makeMatch({ status: 'ABANDONED', state: state(0) }))).toBe('abandoned')
    expect(resultOutcome(makeMatch({ humanSeat: 1, state: state(1) }))).toBe('win')
  })

  it('缺省文案只使用 props 中的席位名称，服务端结算文案优先', () => {
    expect(resultTexts(makeMatch())).toEqual({ title: '胜利', detail: '服务端已确认你取得本局胜利。' })
    expect(resultTexts(makeMatch({ state: state(1) })).detail).toContain('棋灵')
    expect(resultTexts(makeMatch({ state: state(-1) })).detail).toBe('本局未分胜负。')
    expect(resultTexts(makeMatch({ status: 'ABANDONED' })).title).toBe('本局已放弃')
    expect(resultTexts(makeMatch({ result: '黑方连成五子' })).detail).toBe('黑方连成五子')
  })
})

describe('结算浮层', () => {
  const mountOverlay = (props: Partial<InstanceType<typeof GameResultOverlay>['$props']> = {}) => {
    const wrapper = mount(GameResultOverlay, { props: { show: true, outcome: 'win', title: '胜利', ...props } })
    cleanups.push(() => wrapper.unmount())
    return wrapper
  }

  it('show 为假时不渲染任何内容', () => {
    const wrapper = mountOverlay({ show: false })
    expect(wrapper.find('.ql-result-overlay').exists()).toBe(false)
    expect(wrapper.findAll('[data-action]')).toHaveLength(0)
    expect(wrapper.emitted('close')).toBeUndefined()
  })

  it('展示标题与详情，按钮带 data-action 与 aria-label 并发出 close 与 again', async () => {
    const wrapper = mountOverlay({ detail: '服务端已确认你取得本局胜利。' })
    expect(wrapper.get('.ql-result-overlay__title').text()).toBe('胜利')
    expect(wrapper.get('.ql-result-overlay__detail').text()).toContain('服务端已确认')
    expect(wrapper.get('[data-action="close"]').attributes('aria-label')).toBeTruthy()
    expect(wrapper.get('[data-action="again"]').attributes('aria-label')).toBeTruthy()
    await wrapper.get('[data-action="close"]').trigger('click')
    await wrapper.get('[data-action="again"]').trigger('click')
    expect(wrapper.emitted('close')).toHaveLength(1)
    expect(wrapper.emitted('again')).toHaveLength(1)
  })

  it('仅胜利且未开启 reducedMotion 时叠加特效画布', () => {
    expect(mountOverlay().find('canvas').exists()).toBe(true)
    expect(mountOverlay({ outcome: 'loss' }).find('canvas').exists()).toBe(false)
    expect(mountOverlay({ outcome: 'draw' }).find('canvas').exists()).toBe(false)
    const reduced = mountOverlay({ reducedMotion: true })
    expect(reduced.find('canvas').exists()).toBe(false)
    expect(reduced.get('.ql-result-overlay').attributes('data-motion')).toBe('off')
    expect(reduced.get('.ql-result-overlay').classes()).toContain('ql-reduced-motion')
  })

  it('关闭后卸载浮层，再次打开仍可交互', async () => {
    const wrapper = mountOverlay()
    await wrapper.setProps({ show: false })
    expect(wrapper.find('.ql-result-overlay').exists()).toBe(false)
    await wrapper.setProps({ show: true })
    await wrapper.get('[data-action="close"]').trigger('click')
    expect(wrapper.emitted('close')).toHaveLength(1)
  })
})

describe('结算特效驱动', () => {
  it('启动后调度帧回调，停止后取消且不再续帧', () => {
    seedTheme()
    const raf = vi.spyOn(window, 'requestAnimationFrame')
    const caf = vi.spyOn(window, 'cancelAnimationFrame')
    const handle = startResultFx(fakeCanvas(), 'win')
    expect(handle).not.toBeNull()
    expect(handle!.active).toBe(true)
    expect(raf).toHaveBeenCalledTimes(1)
    const tick = raf.mock.calls[0]![0] as (now: number) => void
    tick(performance.now() + 400)
    expect(raf.mock.calls.length).toBeGreaterThan(1)
    stopResultFx(handle)
    expect(handle!.active).toBe(false)
    expect(caf).toHaveBeenCalled()
    const scheduled = raf.mock.calls.length
    tick(performance.now() + 800)
    expect(raf).toHaveBeenCalledTimes(scheduled)
    stopResultFx(handle)
    stopResultFx(null)
    expect(caf).toHaveBeenCalledTimes(1)
  })

  it('reducedMotion、缺少画布或上下文时直接不启动', () => {
    seedTheme()
    const raf = vi.spyOn(window, 'requestAnimationFrame')
    expect(startResultFx(fakeCanvas(), 'win', { reducedMotion: true })).toBeNull()
    expect(startResultFx(null, 'win')).toBeNull()
    const canvas = document.createElement('canvas')
    expect(startResultFx(canvas, 'win')).toBeNull()
    expect(raf).not.toHaveBeenCalled()
  })
})

describe('模型活动面板', () => {
  const mountActivity = (match: GameMatch, elapsed = 0) => {
    const wrapper = mount(ModelActivity, { props: { match, elapsed } })
    cleanups.push(() => wrapper.unmount())
    return wrapper
  }

  it('有任务时展示阶段、来源、消息与已用秒数', () => {
    const match = makeMatch({
      status: 'PLAYING',
      state: { type: 'GOMOKU', turn: 1, phase: 'PLAY', winner: -1, finished: false },
      job: { id: 'job-1', phase: 'ANALYZING', source: 'HYBRID', message: '正在分析公开局面', startedAt: '2026-12-06T10:00:00.000Z', elapsedMs: 2400 },
    })
    const wrapper = mountActivity(match, 5000)
    expect(wrapper.get('.ql-model-activity__job').text()).toContain('文本分析中')
    expect(wrapper.get('.ql-model-activity__job').text()).toContain('5s')
    expect(wrapper.get('.ql-model-activity__job').text()).toContain('正在分析公开局面')
    expect(wrapper.get('.ql-model-activity__job .ql-model-badge').text()).toBe('HYBRID')
    expect(wrapper.text()).toContain('来源仅表示决策通道，不代表胜率。')
  })

  it('没有任务时显示等待行动', () => {
    const wrapper = mountActivity(makeMatch({ status: 'PLAYING', state: { type: 'GOMOKU', turn: 0, phase: 'PLAY', winner: -1, finished: false } }))
    expect(wrapper.get('.ql-model-activity__idle').text()).toBe('等待行动')
    expect(wrapper.find('.ql-model-activity__job .ql-model-badge').exists()).toBe(false)
    expect(wrapper.text()).toContain('还没有动作记录。')
  })

  it('最近动作按来源给出徽标，未记录来源时如实标注', () => {
    const sources = ['LOCAL', 'RULE_DIRECT', 'HYBRID', 'TEXT_ONLY', 'DECISION_ONLY', 'HUMAN', '']
    const wrapper = mountActivity(makeMatch({ moves: sources.map((source, index) => move(index + 1, source)) }))
    const badges = wrapper.findAll('.ql-model-activity__list .ql-model-badge').map((badge) => badge.text())
    expect(badges).toEqual(['未记录来源', 'HUMAN', 'DECISION_ONLY', 'TEXT_ONLY', 'HYBRID', 'RULE_DIRECT', 'LOCAL'])
    expect(wrapper.get('.ql-model-activity__list li strong').text()).toBe('棋灵')
  })
})

describe('3D 骰子与动效工具', () => {
  it('渲染的点数完全来自 values，并朗读点数', () => {
    const wrapper = mount(MonopolyDice, { props: { values: [3, 6] } })
    cleanups.push(() => wrapper.unmount())
    const dice = wrapper.findAll('.ql-dice3d__die')
    expect(dice.map((die) => die.attributes('data-value'))).toEqual(['3', '6'])
    expect(wrapper.get('.ql-dice3d').attributes('aria-label')).toBe('骰子 3 + 6 点')
    expect(wrapper.findAll('.ql-dice3d__face')).toHaveLength(12)
    expect(wrapper.findAll('.ql-dice3d__cell.is-on')).toHaveLength(42)
    expect(wrapper.get('.ql-dice3d').classes()).not.toContain('is-rolling')
  })

  it('rolling 播放旋转，reducedMotion 直接定格', async () => {
    const wrapper = mount(MonopolyDice, { props: { values: [1, 2], rolling: true } })
    cleanups.push(() => wrapper.unmount())
    expect(wrapper.get('.ql-dice3d').classes()).toContain('is-rolling')
    await wrapper.setProps({ reducedMotion: true })
    expect(wrapper.get('.ql-dice3d').classes()).not.toContain('is-rolling')
    expect(wrapper.get('.ql-dice3d').classes()).toContain('is-reduced')
    expect(wrapper.findAll('.ql-dice3d__die').map((die) => die.attributes('data-value'))).toEqual(['1', '2'])
  })

  it('空点数列表不渲染骰子', () => {
    const wrapper = mount(MonopolyDice, { props: { values: [] } })
    cleanups.push(() => wrapper.unmount())
    expect(wrapper.findAll('.ql-dice3d__die')).toHaveLength(0)
    expect(wrapper.get('.ql-dice3d').attributes('aria-label')).toBe('尚未掷骰')
  })

  it('diceRotation 对 1 至 6 返回互不相同的朝向，非法点数只夹紧', () => {
    const rotations = [1, 2, 3, 4, 5, 6].map((value) => diceRotation(value))
    expect(new Set(rotations.map((rotation) => `${rotation.x}/${rotation.y}`)).size).toBe(6)
    expect(diceRotation(9)).toEqual(diceRotation(6))
    expect(diceRotation(0)).toEqual(diceRotation(1))
    expect(diceMotionDuration()).toBeGreaterThan(0)
    expect(diceMotionDuration(true)).toBe(0)
  })

  it('monopolyPath 按格子顺序绕圈并跨越起点', () => {
    expect(monopolyPath(37, 3)).toEqual([38, 39, 0, 1, 2, 3])
    expect(monopolyPath(0, 4)).toEqual([1, 2, 3, 4])
    expect(monopolyPath(39, 2)).toEqual([0, 1, 2])
    expect(monopolyPath(5, 5)).toEqual([])
    expect(monopolyPath(3, 1, 4)).toEqual([0, 1])
  })

  it('monopolyStepDelay 逐步递增，reducedMotion 时恒为 0', () => {
    expect(monopolyStepDelay(0)).toBe(0)
    expect(monopolyStepDelay(1)).toBeGreaterThan(0)
    expect(monopolyStepDelay(4)).toBeGreaterThan(monopolyStepDelay(3))
    expect(monopolyStepDelay(6, true)).toBe(0)
  })
})
