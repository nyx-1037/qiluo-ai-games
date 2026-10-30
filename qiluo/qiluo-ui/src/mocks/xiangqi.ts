import type { GameAction, GameState, XiangqiMove } from '../types/game'
import { ensure, integer, object } from './protocol'

const pieceNames = ['空', '帅', '仕', '相', '马', '车', '炮', '兵']
const blackNames = ['空', '将', '士', '象', '马', '车', '炮', '卒']
const chinese = ['一', '二', '三', '四', '五', '六', '七', '八', '九']
const value = [0, 10000, 120, 120, 300, 600, 320, 80]
const own = (piece: number, seat: number) => piece !== 0 && (piece > 0 ? 0 : 1) === seat
const palace = (row: number, col: number, seat: number) => col >= 3 && col <= 5 && (seat === 0 ? row >= 7 && row <= 9 : row >= 0 && row <= 2)

function attacks(board: number[][], fromRow: number, fromCol: number, toRow: number, toCol: number): boolean {
  const piece = board[fromRow]![fromCol]!
  if (!piece || (fromRow === toRow && fromCol === toCol)) return false
  const dr = toRow - fromRow, dc = toCol - fromCol
  const ar = Math.abs(dr), ac = Math.abs(dc), seat = piece > 0 ? 0 : 1
  let blockers = 0
  if (dr === 0 || dc === 0) {
    const sr = Math.sign(dr), sc = Math.sign(dc)
    for (let row = fromRow + sr, col = fromCol + sc; row !== toRow || col !== toCol; row += sr, col += sc) if (board[row]![col]) blockers++
  }
  switch (Math.abs(piece)) {
    case 1: return (ar + ac === 1 && palace(toRow, toCol, seat)) || (dc === 0 && blockers === 0 && Math.abs(board[toRow]![toCol]!) === 1)
    case 2: return ar === 1 && ac === 1 && palace(toRow, toCol, seat)
    case 3: return ar === 2 && ac === 2 && (seat === 0 ? toRow >= 5 : toRow <= 4) && !board[fromRow + dr / 2]![fromCol + dc / 2]
    case 4: return (ar === 2 && ac === 1 && !board[fromRow + Math.sign(dr)]![fromCol]) || (ar === 1 && ac === 2 && !board[fromRow]![fromCol + Math.sign(dc)])
    case 5: return (dr === 0 || dc === 0) && blockers === 0
    case 6: return (dr === 0 || dc === 0) && blockers === (board[toRow]![toCol] ? 1 : 0)
    case 7: return dc === 0 && dr === (seat === 0 ? -1 : 1) || dr === 0 && ac === 1 && (seat === 0 ? fromRow <= 4 : fromRow >= 5)
    default: return false
  }
}

export function xiangqiCheck(board: number[][], seat: number): boolean {
  let king: [number, number] | undefined
  for (let row = 0; row < 10; row++) for (let col = 0; col < 9; col++) if (board[row]![col] === (seat === 0 ? 1 : -1)) king = [row, col]
  if (!king) return true
  for (let row = 0; row < 10; row++) for (let col = 0; col < 9; col++) if (own(board[row]![col]!, 1 - seat) && attacks(board, row, col, king[0], king[1])) return true
  return false
}

export function xiangqiMoves(board: number[][], seat: number): GameAction[] {
  const moves: GameAction[] = []
  for (let fromRow = 0; fromRow < 10; fromRow++) for (let fromCol = 0; fromCol < 9; fromCol++) {
    const piece = board[fromRow]![fromCol]!
    if (!own(piece, seat)) continue
    for (let toRow = 0; toRow < 10; toRow++) for (let toCol = 0; toCol < 9; toCol++) {
      const target = board[toRow]![toCol]!
      if (own(target, seat) || Math.abs(target) === 1 || !attacks(board, fromRow, fromCol, toRow, toCol)) continue
      board[fromRow]![fromCol] = 0
      board[toRow]![toCol] = piece
      const legal = !xiangqiCheck(board, seat)
      board[fromRow]![fromCol] = piece
      board[toRow]![toCol] = target
      if (legal) moves.push({ type: 'XIANGQI_MOVE', fromRow, fromCol, toRow, toCol })
    }
  }
  return moves
}

function update(state: GameState) {
  const details = state.xiangqi!
  details.check = xiangqiCheck(state.board!, state.turn)
  details.checkedSeat = details.check ? state.turn : -1
  details.legalMoves = state.finished ? [] : xiangqiMoves(state.board!, state.turn)
  if (!state.finished && !details.legalMoves.length) {
    state.finished = true
    state.winner = 1 - state.turn
    state.phase = 'FINISHED'
    details.endReason = details.check ? '将死' : '困毙'
  }
}

