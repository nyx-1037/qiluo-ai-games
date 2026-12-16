import { describe, expect, it } from 'vitest'
import type { GameAction, GameState } from '../src/types/game'
import { MockError } from '../src/mocks/protocol'
import { applyAction, canConfigure, chooseAiAction, initialPosition, publicState, type Position } from '../src/mocks/engine'
import { goLegalPoints, publicGo } from '../src/mocks/go'
import { checkersLegalMoves, publicCheckers } from '../src/mocks/checkers'

/**
 * D8：dev:mock 围棋（GO）与跳棋（CHECKERS）最小模拟引擎的行为契约。
 * 全部用例只调用本地模拟模块，不联网、不访问模型，也不依赖真实后端。
 */
const random = () => 0.5
const goAt = (variant = '', seats = 2) => initialPosition('GO', seats, 0, 0, 'normal', random, variant)
const checkersAt = (variant = '', seats = 2) => initialPosition('CHECKERS', seats, 0, 0, 'normal', random, variant)

function mockError(run: () => void): MockError {
  try {
    run()
  } catch (error) {
    expect(error).toBeInstanceOf(MockError)
    return error as MockError
  }
  throw new Error('预期抛出 MockError')
}

const asPosition = (state: GameState): Position => ({ state, bidCount: 0, bidLeader: -1, firstBidder: 0 })

/* ---------- 围棋 ---------- */

