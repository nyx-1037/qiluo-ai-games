// @vitest-environment happy-dom
// 本地 DOM 交互单测，不启动浏览器、业务后端或真实模型。
import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount, type VueWrapper } from '@vue/test-utils'
import { NSelect } from 'naive-ui'
import * as sass from 'sass'
import gameStyles from '../src/styles/game.scss?raw'
import themeStyles from '../src/styles/global.scss?raw'
import BoardStage from '../src/views/game/BoardStage.vue'
import AgentFields from '../src/components/game/AgentFields.vue'
import { effortOptions, needsModelCredential, normalizeModel, quotaChanged, replayTimeline, resolveModel, textCapabilities } from '../src/views/game/support'
import { seedModels } from '../src/mocks/fixtures'
import type { GameAgent, GameReplay, GameSeat, GameState } from '../src/types/game'

vi.mock('@/stores/user', () => ({ useUserStore: () => ({ token: '' }) }))
const wrappers: VueWrapper[] = []
const seats: GameSeat[] = [
  { seat: 0, name: '玩家', avatar: 'orbit', human: true, personality: '' },
  { seat: 1, name: '模拟搭档', avatar: 'spark', human: false, personality: '均衡稳健' },
]
const agent: GameAgent = { name: '搭档', avatar: 'orbit', personality: '均衡稳健', description: '', difficulty: 3, textModelId: null, decisionModelId: null }
const base = (type: GameState['type']): GameState => ({ type, turn: 0, phase: 'PLAY', finished: false, winner: -1 })
function board(state: GameState, extras = {}) {
  const wrapper = mount(BoardStage, { props: { state, seats, humanSeat: 0, ...extras }, attachTo: document.body })
  wrappers.push(wrapper)
  return wrapper
}
const button = (wrapper: VueWrapper, label: string) => {
  const target = wrapper.findAll('button').find((item) => item.text() === label)
  if (!target) throw new Error(`找不到按钮：${label}`)
  return target
}
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.replaceChildren()
  vi.useRealTimers()
  vi.restoreAllMocks()
})

