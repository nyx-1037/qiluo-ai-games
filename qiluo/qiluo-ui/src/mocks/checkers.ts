import type { BoardPoint, CheckersVariant, GameAction, GameState } from '../types/game'
import type { Position } from './engine'
import { ensure, integer, object } from './protocol'

/**
 * 本地模拟跳棋引擎（simulated · 最小可玩实现）。
 *
 * - CN：17×17 六角星盘（121 个有效洞位），相邻走一步或连续跳跃，全部 10 子进入对面阵地获胜。
 * - INTL：8×8 深色格，强制吃子、连吃走到尽头并升王，吃光对方或无子可走获胜。
 * 规则以服务端 CheckersEngine 为准；本模块只保证界面可验证地走子、终局与回放，不替代权威裁决。
 */

const CN_SIZE = 17
const CN_CENTER = 8
const CN_GOAL = 10
const CN_DRAW_PLIES = 400
/** 中国跳棋六角方向的 (dr, dc) 步长，与真实后端 CN_STEPS 一致。 */
const CN_STEPS: readonly (readonly [number, number])[] = [[0, 1], [-1, 1], [-1, 0], [0, -1], [1, -1], [1, 0]]
const INTL_SIZE = 8
const INTL_DRAW_PLIES = 80
const INTL_DIAGONALS: readonly (readonly [number, number])[] = [[-1, -1], [-1, 1], [1, -1], [1, 1]]
const INTL_DOWN: readonly (readonly [number, number])[] = [[1, -1], [1, 1]]
const INTL_UP: readonly (readonly [number, number])[] = [[-1, -1], [-1, 1]]

interface CnGeometry {
  valid: boolean[][]
  startA: BoardPoint[]
  startB: BoardPoint[]
  /** 各洞位到 startB / startA 的最短相邻步数，供 AI 启发式使用。 */
  goalB: number[][]
  goalA: number[][]
}

function cnValid(valid: boolean[][], row: number, col: number): boolean {
  return row >= 0 && row < CN_SIZE && col >= 0 && col < CN_SIZE && valid[row]![col] === true
}

/** 生成星盘洞位、双方起始三角与目标距离表；与真实后端静态初始化逐点一致。 */
function buildCnGeometry(): CnGeometry {
  const valid = Array.from({ length: CN_SIZE }, () => Array<boolean>(CN_SIZE).fill(false))
  const hole = (q: number, r: number) => {
    const row = r + CN_CENTER
    const col = q + CN_CENTER
    if (row < 0 || row >= CN_SIZE || col < 0 || col >= CN_SIZE) return
    valid[row]![col] = true
  }
  for (let q = -4; q <= 4; q += 1) {
    for (let r = -4; r <= 4; r += 1) {
      if (Math.abs(q + r) <= 4) hole(q, r)
    }
  }
  const arm: [number, number][] = []
  for (let q = 5; q <= 8; q += 1) {
    for (let r = -4; r <= 4 - q; r += 1) arm.push([q, r])
  }
  let current = arm
  for (let index = 0; index < 6; index += 1) {
    for (const point of current) hole(point[0], point[1])
    current = current.map((point) => [-point[1], point[0] + point[1]])
  }
  const startA = arm.map((point) => ({ row: point[1] + CN_CENTER, col: point[0] + CN_CENTER }))
  const startB = startA.map((point) => ({ row: CN_SIZE - 1 - point.row, col: CN_SIZE - 1 - point.col }))
  const distances = (goals: BoardPoint[]) => {
    const table = Array.from({ length: CN_SIZE }, () => Array<number>(CN_SIZE).fill(Number.MAX_SAFE_INTEGER))
    const queue: BoardPoint[] = []
    for (const goal of goals) {
      table[goal.row]![goal.col] = 0
      queue.push(goal)
    }
    for (let index = 0; index < queue.length; index += 1) {
      const point = queue[index]!
      const currentDistance = table[point.row]![point.col]!
      for (const step of CN_STEPS) {
        const row = point.row + step[0]
        const col = point.col + step[1]
        if (!cnValid(valid, row, col) || table[row]![col]! <= currentDistance + 1) continue
        table[row]![col] = currentDistance + 1
        queue.push({ row, col })
      }
    }
    return table
  }
  return { valid, startA, startB, goalB: distances(startB), goalA: distances(startA) }
}

