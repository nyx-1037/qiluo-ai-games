// @vitest-environment happy-dom
import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import XiangqiBoard from '@/components/game/XiangqiBoard.vue'
import type { GameAction, GameSeat, GameState } from '@/types/game'
import { xiangqiPosition, xiangqiViewPoint } from '@/components/game/XiangqiArtwork'

/** 测试只声明契约快照和候选，不导入规则引擎，也不请求后端或模型。 */
const seats: GameSeat[] = [0, 1].map((seat) => ({ seat, name: seat === 0 ? '红方玩家' : '黑方玩家', avatar: '', human: seat === 0, personality: '' }))
const redMove: GameAction = { type: 'XIANGQI_MOVE', fromRow: 6, fromCol: 0, toRow: 5, toCol: 0 }
const blackMove: GameAction = { type: 'XIANGQI_MOVE', fromRow: 3, fromCol: 0, toRow: 4, toCol: 0 }
const cleanups: (() => void)[] = []

/** 初始三十二子仅作视觉夹具；可走位置完全由各测试显式提供。 */
function makeState(): GameState {
  const board = Array.from({ length: 10 }, () => Array<number>(9).fill(0))
  board[0] = [-5, -4, -3, -2, -1, -2, -3, -4, -5]
  board[9] = [5, 4, 3, 2, 1, 2, 3, 4, 5]
  for (const col of [1, 7]) { board[2]![col] = -6; board[7]![col] = 6 }
  for (const col of [0, 2, 4, 6, 8]) { board[3]![col] = -7; board[6]![col] = 7 }
  return { type: 'XIANGQI', turn: 0, phase: 'PLAY', winner: -1, finished: false, board,
    xiangqi: { check: false, checkedSeat: -1, ply: 0, quietPly: 0, legalMoves: [redMove], captured: [], lastMove: null, notation: '', endReason: '' } }
}
function mountBoard(props: Partial<InstanceType<typeof XiangqiBoard>['$props']> = {}) {
  const wrapper = mount(XiangqiBoard, { attachTo: document.body, props: { state: makeState(), seats, humanSeat: 0, ...props } })
  cleanups.push(() => wrapper.unmount())
  return wrapper
}
/** 使用真实按钮模拟交互，只断言 DOM 和公开 emit，不访问 setup 私有状态。 */
const cell = (row: number, col: number) => `[data-cell="${row}-${col}"]`
const action = (name: string) => `[data-action="${name}"]`
async function preselect(wrapper: ReturnType<typeof mountBoard>) {
  await wrapper.get(cell(6, 0)).trigger('click')
  await wrapper.get(cell(5, 0)).trigger('click')
}
afterEach(() => cleanups.splice(0).forEach((cleanup) => cleanup()))

