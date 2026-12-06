// @vitest-environment happy-dom
import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import CheckersBoard from '@/components/game/CheckersBoard.vue'
import type { GameAction, GameSeat, GameState } from '@/types/game'

/** 测试只声明契约快照和服务端候选，不导入规则引擎，也不请求后端或模型。 */
const seats: GameSeat[] = [0, 1].map((seat) => ({ seat, name: seat === 0 ? '一号玩家' : '二号玩家', avatar: '', human: seat === 0, personality: '' }))
const cleanups: (() => void)[] = []
const CN_SIZE = 17
const cnHop: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 10 }] }
const cnChain: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 10 }, { row: 8, col: 12 }] }
const cnStep: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 9, col: 8 }] }
const intlStep: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 2, col: 1 }, { row: 3, col: 0 }] }
const intlStepAlt: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 2, col: 1 }, { row: 3, col: 2 }] }
const intlChain: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 2, col: 1 }, { row: 4, col: 3 }, { row: 6, col: 5 }] }

/** 中国跳棋夹具：中央六边形加上下两个三角臂，-1 表示无效洞；走法由各测试显式给出。 */
function makeCnBoard() {
  const board = Array.from({ length: CN_SIZE }, () => Array<number>(CN_SIZE).fill(-1))
  for (let row = 0; row < CN_SIZE; row += 1) {
    for (let col = 0; col < CN_SIZE; col += 1) {
      const q = col - 8
      const r = row - 8
      if (Math.abs(q) <= 4 && Math.abs(r) <= 4 && Math.abs(q + r) <= 4) board[row]![col] = 0
    }
  }
  const startA: { row: number; col: number }[] = []
  for (let q = 5; q <= 8; q += 1) for (let r = -4; r <= 4 - q; r += 1) startA.push({ row: r + 8, col: q + 8 })
  const startB = startA.map((point) => ({ row: 16 - point.row, col: 16 - point.col }))
  for (const point of [...startA, ...startB]) board[point.row]![point.col] = 0
  for (const point of startA) board[point.row]![point.col] = 1
  for (const point of startB) board[point.row]![point.col] = 2
  // 连跳夹具：一枚己方弹珠与两枚被越过的对方弹珠，落点保持空置。
  board[8]![8] = 1
  board[8]![9] = 2
  board[8]![11] = 2
  return { board, startA, startB }
}
function makeCnState(): GameState {
  const { board, startA, startB } = makeCnBoard()
  return { type: 'CHECKERS', turn: 0, phase: 'PLAY', winner: -1, finished: false, board,
    checkers: { variant: 'CN', size: CN_SIZE, mustCapture: false, legalMoves: [cnHop, cnChain, cnStep], lastMove: null,
      captured: [0, 0], progress: [3, 5], ply: 4, endReason: '', notation: 'I9→K9', zones: { startA, startB } } }
}
function makeIntlBoard() {
  const board = Array.from({ length: 8 }, () => Array<number>(8).fill(0))
  for (let row = 0; row < 8; row += 1) {
    for (let col = 0; col < 8; col += 1) {
      if ((row + col) % 2 !== 1) continue
      if (row < 3) board[row]![col] = 1
      else if (row > 4) board[row]![col] = 2
    }
  }
  return board
}
/** 满盘夹具：三十二个深色格全部有子，其中两枚已升王。 */
function makeIntlFullBoard() {
  const board = Array.from({ length: 8 }, () => Array<number>(8).fill(0))
  for (let row = 0; row < 8; row += 1) {
    for (let col = 0; col < 8; col += 1) if ((row + col) % 2 === 1) board[row]![col] = row < 4 ? 1 : 2
  }
  board[0]![1] = 3
  board[7]![0] = 4
  return board
}
function makeIntlState(): GameState {
  return { type: 'CHECKERS', turn: 0, phase: 'PLAY', winner: -1, finished: false, board: makeIntlBoard(),
    checkers: { variant: 'INTL', size: 8, mustCapture: false, legalMoves: [intlStep, intlStepAlt], lastMove: null,
      captured: [0, 0], kings: [0, 0], quietPlies: 0, ply: 0, endReason: '', notation: '' } }
}
type BoardProps = Partial<InstanceType<typeof CheckersBoard>['$props']>
function mountBoard(props: BoardProps = {}) {
  const wrapper = mount(CheckersBoard, { attachTo: document.body, props: { state: makeCnState(), seats, humanSeat: 0, ...props } })
  cleanups.push(() => wrapper.unmount())
  return wrapper
}
function mountIntl(props: BoardProps = {}) {
  return mountBoard({ state: makeIntlState(), ...props })
}
/** 使用真实按钮模拟交互，只断言 DOM 和公开 emit，不访问 setup 私有状态。 */
const cell = (row: number, col: number) => `[data-cell="${row}-${col}"]`
const action = (name: string) => `[data-action="${name}"]`
afterEach(() => cleanups.splice(0).forEach((cleanup) => cleanup()))

