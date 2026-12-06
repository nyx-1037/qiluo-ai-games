// @vitest-environment happy-dom
import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import GoBoard from '@/components/game/GoBoard.vue'
import type { BoardPoint, GameSeat, GameState } from '@/types/game'

/** 测试只声明契约快照和候选，不导入规则引擎，也不请求后端或模型。 */
const seats: GameSeat[] = [0, 1].map((seat) => ({ seat, name: seat === 0 ? '黑方玩家' : '白方玩家', avatar: '', human: seat === 0, personality: '' }))
const cleanups: (() => void)[] = []

/** 空白棋盘仅作视觉夹具；合法落点、劫点与数子结果完全由各测试显式提供。 */
function makeState(size: 9 | 13 | 19 = 9): GameState {
  return {
    type: 'GO', turn: 0, phase: 'PLAY', winner: -1, finished: false,
    board: Array.from({ length: size }, () => Array<number>(size).fill(0)),
    go: { size, legalPoints: [], captures: [0, 0], koPoint: null, passes: 0, moveNumber: 0, lastMove: null, endReason: '', notation: '' },
  }
}
function mountBoard(props: Partial<InstanceType<typeof GoBoard>['$props']> = {}) {
  const wrapper = mount(GoBoard, { attachTo: document.body, props: { state: makeState(), seats, humanSeat: 0, ...props } })
  cleanups.push(() => wrapper.unmount())
  return wrapper
}
/** 使用真实按钮模拟交互，只断言 DOM 和公开 emit，不访问 setup 私有状态。 */
const cell = (row: number, col: number) => `[data-cell="${row}-${col}"]`
const action = (name: string) => `[data-action="${name}"]`
const legal = (points: BoardPoint[]) => points
afterEach(() => cleanups.splice(0).forEach((cleanup) => cleanup()))

