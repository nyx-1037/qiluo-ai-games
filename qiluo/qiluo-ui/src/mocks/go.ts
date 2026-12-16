import type { BoardPoint, GameAction, GameState } from '../types/game'
import type { Position } from './engine'
import { ensure, integer, object } from './protocol'

/**
 * 本地模拟围棋引擎（simulated · 最小可玩实现）。
 *
 * 对齐真实 GoEngine 的主干口径：9/13/19 路空盘、黑先、落子提子、自杀禁着、简单劫、
 * 两次连续虚着数子终局与认输。未实现 superko、让子、计时与赛事裁判；
 * 所有规则结果只用于界面验证，最终裁决以服务端为准。
 */

export type GoSize = 9 | 13 | 19

/** 列字母跳过 I，与服务端棋谱一致。 */
const GO_COLUMNS = 'ABCDEFGHJKLMNOPQRST'
const KOMI = 6.5
const GO_ACTIONS = ['GO_PLACE', 'GO_PASS', 'GO_RESIGN'] as const
const DIRECTIONS: readonly (readonly [number, number])[] = [[-1, 0], [1, 0], [0, -1], [0, 1]]

/** 变体为空回落九路；其余只接受目录白名单 9/13/19，非法值按契约返回 400。 */
export function normalizeGoSize(variant: string): GoSize {
  if (variant === '') return 9
  ensure(variant === '9' || variant === '13' || variant === '19', '围棋棋盘规格无效')
  return Number(variant) as GoSize
}

/** 落点坐标标签：列字母（跳过 I）加 row+1，例如 (3,3) → D4。 */
export function goCoordinate(point: BoardPoint): string {
  return `${GO_COLUMNS.charAt(point.col)}${point.row + 1}`
}

function inside(size: number, row: number, col: number): boolean {
  return row >= 0 && col >= 0 && row < size && col < size
}

interface GoGroup {
  stones: [number, number][]
  liberties: number
}

/** 洪水填充取连通同色棋块与气数（按坐标去重，避免重复计气）。 */
function groupAt(board: number[][], size: number, row: number, col: number): GoGroup {
  const color = board[row]![col]!
  const stones: [number, number][] = []
  const seen = new Set<number>()
  const libertySeen = new Set<number>()
  let liberties = 0
  const stack: [number, number][] = [[row, col]]
  while (stack.length) {
    const current = stack.pop()!
    const r = current[0]
    const c = current[1]
    const key = r * size + c
    if (seen.has(key)) continue
    seen.add(key)
    stones.push([r, c])
    for (const direction of DIRECTIONS) {
      const nr = r + direction[0]
      const nc = c + direction[1]
      if (!inside(size, nr, nc)) continue
      const value = board[nr]![nc]!
      if (value === 0) {
        const liberty = nr * size + nc
        if (!libertySeen.has(liberty)) {
          libertySeen.add(liberty)
          liberties += 1
        }
      } else if (value === color && !seen.has(nr * size + nc)) {
        stack.push([nr, nc])
      }
    }
  }
  return { stones, liberties }
}

interface GoSimulation {
  board: number[][]
  captured: BoardPoint[]
  liberties: number
}

/** 试落一子：先提掉无气的对方棋块，再判自身无气即自杀禁着；禁着返回 null。 */
function simulate(board: number[][], size: number, row: number, col: number, color: number): GoSimulation | null {
  if (!inside(size, row, col) || board[row]![col] !== 0) return null
  const next = board.map((line) => [...line])
  next[row]![col] = color
  const captured: BoardPoint[] = []
  for (const direction of DIRECTIONS) {
    const nr = row + direction[0]
    const nc = col + direction[1]
    if (!inside(size, nr, nc) || next[nr]![nc] !== 3 - color) continue
    const group = groupAt(next, size, nr, nc)
    if (group.liberties > 0) continue
    for (const stone of group.stones) {
      next[stone[0]]![stone[1]] = 0
      captured.push({ row: stone[0], col: stone[1] })
    }
  }
  const own = groupAt(next, size, row, col)
  if (own.liberties === 0) return null
  return { board: next, captured, liberties: own.liberties }
}