describe('模拟围棋：初局、落子与提子', () => {
  it('默认九路空盘，13/19 路按变体建盘', () => {
    const nine = goAt()
    expect(nine.state).toMatchObject({ type: 'GO', turn: 0, phase: 'PLAY', winner: -1, finished: false })
    expect(nine.state.board).toHaveLength(9)
    expect(nine.state.board!.every((row) => row.length === 9 && row.every((cell) => cell === 0))).toBe(true)
    expect(nine.state.go).toMatchObject({
      size: 9, captures: [0, 0], koPoint: null, passes: 0, moveNumber: 0, lastMove: null, endReason: '', notation: '',
    })
    expect(nine.state.go!.legalPoints).toHaveLength(81)
    for (const [variant, size] of [['13', 13], ['19', 19]] as const) {
      const next = goAt(variant)
      expect(next.state.board).toHaveLength(size)
      expect(next.state.go).toMatchObject({ size })
      expect(next.state.go!.legalPoints).toHaveLength(size * size)
    }
    expect(canConfigure(nine.state)).toBe(true)
  })

  it('非法变体与人数返回 400，且不落入通用动作白名单', () => {
    const bad = mockError(() => goAt('10'))
    expect(bad.status).toBe(400)
    expect(bad.message).toBe('围棋棋盘规格无效')
    expect(mockError(() => goAt('abc')).message).toBe('围棋棋盘规格无效')
    expect(mockError(() => goAt('9', 1)).message).toBe('围棋必须为两人')
    const position = goAt('9')
    expect(mockError(() => applyAction(position, { type: 'PLACE', row: 0, col: 0 }, random)).message).toBe('未知围棋动作')
  })

  it('落子记录坐标与棋谱（列字母跳过 I），输入局面不被修改', () => {
    const position = goAt('9')
    const before = structuredClone(position)
    const result = applyAction(position, { type: 'GO_PLACE', row: 2, col: 8 }, random)
    expect(result.action).toEqual({ type: 'GO_PLACE', row: 2, col: 8 })
    expect(result.text).toBe('simulated · 落子 J3')
    expect(result.position.state.board![2]![8]).toBe(1)
    expect(result.position.state).toMatchObject({ turn: 1, finished: false })
    expect(result.position.state.go).toMatchObject({
      lastMove: { row: 2, col: 8 }, moveNumber: 1, passes: 0, notation: 'J3', koPoint: null,
    })
    expect(result.position.state.go!.legalPoints).toHaveLength(80)
    expect(position).toEqual(before)
  })

  it('提掉无气对方棋子并记录提子数；简单劫点禁止立即回提', () => {
    const position = goAt('9')
    const board = position.state.board!
    // 标准劫形：白 (1,1) 仅剩 (1,2) 一气，黑落 (1,2) 提一子后己方也仅剩 (1,1) 一气。
    board[0]![1] = 1
    board[1]![0] = 1
    board[2]![1] = 1
    board[1]![1] = 2
    board[0]![2] = 2
    board[2]![2] = 2
    board[1]![3] = 2
    position.state.go!.legalPoints = goLegalPoints(board, 9, 1, null)
    expect(position.state.go!.legalPoints).toContainEqual({ row: 1, col: 2 })
    const captured = applyAction(position, { type: 'GO_PLACE', row: 1, col: 2 }, random).position
    expect(captured.state.board![1]![1]).toBe(0)
    expect(captured.state.board![1]![2]).toBe(1)
    expect(captured.state.go).toMatchObject({ captures: [1, 0], koPoint: { row: 1, col: 1 }, moveNumber: 1 })
    expect(captured.state.go!.legalPoints).not.toContainEqual({ row: 1, col: 1 })
    expect(mockError(() => applyAction(captured, { type: 'GO_PLACE', row: 1, col: 1 }, random)).message)
      .toBe('该点正在打劫，不能立即回提')
    // 对方在别处落子后劫点解除
    const elsewhere = applyAction(captured, { type: 'GO_PLACE', row: 8, col: 8 }, random).position
    expect(elsewhere.state.go!.koPoint).toBeNull()
    expect(elsewhere.state.go!.captures).toEqual([1, 0])
  })

  it('自杀禁着与已有棋子落点返回 400，且不污染原局面', () => {
    const position = goAt('9')
    position.state.turn = 1
    position.state.board![0]![1] = 1
    position.state.board![1]![0] = 1
    position.state.go!.legalPoints = goLegalPoints(position.state.board!, 9, 2, null)
    expect(position.state.go!.legalPoints.some((point) => point.row === 0 && point.col === 0)).toBe(false)
    const copy = structuredClone(position)
    expect(mockError(() => applyAction(position, { type: 'GO_PLACE', row: 0, col: 0 }, random)).message)
      .toBe('该点是自杀禁着')
    expect(position).toEqual(copy)
    const placed = applyAction(goAt('9'), { type: 'GO_PLACE', row: 4, col: 4 }, random).position
    expect(mockError(() => applyAction(placed, { type: 'GO_PLACE', row: 4, col: 4 }, random)).message)
      .toBe('该落点已有棋子')
  })

  it('非法字段、越界、非整数与未知动作均 400', () => {
    const position = goAt('9')
    const copy = structuredClone(position)
    const invalid: unknown[] = [
      { type: 'GO_PLACE', row: -1, col: 0 },
      { type: 'GO_PLACE', row: 0, col: 9 },
      { type: 'GO_PLACE', row: 0 },
      { type: 'GO_PLACE', row: 0, col: 1, winner: 0 },
      { type: 'GO_PLACE', row: '0', col: 1 },
      { type: 'GO_PLACE', row: 0.5, col: 1 },
      { type: 'GO_PASS', passes: 2 },
      { type: 'GO_RESIGN', winner: 0 },
      { type: 'GO_UNKNOWN' },
      null,
    ]
    for (const action of invalid) {
      const error = mockError(() => applyAction(position, action, random))
      expect(error.status).toBe(400)
      expect(position).toEqual(copy)
    }
  })
})