describe('围棋棋盘投影与坐标', () => {
  it.each([9, 13, 19] as const)('%i 路渲染交点、网格与星位', (size) => {
    const wrapper = mountBoard({ state: makeState(size) })
    expect(wrapper.findAll('.go-point')).toHaveLength(size * size)
    expect(wrapper.findAll('.go-lines path')).toHaveLength(size * 2)
    expect(wrapper.findAll('.go-hoshi circle')).toHaveLength(size === 19 ? 9 : 5)
    expect(wrapper.get('.go-svg').attributes('viewBox')).toBe(`0 0 ${(size + 1) * 40} ${(size + 1) * 40}`)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('列字母跳过 I，行号使用 row+1，命中层与棋盘一一对应', () => {
    const wrapper = mountBoard({ state: makeState(19) })
    const texts = wrapper.findAll('.go-coords text').map((node) => node.text())
    expect(texts.slice(0, 19).join('')).toBe('ABCDEFGHJKLMNOPQRST')
    expect(texts[19]).toBe('1')
    expect(texts[37]).toBe('19')
    expect(wrapper.get(cell(3, 3)).attributes('aria-label')).toBe('D4 空点')
    expect(wrapper.get(cell(18, 18)).attributes('aria-label')).toBe('T19 空点')
  })

  it('棋子、最后一手、劫点与状态信息均来自服务端快照', () => {
    const state = makeState()
    state.board![2]![3] = 1
    state.board![4]![4] = 2
    Object.assign(state.go!, { lastMove: { row: 2, col: 3 }, koPoint: { row: 4, col: 5 }, notation: 'D3', moveNumber: 7, captures: [2, 1], passes: 1 })
    const wrapper = mountBoard({ state })
    expect(wrapper.findAll('.go-stone')).toHaveLength(2)
    expect(wrapper.findAll('.go-stone.black')).toHaveLength(1)
    expect(wrapper.findAll('.go-stone.white')).toHaveLength(1)
    expect(wrapper.find('.go-last').exists()).toBe(true)
    expect(wrapper.find('.go-ko').exists()).toBe(true)
    expect(wrapper.get(cell(2, 3)).attributes('aria-label')).toBe('D3 黑子，最后一手')
    expect(wrapper.get(cell(4, 5)).attributes('aria-label')).toContain('打劫禁着')
    expect(wrapper.get('.go-meta').text()).toContain('黑方 · 黑方玩家 提子 2')
    expect(wrapper.get('.go-meta').text()).toContain('白方 · 白方玩家 提子 1')
    expect(wrapper.get('.go-meta').text()).toContain('手数 7')
    expect(wrapper.get('.go-meta').text()).toContain('连续虚着 1')
    expect(wrapper.get('.go-meta').text()).toContain('棋谱 D3')
  })
})

describe('服务端合法落点与直接提交', () => {
  it('轮到本人时显示合法落点，点击直接发出 GO_PLACE 且不改棋盘', async () => {
    const state = makeState()
    state.go!.legalPoints = legal([{ row: 2, col: 3 }, { row: 3, col: 3 }])
    const before = structuredClone(state)
    const wrapper = mountBoard({ state })
    expect(wrapper.findAll('.go-legal')).toHaveLength(2)
    expect(wrapper.get(cell(2, 3)).attributes('data-legal')).toBe('true')
    expect(wrapper.get(cell(2, 3)).attributes('aria-label')).toBe('D3 空点，可落子')
    expect(wrapper.get('.go-status').text()).toContain('2 个服务端合法落点')
    await wrapper.get(cell(2, 3)).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'GO_PLACE', row: 2, col: 3 }]])
    expect(state).toEqual(before)
    expect(wrapper.get('[aria-busy]').attributes('aria-busy')).toBe('true')
    // 请求在途时重复点击不再提交第二份意图。
    await wrapper.get(cell(3, 3)).trigger('click')
    expect(wrapper.emitted('action')).toHaveLength(1)
  })

  it('点击非法点、劫点或已有棋子只给本地提示，不发请求', async () => {
    const state = makeState()
    state.board![0]![0] = 1
    state.go!.legalPoints = legal([{ row: 2, col: 3 }])
    state.go!.koPoint = { row: 4, col: 4 }
    const wrapper = mountBoard({ state })
    await wrapper.get(cell(5, 5)).trigger('click')
    expect(wrapper.get('[role="alert"]').text()).toContain('不在服务端给出的合法落点中')
    await wrapper.get(cell(4, 4)).trigger('click')
    expect(wrapper.get('[role="alert"]').text()).toContain('打劫禁着')
    await wrapper.get(cell(0, 0)).trigger('click')
    expect(wrapper.get('[role="alert"]').text()).toContain('已有棋子')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('服务端未提供合法落点时不显示提示，点击也不发请求', async () => {
    const wrapper = mountBoard()
    expect(wrapper.findAll('.go-legal')).toHaveLength(0)
    expect(wrapper.get('.go-status').text()).toContain('服务端暂未提供合法落点')
    await wrapper.get(cell(4, 4)).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('方向键移动焦点，边界夹紧，焦点始终落在服务端交点上', async () => {
    const wrapper = mountBoard()
    await wrapper.get(cell(4, 4)).trigger('keydown', { key: 'ArrowRight' })
    expect(document.activeElement).toBe(wrapper.get(cell(4, 5)).element)
    await wrapper.get(cell(4, 5)).trigger('keydown', { key: 'ArrowUp' })
    expect(document.activeElement).toBe(wrapper.get(cell(3, 5)).element)
    await wrapper.get(cell(0, 0)).trigger('focus')
    await wrapper.get(cell(0, 0)).trigger('keydown', { key: 'ArrowUp' })
    expect(document.activeElement).toBe(wrapper.get(cell(0, 0)).element)
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})

describe('只读、在途、终局与非本人回合', () => {
  it.each(['ai', 'finished', 'readonly', 'disabled', 'busy'] as const)('%s 禁止发出任何动作', async (flag) => {
    const state = makeState()
    state.go!.legalPoints = legal([{ row: 2, col: 3 }])
    if (flag === 'ai') state.turn = 1
    if (flag === 'finished') { state.finished = true; state.winner = 1 }
    const wrapper = mountBoard({ state, readonly: flag === 'readonly', disabled: flag === 'disabled', busy: flag === 'busy' })
    await wrapper.get(cell(2, 3)).trigger('click')
    for (const button of wrapper.findAll('[data-action]')) await button.trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    if (flag === 'ai' || flag === 'finished') expect(wrapper.findAll('.go-legal')).toHaveLength(0)
    if (flag === 'readonly' || flag === 'finished') expect(wrapper.find('[data-action="pass"]').exists()).toBe(false)
    if (flag === 'readonly') expect(wrapper.get('.go-status').text()).toContain('只读')
    if (flag === 'ai') expect(wrapper.get('.go-status').text()).toContain('AI')
    if (flag === 'finished') expect(wrapper.get('.go-status').text()).toContain('白方获胜')
    if (flag === 'busy') expect(wrapper.get('.go-status').text()).toContain('正在提交')
  })
})

describe('虚着与认输', () => {
  it('虚着直接发出 GO_PASS', async () => {
    const wrapper = mountBoard()
    await wrapper.get(action('pass')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'GO_PASS' }]])
  })

  it('认输需二次确认，取消不发事件，确认发出 GO_RESIGN', async () => {
    const wrapper = mountBoard()
    await wrapper.get(action('resign')).trigger('click')
    expect(wrapper.get('[role="alertdialog"]').text()).toContain('服务端')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.get('[role="alertdialog"]').trigger('keydown', { key: 'Escape' })
    expect(wrapper.find('[role="alertdialog"]').exists()).toBe(false)
    await wrapper.get(action('resign')).trigger('click')
    await wrapper.get(action('confirm-resign')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'GO_RESIGN' }]])
  })

  it('在途时确认认输无效，解除后可以重试', async () => {
    const wrapper = mountBoard()
    await wrapper.get(action('resign')).trigger('click')
    await wrapper.setProps({ busy: true })
    await wrapper.get(action('confirm-resign')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.setProps({ busy: false })
    await wrapper.get(action('confirm-resign')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'GO_RESIGN' }]])
  })

  it('认输窗口遇到实际局面变化或进入只读会撤销', async () => {
    const wrapper = mountBoard()
    await wrapper.get(action('resign')).trigger('click')
    const next = makeState()
    next.go!.moveNumber = 1
    await wrapper.setProps({ state: next })
    expect(wrapper.find('[role="alertdialog"]').exists()).toBe(false)
    await wrapper.get(action('resign')).trigger('click')
    await wrapper.setProps({ readonly: true })
    expect(wrapper.find('[role="alertdialog"]').exists()).toBe(false)
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})