const CN = buildCnGeometry()

const clonePoint = (point: BoardPoint): BoardPoint => ({ row: point.row, col: point.col })
const pathKey = (path: BoardPoint[]) => path.map((point) => `${point.row},${point.col}`).join('|')
const pointLabel = (point: BoardPoint) => `${String.fromCharCode(65 + point.col)}${point.row + 1}`
const pathLabel = (path: BoardPoint[]) => path.map(pointLabel).join('→')

/** 变体为空回落中国跳棋；其余只接受 CN/INTL，非法值按契约返回 400。 */
export function normalizeCheckersVariant(variant: string): CheckersVariant {
  if (variant === '' || variant === 'CN') return 'CN'
  ensure(variant === 'INTL', '跳棋变体无效')
  return 'INTL'
}

/* ---------- 中国跳棋（CN） ---------- */

function cnPaths(board: number[][], seat: number): BoardPoint[][] {
  const paths: BoardPoint[][] = []
  const seen = new Set<string>()
  const add = (path: BoardPoint[]) => {
    const key = pathKey(path)
    if (seen.has(key)) return
    seen.add(key)
    paths.push(path)
  }
  const color = seat + 1
  for (let row = 0; row < CN_SIZE; row += 1) {
    for (let col = 0; col < CN_SIZE; col += 1) {
      if (board[row]![col] !== color) continue
      const start = { row, col }
      for (const step of CN_STEPS) {
        const nextRow = row + step[0]
        const nextCol = col + step[1]
        if (cnValid(CN.valid, nextRow, nextCol) && board[nextRow]![nextCol] === 0) {
          add([start, { row: nextRow, col: nextCol }])
        }
      }
      cnJump(board, add, [start], new Set<number>([row * CN_SIZE + col]))
    }
  }
  return paths
}

/** 连续跳跃 DFS：每跳越过一枚任意颜色的棋子落到其后空位，路径不得重复经过同一洞。 */
function cnJump(board: number[][], add: (path: BoardPoint[]) => void, path: BoardPoint[], visited: Set<number>) {
  const last = path[path.length - 1]!
  for (const step of CN_STEPS) {
    const midRow = last.row + step[0]
    const midCol = last.col + step[1]
    const landRow = last.row + step[0] * 2
    const landCol = last.col + step[1] * 2
    if (!cnValid(CN.valid, midRow, midCol) || board[midRow]![midCol] === 0) continue
    if (!cnValid(CN.valid, landRow, landCol) || board[landRow]![landCol] !== 0) continue
    const landKey = landRow * CN_SIZE + landCol
    if (visited.has(landKey)) continue
    const next = [...path, { row: landRow, col: landCol }]
    add(next)
    const nextVisited = new Set(visited)
    nextVisited.add(landKey)
    cnJump(board, add, next, nextVisited)
  }
}

function cnCount(board: number[][], zone: BoardPoint[], color: number): number {
  let total = 0
  for (const point of zone) if (board[point.row]?.[point.col] === color) total += 1
  return total
}

function cnNotation(path: BoardPoint[]): string {
  const label = pathLabel(path)
  return path.length > 2 ? `${label}（连跳 ${path.length - 1} 步）` : label
}

