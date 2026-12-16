// 分层矢量素材由用户提供的 DeepSeek Q 版鲸鱼女仆参考导出；此处按原图四套冷色重映射并分配席位主题。
import type { CSSProperties } from 'vue'
import type { GameSeat, GameState } from '@/types/game'

export type ChibiTheme = 'ocean' | 'iris' | 'lagoon' | 'ice'
export type ChibiMood = 'idle' | 'focus' | 'cheer' | 'winner' | 'sad'
export type SeatOutcome = 'playing' | 'winner' | 'loser' | 'draw'

export interface ChibiPalette {
  main: string
  light: string
  deep: string
  accent: string
  glow: string
}

export const CHIBI_THEME_ORDER = ['ocean', 'iris', 'lagoon', 'ice'] as const satisfies readonly ChibiTheme[]

export const CHIBI_PALETTES: Record<ChibiTheme, ChibiPalette> = {
  ocean: { main: '#2E6FD8', light: '#A9CBF2', deep: '#1C4A8C', accent: '#63D9FF', glow: '#E3F2FF' },
  iris: { main: '#6C5CE7', light: '#C7BDF5', deep: '#4633A3', accent: '#B79BFF', glow: '#F0EBFF' },
  lagoon: { main: '#1F9E8F', light: '#A9E3DA', deep: '#126B61', accent: '#6FE0D2', glow: '#E3FAF6' },
  ice: { main: '#7E9FE8', light: '#C7D9FF', deep: '#38508F', accent: '#A9E8FF', glow: '#EFF6FF' },
}

export const CHIBI_QUIPS: Record<ChibiTheme, readonly string[]> = {
  ocean: ['要赢咯～', '看我的鲸鱼尾！', '交给我吧！', '轮到我啦'],
  iris: ['让我想想…', '别催嘛～', '这步有意思', '交给我吧'],
  lagoon: ['浪来了～', '稳住能赢', '我认真了哦', '好戏开始啦'],
  ice: ['冷静一下…', '胜负未定呢', '这步很关键', '看我发挥'],
}

export function isChibiTheme(value: unknown): value is ChibiTheme {
  return typeof value === 'string' && (CHIBI_THEME_ORDER as readonly string[]).includes(value)
}

export function resolveChibiTheme(value?: string | null, fallbackIndex = 0): ChibiTheme {
  if (isChibiTheme(value)) return value
  const index = Math.abs(fallbackIndex) % CHIBI_THEME_ORDER.length
  return CHIBI_THEME_ORDER[index] ?? 'ocean'
}

export function chibiThemeVars(theme: ChibiTheme): CSSProperties {
  const palette = CHIBI_PALETTES[theme]
  return {
    '--chibi-main': palette.main,
    '--chibi-light': palette.light,
    '--chibi-deep': palette.deep,
    '--chibi-accent': palette.accent,
    '--chibi-glow': palette.glow,
  }
}

export function assignSeatThemes(seats: readonly GameSeat[], humanSeat: number): Record<number, ChibiTheme> {
  const result: Record<number, ChibiTheme> = {}
  const human = seats.find((seat) => seat.seat === humanSeat) ?? seats.find((seat) => seat.human) ?? seats[0]
  if (!human) return result
  const ordered = [human, ...seats.filter((seat) => seat.seat !== human.seat).sort((a, b) => a.seat - b.seat)]
  ordered.forEach((seat, index) => {
    result[seat.seat] = CHIBI_THEME_ORDER[index % CHIBI_THEME_ORDER.length] ?? 'ocean'
  })
  return result
}

export function seatOutcome(state: GameState, seat: number): SeatOutcome {
  if (!state.finished) return 'playing'
  if (state.type === 'WEREWOLF' && state.werewolf?.winnerTeam) {
    const role = state.werewolf.players.find((player) => player.seat === seat)?.role ?? state.werewolf.you?.role
    if (!role) return 'draw'
    const team = role === 'WOLF' ? 'WOLVES' : 'VILLAGE'
    return team === state.werewolf.winnerTeam ? 'winner' : 'loser'
  }
  if (state.winner < 0) return 'draw'
  if (state.type === 'DOUDIZHU' && state.landlord != null) {
    const winnerIsLandlord = state.winner === state.landlord
    const seatIsLandlord = seat === state.landlord
    return winnerIsLandlord === seatIsLandlord ? 'winner' : 'loser'
  }
  return state.winner === seat ? 'winner' : 'loser'
}

export function seatMood(state: GameState, seat: number): ChibiMood {
  const outcome = seatOutcome(state, seat)
  if (outcome === 'winner') return 'winner'
  if (outcome === 'loser') return 'sad'
  if (outcome === 'draw') return 'idle'
  return state.turn === seat && !state.finished ? 'focus' : 'idle'
}

export function seatThinking(state: GameState, seat: number, humanSeat: number, readonly = false): boolean {
  return !readonly && !state.finished && state.turn === seat && seat !== humanSeat
}

export function pickChibiQuip(theme: ChibiTheme, random = Math.random()): string {
  const list = CHIBI_QUIPS[theme]
  const index = Math.min(list.length - 1, Math.floor(random * list.length))
  return list[Math.max(0, index)] ?? '要赢咯～'
}