/** 当前颜色的全部合法落点：空点、非劫点且不是自杀禁着。 */
export function goLegalPoints(board: number[][], size: number, color: number, koPoint: BoardPoint | null = null): BoardPoint[] {
  const points: BoardPoint[] = []
  for (let row = 0; row < size; row += 1) {
    for (let col = 0; col < size; col += 1) {
      if (board[row]?.[col] !== 0) continue
      if (koPoint && koPoint.row === row && koPoint.col === col) continue
      if (simulate(board, size, row, col, color) === null) continue
      points.push({ row, col })
    }
  }
  return points
}

export function initialGo(size: GoSize, turn: number, _human: number): Position {
  ensure(integer(turn, 0, 1), '围棋先手席位无效')
  // _human 仅用于与其它引擎工厂签名对齐：空盘初局不包含任何个人视角信息。
  const board = Array.from({ length: size }, () => Array<number>(size).fill(0))
  const state: GameState = {
    type: 'GO', ruleVersion: '', turn, phase: 'PLAY', winner: -1, finished: false, board,
    go: {
      size, legalPoints: [], captures: [0, 0], koPoint: null, passes: 0, moveNumber: 0,
      lastMove: null, endReason: '', notation: '',
    },
  }
  state.go!.legalPoints = goLegalPoints(board, size, turn + 1, null)
  return { state, bidCount: 0, bidLeader: -1, firstBidder: turn }
}

/** 终局数子：子数加只被单色包围的空点，白方另加贴目；forcedWinner ≥ 0 用于认输强制胜负。 */
function scorePosition(state: GameState, reason: string, forcedWinner: number) {
  const details = state.go!
  const board = state.board!
  const size = details.size
  const territory = Array.from({ length: size }, () => Array<number>(size).fill(0))
  let black = 0
  let white = 0
  for (const line of board) {
    for (const cell of line) {
      if (cell === 1) black += 1
      else if (cell === 2) white += 1
    }
  }
  const visited = Array.from({ length: size }, () => Array<boolean>(size).fill(false))
  for (let row = 0; row < size; row += 1) {
    for (let col = 0; col < size; col += 1) {
      if (board[row]![col] !== 0 || visited[row]![col]) continue
      const region: [number, number][] = []
      const borders = new Set<number>()
      const stack: [number, number][] = [[row, col]]
      visited[row]![col] = true
      while (stack.length) {
        const current = stack.pop()!
        const r = current[0]
        const c = current[1]
        region.push([r, c])
        for (const direction of DIRECTIONS) {
          const nr = r + direction[0]
          const nc = c + direction[1]
          if (!inside(size, nr, nc)) continue
          const value = board[nr]![nc]!
          if (value === 0) {
            if (!visited[nr]![nc]) {
              visited[nr]![nc] = true
              stack.push([nr, nc])
            }
          } else borders.add(value)
        }
      }
      if (borders.size === 1) {
        const owner = [...borders][0]!
        for (const cell of region) territory[cell[0]]![cell[1]] = owner
        if (owner === 1) black += region.length
        else white += region.length
      }
    }
  }
  const blackScore = black
  const whiteScore = white + KOMI
  const winner = forcedWinner >= 0 ? forcedWinner : blackScore > whiteScore ? 0 : 1
  const margin = Math.abs(blackScore - whiteScore)
  details.territory = territory
  details.score = {
    black, white: whiteScore, komi: KOMI,
    result: `${winner === 0 ? '黑棋' : '白棋'}胜 ${margin.toFixed(1)} 目${reason === 'RESIGN' ? '（认输）' : ''}`,
  }
  details.endReason = reason
  details.legalPoints = []
  state.finished = true
  state.winner = winner
  state.phase = 'FINISHED'
}

/** 白名单投影：合法落点只对当前回合且未终局的本人可见，其余字段均为公开快照。 */
export function publicGo(state: GameState, human: number): GameState {
  const view = structuredClone(state)
  if (view.go && (view.finished || view.turn !== human)) view.go.legalPoints = []
  return view
}

