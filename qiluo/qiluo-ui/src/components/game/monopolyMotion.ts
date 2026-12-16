import type { MonopolyEffect } from '@/types/game'

/** 40 格环线；动画只解释已确认的公开效果，不参与规则判定。 */
export const BOARD_TILES = 40
export const WALK_MAX = 12
export const FAST_SAMPLES = 6

export const MOTION = {
  revealHuman: 700,
  revealAi: 180,
  stepMin: 80,
  stepMax: 150,
  humanBudget: 1400,
  aiBudget: 1050,
  gap: 120,
  jump: 320,
  landing: 700,
  fallback: 1500,
} as const

export interface MoveSegment {
  seat: number
  kind: 'walk' | 'jump'
  from: number
  to: number
  cells: number[]
}

const mod = (value: number) => ((value % BOARD_TILES) + BOARD_TILES) % BOARD_TILES

function forwardCells(from: number, to: number): number[] {
  const distance = (to - from + BOARD_TILES) % BOARD_TILES
  return Array.from({ length: distance }, (_, index) => mod(from + index + 1))
}

function backwardCells(from: number, to: number): number[] {
  const distance = (from - to + BOARD_TILES) % BOARD_TILES
  return Array.from({ length: distance }, (_, index) => mod(from - index - 1))
}

/** 长距离卡牌位移保留前进方向，但只采样最多 6 跳，避免 20+ 格逐格拖慢节奏。 */
function sampledForwardCells(from: number, to: number): number[] {
  const distance = (to - from + BOARD_TILES) % BOARD_TILES
  const cells = Array.from({ length: FAST_SAMPLES }, (_, index) =>
    mod(from + Math.round(((index + 1) * distance) / FAST_SAMPLES)))
  cells[cells.length - 1] = to
  return cells
}

/**
 * 从一次确认快照构造逐格路径：
 * - MOVE 前进 ≤12 格逐格走；唯一的后退卡（CHANCE_3）逐格退；远距离前进等距采样。
 * - JAIL 直接跳转，不沿环线倒走。
 * - PAYMENT 的 from/to 是席位索引，必须忽略。
 */
export function moveSegments(
  effects: readonly MonopolyEffect[],
  before: readonly number[] = [],
  after: readonly number[] = [],
): MoveSegment[] {
  const cursor = new Map<number, number>()
  const backwardSeats = new Set<number>()
  const segments: MoveSegment[] = []

  for (const effect of effects) {
    if (effect.seat == null) continue
    const seat = effect.seat
    if (effect.kind === 'CARD' && effect.cardId === 'CHANCE_3') {
      backwardSeats.add(seat)
      continue
    }
    if (effect.kind === 'JAIL') {
      const to = effect.to ?? 10
      const from = cursor.get(seat) ?? before[seat] ?? to
      cursor.set(seat, to)
      segments.push({ seat, kind: 'jump', from, to, cells: [to] })
      continue
    }
    if (effect.kind !== 'MOVE' || effect.from == null || effect.to == null) continue
    const from = effect.from
    const to = effect.to
    cursor.set(seat, to)
    if (from === to) continue
    const forward = (to - from + BOARD_TILES) % BOARD_TILES
    const backward = (from - to + BOARD_TILES) % BOARD_TILES
    let cells: number[]
    if (forward <= WALK_MAX) cells = forwardCells(from, to)
    else if (backwardSeats.has(seat) && backward === 3) cells = backwardCells(from, to)
    else cells = sampledForwardCells(from, to)
    segments.push({ seat, kind: 'walk', from, to, cells })
  }

  // 兜底：引擎最终位置若与最后一段落点不一致，补一段直达，避免棋子停在错误格。
  for (const seat of new Set(segments.map((segment) => segment.seat))) {
    const final = after[seat]
    if (final == null) continue
    const own = segments.filter((segment) => segment.seat === seat)
    const last = own[own.length - 1]
    if (last && last.to !== final) segments.push({ seat, kind: 'jump', from: last.to, to: final, cells: [final] })
  }
  return segments
}

export function motionStepMs(cells: number, human: boolean): number {
  const budget = human ? MOTION.humanBudget : MOTION.aiBudget
  return Math.max(MOTION.stepMin, Math.min(MOTION.stepMax, Math.floor(budget / Math.max(1, cells))))
}
