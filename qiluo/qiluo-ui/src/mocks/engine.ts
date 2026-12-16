import type { GameAction, GameState, GameType } from '../types/game'
import { beats, cardPattern, suggestCards } from '../views/game/cardHints'
import type { Scenario } from './fixtures'
import { ensure, integer, object } from './protocol'
import { applyCheckers, chooseCheckers, initialCheckers, normalizeCheckersVariant, publicCheckers } from './checkers'
import { applyGo, chooseGo, initialGo, normalizeGoSize, publicGo } from './go'
import { applyMonopoly, chooseMonopolyAction, initialMonopoly, publicMonopoly, type MonopolyRuntime } from './monopoly'
import { applyXiangqi, chooseXiangqi, initialXiangqi, publicXiangqi } from './xiangqi'

export interface Position {
  state: GameState
  bidCount: number
  bidLeader: number
  firstBidder: number
  /** 大富翁恢复栈与牌序仅在进程内保存，不传给 UI。 */
  monopoly?: MonopolyRuntime
}
export type Random = () => number
const directions = [[1, 0], [0, 1], [1, 1], [1, -1]] as const

function deal(random: Random): number[][] {
  const cards = Array.from({ length: 54 }, (_, card) => card)
  for (let i = cards.length - 1; i > 0; i -= 1) {
    const j = Math.floor(random() * (i + 1))
    ;[cards[i], cards[j]] = [cards[j]!, cards[i]!]
  }
  return [cards.slice(0, 17), cards.slice(17, 34), cards.slice(34, 51), cards.slice(51)]
}

export function initialPosition(type: GameType, seats: number, human: number, turn: number, scenario: Scenario, random: Random, variant = ''): Position {
  if (type === 'XIANGQI') return { state: initialXiangqi(), bidCount: 0, bidLeader: -1, firstBidder: 0 }
  if (type === 'MONOPOLY') return { ...initialMonopoly(seats, human, turn, scenario, random), bidCount: 0, bidLeader: -1, firstBidder: turn }
  if (type === 'GO') {
    ensure(seats === 2, '围棋必须为两人')
    return initialGo(normalizeGoSize(variant), turn, human)
  }
  if (type === 'CHECKERS') {
    ensure(seats === 2, '跳棋仅支持两人对局')
    return initialCheckers(normalizeCheckersVariant(variant), turn, human)
  }
  ensure(['GOMOKU', 'DOUDIZHU', 'AEROPLANE'].includes(type), '未知模拟游戏类型')
  const state: GameState = { type, turn, phase: 'PLAY', winner: -1, finished: false }
  if (type === 'GOMOKU') state.board = Array.from({ length: 15 }, () => Array<number>(15).fill(0))
  if (type === 'DOUDIZHU') {
    const cards = deal(random)
    Object.assign(state, { phase: 'BID', hands: cards.slice(0, 3), handCounts: [17, 17, 17], bottom: cards[3], landlord: -1, highestBid: 0, lastCards: [], lastSeat: -1, passes: 0, multiplier: 1 })
  }
  if (type === 'AEROPLANE') Object.assign(state, { phase: 'ROLL', pieces: Array.from({ length: seats }, () => [-1, -1, -1, -1]), dice: 0, consecutiveSixes: 0, movablePieces: [] })
  if (scenario === 'near-win' || scenario === 'near-loss') {
    const winner = scenario === 'near-win' ? human : (human + 1) % seats
    state.turn = winner
    if (type === 'GOMOKU') {
      for (let col = 3; col < 7; col += 1) state.board![7]![col] = winner + 1
      for (let col = 3; col < 6; col += 1) state.board![5]![col] = (winner + 1) % 2 + 1
    } else if (type === 'DOUDIZHU') {
      Object.assign(state, { phase: 'PLAY', landlord: human, hands: [[0], [4], [8]], handCounts: [1, 1, 1], bottom: [48, 49, 50], highestBid: 3, multiplier: 3 })
    } else {
      state.pieces![winner] = [57, 57, 57, 56]
      Object.assign(state, { phase: 'MOVE', dice: 1, movablePieces: [3] })
    }
  }
  return { state, bidCount: 0, bidLeader: -1, firstBidder: turn }
}