describe('三款游戏的操作意图与状态反馈', () => {
  it('五子棋点击只预选，确认才提交；同局面刷新保留预选', async () => {
    const state = { ...base('GOMOKU'), board: Array.from({ length: 15 }, () => Array<number>(15).fill(0)) }
    const wrapper = board(state)
    await wrapper.get('[data-cell="7-7"]').trigger('click')
    expect(wrapper.text()).toContain('H8 · 已预选')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.setProps({ state: structuredClone(state) })
    expect(wrapper.get('[data-cell="7-7"]').attributes('aria-pressed')).toBe('true')
    await button(wrapper, '确认落子').trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'PLACE', row: 7, col: 7 }]])
    const next = structuredClone(state)
    next.board[7]![7] = 1
    await wrapper.setProps({ state: { ...next, turn: 1, lastMove: { row: 7, col: 7 } }, disabled: true })
    expect(wrapper.find('.ql-last-move').exists()).toBe(true)
    expect(button(wrapper, '确认落子').attributes('disabled')).toBeDefined()
  })

  it('五子棋方向键移动焦点，不能选择已占用点或只读回放', async () => {
    const state = { ...base('GOMOKU'), board: Array.from({ length: 15 }, () => Array<number>(15).fill(0)) }
    state.board[7]![8] = 2
    const wrapper = board(state)
    await wrapper.get('[data-cell="7-7"]').trigger('keydown', { key: 'ArrowRight' })
    expect(document.activeElement?.getAttribute('data-cell')).toBe('7-8')
    await wrapper.get('[data-cell="7-8"]').trigger('click')
    expect(wrapper.text()).not.toContain('I8 · 已预选')
    await wrapper.setProps({ readonly: true })
    await wrapper.get('[data-cell="7-7"]').trigger('click')
    expect(wrapper.find('.ql-crosshair').exists()).toBe(false)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('斗地主触屏点击选牌、取消与展开面板，不依赖鼠标悬停', async () => {
    const state = { ...base('DOUDIZHU'), hands: [[0, 4, 8], []], handCounts: [3, 17], lastCards: [], lastSeat: -1 }
    const wrapper = board(state)
    const card = wrapper.findAll('.ql-hand-card')[0]!
    await card.trigger('pointerdown', { pointerType: 'touch', pointerId: 1 })
    await card.trigger('click', { detail: 1 })
    expect(card.attributes('aria-pressed')).toBe('true')
    expect(wrapper.text()).toContain('已选 1 张')
    await wrapper.setProps({ state: structuredClone(state) })
    expect(card.attributes('aria-pressed')).toBe('true')
    await button(wrapper, '展开选牌面板').trigger('click')
    expect(wrapper.get('.ql-hand-scroll').classes()).toContain('expanded')
    await button(wrapper, '出牌').trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'PLAY', cards: [8] }]])
    await button(wrapper, '清空').trigger('click')
    expect(wrapper.findAll('.ql-hand-card.selected')).toHaveLength(0)
    expect(button(wrapper, '不出').attributes('disabled')).toBeDefined()
  })

  it('斗地主鼠标拖选后兼容旧 click 事件，不重复切换选牌', async () => {
    const wrapper = board({ ...base('DOUDIZHU'), hands: [[0, 4, 8], []] })
    const cards = wrapper.findAll('.ql-hand-card')
    await cards[0]!.trigger('pointerdown', { pointerType: 'mouse', pointerId: 7, button: 0, buttons: 1 })
    await cards[1]!.trigger('pointerenter', { pointerType: 'mouse', pointerId: 7, buttons: 1 })
    window.dispatchEvent(new PointerEvent('pointerup', { pointerId: 7 }))
    await cards[1]!.trigger('click', { detail: 1 })
    expect(wrapper.findAll('.ql-hand-card.selected')).toHaveLength(2)
    await cards[1]!.trigger('click', { detail: 0 })
    expect(wrapper.findAll('.ql-hand-card.selected')).toHaveLength(1)
  })

  it('斗地主提示只使用玩家手牌，忙碌期间无法提示或出牌', async () => {
    const wrapper = board({ ...base('DOUDIZHU'), hands: [[4, 5, 8], []], lastCards: [0, 1], lastSeat: 1 })
    await button(wrapper, '提示').trigger('click')
    expect(wrapper.text()).toContain('已选出一组本地建议')
    await button(wrapper, '出牌').trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'PLAY', cards: [4, 5] }]])
    await wrapper.setProps({ busy: true })
    expect(button(wrapper, '提示').attributes('disabled')).toBeDefined()
    expect(button(wrapper, '出牌').attributes('disabled')).toBeDefined()
  })

  it('斗地主叫分遵守当前最高分，终局不接受叫分', async () => {
    const state = { ...base('DOUDIZHU'), phase: 'BID', highestBid: 1 }
    const wrapper = board(state)
    expect(button(wrapper, '叫 1 分').attributes('disabled')).toBeDefined()
    await button(wrapper, '叫 2 分').trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'BID', score: 2 }]])
    await wrapper.setProps({ state: { ...state, finished: true } })
    expect(button(wrapper, '不叫').attributes('disabled')).toBeDefined()
    expect(button(wrapper, '叫 3 分').attributes('disabled')).toBeDefined()
  })

  it('飞行棋掷骰只提交意图，确认返回后才播放骰子动画', async () => {
    vi.useFakeTimers()
    const state = { ...base('AEROPLANE'), phase: 'ROLL', pieces: [[-1, -1, -1, -1], [-1, -1, -1, -1]], dice: 0 }
    const wrapper = board(state)
    await button(wrapper, '掷骰子').trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'ROLL' }]])
    expect(wrapper.get('.ql-dice').classes()).not.toContain('rolling')
    await wrapper.setProps({ state: { ...state, phase: 'MOVE', dice: 6, consecutiveSixes: 1, movablePieces: [0, 1, 2, 3] } })
    expect(wrapper.get('.ql-dice').classes()).toContain('rolling')
    expect(wrapper.get('.ql-dice').attributes('aria-label')).toContain('6 点')
    await vi.advanceTimersByTimeAsync(450)
    expect(wrapper.get('.ql-dice').classes()).not.toContain('rolling')
  })

  it('飞行棋列表预选、路线提示与确认分离，减少动画时取消已排程移动', async () => {
    vi.useFakeTimers()
    const state = { ...base('AEROPLANE'), phase: 'MOVE', pieces: [[-1, -1, -1, -1], [-1, -1, -1, -1]], dice: 6, movablePieces: [0, 1, 2, 3] }
    const wrapper = board(state)
    await wrapper.findAll('.ql-plane-option')[0]!.trigger('click')
    expect(wrapper.text()).toContain('1 号预览：机场起飞')
    expect(wrapper.find('polyline').exists()).toBe(true)
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.setProps({ state: structuredClone(state) })
    expect(wrapper.findAll('.ql-plane-option')[0]!.attributes('aria-pressed')).toBe('true')
    await button(wrapper, '确认移动').trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'MOVE', piece: 0 }]])
    const schedule = vi.spyOn(globalThis, 'setTimeout')
    const cancel = vi.spyOn(globalThis, 'clearTimeout')
    await wrapper.setProps({ state: { ...state, phase: 'ROLL', pieces: [[0, -1, -1, -1], [-1, -1, -1, -1]], movablePieces: [] } })
    expect(wrapper.text()).toContain('起飞成功')
    expect(wrapper.get('.ql-dice').classes()).not.toContain('rolling')
    const stepCall = schedule.mock.calls.findIndex((call) => call[1] === 115)
    expect(stepCall).toBeGreaterThanOrEqual(0)
    await wrapper.setProps({ reducedMotion: true })
    expect(cancel).toHaveBeenCalledWith(schedule.mock.results[stepCall]!.value)
    expect(wrapper.findAll('.ql-plane')[0]!.attributes('style')).toContain('translate(24px, 168px)')
  })

  it.each([
    { start: -1, dice: 6, label: '机场起飞 → 航程 0' },
    { start: 1, dice: 2, label: '航程 1 → 航程 7（含跳跃 / 捷径）' },
    { start: 16, dice: 2, label: '航程 16 → 航程 30（含跳跃 / 捷径）' },
    { start: 50, dice: 1, label: '航程 50 → 航程 51' },
    { start: 51, dice: 1, label: '航程 51 → 航程 52' },
    { start: 55, dice: 4, label: '航程 55 → 航程 55（终点反弹）' },
  ])('飞行棋已知骰子 $start / $dice 的路线预览', async ({ start, dice, label }) => {
    const wrapper = board({ ...base('AEROPLANE'), phase: 'MOVE', pieces: [[start, -1, -1, -1]], dice, movablePieces: [0] })
    await wrapper.findAll('.ql-plane-option')[0]!.trigger('click')
    expect(wrapper.text()).toContain(label)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('飞行棋公共航线有 52 个独立格点，四条私有航道各六格且不重叠', () => {
    const wrapper = board({ ...base('AEROPLANE'), phase: 'ROLL', pieces: [] })
    const cells = (size: number) => wrapper.findAll(`.ql-flight-map rect[width="${size}"]`).map((cell) => `${Number(cell.attributes('x')) + size / 2},${Number(cell.attributes('y')) + size / 2}`)
    const publicCells = new Set(cells(20))
    const privateCells = new Set(cells(16))
    expect(publicCells.size).toBe(52)
    expect(privateCells.size).toBe(24)
    expect([...privateCells].filter((cell) => publicCells.has(cell))).toEqual([])
  })
})