describe('模拟围棋：虚着、终局数子与认输', () => {
  it('虚着切换回合并清劫点，连续两次虚着按数子终局', () => {
    const start = goAt('9')
    const passed = applyAction(start, { type: 'GO_PASS' }, random)
    expect(passed.action).toEqual({ type: 'GO_PASS' })
    expect(passed.text).toBe('simulated · 虚着')
    expect(passed.position.state).toMatchObject({ turn: 1, finished: false })
    expect(passed.position.state.go).toMatchObject({ passes: 1, koPoint: null, notation: '虚着' })
    expect(passed.position.state.go!.legalPoints).toHaveLength(81)
    expect(start.state.go!.passes).toBe(0)
    const done = applyAction(passed.position, { type: 'GO_PASS' }, random)
    expect(done.position.state).toMatchObject({ finished: true, winner: 1, phase: 'FINISHED' })
    expect(done.position.state.go).toMatchObject({ passes: 2, endReason: 'TWO_PASSES', legalPoints: [] })
    expect(done.position.state.go!.score).toEqual({ black: 0, white: 6.5, komi: 6.5, result: '白棋胜 6.5 目' })
    expect(done.position.state.go!.territory).toHaveLength(9)
    expect(canConfigure(done.position.state)).toBe(false)
  })

  it('终局按子数加单色围空计算，黑方子力领先可胜', () => {
    const position = goAt('9')
    for (let row = 0; row < 9; row += 1) position.state.board![row]![4] = 1
    const first = applyAction(position, { type: 'GO_PASS' }, random).position
    const done = applyAction(first, { type: 'GO_PASS' }, random).position
    expect(done.state.winner).toBe(0)
    expect(done.state.go!.endReason).toBe('TWO_PASSES')
    expect(done.state.go!.score).toEqual({ black: 81, white: 6.5, komi: 6.5, result: '黑棋胜 74.5 目' })
    expect(done.state.go!.territory![0]![0]).toBe(1)
  })

  it('认输终局胜者为对方并记录 RESIGN，终局后动作被 409 拒绝', () => {
    const start = goAt('9')
    const done = applyAction(start, { type: 'GO_RESIGN' }, random)
    expect(done.action).toEqual({ type: 'GO_RESIGN' })
    expect(done.text).toBe('simulated · 认输')
    expect(done.position.state).toMatchObject({ finished: true, winner: 1, phase: 'FINISHED' })
    expect(done.position.state.go).toMatchObject({ endReason: 'RESIGN', notation: '认输', legalPoints: [] })
    expect(done.position.state.go!.score!.result).toContain('白棋胜')
    expect(done.position.state.go!.score!.result).toContain('（认输）')
    expect(mockError(() => applyAction(done.position, { type: 'GO_PASS' }, random)).status).toBe(409)
    const whiteTurn = applyAction(start, { type: 'GO_PASS' }, random).position
    expect(applyAction(whiteTurn, { type: 'GO_RESIGN' }, random).position.state.winner).toBe(0)
  })

  it('AI 返回合法落点、无合法点时虚着、不主动认输，九路自对弈可终局', () => {
    const position = goAt('9')
    const before = structuredClone(position)
    const action = chooseAiAction(position)
    expect(action.type).toBe('GO_PLACE')
    expect(position).toEqual(before)
    expect(applyAction(position, action, random).position.state.go!.moveNumber).toBe(1)
    const full = goAt('9')
    for (const row of full.state.board!) row.fill(1)
    full.state.go!.legalPoints = goLegalPoints(full.state.board!, 9, 1, null)
    expect(full.state.go!.legalPoints).toHaveLength(0)
    expect(chooseAiAction(full)).toEqual({ type: 'GO_PASS' })

    let seed = 12345
    const rng = () => { seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0; return seed / 4294967296 }
    let selfPlay = initialPosition('GO', 2, 0, 0, 'normal', rng, '9')
    let steps = 0
    while (!selfPlay.state.finished && steps < 1000) {
      selfPlay = applyAction(selfPlay, chooseAiAction(selfPlay), rng).position
      steps += 1
    }
    expect(steps).toBeLessThan(1000)
    expect(selfPlay.state).toMatchObject({ finished: true, phase: 'FINISHED' })
    expect(selfPlay.state.go!.endReason).toBe('TWO_PASSES')
  })

  it('公开投影只对当前回合且未终局的本人保留合法落点', () => {
    const position = goAt('9')
    expect(publicState(position.state, 0).go!.legalPoints).toHaveLength(81)
    expect(publicState(position.state, 1).go!.legalPoints).toEqual([])
    expect(publicGo(position.state, 0).go!.legalPoints).toHaveLength(81)
    expect(publicGo(position.state, 1).go!.legalPoints).toEqual([])
    const finished = applyAction(position, { type: 'GO_RESIGN' }, random).position.state
    expect(publicState(finished, 0).go!.legalPoints).toEqual([])
    expect(position.state.go!.legalPoints).toHaveLength(81)
  })
})

/* ---------- 跳棋 ---------- */

function emptyCnState(): GameState {
  const state = structuredClone(checkersAt('CN').state)
  for (let row = 0; row < 17; row += 1) {
    for (let col = 0; col < 17; col += 1) if (state.board![row]![col] !== -1) state.board![row]![col] = 0
  }
  state.checkers!.legalMoves = []
  state.checkers!.lastMove = null
  return state
}