describe('象棋原创棋盘与坐标投影', () => {
  it('渲染九乘十交点、三十二枚双圈刻字棋子和河界，没有默认提交', () => {
    const wrapper = mountBoard()
    expect(wrapper.findAll('.xq-point')).toHaveLength(90)
    expect(wrapper.findAll('.xq-board-svg .xq-piece-face')).toHaveLength(32)
    expect(wrapper.findAll('.xq-board-svg .xq-piece-ring')).toHaveLength(32)
    expect(wrapper.get('.xq-river').text()).toContain('楚河')
    expect(wrapper.get('.xq-river').text()).toContain('汉界')
    expect(wrapper.get(cell(9, 4)).attributes('aria-label')).toContain('红帅')
    expect(wrapper.get(cell(0, 4)).attributes('aria-label')).toContain('黑将')
    expect(wrapper.text()).toContain('暂无吃子')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('本人执黑自动在下，翻转不旋转棋字或改写提交坐标', async () => {
    const state = makeState()
    state.turn = 1
    state.xiangqi!.legalMoves = [blackMove]
    const wrapper = mountBoard({ state, humanSeat: 1 })
    expect(wrapper.findAll('.xq-point')[0]!.attributes('data-cell')).toBe('9-8')
    expect(wrapper.get('.xq-board-svg .xq-piece').attributes('transform')).toMatch(/^translate\(/)
    await wrapper.get(cell(3, 0)).trigger('click')
    await wrapper.get(cell(4, 0)).trigger('click')
    await wrapper.get(action('flip')).trigger('click')
    expect(wrapper.get(cell(3, 0)).attributes('aria-pressed')).toBe('true')
    expect(wrapper.get(cell(4, 0)).attributes('aria-pressed')).toBe('true')
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[blackMove]])
  })

  it('所有交点的翻转变换可逆，边缘不会越出棋盘', () => {
    for (let row = 0; row < 10; row += 1) for (let col = 0; col < 9; col += 1) {
      const point = { row, col }
      expect(xiangqiViewPoint(xiangqiViewPoint(point, true), true)).toEqual(point)
    }
    expect(xiangqiPosition({ row: 0, col: 0 }, true)).toEqual({ x: 486, y: 540 })
    expect(xiangqiPosition({ row: 9, col: 8 }, true)).toEqual({ x: 54, y: 54 })
  })

  it('方向键按当前屏幕方向导航，边界夹紧，Escape 取消预选', async () => {
    const wrapper = mountBoard()
    await wrapper.get(cell(6, 0)).trigger('click')
    await wrapper.get(cell(6, 0)).trigger('keydown', { key: 'ArrowLeft' })
    expect(document.activeElement).toBe(wrapper.get(cell(6, 0)).element)
    await wrapper.get(action('flip')).trigger('click')
    await wrapper.get(cell(6, 0)).trigger('keydown', { key: 'ArrowUp' })
    expect(document.activeElement).toBe(wrapper.get(cell(7, 0)).element)
    await wrapper.get(cell(7, 0)).trigger('keydown', { key: 'Escape' })
    expect(wrapper.get(cell(6, 0)).attributes('aria-pressed')).toBe('false')
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})

describe('Escape 局部操作边界', () => {
  it('取消预选或认输不会同时触发页面快捷键，没有预选时保留冒泡', async () => {
    const wrapper = mountBoard()
    let escapes = 0
    const listener = (event: KeyboardEvent) => { if (event.key === 'Escape') escapes++ }
    document.addEventListener('keydown', listener)
    cleanups.push(() => document.removeEventListener('keydown', listener))
    await preselect(wrapper)
    await wrapper.get(cell(5, 0)).trigger('keydown', { key: 'Escape' })
    expect(escapes).toBe(0)
    await wrapper.get(cell(5, 0)).trigger('keydown', { key: 'Escape' })
    expect(escapes).toBe(1)
    await wrapper.get(action('resign')).trigger('click')
    await wrapper.get('[role="alertdialog"]').trigger('keydown', { key: 'Escape' })
    expect(escapes).toBe(1)
    expect(wrapper.find('[role="alertdialog"]').exists()).toBe(false)
  })
})

describe('服务端候选、两阶段预选与确认', () => {
  it('选子、放大候选和预览均不提交，确认只发一次白名单动作且不改棋盘', async () => {
    const state = makeState()
    const before = structuredClone(state)
    const wrapper = mountBoard({ state })
    await wrapper.get(cell(6, 0)).trigger('click')
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeDefined()
    expect(wrapper.get(cell(5, 0)).attributes('aria-label')).toContain('可走位置')
    await wrapper.get('.xq-targets button').trigger('click')
    expect(wrapper.get('.xq-loupe').attributes('aria-label')).toContain('A7 → A6')
    expect(wrapper.get('.xq-loupe').attributes('aria-label')).toContain('尚未提交')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.get(action('confirm')).trigger('click')
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[redMove]])
    expect(wrapper.get('[aria-busy]').attributes('aria-busy')).toBe('true')
    expect(state).toEqual(before)
  })

  it('不能选择对方棋子或候选以外目标，非法再点会撤销旧目标', async () => {
    const wrapper = mountBoard()
    await wrapper.get(cell(3, 0)).trigger('click')
    expect(wrapper.get(cell(3, 0)).attributes('aria-pressed')).toBe('false')
    await preselect(wrapper)
    await wrapper.get(cell(4, 0)).trigger('click')
    expect(wrapper.get(cell(5, 0)).attributes('aria-pressed')).toBe('false')
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeDefined()
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('捕获目标预览说明将吃的棋子，落地与已吃列表仍以服务端快照为准', async () => {
    const state = makeState()
    state.board![5]![0] = -6
    const wrapper = mountBoard({ state })
    await preselect(wrapper)
    expect(wrapper.get('.ql-point-preview').text()).toContain('将吃黑砲')
    expect(wrapper.get('[aria-label="已吃棋子"]').text()).toContain('暂无吃子')
    await wrapper.get(action('confirm')).trigger('click')
    expect(state.board![5]![0]).toBe(-6)
    const next = structuredClone(state)
    next.board![5]![0] = 7
    next.board![6]![0] = 0
    Object.assign(next.xiangqi!, { captured: [-6, -6, 7], ply: 1, notation: '兵九进一', lastMove: { fromRow: 6, fromCol: 0, toRow: 5, toCol: 0 } })
    await wrapper.setProps({ state: next })
    expect(wrapper.get('[aria-label="已吃棋子"]').text()).toContain('黑砲 × 2')
    expect(wrapper.get('.xq-record').text()).toContain('兵九进一')
    expect(wrapper.get('.xq-last-path path').attributes('d')).toBe('M54 378L54 324')
    await wrapper.get(action('flip')).trigger('click')
    expect(wrapper.get('.xq-last-path path').attributes('d')).toBe('M486 216L486 270')
  })

  it('相同局面的新对象、版本和候选顺序变动保留预选', async () => {
    const state = makeState()
    state.xiangqi!.legalMoves.push({ type: 'XIANGQI_MOVE', fromRow: 6, fromCol: 2, toRow: 5, toCol: 2 })
    const wrapper = mountBoard({ state })
    await preselect(wrapper)
    const same = Object.assign(structuredClone(state), { version: 9 })
    same.xiangqi!.legalMoves.reverse()
    await wrapper.setProps({ state: same })
    expect(wrapper.get(cell(6, 0)).attributes('aria-pressed')).toBe('true')
    expect(wrapper.get(cell(5, 0)).attributes('aria-pressed')).toBe('true')
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[redMove]])
  })

  it.each(['board', 'turn', 'finished', 'ply'] as const)('%s 实际局面改变清理旧预选', async (change) => {
    const wrapper = mountBoard()
    await preselect(wrapper)
    const next = makeState()
    if (change === 'board') next.board![6]![2] = 0
    if (change === 'turn') next.turn = 1
    if (change === 'finished') next.finished = true
    if (change === 'ply') next.xiangqi!.ply = 2
    await wrapper.setProps({ state: next })
    expect(wrapper.findAll('.xq-point[aria-pressed="true"]')).toHaveLength(0)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('同局面服务端撤回候选后不能确认过期目标，也不自行补算走法', async () => {
    const wrapper = mountBoard()
    await preselect(wrapper)
    const next = makeState()
    next.xiangqi!.legalMoves = []
    await wrapper.setProps({ state: next })
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeDefined()
    expect(wrapper.get(cell(5, 0)).attributes('aria-pressed')).toBe('false')
    expect(wrapper.get('[role="status"]').text()).toContain('本地不判定胜负')
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})

describe('只读、在途、终局与认输边界', () => {
  it.each(['readonly', 'disabled', 'busy', 'ai', 'finished'] as const)('%s 禁止选择和提交动作', async (flag) => {
    const state = makeState()
    if (flag === 'ai') state.turn = 1
    if (flag === 'finished') { state.finished = true; state.winner = 1 }
    const wrapper = mountBoard({ state, readonly: flag === 'readonly', disabled: flag === 'disabled', busy: flag === 'busy' })
    await preselect(wrapper)
    for (const button of wrapper.findAll('[data-action]:not([data-action="flip"])')) await button.trigger('click')
    expect(wrapper.findAll('.xq-point[aria-pressed="true"]')).toHaveLength(0)
    expect(wrapper.emitted('action')).toBeUndefined()
    if (flag === 'readonly') expect(wrapper.get('[role="status"]').text()).toContain('只读')
    if (flag === 'ai') expect(wrapper.get('[role="status"]').text()).toContain('AI')
    if (flag === 'finished') expect(wrapper.get('[role="status"]').text()).toContain('黑方获胜')
  })

  it('已有预选进入 busy 被锁住，失败解除后可以重试且不丢预选', async () => {
    const wrapper = mountBoard()
    await preselect(wrapper)
    await wrapper.setProps({ busy: true })
    await wrapper.get(action('confirm')).trigger('click')
    await wrapper.get(action('resign')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    expect(wrapper.find('[role="alertdialog"]').exists()).toBe(false)
    await wrapper.setProps({ busy: false })
    await wrapper.get(action('confirm')).trigger('click')
    await wrapper.setProps({ busy: true })
    await wrapper.setProps({ busy: false })
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeUndefined()
    expect(wrapper.get(cell(5, 0)).attributes('aria-pressed')).toBe('true')
  })

  it('认输需二次确认，取消恢复焦点；在途时确认无效', async () => {
    const wrapper = mountBoard()
    await wrapper.get(action('resign')).trigger('click')
    expect(wrapper.get('[role="alertdialog"]').text()).toContain('服务端确认')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.get('[role="alertdialog"]').trigger('keydown', { key: 'Escape' })
    expect(wrapper.find('[role="alertdialog"]').exists()).toBe(false)
    expect(document.activeElement).toBe(wrapper.get(action('resign')).element)
    await wrapper.get(action('resign')).trigger('click')
    await wrapper.setProps({ busy: true })
    await wrapper.get(action('confirm-resign')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.setProps({ busy: false })
    await wrapper.get(action('confirm-resign')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'XIANGQI_RESIGN' }]])
  })

  it('认输窗口遇到实际局面变化或进入只读会撤销', async () => {
    const wrapper = mountBoard()
    await wrapper.get(action('resign')).trigger('click')
    const state = makeState()
    state.xiangqi!.ply = 1
    await wrapper.setProps({ state })
    expect(wrapper.find('[role="alertdialog"]').exists()).toBe(false)
    await wrapper.get(action('resign')).trigger('click')
    await wrapper.setProps({ readonly: true })
    expect(wrapper.find('[role="alertdialog"]').exists()).toBe(false)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('将军、缺失棋盘、空棋盘和 reducedMotion 均只展示，不产生意图', async () => {
    const state = makeState()
    Object.assign(state.xiangqi!, { check: true, checkedSeat: 0 })
    const wrapper = mountBoard({ state, reducedMotion: true })
    expect(wrapper.get('[role="alert"]').text()).toContain('红方被将军')
    expect(wrapper.find('.xq-checked').exists()).toBe(true)
    expect(wrapper.classes()).toContain('xq-reduced-motion')
    await wrapper.setProps({ state: { ...state, board: undefined }, busy: true })
    expect(wrapper.get('[role="status"]').text()).toContain('正在载入')
    expect(wrapper.find('.xq-hit-grid').exists()).toBe(false)
    await wrapper.setProps({ state: { ...state, board: Array.from({ length: 10 }, () => Array<number>(9).fill(0)) }, busy: false })
    expect(wrapper.get('[role="status"]').text()).toContain('暂无完整棋盘')
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})