/** 规则安全设置边界；任务在途和已放弃状态由服务层另外收紧。 */
export function canConfigure(state: GameState): boolean {
  if (state.finished) return false
  if (state.type === 'MONOPOLY') return state.phase === 'MANAGEMENT' && state.turn === state.monopoly!.turnOwner
  return state.type !== 'AEROPLANE' || state.phase !== 'MOVE'
}

/** 输出始终为副本；隐藏其他席位手牌和尚未确定地主的底牌。 */
export function publicState(state: GameState, human: number): GameState {
  if (state.type === 'XIANGQI') return publicXiangqi(state, human)
  if (state.type === 'MONOPOLY') return publicMonopoly(state)
  if (state.type === 'GO') return publicGo(state, human)
  if (state.type === 'CHECKERS') return publicCheckers(state, human)
  const view = structuredClone(state)
  if (view.hands) {
    view.handCounts = state.hands!.map((hand) => hand.length)
    view.hands = view.hands.map((hand, seat) => seat === human ? hand : [])
    if (view.phase === 'BID') view.bottom = []
  }
  return view
}

function winningLine(board: number[][], row: number, col: number, value: number) {
  for (const [dr, dc] of directions) {
    const line = [{ row, col }]
    for (const sign of [-1, 1]) {
      let r = row + dr * sign
      let c = col + dc * sign
      while (board[r]?.[c] === value) {
        if (sign < 0) line.unshift({ row: r, col: c })
        else line.push({ row: r, col: c })
        r += dr * sign
        c += dc * sign
      }
    }
    if (line.length >= 5) return line
  }
  return undefined
}

function finish(state: GameState, winner: number) {
  state.finished = true
  state.winner = winner
  state.phase = 'FINISHED'
}

function gomoku(state: GameState, action: GameAction) {
  ensure(action.type === 'PLACE' && integer(action.row, 0, 14) && integer(action.col, 0, 14), '请选择十五乘十五棋盘内的合法落点')
  const { row, col } = action
  const board = state.board!
  ensure(board[row]![col] === 0, '该落点已有棋子')
  board[row]![col] = state.turn + 1
  state.lastMove = { row, col }
  state.winningLine = winningLine(board, row, col, state.turn + 1)
  if (state.winningLine) finish(state, state.turn)
  else if (board.every((line) => line.every((cell) => cell !== 0))) finish(state, -1)
  else state.turn = (state.turn + 1) % 2
}

function doudizhu(position: Position, action: GameAction, random: Random) {
  const state = position.state
  const seat = state.turn
  const hands = state.hands!
  if (state.phase === 'BID') {
    ensure(action.type === 'BID' && integer(action.score, 0, 3), '叫分必须在零至三之间')
    ensure(action.score === 0 || action.score > state.highestBid!, '叫分必须高于当前最高分')
    position.bidCount += 1
    if (action.score > 0) { state.highestBid = action.score; position.bidLeader = seat }
    if (action.score === 3 || position.bidCount === 3) {
      if (position.bidLeader < 0) {
        const cards = deal(random)
        state.hands = cards.slice(0, 3)
        state.bottom = cards[3]!
        position.firstBidder = (position.firstBidder + 1) % 3
        position.bidCount = 0
        state.turn = position.firstBidder
      } else {
        state.landlord = position.bidLeader
        hands[state.landlord]!.push(...state.bottom!)
        state.turn = state.landlord
        state.multiplier = state.highestBid
        state.phase = 'PLAY'
      }
    } else state.turn = (seat + 1) % 3
  } else if (action.type === 'PASS') {
    ensure(state.lastCards!.length > 0 && state.lastSeat !== seat, '领出时不能不出')
    state.passes! += 1
    state.turn = (seat + 1) % 3
    if (state.passes === 2) { state.lastCards = []; state.passes = 0; state.turn = state.lastSeat! }
  } else {
    ensure(action.type === 'PLAY' && Array.isArray(action.cards), '请选择合法出牌动作')
    const cards = action.cards
    ensure(cards.length > 0 && cards.every((card) => hands[seat]!.includes(card)), '只能打出自己的手牌')
    ensure(beats(cards, state.lastSeat === seat ? [] : state.lastCards!), '牌型不合法或不能压过上家')
    const pattern = cardPattern(cards)!
    hands[seat] = hands[seat]!.filter((card) => !cards.includes(card))
    state.lastCards = [...cards]
    state.lastSeat = seat
    state.passes = 0
    if (pattern.kind === 'bomb' || pattern.kind === 'rocket') state.multiplier! *= 2
    if (!hands[seat]!.length) finish(state, seat)
    else state.turn = (seat + 1) % 3
  }
  state.handCounts = state.hands!.map((hand) => hand.length)
}