function applyCn(next: GameState, seat: number, path: BoardPoint[]) {
  const board = next.board!
  const key = pathKey(path)
  ensure(cnPaths(board, seat).some((candidate) => pathKey(candidate) === key), '该跳棋走法不合法')
  const start = path[0]!
  const end = path[path.length - 1]!
  board[start.row]![start.col] = 0
  board[end.row]![end.col] = seat + 1
  const details = next.checkers!
  details.lastMove = { path: path.map(clonePoint), captures: [], promoted: false }
  details.ply += 1
  details.notation = cnNotation(path)
  details.mustCapture = false
  details.quietPlies = (details.quietPlies ?? 0) + 1
  const progress = [cnCount(board, CN.startB, 1), cnCount(board, CN.startA, 2)]
  details.progress = progress
  details.kings = [0, 0]
  details.captured = [0, 0]
  next.turn = 1 - seat
  if (progress[0]! >= CN_GOAL) finishCheckers(next, 0, 'GOAL')
  else if (progress[1]! >= CN_GOAL) finishCheckers(next, 1, 'GOAL')
  else if ((details.quietPlies ?? 0) >= CN_DRAW_PLIES) finishCheckers(next, -1, 'DRAW')
  else if (!cnPaths(board, 1 - seat).length) finishCheckers(next, seat, 'NO_MOVES')
  if (!next.finished) details.legalMoves = moveActions(cnPaths(board, next.turn))
}

/* ---------- 国际跳棋（INTL） ---------- */

const intlColor = (piece: number) => (piece > 2 ? piece - 2 : piece)
const intlKing = (piece: number) => piece > 2
const intlOwn = (piece: number, seat: number) => piece !== 0 && intlColor(piece) === seat + 1
const intlOpponent = (piece: number, seat: number) => piece !== 0 && intlColor(piece) !== seat + 1
const intlInside = (row: number, col: number) => row >= 0 && row < INTL_SIZE && col >= 0 && col < INTL_SIZE
const intlPromotionRow = (seat: number) => (seat === 0 ? INTL_SIZE - 1 : 0)
const intlDirs = (seat: number, king: boolean): readonly (readonly [number, number])[] =>
  (king ? INTL_DIAGONALS : seat === 0 ? INTL_DOWN : INTL_UP)

function intlCount(board: number[][], seat: number): number {
  let total = 0
  for (const line of board) for (const piece of line) if (intlOwn(piece, seat)) total += 1
  return total
}

function intlKings(board: number[][], seat: number): number {
  let total = 0
  for (const line of board) for (const piece of line) if (intlOwn(piece, seat) && intlKing(piece)) total += 1
  return total
}

/** 吃子路径的每一段跨两格斜线，中点即被吃棋子所在格。 */
function intlCapturePoints(path: BoardPoint[]): BoardPoint[] {
  const points: BoardPoint[] = []
  for (let index = 1; index < path.length; index += 1) {
    const from = path[index - 1]!
    const to = path[index]!
    if (Math.abs(to.row - from.row) === 2) {
      points.push({ row: (from.row + to.row) / 2, col: (from.col + to.col) / 2 })
    }
  }
  return points
}

function intlCapturePaths(board: number[][], seat: number, row: number, col: number): BoardPoint[][] {
  const results: BoardPoint[][] = []
  intlCaptureDfs(board, seat, intlKing(board[row]![col]!), row, col,
    [{ row, col }], new Set<number>(), new Set<number>([row * INTL_SIZE + col]), results)
  return results
}

/** 连吃 DFS：只输出吃到不能再吃的完整路径；普通兵到末行升王后立即结束本回合。 */
function intlCaptureDfs(board: number[][], seat: number, king: boolean, row: number, col: number,
  path: BoardPoint[], captured: Set<number>, visited: Set<number>, results: BoardPoint[][]) {
  let extended = false
  for (const direction of intlDirs(seat, king)) {
    const midRow = row + direction[0]
    const midCol = col + direction[1]
    const landRow = row + direction[0] * 2
    const landCol = col + direction[1] * 2
    if (!intlInside(midRow, midCol) || !intlInside(landRow, landCol)) continue
    const midKey = midRow * INTL_SIZE + midCol
    if (!intlOpponent(board[midRow]![midCol]!, seat) || captured.has(midKey)) continue
    const landKey = landRow * INTL_SIZE + landCol
    if (board[landRow]![landCol] !== 0 || visited.has(landKey)) continue
    const promoted = !king && landRow === intlPromotionRow(seat)
    const nextPath = [...path, { row: landRow, col: landCol }]
    const nextCaptured = new Set(captured)
    nextCaptured.add(midKey)
    const nextVisited = new Set(visited)
    nextVisited.add(landKey)
    extended = true
    if (promoted) {
      // 升王立即结束本回合，不再继续连吃（与真实后端一致）。
      results.push(nextPath)
      continue
    }
    intlCaptureDfs(board, seat, king, landRow, landCol, nextPath, nextCaptured, nextVisited, results)
  }
  if (!extended && path.length > 1) results.push(path)
}