/** 对输入只读：先深复制再校验与落子，失败不会污染原局面。 */
export function applyGo(state: GameState, input: unknown): { state: GameState; action: GameAction; text: string } {
  const data = object(input)
  ensure(!state.finished, '对局已结束', 409)
  ensure(state.go && state.board, '围棋局面数据缺失')
  ensure(typeof data.type === 'string' && GO_ACTIONS.includes(data.type as (typeof GO_ACTIONS)[number]), '未知围棋动作')
  const seat = state.turn
  const details = state.go!
  const size = details.size
  if (data.type === 'GO_RESIGN') {
    ensure(Object.keys(data).length === 1, '认输动作不能携带额外字段')
    const next = structuredClone(state)
    next.go!.notation = '认输'
    scorePosition(next, 'RESIGN', 1 - seat)
    return { state: next, action: { type: 'GO_RESIGN' }, text: 'simulated · 认输' }
  }
  if (data.type === 'GO_PASS') {
    ensure(Object.keys(data).length === 1, '虚着动作不能携带额外字段')
    const next = structuredClone(state)
    const info = next.go!
    info.passes += 1
    info.koPoint = null
    info.notation = '虚着'
    next.turn = 1 - seat
    if (info.passes >= 2) scorePosition(next, 'TWO_PASSES', -1)
    else info.legalPoints = goLegalPoints(next.board!, size, next.turn + 1, null)
    return { state: next, action: { type: 'GO_PASS' }, text: 'simulated · 虚着' }
  }
  const keys = Object.keys(data)
  ensure(keys.length === 3 && ['type', 'row', 'col'].every((key) => Object.hasOwn(data, key)), '围棋动作字段无效')
  const row = data.row
  const col = data.col
  ensure(integer(row, 0, size - 1), '落点必须在棋盘范围内')
  ensure(integer(col, 0, size - 1), '落点必须在棋盘范围内')
  const board = state.board!
  ensure(board[row]![col] === 0, '该落点已有棋子')
  const ko = details.koPoint
  ensure(!(ko && ko.row === row && ko.col === col), '该点正在打劫，不能立即回提')
  const simulation = simulate(board, size, row, col, seat + 1)
  ensure(simulation, '该点是自杀禁着')
  const next = structuredClone(state)
  const info = next.go!
  next.board = simulation.board
  const captured = simulation.captured.length
  info.captures = [
    (info.captures[0] ?? 0) + (seat === 0 ? captured : 0),
    (info.captures[1] ?? 0) + (seat === 1 ? captured : 0),
  ]
  // 简单劫：恰好提掉一子且己方落子后只剩一气时，记住被提点作为对方禁着。
  info.koPoint = captured === 1 && simulation.liberties === 1 ? { ...simulation.captured[0]! } : null
  info.lastMove = { row, col }
  info.moveNumber += 1
  info.passes = 0
  info.notation = goCoordinate({ row, col })
  next.turn = 1 - seat
  info.legalPoints = goLegalPoints(next.board, size, next.turn + 1, info.koPoint)
  const coordinate = goCoordinate({ row, col })
  return { state: next, action: { type: 'GO_PLACE', row, col }, text: `simulated · 落子 ${coordinate}` }
}

/** 本地策略：按提子、气数、邻子与中心偏好的启发式取分最高合法点；无合法点则虚着，不主动认输。 */
export function chooseGo(state: GameState): GameAction {
  ensure(state.go && state.board, '围棋局面数据缺失')
  ensure(!state.finished, '对局已结束', 409)
  const seat = state.turn
  const details = state.go!
  const size = details.size
  const board = state.board!
  const points = goLegalPoints(board, size, seat + 1, details.koPoint)
  if (!points.length) return { type: 'GO_PASS' }
  let best: BoardPoint = points[0]!
  let bestScore = -Infinity
  const center = (size - 1) / 2
  for (const point of points) {
    const simulation = simulate(board, size, point.row, point.col, seat + 1)
    if (!simulation) continue
    let score = simulation.captured.length * 40 + simulation.liberties * 2
    for (const direction of DIRECTIONS) {
      const nr = point.row + direction[0]
      const nc = point.col + direction[1]
      if (!inside(size, nr, nc)) continue
      const value = board[nr]![nc]!
      if (value === seat + 1) score += 3
      else if (value !== 0) score += 1
    }
    const last = details.lastMove
    if (last && Math.abs(last.row - point.row) <= 2 && Math.abs(last.col - point.col) <= 2) score += 2
    score += Math.max(0, 3 - (Math.abs(center - point.row) + Math.abs(center - point.col)) / 6)
    if (score > bestScore) {
      best = point
      bestScore = score
    }
  }
  return { type: 'GO_PLACE', row: best.row, col: best.col }
}