/** 相对航程只跳一次、只走一次捷径；终点超出部分原路反弹。 */
export function flightDestination(progress: number, dice: number): number {
  ensure(integer(progress, -1, 57) && integer(dice, 1, 6), '非法航程或点数')
  if (progress === 57) return 57
  if (progress === -1) return dice === 6 ? 0 : -1
  let next = progress + dice
  if (next > 57) next = 114 - next
  if (next < 52 && next % 4 === 3 && next + 4 < 52) next += 4
  if (next === 18) next = 30
  return next
}

function aeroplane(state: GameState, action: GameAction, random: Random) {
  const seat = state.turn
  const pieces = state.pieces!
  const nextTurn = () => { state.turn = (seat + 1) % pieces.length; state.consecutiveSixes = 0; state.phase = 'ROLL'; state.movablePieces = [] }
  if (state.phase === 'ROLL') {
    ensure(action.type === 'ROLL', '请先掷骰子')
    state.dice = Math.floor(random() * 6) + 1
    state.consecutiveSixes = state.dice === 6 ? (state.consecutiveSixes ?? 0) + 1 : 0
    if (state.consecutiveSixes === 3) { nextTurn(); return }
    state.movablePieces = pieces[seat]!.flatMap((progress, piece) => progress !== 57 && (progress >= 0 || state.dice === 6) ? [piece] : [])
    if (!state.movablePieces.length) nextTurn()
    else state.phase = 'MOVE'
    return
  }
  ensure(action.type === 'MOVE' && integer(action.piece, 0, 3) && state.movablePieces!.includes(action.piece), '请选择可移动的飞机')
  const destination = flightDestination(pieces[seat]![action.piece]!, state.dice!)
  pieces[seat]![action.piece] = destination
  if (destination < 52) {
    const absolute = (destination + seat * 13) % 52
    pieces.forEach((team, opponent) => {
      if (opponent === seat) return
      team.forEach((progress, piece) => {
        if (progress >= 0 && progress < 52 && (progress + opponent * 13) % 52 === absolute) team[piece] = -1
      })
    })
  }
  state.movablePieces = []
  if (pieces[seat]!.every((progress) => progress === 57)) finish(state, seat)
  else if (state.dice === 6) state.phase = 'ROLL'
  else nextTurn()
}