/** 存在吃子路径时只返回吃子路径（强制吃子），否则返回全部斜走一步。 */
function intlPaths(board: number[][], seat: number): BoardPoint[][] {
  const captures: BoardPoint[][] = []
  const seen = new Set<string>()
  for (let row = 0; row < INTL_SIZE; row += 1) {
    for (let col = 0; col < INTL_SIZE; col += 1) {
      const piece = board[row]![col]!
      if (!intlOwn(piece, seat)) continue
      for (const path of intlCapturePaths(board, seat, row, col)) {
        const key = pathKey(path)
        if (seen.has(key)) continue
        seen.add(key)
        captures.push(path)
      }
    }
  }
  if (captures.length) return captures
  const moves: BoardPoint[][] = []
  for (let row = 0; row < INTL_SIZE; row += 1) {
    for (let col = 0; col < INTL_SIZE; col += 1) {
      const piece = board[row]![col]!
      if (!intlOwn(piece, seat)) continue
      for (const direction of intlDirs(seat, intlKing(piece))) {
        const nextRow = row + direction[0]
        const nextCol = col + direction[1]
        if (intlInside(nextRow, nextCol) && board[nextRow]![nextCol] === 0) {
          moves.push([{ row, col }, { row: nextRow, col: nextCol }])
        }
      }
    }
  }
  return moves
}

function intlMustCapture(board: number[][], seat: number): boolean {
  return intlPaths(board, seat).some((path) => intlCapturePoints(path).length > 0)
}

function intlApply(board: number[][], seat: number, path: BoardPoint[]): { board: number[][]; promoted: boolean } {
  const next = board.map((line) => [...line])
  const start = path[0]!
  const end = path[path.length - 1]!
  const piece = next[start.row]![start.col]!
  next[start.row]![start.col] = 0
  for (const point of intlCapturePoints(path)) next[point.row]![point.col] = 0
  const promoted = !intlKing(piece) && end.row === intlPromotionRow(seat)
  next[end.row]![end.col] = promoted ? seat + 3 : piece
  return { board: next, promoted }
}

function intlNotation(path: BoardPoint[], captures: number, promoted: boolean): string {
  let label = pathLabel(path)
  if (captures > 0) label += `（吃 ${captures} 子）`
  return promoted ? `${label}（升王）` : label
}

function applyIntl(next: GameState, seat: number, path: BoardPoint[]) {
  const board = next.board!
  const key = pathKey(path)
  ensure(intlPaths(board, seat).some((candidate) => pathKey(candidate) === key), '该跳棋走法不合法，或未完成强制连吃')
  const captures = intlCapturePoints(path)
  const applied = intlApply(board, seat, path)
  next.board = applied.board
  const details = next.checkers!
  const captured = details.captured ?? [0, 0]
  details.captured = [
    (captured[0] ?? 0) + (seat === 0 ? captures.length : 0),
    (captured[1] ?? 0) + (seat === 1 ? captures.length : 0),
  ]
  details.lastMove = { path: path.map(clonePoint), captures: captures.map(clonePoint), promoted: applied.promoted }
  details.quietPlies = captures.length === 0 && !applied.promoted ? (details.quietPlies ?? 0) + 1 : 0
  details.ply += 1
  details.kings = [intlKings(applied.board, 0), intlKings(applied.board, 1)]
  details.progress = [0, 0]
  details.notation = intlNotation(path, captures.length, applied.promoted)
  details.mustCapture = false
  next.turn = 1 - seat
  const mover = 1 - seat
  if (intlCount(applied.board, mover) === 0) finishCheckers(next, seat, 'NO_PIECES')
  else if (!intlPaths(applied.board, mover).length) finishCheckers(next, seat, 'NO_MOVES')
  else if ((details.quietPlies ?? 0) >= INTL_DRAW_PLIES) finishCheckers(next, -1, 'DRAW')
  else {
    details.mustCapture = intlMustCapture(applied.board, mover)
    details.legalMoves = moveActions(intlPaths(applied.board, mover))
  }
}