describe('管理员模型声明消费', () => {
  it('空编号只取同类默认，明确失效编号不改选其他模型', () => {
    const models = seedModels()
    expect(resolveModel(models, 'TEXT', null)?.defaultModel).toBe(true)
    expect(resolveModel(models, 'TEXT', 999)).toBeUndefined()
    expect(resolveModel(models.map((model) => ({ ...model, defaultModel: false })), 'TEXT', null)).toBeUndefined()
  })

  it('等级来自选中模型声明，不注入固定 low/medium/high', () => {
    const models = seedModels()
    const value = textCapabilities(models, [agent])
    expect(value.efforts).toEqual(['minimal', 'low', 'high'])
    expect(effortOptions(value.efforts).map((option) => option.value)).toEqual(['', 'minimal', 'low', 'high'])
    expect(textCapabilities(models, [{ ...agent, textModelId: 3 }])).toEqual({ efforts: [], thinking: true })
    expect(textCapabilities(models, [{ ...agent, textModelId: 999 }])).toEqual({ efforts: [], thinking: false })
  })

  it('保存清理不适用协议字段，保留有效模型能力', () => {
    const model = seedModels()[0]!
    const value = normalizeModel({ ...model, reasoningEffort: 'medium', thinkingEnabled: true, thinkingBudget: 512 })
    expect(value.reasoningEffort).toBe('')
    expect(value.thinkingEnabled).toBe(false)
    expect(value.thinkingBudget).toBe(0)
    const decision = normalizeModel({ ...model, kind: 'DECISION' })
    expect(decision).toMatchObject({ structuredOutput: 'TEXT', thinkingType: 'NONE', reasoningEfforts: [], reasoningEffort: '' })
    expect(decision.temperature).toBeUndefined()
  })

  it('智能体表单展示默认能力、停用选项和模式禁用，选择控件不移出全屏容器', async () => {
    const wrapper = mount(AgentFields, { props: { modelValue: agent, models: seedModels(), mode: 'HYBRID' } })
    wrappers.push(wrapper)
    expect(wrapper.text()).toContain('minimal / low / high')
    expect(wrapper.get('input').attributes('maxlength')).toBe('40')
    for (const select of wrapper.findAllComponents(NSelect)) expect(select.props('to')).toBe(false)
    await wrapper.setProps({ modelValue: { ...agent, textModelId: 999 }, mode: 'DECISION_ONLY' })
    const textSelect = wrapper.findAllComponents(NSelect)[1]!
    expect(textSelect.props('disabled')).toBe(true)
    expect(textSelect.props('options')).toContainEqual(expect.objectContaining({ value: 999, disabled: true }))
    expect(wrapper.text()).not.toContain('minimal / low / high')
  })

  it('额度已用量不标记为未保存，但每项可编辑上限均检测变化', () => {
    const quota = { dailyCalls: 1000, dailyTokens: 1000000, rpm: 30, concurrency: 1, usedCalls: 0, usedTokens: 0 }
    expect(quotaChanged({ ...quota, usedCalls: 10, usedTokens: 200 }, quota)).toBe(false)
    for (const key of ['dailyCalls', 'dailyTokens', 'rpm', 'concurrency'] as const) expect(quotaChanged({ ...quota, [key]: quota[key] + 1 }, quota)).toBe(true)
    expect(quotaChanged()).toBe(false)
    expect(quotaChanged(quota)).toBe(true)
  })

  it('更改模型端点或凭证协议不能静默复用原凭证', () => {
    const saved = { ...seedModels()[0]!, configured: true }
    expect(needsModelCredential({ ...saved }, saved)).toBe(false)
    expect(needsModelCredential({ ...saved, baseUrl: `${saved.baseUrl}/` }, saved)).toBe(false)
    expect(needsModelCredential(saved)).toBe(true)
    expect(needsModelCredential(saved, { ...saved, configured: false })).toBe(true)
    expect(needsModelCredential({ ...saved, baseUrl: 'https://other.invalid/v1' }, saved)).toBe(true)
    expect(needsModelCredential({ ...saved, credentialType: 'ENCRYPTED' }, saved)).toBe(true)
  })
})