describe('终局数子、领地与动效', () => {
  it('终局展示得分并按 territory 绘制领地归属，不再显示落点提示与操作按钮', () => {
    const state = makeState()
    state.finished = true
    state.winner = 0
    state.board![0]![0] = 1
    state.go!.endReason = '双方连续虚着'
    state.go!.legalPoints = legal([{ row: 2, col: 2 }])
    state.go!.territory = Array.from({ length: 9 }, () => Array<number>(9).fill(0))
    state.go!.territory![0]![1] = 1
    state.go!.territory![1]![0] = 1
    state.go!.territory![8]![8] = 2
    state.go!.score = { black: 12.5, white: 10.5, komi: 6.5, result: '黑胜 2.0 目' }
    const wrapper = mountBoard({ state })
    expect(wrapper.findAll('.go-territory')).toHaveLength(3)
    expect(wrapper.findAll('.go-territory.black')).toHaveLength(2)
    expect(wrapper.findAll('.go-territory.white')).toHaveLength(1)
    expect(wrapper.get('.go-score').text()).toContain('黑胜 2.0 目')
    expect(wrapper.get('.go-score').text()).toContain('12.5')
    expect(wrapper.get('.go-score').text()).toContain('10.5')
    expect(wrapper.get('.go-status').text()).toContain('黑方获胜')
    expect(wrapper.get(cell(0, 1)).attributes('aria-label')).toContain('黑方领地')
    expect(wrapper.get(cell(8, 8)).attributes('aria-label')).toContain('白方领地')
    expect(wrapper.findAll('.go-legal')).toHaveLength(0)
    expect(wrapper.find('[data-action="pass"]').exists()).toBe(false)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('reducedMotion 下不产生动画类', async () => {
    const state = makeState()
    state.board![4]![4] = 1
    state.go!.lastMove = { row: 4, col: 4 }
    const wrapper = mountBoard({ state, reducedMotion: true })
    expect(wrapper.classes()).toContain('go-reduced-motion')
    expect(wrapper.findAll('.go-animate')).toHaveLength(0)
    await wrapper.setProps({ reducedMotion: false })
    expect(wrapper.findAll('.go-animate').length).toBeGreaterThan(0)
  })

  it('缺失或尺寸不符的棋盘只展示提示，不渲染命中层', async () => {
    const state = makeState()
    const wrapper = mountBoard({ state, busy: true })
    await wrapper.setProps({ state: { ...state, board: undefined }, busy: false })
    expect(wrapper.get('.go-status').text()).toContain('暂无完整棋盘')
    expect(wrapper.find('.go-hit-grid').exists()).toBe(false)
    await wrapper.setProps({ state: { ...state, board: [Array<number>(9).fill(0)] } })
    expect(wrapper.get('.go-status').text()).toContain('暂无完整棋盘')
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})