/* ---------- 公共装配 ---------- */

function moveActions(paths: BoardPoint[][]): GameAction[] {
  return paths.map((path) => ({ type: 'CHECKERS_MOVE' as const, path: path.map(clonePoint) }))
}

function finishCheckers(state: GameState, winner: number, reason: string) {
  state.finished = true
  state.winner = winner
  state.phase = 'FINISHED'
  const details = state.checkers!
  details.endReason = reason
  details.legalMoves = []
  details.mustCapture = false
}

export function initialCheckers(variant: CheckersVariant, turn: number, _human: number): Position {
  ensure(integer(turn, 0, 1), '跳棋先手席位无效')
  // _human 仅用于与其它引擎工厂签名对齐：初局不包含任何个人视角信息。
  if (variant === 'CN') {
    const board = Array.from({ length: CN_SIZE }, () => Array<number>(CN_SIZE).fill(-1))
    for (let row = 0; row < CN_SIZE; row += 1) {
      for (let col = 0; col < CN_SIZE; col += 1) if (CN.valid[row]![col]) board[row]![col] = 0
    }
    for (const point of CN.startA) board[point.row]![point.col] = 1
    for (const point of CN.startB) board[point.row]![point.col] = 2
    const state: GameState = {
      type: 'CHECKERS', ruleVersion: '', turn, phase: 'PLAY', winner: -1, finished: false, board,
      checkers: {
        variant: 'CN', size: CN_SIZE, mustCapture: false, legalMoves: [], lastMove: null,
        captured: [0, 0], progress: [0, 0], kings: [0, 0], quietPlies: 0, ply: 0,
        endReason: '', notation: '',
        zones: { startA: CN.startA.map(clonePoint), startB: CN.startB.map(clonePoint) },
      },
    }
    state.checkers!.legalMoves = moveActions(cnPaths(board, turn))
    return { state, bidCount: 0, bidLeader: -1, firstBidder: turn }
  }
  const board = Array.from({ length: INTL_SIZE }, () => Array<number>(INTL_SIZE).fill(0))
  for (let row = 0; row < 3; row += 1) {
    for (let col = 0; col < INTL_SIZE; col += 1) if ((row + col) % 2 === 1) board[row]![col] = 1
  }
  for (let row = 5; row < INTL_SIZE; row += 1) {
    for (let col = 0; col < INTL_SIZE; col += 1) if ((row + col) % 2 === 1) board[row]![col] = 2
  }
  const state: GameState = {
    type: 'CHECKERS', ruleVersion: '', turn, phase: 'PLAY', winner: -1, finished: false, board,
    checkers: {
      variant: 'INTL', size: INTL_SIZE, mustCapture: false, legalMoves: [], lastMove: null,
      captured: [0, 0], progress: [0, 0], kings: [0, 0], quietPlies: 0, ply: 0,
      endReason: '', notation: '',
    },
  }
  const paths = intlPaths(board, turn)
  state.checkers!.mustCapture = paths.some((path) => intlCapturePoints(path).length > 0)
  state.checkers!.legalMoves = moveActions(paths)
  return { state, bidCount: 0, bidLeader: -1, firstBidder: turn }
}

/** 按当前棋盘与回合重算合法走法（供构造自定义模拟局面后同步候选）。 */
export function checkersLegalMoves(state: GameState): GameAction[] {
  ensure(state.checkers && state.board, '跳棋局面数据缺失')
  if (state.finished) return []
  const details = state.checkers
  const paths = details.variant === 'INTL' ? intlPaths(state.board, state.turn) : cnPaths(state.board, state.turn)
  return moveActions(paths)
}