describe('中国跳棋星盘投影', () => {
  it('只渲染服务端棋盘中的有效洞位，无效洞不产生按钮', () => {
    const wrapper = mountBoard()
    const board = makeCnBoard().board
    expect(wrapper.find('.ql-cn').exists()).toBe(true)
    expect(wrapper.findAll('.ql-cn-hole')).toHaveLength(board.flat().filter((value) => value !== -1).length)
    expect(wrapper.find(cell(0, 0)).exists()).toBe(false)
    expect(wrapper.find(cell(16, 16)).exists()).toBe(false)
    expect(wrapper.find(cell(8, 8)).exists()).toBe(true)
    expect(wrapper.findAll('.ql-cn-marble')).toHaveLength(23)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('用 zones 高亮双方起始三角，并显示服务端进度与最近一步', () => {
    const wrapper = mountBoard()
    expect(wrapper.findAll('.ql-cn-face.zone-start')).toHaveLength(10)
    expect(wrapper.findAll('.ql-cn-face.zone-goal')).toHaveLength(10)
    expect(wrapper.get('[aria-label="弹珠进度"]').text()).toContain('3/10')
    expect(wrapper.get('[aria-label="弹珠进度"]').text()).toContain('5/10')
    expect(wrapper.get('.ql-checkers-record').text()).toContain('I9→K9')
    expect(wrapper.get(cell(8, 8)).attributes('aria-label')).toContain('I9')
    expect(wrapper.get(cell(8, 8)).attributes('aria-label')).toContain('己方弹珠')
  })

  it('lastMove.path 用连线与落点高亮，不改写服务端快照', async () => {
    const state = makeCnState()
    state.checkers!.lastMove = { path: [{ row: 8, col: 8 }, { row: 8, col: 10 }], captures: [] }
    const wrapper = mountBoard({ state })
    expect(wrapper.get('.ql-checkers-overlay polyline.last').attributes('points')).toBe('8.5,8.5 10.5,8.5')
    expect(wrapper.find(cell(8, 10)).find('.ql-cn-last').exists()).toBe(true)
    expect(wrapper.find(cell(8, 8)).find('.ql-cn-last-dot').exists()).toBe(true)
  })

  it('方向键在有效洞位间移动焦点，Escape 撤销草稿且不冒泡', async () => {
    const wrapper = mountBoard()
    let escapes = 0
    const listener = (event: KeyboardEvent) => { if (event.key === 'Escape') escapes += 1 }
    document.addEventListener('keydown', listener)
    cleanups.push(() => document.removeEventListener('keydown', listener))
    await wrapper.get(cell(8, 8)).trigger('click')
    await wrapper.get(cell(8, 8)).trigger('keydown', { key: 'ArrowRight' })
    expect(document.activeElement).toBe(wrapper.get(cell(8, 9)).element)
    await wrapper.get(cell(8, 9)).trigger('keydown', { key: 'Escape' })
    expect(wrapper.findAll('.ql-cn-hole[aria-pressed="true"]')).toHaveLength(0)
    expect(escapes).toBe(0)
    await wrapper.get(cell(8, 9)).trigger('keydown', { key: 'Escape' })
    expect(escapes).toBe(1)
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})

describe('服务端路径构建与确认', () => {
  it('沿服务端路径逐跳延长，连跳确认只发出一次 CHECKERS_MOVE', async () => {
    const state = makeCnState()
    const before = structuredClone(state)
    const wrapper = mountBoard({ state })
    await wrapper.get(cell(8, 8)).trigger('click')
    expect(wrapper.get(cell(8, 10)).attributes('aria-label')).toContain('可落点')
    await wrapper.get(cell(8, 10)).trigger('click')
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeUndefined()
    await wrapper.get(cell(8, 12)).trigger('click')
    expect(wrapper.get('.ql-checkers-hint').text()).toContain('可确认，共 2 步')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.get(action('confirm')).trigger('click')
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[cnChain]])
    expect(state).toEqual(before)
  })

  it('停在服务端给出的任意一跳后即可确认', async () => {
    const wrapper = mountBoard()
    await wrapper.get(cell(8, 8)).trigger('click')
    await wrapper.get(cell(8, 10)).trigger('click')
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[cnHop]])
  })

  it('非法延伸不改变草稿也不能确认', async () => {
    const wrapper = mountBoard()
    await wrapper.get(cell(8, 8)).trigger('click')
    await wrapper.get(cell(6, 6)).trigger('click')
    expect(wrapper.get(cell(6, 6)).attributes('aria-pressed')).toBe('false')
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeDefined()
    expect(wrapper.get('.ql-checkers-hint').text()).toContain('不在服务端给出的可落点中')
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('不能选择对方弹珠或没有服务端走法的己方弹珠', async () => {
    const wrapper = mountBoard()
    await wrapper.get(cell(8, 9)).trigger('click')
    expect(wrapper.get(cell(8, 9)).attributes('aria-pressed')).toBe('false')
    expect(wrapper.get('.ql-checkers-hint').text()).toContain('请先选择己方棋子')
    await wrapper.get(cell(4, 13)).trigger('click')
    expect(wrapper.findAll('.ql-cn-hole[aria-pressed="true"]')).toHaveLength(0)
    expect(wrapper.get('.ql-checkers-hint').text()).toContain('没有服务端给出的合法走法')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('撤销选择只丢弃本地草稿', async () => {
    const wrapper = mountBoard()
    await wrapper.get(cell(8, 8)).trigger('click')
    await wrapper.get(cell(8, 10)).trigger('click')
    await wrapper.get(action('cancel')).trigger('click')
    expect(wrapper.findAll('.ql-cn-hole[aria-pressed="true"]')).toHaveLength(0)
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeDefined()
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('服务端未提供合法走法时只提示等待，不自行补算', async () => {
    const state = makeCnState()
    state.checkers!.legalMoves = []
    const wrapper = mountBoard({ state })
    await wrapper.get(cell(8, 8)).trigger('click')
    expect(wrapper.get('[role="status"]').text()).toContain('本地不判定胜负')
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeDefined()
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('实际局面变化会清理旧草稿，同局面新对象保留草稿', async () => {
    const state = makeCnState()
    const wrapper = mountBoard({ state })
    await wrapper.get(cell(8, 8)).trigger('click')
    await wrapper.get(cell(8, 10)).trigger('click')
    const same = structuredClone(state)
    same.checkers!.legalMoves.reverse()
    await wrapper.setProps({ state: same })
    expect(wrapper.get(cell(8, 10)).attributes('aria-pressed')).toBe('false')
    expect(wrapper.get(cell(8, 8)).attributes('aria-pressed')).toBe('true')
    const next = makeCnState()
    next.checkers!.ply = 5
    await wrapper.setProps({ state: next })
    expect(wrapper.findAll('.ql-cn-hole[aria-pressed="true"]')).toHaveLength(0)
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})

describe('国际跳棋木盘投影', () => {
  it('满盘夹具渲染 32 枚棋子、2 枚王棋冠冕与 32 个可落格', () => {
    const state = makeIntlState()
    state.board = makeIntlFullBoard()
    state.checkers!.kings = [1, 1]
    const wrapper = mountIntl({ state })
    expect(wrapper.find('.ql-dr').exists()).toBe(true)
    expect(wrapper.findAll('.ql-dr-playable')).toHaveLength(32)
    expect(wrapper.findAll('.ql-dr-piece')).toHaveLength(32)
    expect(wrapper.findAll('.ql-dr-crown')).toHaveLength(2)
    expect(wrapper.get(cell(0, 1)).attributes('aria-label')).toContain('黑方王棋')
    expect(wrapper.get(cell(7, 0)).attributes('aria-label')).toContain('白方王棋')
    expect(wrapper.get('.ql-dr-status').text()).toContain('王 1')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('mustCapture 为真时显示必须吃子提示', async () => {
    const wrapper = mountIntl()
    expect(wrapper.find('.ql-dr-badge').exists()).toBe(false)
    const state = makeIntlState()
    state.checkers!.mustCapture = true
    await wrapper.setProps({ state })
    expect(wrapper.get('.ql-dr-badge').text()).toContain('必须吃子')
  })

  it('席位零自动翻转视角，提交坐标仍是服务端坐标', async () => {
    const wrapper = mountIntl()
    expect((wrapper.get(cell(0, 1)).element.parentElement as HTMLElement).style.gridRow).toBe('8')
    await wrapper.get(cell(2, 1)).trigger('click')
    await wrapper.get(cell(3, 0)).trigger('click')
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[intlStep]])
    const flipped = mountIntl({ humanSeat: 1 })
    expect((flipped.get(cell(0, 1)).element.parentElement as HTMLElement).style.gridRow).toBe('1')
  })

  it('连吃必须走到服务端终点，确认后吃子与静着均来自快照', async () => {
    const state = makeIntlState()
    state.board![3]![2] = 2
    state.board![6]![5] = 0
    state.checkers!.legalMoves = [intlChain]
    state.checkers!.mustCapture = true
    const wrapper = mountIntl({ state })
    await wrapper.get(cell(2, 1)).trigger('click')
    await wrapper.get(cell(4, 3)).trigger('click')
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeDefined()
    await wrapper.get(cell(6, 5)).trigger('click')
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeUndefined()
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[intlChain]])
    const next = makeIntlState()
    next.turn = 1
    next.board![2]![1] = 0
    next.board![3]![2] = 0
    next.board![5]![4] = 0
    next.board![6]![5] = 1
    Object.assign(next.checkers!, { captured: [2, 0], kings: [0, 0], quietPlies: 0, ply: 1, notation: 'B3×D5×F7',
      legalMoves: [], lastMove: { path: [{ row: 2, col: 1 }, { row: 4, col: 3 }, { row: 6, col: 5 }],
        captures: [{ row: 3, col: 2 }, { row: 5, col: 4 }], promoted: false } })
    await wrapper.setProps({ state: next })
    expect(wrapper.get('.ql-checkers-record').text()).toContain('B3×D5×F7')
    expect(wrapper.get('.ql-dr-status').text()).toContain('吃 2')
    expect(wrapper.findAll('.ql-dr-captured')).toHaveLength(2)
    expect(wrapper.get('[role="status"]').text()).toContain('对手回合')
  })

  it('非法延伸不能确认', async () => {
    const wrapper = mountIntl()
    await wrapper.get(cell(2, 1)).trigger('click')
    await wrapper.get(cell(5, 0)).trigger('click')
    expect(wrapper.get(action('confirm')).attributes('disabled')).toBeDefined()
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})

describe('只读、在途、非本人回合与终局边界', () => {
  it.each(['readonly', 'disabled', 'busy', 'ai', 'finished'] as const)('%s 禁止选择和提交动作', async (flag) => {
    const state = makeCnState()
    if (flag === 'ai') state.turn = 1
    if (flag === 'finished') {
      state.finished = true
      state.winner = 1
      state.checkers!.legalMoves = []
      state.checkers!.endReason = '全部弹珠进入对方阵地'
    }
    const wrapper = mountBoard({ state, readonly: flag === 'readonly', disabled: flag === 'disabled', busy: flag === 'busy' })
    await wrapper.get(cell(8, 8)).trigger('click')
    await wrapper.get(cell(8, 10)).trigger('click')
    for (const button of wrapper.findAll('[data-action]')) await button.trigger('click')
    expect(wrapper.findAll('.ql-cn-hole[aria-pressed="true"]')).toHaveLength(0)
    expect(wrapper.emitted('action')).toBeUndefined()
    if (flag === 'readonly') expect(wrapper.get('[role="status"]').text()).toContain('只读')
    if (flag === 'ai') expect(wrapper.get('[role="status"]').text()).toContain('AI')
    if (flag === 'finished') expect(wrapper.get('[role="status"]').text()).toContain('全部弹珠进入对方阵地')
    if (flag === 'readonly' || flag === 'finished') expect(wrapper.findAll('[data-action]')).toHaveLength(0)
  })

  it('已有草稿进入 busy 被锁住，解除后可以重试且不丢草稿', async () => {
    const wrapper = mountBoard()
    await wrapper.get(cell(8, 8)).trigger('click')
    await wrapper.get(cell(8, 10)).trigger('click')
    await wrapper.setProps({ busy: true })
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.setProps({ busy: false })
    await wrapper.get(action('confirm')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[cnHop]])
  })

  it('reducedMotion 为真时不挂载动画类，允许动效时挂载', async () => {
    const still = mountBoard({ reducedMotion: true })
    await still.get(cell(8, 8)).trigger('click')
    expect(still.classes()).toContain('ql-checkers-static')
    expect(still.findAll('.ql-checkers-anim')).toHaveLength(0)
    expect(still.findAll('.ql-cn-marble').length).toBeGreaterThan(0)
    const animated = mountBoard()
    await animated.get(cell(8, 8)).trigger('click')
    expect(animated.findAll('.ql-checkers-anim').length).toBeGreaterThan(0)
  })

  it('缺失棋盘或尺寸不符只展示等待文案，不产生意图', async () => {
    const wrapper = mountBoard({ state: { ...makeCnState(), board: undefined }, busy: true })
    expect(wrapper.get('[role="status"]').text()).toContain('正在载入')
    expect(wrapper.find('.ql-cn-grid').exists()).toBe(false)
    await wrapper.setProps({ state: { ...makeCnState(), board: Array.from({ length: 4 }, () => Array<number>(4).fill(0)) }, busy: false })
    expect(wrapper.get('[role="status"]').text()).toContain('暂无完整棋盘数据')
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})