function emptyIntlState(): GameState {
  const state = structuredClone(checkersAt('INTL').state)
  for (const row of state.board!) row.fill(0)
  state.checkers!.legalMoves = []
  state.checkers!.lastMove = null
  return state
}

describe('模拟中国跳棋（CN）', () => {
  it('初局星盘 121 洞、双方各 10 子与起始三角一致', () => {
    const { state } = checkersAt('')
    expect(state).toMatchObject({ type: 'CHECKERS', turn: 0, phase: 'PLAY', winner: -1, finished: false })
    expect(state.board).toHaveLength(17)
    expect(state.board!.every((row) => row.length === 17)).toBe(true)
    const cells = state.board!.flat()
    expect(cells.filter((value) => value === -1)).toHaveLength(289 - 121)
    expect(cells.filter((value) => value === 1)).toHaveLength(10)
    expect(cells.filter((value) => value === 2)).toHaveLength(10)
    expect(state.checkers).toMatchObject({
      variant: 'CN', size: 17, mustCapture: false, lastMove: null, captured: [0, 0], progress: [0, 0], kings: [0, 0],
      quietPlies: 0, ply: 0, endReason: '', notation: '',
    })
    expect(state.checkers!.zones!.startA).toHaveLength(10)
    expect(state.checkers!.zones!.startB).toHaveLength(10)
    expect(state.checkers!.zones!.startA).toContainEqual({ row: 4, col: 13 })
    expect(state.checkers!.zones!.startB).toContainEqual({ row: 12, col: 3 })
    for (const point of state.checkers!.zones!.startA) expect(state.board![point.row]![point.col]).toBe(1)
    for (const point of state.checkers!.zones!.startB) expect(state.board![point.row]![point.col]).toBe(2)
    expect(state.board![0]![0]).toBe(-1)
    expect(state.board![8]![8]).toBe(0)
    expect(state.checkers!.legalMoves.length).toBeGreaterThan(0)
    for (const move of state.checkers!.legalMoves) {
      expect(move.type).toBe('CHECKERS_MOVE')
      const path = move.path!
      expect(path.length).toBeGreaterThanOrEqual(2)
      expect(state.board![path[0]!.row]![path[0]!.col]).toBe(1)
      const end = path[path.length - 1]!
      expect(state.board![end.row]![end.col]).toBe(0)
    }
    expect(canConfigure(state)).toBe(true)
    expect(mockError(() => checkersAt('BAD')).message).toBe('跳棋变体无效')
    expect(mockError(() => checkersAt('CN', 3)).message).toBe('跳棋仅支持两人对局')
  })

  it('相邻一步与连跳路径合法执行，被越过的棋子留在原位', () => {
    const start = checkersAt('CN')
    const before = structuredClone(start)
    const step: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 4, col: 13 }, { row: 4, col: 12 }] }
    expect(start.state.checkers!.legalMoves).toContainEqual(step)
    const stepped = applyAction(start, step, random)
    expect(stepped.action).toEqual(step)
    expect(stepped.text).toBe('simulated · 移动 N5→M5')
    expect(stepped.position.state.board![4]![13]).toBe(0)
    expect(stepped.position.state.board![4]![12]).toBe(1)
    expect(stepped.position.state.turn).toBe(1)
    expect(stepped.position.state.checkers).toMatchObject({
      ply: 1, notation: 'N5→M5', lastMove: { path: step.path, captures: [], promoted: false },
    })
    expect(start).toEqual(before)

    const chainState = emptyCnState()
    chainState.board![8]![8] = 1
    chainState.board![8]![9] = 2
    chainState.board![8]![11] = 2
    const moves = checkersLegalMoves(chainState)
    const chain: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 10 }, { row: 8, col: 12 }] }
    expect(moves).toContainEqual(chain)
    expect(moves).toContainEqual({ type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 10 }] })
    const jumped = applyAction(asPosition(chainState), chain, random)
    expect(jumped.text).toBe('simulated · 移动 I9→K9→M9（连跳 2 步）')
    expect(jumped.position.state.board![8]![8]).toBe(0)
    expect(jumped.position.state.board![8]![12]).toBe(1)
    expect(jumped.position.state.board![8]![9]).toBe(2)
    expect(jumped.position.state.board![8]![11]).toBe(2)
    expect(jumped.position.state.turn).toBe(1)
    expect(jumped.position.state.checkers!.notation).toBe('I9→K9→M9（连跳 2 步）')
  })

  it('非法路径、额外字段与终局动作严格拒绝，不污染局面', () => {
    const state = emptyCnState()
    state.board![8]![8] = 1
    state.board![8]![9] = 2
    state.board![8]![11] = 2
    state.checkers!.legalMoves = checkersLegalMoves(state)
    const copy = structuredClone(state)
    const invalid: unknown[] = [
      { type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 12 }] },
      { type: 'CHECKERS_MOVE', path: [{ row: 8, col: 9 }, { row: 8, col: 10 }] },
      { type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }] },
      { type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 10, extra: 1 }] },
      { type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 17 }] },
      { type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 10 }], winner: 0 },
      { type: 'CHECKERS_MOVE', path: 'bad' },
      { type: 'CHECKERS_MOVE' },
      { type: 'GO_PASS' },
      null,
    ]
    for (const action of invalid) {
      const error = mockError(() => applyAction(asPosition(state), action, random))
      expect(error.status).toBe(400)
      expect(state).toEqual(copy)
    }
    expect(mockError(() => applyAction(asPosition(state), {
      type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 10 }, { row: 8, col: 8 }],
    }, random)).message).toBe('该跳棋走法不合法')
  })

  it('全部 10 子进入对方三角判胜 GOAL，无合法走法判负，400 手判和', () => {
    const goalState = emptyCnState()
    const startB = goalState.checkers!.zones!.startB
    for (const point of startB) if (!(point.row === 9 && point.col === 3)) goalState.board![point.row]![point.col] = 1
    goalState.board![9]![4] = 1
    goalState.board![8]![8] = 2
    const moves = checkersLegalMoves(goalState)
    const goalMove: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 9, col: 4 }, { row: 9, col: 3 }] }
    expect(moves).toContainEqual(goalMove)
    const won = applyAction(asPosition(goalState), goalMove, random).position.state
    expect(won).toMatchObject({ finished: true, winner: 0, phase: 'FINISHED' })
    expect(won.checkers).toMatchObject({ endReason: 'GOAL', progress: [10, 0], legalMoves: [] })
    expect(publicState(won, 0).checkers!.legalMoves).toEqual([])

    const lone = emptyCnState()
    lone.board![8]![8] = 1
    lone.checkers!.legalMoves = checkersLegalMoves(lone)
    const blocked = applyAction(asPosition(lone), {
      type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 9 }],
    }, random).position.state
    expect(blocked).toMatchObject({ finished: true, winner: 0, phase: 'FINISHED' })
    expect(blocked.checkers).toMatchObject({ endReason: 'NO_MOVES', legalMoves: [] })

    const slow = emptyCnState()
    slow.board![8]![8] = 1
    slow.board![8]![12] = 2
    slow.checkers!.quietPlies = 399
    slow.checkers!.legalMoves = checkersLegalMoves(slow)
    const drawn = applyAction(asPosition(slow), {
      type: 'CHECKERS_MOVE', path: [{ row: 8, col: 8 }, { row: 8, col: 9 }],
    }, random).position.state
    expect(drawn).toMatchObject({ finished: true, winner: -1, phase: 'FINISHED' })
    expect(drawn.checkers).toMatchObject({ endReason: 'DRAW', quietPlies: 400, legalMoves: [] })
  })

  it('AI 返回合法走法并向目标三角推进，不修改局面', () => {
    const position = checkersAt('CN')
    const before = structuredClone(position)
    const action = chooseAiAction(position)
    expect(position).toEqual(before)
    expect(action.type).toBe('CHECKERS_MOVE')
    expect(position.state.checkers!.legalMoves).toContainEqual(action)
    expect(applyAction(position, action, random).position.state.checkers!.ply).toBe(1)

    const near = emptyCnState()
    near.board![9]![4] = 1
    near.board![8]![8] = 2
    near.checkers!.legalMoves = checkersLegalMoves(near)
    const choice = chooseAiAction(asPosition(near))
    const end = choice.path![choice.path!.length - 1]!
    const startB = near.checkers!.zones!.startB
    expect(choice.path![0]).toEqual({ row: 9, col: 4 })
    expect(startB.some((point) => point.row === end.row && point.col === end.col)).toBe(true)
  })

  it('公开投影只对当前回合本人暴露合法走法', () => {
    const position = checkersAt('CN')
    expect(publicState(position.state, 0).checkers!.legalMoves).toEqual(position.state.checkers!.legalMoves)
    expect(publicState(position.state, 1).checkers!.legalMoves).toEqual([])
    expect(publicCheckers(position.state, 0).checkers!.legalMoves.length).toBeGreaterThan(0)
    expect(publicCheckers(position.state, 1).checkers!.legalMoves).toEqual([])
    expect(position.state.checkers!.legalMoves.length).toBeGreaterThan(0)
  })
})