/** 白名单投影：合法走法只对当前回合且未终局的本人可见，其余字段均为公开快照。 */
export function publicCheckers(state: GameState, human: number): GameState {
  const view = structuredClone(state)
  if (view.checkers && (view.finished || view.turn !== human)) view.checkers.legalMoves = []
  return view
}

function parseCheckersPath(value: unknown, size: number): BoardPoint[] {
  ensure(Array.isArray(value), '跳棋路径格式无效')
  const items: unknown[] = value
  ensure(items.length >= 2 && items.length <= size * size, '跳棋路径至少包含起点与终点')
  const path: BoardPoint[] = []
  for (const item of items) {
    ensure(item !== null && typeof item === 'object' && !Array.isArray(item), '跳棋路径字段无效')
    const point = item as Record<string, unknown>
    ensure(Object.keys(point).every((key) => key === 'row' || key === 'col')
      && Object.hasOwn(point, 'row') && Object.hasOwn(point, 'col'), '跳棋路径字段无效')
    const row = point.row
    const col = point.col
    ensure(integer(row, 0, size - 1), '跳棋路径坐标无效')
    ensure(integer(col, 0, size - 1), '跳棋路径坐标无效')
    path.push({ row, col })
  }
  return path
}

/** 对输入只读：校验路径必须与当前局面某条合法走法逐点一致，非法输入不污染原局面。 */
export function applyCheckers(state: GameState, input: unknown): { state: GameState; action: GameAction; text: string } {
  const data = object(input)
  ensure(!state.finished, '对局已结束', 409)
  ensure(state.checkers && state.board, '跳棋局面数据缺失')
  ensure(typeof data.type === 'string' && data.type === 'CHECKERS_MOVE', '未知跳棋动作')
  const keys = Object.keys(data)
  ensure(keys.length === 2 && Object.hasOwn(data, 'type') && Object.hasOwn(data, 'path'), '跳棋动作字段无效')
  const details = state.checkers
  const path = parseCheckersPath(data.path, details.size)
  const next = structuredClone(state)
  if (details.variant === 'INTL') applyIntl(next, state.turn, path)
  else applyCn(next, state.turn, path)
  const action: GameAction = { type: 'CHECKERS_MOVE', path: path.map(clonePoint) }
  return { state: next, action, text: `simulated · 移动 ${next.checkers!.notation}` }
}

/** 本地策略：INTL 优先最长吃子与升王；CN 优先让弹珠更靠近目标三角；保证合法且不修改局面。 */
export function chooseCheckers(state: GameState): GameAction {
  ensure(state.checkers && state.board, '跳棋局面数据缺失')
  ensure(!state.finished, '对局已结束', 409)
  const details = state.checkers
  const board = state.board
  const seat = state.turn
  const paths = details.variant === 'INTL' ? intlPaths(board, seat) : cnPaths(board, seat)
  ensure(paths.length > 0, '当前没有合法走法', 409)
  let best = paths[0]!
  let bestScore = -Infinity
  let bestKey = ''
  for (const path of paths) {
    const from = path[0]!
    const to = path[path.length - 1]!
    let score: number
    if (details.variant === 'INTL') {
      const piece = board[from.row]![from.col]!
      const jumps = intlCapturePoints(path).length
      const promoted = !intlKing(piece) && to.row === intlPromotionRow(seat)
      score = jumps * 100 + (promoted ? 50 : 0) + path.length
    } else {
      const goal = seat === 0 ? CN.goalB : CN.goalA
      const distance = (goal[from.row]?.[from.col] ?? 999) - (goal[to.row]?.[to.col] ?? 999)
      score = distance + (path.length - 1) * 0.5
    }
    const key = pathKey(path)
    if (score > bestScore || (score === bestScore && key < bestKey)) {
      best = path
      bestScore = score
      bestKey = key
    }
  }
  return { type: 'CHECKERS_MOVE', path: best.map(clonePoint) }
}