/** 对输入只读，验证失败不会污染局面。点数、胜负与身份不能由客户端注入。 */
export function applyAction(position: Position, input: unknown, random: Random): { position: Position; action: GameAction; text: string } {
  if (position.state.type === 'XIANGQI') {
    const result = applyXiangqi(position.state, input)
    return { position: { ...position, state: result.state }, action: result.action, text: result.text }
  }
  if (position.state.type === 'MONOPOLY') {
    ensure(position.monopoly, '模拟大富翁内部状态缺失')
    const result = applyMonopoly({ state: position.state, monopoly: position.monopoly }, input, random)
    return { ...result, position: { ...position, ...result.position } }
  }
  if (position.state.type === 'GO') {
    const result = applyGo(position.state, input)
    return { position: { ...position, state: result.state }, action: result.action, text: result.text }
  }
  if (position.state.type === 'CHECKERS') {
    const result = applyCheckers(position.state, input)
    return { position: { ...position, state: result.state }, action: result.action, text: result.text }
  }
  ensure(['GOMOKU', 'DOUDIZHU', 'AEROPLANE'].includes(position.state.type), '未知模拟游戏类型')
  const payload = object(input)
  const allowed: Record<string, string[]> = { PLACE: ['row', 'col'], BID: ['score'], PLAY: ['cards'], PASS: [], ROLL: [], MOVE: ['piece'] }
  ensure(typeof payload.type === 'string' && Object.hasOwn(allowed, payload.type), '未知游戏动作')
  ensure(Object.keys(payload).every((key) => key === 'type' || allowed[payload.type as string]!.includes(key)), '动作包含不允许的字段')
  const action = structuredClone(payload) as unknown as GameAction
  const next = structuredClone(position)
  ensure(!next.state.finished, '对局已结束', 409)
  if (next.state.type === 'GOMOKU') gomoku(next.state, action)
  if (next.state.type === 'DOUDIZHU') doudizhu(next, action, random)
  if (next.state.type === 'AEROPLANE') aeroplane(next.state, action, random)
  const labels: Partial<Record<GameAction['type'], string>> = {
    PLACE: `落子 ${action.row == null ? '' : action.row + 1} 行 ${action.col == null ? '' : action.col + 1} 列`,
    BID: `叫 ${action.score} 分`, PLAY: `出牌 ${action.cards?.length ?? 0} 张`, PASS: '不出',
    ROLL: `掷出 ${next.state.dice} 点`, MOVE: `移动 ${(action.piece ?? 0) + 1} 号飞机`,
  }
  return { position: next, action, text: `simulated · ${labels[action.type]}` }
}

/** 只使用本地规则；函数没有网络入口，也不输出隐藏手牌或思考过程。 */
export function chooseAiAction(position: Position): GameAction {
  const state = position.state
  if (state.type === 'XIANGQI') return chooseXiangqi(state)
  if (state.type === 'MONOPOLY') return chooseMonopolyAction(publicMonopoly(state))
  if (state.type === 'GO') return chooseGo(state)
  if (state.type === 'CHECKERS') return chooseCheckers(state)
  ensure(['GOMOKU', 'DOUDIZHU', 'AEROPLANE'].includes(state.type), '未知模拟游戏类型')
  if (state.type === 'DOUDIZHU') {
    if (state.phase === 'BID') return { type: 'BID', score: 3 }
    const hand = state.hands![state.turn]!
    const previous = state.lastSeat === state.turn ? [] : state.lastCards!
    const cards = beats(hand, previous) ? [...hand] : suggestCards(hand, previous)
    return cards.length ? { type: 'PLAY', cards } : { type: 'PASS' }
  }
  if (state.type === 'AEROPLANE') {
    if (state.phase === 'ROLL') return { type: 'ROLL' }
    const candidates = [...state.movablePieces!].sort((a, b) => flightDestination(state.pieces![state.turn]![b]!, state.dice!) - flightDestination(state.pieces![state.turn]![a]!, state.dice!))
    return { type: 'MOVE', piece: candidates[0]! }
  }
  const board = state.board!
  const empty = board.flatMap((line, row) => line.flatMap((cell, col) => cell === 0 ? [{ row, col }] : []))
  for (const seat of [state.turn, (state.turn + 1) % 2]) {
    for (const point of empty) {
      const copy = board.map((line) => [...line])
      copy[point.row]![point.col] = seat + 1
      if (winningLine(copy, point.row, point.col, seat + 1)) return { type: 'PLACE', ...point }
    }
  }
  const score = ({ row, col }: { row: number; col: number }) => {
    let value = 14 - Math.abs(7 - row) - Math.abs(7 - col)
    for (const [dr, dc] of directions) {
      let connected = 0
      for (const sign of [-1, 1]) {
        for (let step = 1; step < 5; step += 1) {
          if (board[row + dr * step * sign]?.[col + dc * step * sign] !== state.turn + 1) break
          connected += 1
        }
      }
      value += connected * connected * 20
    }
    return value
  }
  empty.sort((a, b) => score(b) - score(a))
  ensure(empty[0], '棋盘已满', 409)
  return { type: 'PLACE', ...empty[0] }
}