export function initialXiangqi(): GameState {
  const board = Array.from({ length: 10 }, () => Array<number>(9).fill(0))
  const back = [5, 4, 3, 2, 1, 2, 3, 4, 5]
  board[0] = back.map(piece => -piece)
  board[9] = [...back]
  for (const col of [1, 7]) { board[2]![col] = -6; board[7]![col] = 6 }
  for (const col of [0, 2, 4, 6, 8]) { board[3]![col] = -7; board[6]![col] = 7 }
  const state: GameState = { type: 'XIANGQI', turn: 0, phase: 'PLAY', winner: -1, finished: false, board,
    xiangqi: { check: false, checkedSeat: -1, ply: 0, quietPly: 0, legalMoves: [], captured: [], lastMove: null, notation: '', endReason: '' } }
  update(state)
  return state
}

export function publicXiangqi(state: GameState, seat: number): GameState {
  const view = structuredClone(state)
  if (view.turn !== seat || view.finished) view.xiangqi!.legalMoves = []
  return view
}

export function applyXiangqi(state: GameState, input: unknown): { state: GameState; action: GameAction; text: string } {
  const data = object(input)
  ensure(!state.finished, '对局已结束', 409)
  if (data.type === 'XIANGQI_RESIGN') {
    ensure(Object.keys(data).length === 1, '认输动作不能携带额外字段')
    const next = structuredClone(state)
    Object.assign(next, { finished: true, winner: 1 - state.turn, phase: 'FINISHED' })
    next.xiangqi!.endReason = '认输'
    next.xiangqi!.legalMoves = []
    return { state: next, action: { type: 'XIANGQI_RESIGN' }, text: 'simulated · 认输' }
  }
  ensure(data.type === 'XIANGQI_MOVE' && Object.keys(data).length === 5 && ['type', 'fromRow', 'fromCol', 'toRow', 'toCol'].every(key => Object.hasOwn(data, key)), '象棋动作字段无效')
  ensure(integer(data.fromRow, 0, 9) && integer(data.toRow, 0, 9) && integer(data.fromCol, 0, 8) && integer(data.toCol, 0, 8), '落点必须在九路十横线内')
  const move: XiangqiMove = { fromRow: data.fromRow, fromCol: data.fromCol, toRow: data.toRow, toCol: data.toCol }
  const legal = xiangqiMoves(state.board!, state.turn).some(candidate => candidate.fromRow === move.fromRow && candidate.fromCol === move.fromCol && candidate.toRow === move.toRow && candidate.toCol === move.toCol)
  ensure(legal, '该走法不合法或会自陷将军')
  const next = structuredClone(state), board = next.board!, details = next.xiangqi!
  const piece = board[move.fromRow]![move.fromCol]!, captured = board[move.toRow]![move.toCol]!, red = piece > 0
  const file = (col: number) => red ? chinese[8 - col] : String(col + 1)
  const forward = red ? move.toRow < move.fromRow : move.toRow > move.fromRow
  const direction = move.toRow === move.fromRow ? '平' : forward ? '进' : '退'
  const distance = Math.abs(move.toRow - move.fromRow)
  const target = direction === '平' || [2, 3, 4].includes(Math.abs(piece)) ? file(move.toCol) : red ? chinese[distance - 1] : String(distance)
  details.notation = `${(red ? pieceNames : blackNames)[Math.abs(piece)]}${file(move.fromCol)}${direction}${target}`
  board[move.fromRow]![move.fromCol] = 0
  board[move.toRow]![move.toCol] = piece
  if (captured) details.captured.push(captured)
  details.lastMove = move
  details.ply++
  details.quietPly = captured || Math.abs(piece) === 7 ? 0 : details.quietPly + 1
  next.turn = 1 - state.turn
  update(next)
  if (!next.finished && details.quietPly >= 120) {
    Object.assign(next, { finished: true, winner: -1, phase: 'FINISHED' })
    details.endReason = '模拟自然限着'
    details.legalMoves = []
  }
  return { state: next, action: { type: 'XIANGQI_MOVE', ...move }, text: `simulated · ${details.notation}` }
}

export function chooseXiangqi(state: GameState): GameAction {
  const moves = xiangqiMoves(state.board!, state.turn)
  ensure(moves.length > 0, '当前没有合法着法', 409)
  let best = moves[0]!, bestScore = -Infinity
  for (const move of moves) {
    const board = state.board!, target = board[move.toRow!]![move.toCol!]!
    const next = applyXiangqi(state, move).state
    const score = (next.finished && next.winner === state.turn ? 100000 : 0) + value[Math.abs(target)]! * 10
      + (next.xiangqi!.check ? 25 : 0) + 4 - Math.abs(4 - move.toCol!)
      + (state.turn === 0 ? move.fromRow! - move.toRow! : move.toRow! - move.fromRow!)
    if (score > bestScore) { best = move; bestScore = score }
  }
  return best
}