describe('模拟国际跳棋（INTL）', () => {
  it('初局 8×8 深色格 24 子，普通兵只向前斜走一格', () => {
    const { state } = checkersAt('INTL')
    expect(state.board).toHaveLength(8)
    expect(state.board!.flat().filter((value) => value === 1)).toHaveLength(12)
    expect(state.board!.flat().filter((value) => value === 2)).toHaveLength(12)
    for (let row = 0; row < 8; row += 1) {
      for (let col = 0; col < 8; col += 1) {
        if ((row + col) % 2 !== 1) expect(state.board![row]![col]).toBe(0)
        if (row < 3 && (row + col) % 2 === 1) expect(state.board![row]![col]).toBe(1)
        if (row > 4 && (row + col) % 2 === 1) expect(state.board![row]![col]).toBe(2)
      }
    }
    expect(state.checkers).toMatchObject({
      variant: 'INTL', size: 8, mustCapture: false, lastMove: null, captured: [0, 0], progress: [0, 0],
      kings: [0, 0], quietPlies: 0, ply: 0, endReason: '', notation: '',
    })
    expect('zones' in state.checkers!).toBe(false)
    expect(state.checkers!.legalMoves.length).toBeGreaterThan(0)
    for (const move of state.checkers!.legalMoves) {
      const path = move.path!
      expect(path).toHaveLength(2)
      expect(Math.abs(path[1]!.col - path[0]!.col)).toBe(1)
      expect(path[1]!.row).toBe(path[0]!.row + 1)
    }
  })

  it('斜走一步、强制连吃走到尽头，拒绝未完成连吃或普通走法', () => {
    const simple = emptyIntlState()
    simple.board![2]![1] = 1
    simple.board![5]![0] = 2
    simple.checkers!.legalMoves = checkersLegalMoves(simple)
    const step: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 2, col: 1 }, { row: 3, col: 0 }] }
    expect(simple.checkers!.legalMoves).toContainEqual(step)
    const stepped = applyAction(asPosition(simple), step, random).position.state
    expect(stepped.board![2]![1]).toBe(0)
    expect(stepped.board![3]![0]).toBe(1)
    expect(stepped.turn).toBe(1)
    expect(stepped.checkers).toMatchObject({ ply: 1, quietPlies: 1, notation: 'B3→A4' })
    expect(stepped.checkers!.lastMove).toEqual({ path: step.path, captures: [], promoted: false })

    const chain = emptyIntlState()
    chain.board![2]![1] = 1
    chain.board![3]![2] = 2
    chain.board![5]![4] = 2
    chain.board![7]![0] = 2
    chain.checkers!.legalMoves = checkersLegalMoves(chain)
    chain.checkers!.mustCapture = true
    const full: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 2, col: 1 }, { row: 4, col: 3 }, { row: 6, col: 5 }] }
    expect(chain.checkers!.legalMoves).toEqual([full])
    expect(mockError(() => applyAction(asPosition(chain), {
      type: 'CHECKERS_MOVE', path: [{ row: 2, col: 1 }, { row: 3, col: 0 }],
    }, random)).message).toBe('该跳棋走法不合法，或未完成强制连吃')
    expect(mockError(() => applyAction(asPosition(chain), {
      type: 'CHECKERS_MOVE', path: [{ row: 2, col: 1 }, { row: 4, col: 3 }],
    }, random)).message).toBe('该跳棋走法不合法，或未完成强制连吃')
    const captured = applyAction(asPosition(chain), full, random)
    expect(captured.text).toBe('simulated · 移动 B3→D5→F7（吃 2 子）')
    const state = captured.position.state
    expect(state.board![2]![1]).toBe(0)
    expect(state.board![3]![2]).toBe(0)
    expect(state.board![5]![4]).toBe(0)
    expect(state.board![6]![5]).toBe(1)
    expect(state.board![7]![0]).toBe(2)
    expect(state).toMatchObject({ turn: 1, finished: false })
    expect(state.checkers).toMatchObject({ captured: [2, 0], quietPlies: 0, ply: 1, mustCapture: false })
    expect(state.checkers!.lastMove).toEqual({
      path: full.path, captures: [{ row: 3, col: 2 }, { row: 5, col: 4 }], promoted: false,
    })
  })

  it('到达末行升王，吃子到末行立即升王并结束回合', () => {
    const state = emptyIntlState()
    state.board![6]![1] = 1
    state.board![2]![5] = 2
    state.checkers!.legalMoves = checkersLegalMoves(state)
    const promote: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 6, col: 1 }, { row: 7, col: 2 }] }
    expect(state.checkers!.legalMoves).toContainEqual(promote)
    const promoted = applyAction(asPosition(state), promote, random)
    expect(promoted.text).toBe('simulated · 移动 B7→C8（升王）')
    expect(promoted.position.state.board![6]![1]).toBe(0)
    expect(promoted.position.state.board![7]![2]).toBe(3)
    expect(promoted.position.state.checkers).toMatchObject({ kings: [1, 0], quietPlies: 0, notation: 'B7→C8（升王）' })
    expect(promoted.position.state.checkers!.lastMove).toEqual({ path: promote.path, captures: [], promoted: true })
    expect(promoted.position.state).toMatchObject({ turn: 1, finished: false })

    const jump = emptyIntlState()
    jump.board![5]![2] = 1
    jump.board![6]![3] = 2
    jump.board![2]![5] = 2
    jump.checkers!.legalMoves = checkersLegalMoves(jump)
    const jumpPromote: GameAction = { type: 'CHECKERS_MOVE', path: [{ row: 5, col: 2 }, { row: 7, col: 4 }] }
    expect(jump.checkers!.legalMoves).toEqual([jumpPromote])
    const jumped = applyAction(asPosition(jump), jumpPromote, random)
    expect(jumped.text).toBe('simulated · 移动 C6→E8（吃 1 子）（升王）')
    expect(jumped.position.state.board![7]![4]).toBe(3)
    expect(jumped.position.state.board![6]![3]).toBe(0)
    expect(jumped.position.state.checkers).toMatchObject({ captured: [1, 0], kings: [1, 0], quietPlies: 0 })
    expect(jumped.position.state.checkers!.lastMove!.promoted).toBe(true)
  })

  it('王棋四向移动与吃子，普通兵只能向前吃', () => {
    const man = emptyIntlState()
    man.board![4]![5] = 1
    man.board![3]![6] = 2
    man.board![0]![1] = 2
    man.checkers!.legalMoves = checkersLegalMoves(man)
    expect(man.checkers!.legalMoves).toHaveLength(2)
    expect(man.checkers!.legalMoves.every((move) => move.path![1]!.row === 5)).toBe(true)

    const king = emptyIntlState()
    king.board![4]![5] = 3
    king.board![3]![6] = 2
    king.board![5]![4] = 2
    king.board![0]![1] = 2
    king.checkers!.legalMoves = checkersLegalMoves(king)
    const paths = king.checkers!.legalMoves.map((move) => move.path)
    expect(paths).toContainEqual([{ row: 4, col: 5 }, { row: 2, col: 7 }])
    expect(paths).toContainEqual([{ row: 4, col: 5 }, { row: 6, col: 3 }])
    expect(paths.every((path) => path!.length === 2)).toBe(true)
  })

  it('吃光对方、对方无子可走均判胜，无吃子达 80 手判和', () => {
    const wipe = emptyIntlState()
    wipe.board![5]![2] = 1
    wipe.board![6]![3] = 2
    wipe.checkers!.legalMoves = checkersLegalMoves(wipe)
    const wiped = applyAction(asPosition(wipe), {
      type: 'CHECKERS_MOVE', path: [{ row: 5, col: 2 }, { row: 7, col: 4 }],
    }, random).position.state
    expect(wiped).toMatchObject({ finished: true, winner: 0, phase: 'FINISHED' })
    expect(wiped.checkers).toMatchObject({ endReason: 'NO_PIECES', legalMoves: [], mustCapture: false })

    const blocked = emptyIntlState()
    blocked.board![4]![3] = 1
    blocked.board![0]![1] = 2
    blocked.checkers!.legalMoves = checkersLegalMoves(blocked)
    const stuck = applyAction(asPosition(blocked), {
      type: 'CHECKERS_MOVE', path: [{ row: 4, col: 3 }, { row: 5, col: 2 }],
    }, random).position.state
    expect(stuck).toMatchObject({ finished: true, winner: 0, phase: 'FINISHED' })
    expect(stuck.checkers).toMatchObject({ endReason: 'NO_MOVES', legalMoves: [] })

    const slow = emptyIntlState()
    slow.board![4]![3] = 1
    slow.board![2]![5] = 2
    slow.checkers!.quietPlies = 79
    slow.checkers!.legalMoves = checkersLegalMoves(slow)
    const drawn = applyAction(asPosition(slow), {
      type: 'CHECKERS_MOVE', path: [{ row: 4, col: 3 }, { row: 5, col: 2 }],
    }, random).position.state
    expect(drawn).toMatchObject({ finished: true, winner: -1, phase: 'FINISHED' })
    expect(drawn.checkers).toMatchObject({ endReason: 'DRAW', quietPlies: 80, legalMoves: [] })
  })

  it('AI 优先最长吃子路径，返回合法动作且不修改局面', () => {
    const state = emptyIntlState()
    state.board![2]![1] = 1
    state.board![2]![5] = 1
    state.board![3]![2] = 2
    state.board![5]![4] = 2
    state.board![3]![6] = 2
    state.board![7]![0] = 2
    state.checkers!.legalMoves = checkersLegalMoves(state)
    const position = asPosition(state)
    const before = structuredClone(position)
    const action = chooseAiAction(position)
    expect(position).toEqual(before)
    expect(state.checkers!.legalMoves).toContainEqual(action)
    expect(action.path).toEqual([{ row: 2, col: 1 }, { row: 4, col: 3 }, { row: 6, col: 5 }])
    const next = applyAction(position, action, random).position
    expect(next.state.checkers!.captured).toEqual([2, 0])
  })

  it('终局后动作被 409 拒绝，公开投影只对当前回合本人暴露合法走法', () => {
    const position = checkersAt('INTL')
    expect(publicState(position.state, 0).checkers!.legalMoves.length).toBeGreaterThan(0)
    expect(publicState(position.state, 1).checkers!.legalMoves).toEqual([])
    const finished = emptyIntlState()
    finished.board![5]![2] = 1
    finished.board![6]![3] = 2
    finished.checkers!.legalMoves = checkersLegalMoves(finished)
    const done = applyAction(asPosition(finished), {
      type: 'CHECKERS_MOVE', path: [{ row: 5, col: 2 }, { row: 7, col: 4 }],
    }, random).position
    expect(publicState(done.state, 0).checkers!.legalMoves).toEqual([])
    expect(mockError(() => applyAction(done, {
      type: 'CHECKERS_MOVE', path: [{ row: 7, col: 4 }, { row: 6, col: 3 }],
    }, random)).status).toBe(409)
  })
})

describe('第七参兼容与旧玩法回归', () => {
  it('省略或传入第七参不影响 GOMOKU/XIANGQI 等既有玩法', () => {
    const gomoku = initialPosition('GOMOKU', 2, 0, 0, 'normal', random)
    expect(gomoku.state.type).toBe('GOMOKU')
    expect(gomoku.state.board).toHaveLength(15)
    expect(gomoku.state.go).toBeUndefined()
    expect(gomoku.state.checkers).toBeUndefined()
    expect(canConfigure(gomoku.state)).toBe(true)
    const xiangqi = initialPosition('XIANGQI', 2, 0, 0, 'normal', random, '')
    expect(xiangqi.state.type).toBe('XIANGQI')
    expect(xiangqi.state.xiangqi!.legalMoves.length).toBeGreaterThan(0)
    expect(mockError(() => initialPosition('CHECKERS', 2, 0, 0, 'normal', random, 'bad')).status).toBe(400)
  })
})