describe('完整回放事件与样式契约', () => {
  const replay = (): GameReplay => ({
    match: { id: 'replay', gameType: 'GOMOKU', ruleVersion: 'gomoku-free-15-v1', status: 'ABANDONED', version: 120, humanSeat: 0, seats, state: base('GOMOKU'), createdAt: '', updatedAt: '', moves: [], mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false },
    frames: Array.from({ length: 121 }, () => base('GOMOKU')),
    events: Array.from({ length: 121 }, (_, seq) => ({ seq, eventType: seq === 0 ? 'INITIAL' : seq === 60 ? 'SETTINGS' : seq === 120 ? 'ABANDON' : 'ACTION', configVersion: seq >= 60 ? 1 : 0, ruleVersion: 'gomoku-free-15-v1' })),
    decisions: [],
  })
  it('超过百条事件仍完整定位，配置事件不挤占动作映射', () => {
    const timeline = replayTimeline(replay())
    expect(timeline).toHaveLength(121)
    expect(timeline[60]).toMatchObject({ eventType: 'SETTINGS', seq: 60, frameIndex: 60, configVersion: 1 })
    expect(timeline.at(-1)?.frameIndex).toBe(120)
  })
  it('拒绝快照错位和重复序号', () => {
    const value = replay()
    value.frames.pop()
    expect(() => replayTimeline(value)).toThrow('数量不一致')
    const duplicate = replay()
    duplicate.events[1]!.seq = 0
    expect(() => replayTimeline(duplicate)).toThrow('序列无效')
  })
  it('样式可编译，主题和实际组件共同提供变量，包含移动安全区和减少动画样式', async () => {
    const css = sass.compileString(gameStyles, { style: 'compressed' }).css
    const wrapper = board({ ...base('DOUDIZHU'), hands: [[0, 4, 8], []] })
    const hand = wrapper.get<HTMLElement>('.ql-hand').element
    expect(hand.style.getPropertyValue('--ql-hand-count')).toBe('3')
    await wrapper.setProps({ state: { ...base('DOUDIZHU'), hands: [[], []] } })
    expect(hand.style.getPropertyValue('--ql-hand-count')).toBe('1')
    // 手牌数量是运行时布局参数；颜色变量仍必须来自主题或游戏样式。
    const definitions = new Set([...`${themeStyles}\n${css}\n${hand.style.cssText}`.matchAll(/(--ql-[\w-]+)\s*:/g)].map((entry) => entry[1]))
    const references = new Set([...css.matchAll(/var\((--ql-[\w-]+)\s*\)/g)].map((entry) => entry[1]))
    expect([...references].filter((token) => !definitions.has(token))).toEqual([])
    expect(css).toContain('100dvh')
    expect(css).toContain('safe-area-inset-bottom')
    expect(css).toContain('prefers-reduced-motion')
    expect(css).toContain('@container')
  })
})
