import type { GameMatch } from '@/types/game'

/** 结算浮层只解释服务端已确认的结果，不在本地重新判定胜负。 */
export type ResultOutcome = 'win' | 'loss' | 'draw' | 'abandoned'

export interface ResultTexts {
  title: string
  detail: string
}

/** 仅读取结算所需的公开字段，调用方需在 status !== 'PLAYING' 或 state.finished 后再展示。 */
export type ResultInput = Pick<GameMatch, 'status' | 'result' | 'state' | 'seats' | 'humanSeat'>

const TITLES: Record<ResultOutcome, string> = {
  win: '胜利',
  loss: '惜败',
  draw: '平局',
  abandoned: '本局已放弃',
}

/** 放弃优先于胜负；狼人杀按阵营判定，其余完全依据服务端写入的 state.winner 与 humanSeat。 */
export function resultOutcome(match: ResultInput): ResultOutcome {
  if (match.status === 'ABANDONED') return 'abandoned'
  const werewolf = match.state.werewolf
  if (werewolf) {
    const team = werewolf.winnerTeam
    const role = werewolf.you?.role
    if (!team || !role) return 'draw'
    return team === (role === 'WOLF' ? 'WOLVES' : 'VILLAGE') ? 'win' : 'loss'
  }
  const winner = match.state.winner
  if (winner < 0) return 'draw'
  return winner === match.humanSeat ? 'win' : 'loss'
}

/** 优先展示服务端结算文案，缺省时只用 props 中的席位名称补足，不引入额外信息。 */
export function resultTexts(match: ResultInput): ResultTexts {
  const outcome = resultOutcome(match)
  const title = TITLES[outcome]
  const result = (match.result ?? '').trim()
  if (result) return { title, detail: result }
  const werewolf = match.state.werewolf
  if (werewolf) {
    const team = werewolf.winnerTeam === 'WOLVES' ? '狼人阵营' : '好人阵营'
    const reason = werewolf.winReason ? `（${werewolf.winReason}）` : ''
    return { title, detail: `${team}获胜${reason}。` }
  }
  if (outcome === 'win') return { title, detail: '服务端已确认你取得本局胜利。' }
  if (outcome === 'loss') {
    const winner = match.seats.find((seat) => seat.seat === match.state.winner)?.name
    return { title, detail: winner ? `${winner} 取得本局胜利。` : '对手取得本局胜利。' }
  }
  if (outcome === 'draw') return { title, detail: '本局未分胜负。' }
  return { title, detail: '对局已放弃，棋盘仍可只读回顾。' }
}
