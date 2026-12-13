import type { EndReason, Outcome } from '@/types/lobby'
import type { GameMatch } from '@/types/game'

/** 结算浮层只解释服务端已确认的结果，不在本地重新判定胜负。 */
export type ResultOutcome = 'win' | 'loss' | 'draw' | 'abandoned'

export interface ResultTexts {
  title: string
  detail: string
}

/** 仅读取结算所需的公开字段，调用方需在 status !== 'PLAYING' 或 state.finished 后再展示。 */
export type ResultInput = Pick<GameMatch, 'status' | 'result' | 'state' | 'seats' | 'humanSeat'>
  & Partial<Pick<GameMatch, 'myOutcome' | 'endReason'>>

const TITLES: Record<ResultOutcome, string> = {
  win: '胜利',
  loss: '惜败',
  draw: '平局',
  abandoned: '本局已放弃',
}

/** 结果标题由“我的主结果 + 结束原因”共同决定；不按游戏类型分支。 */
const REASON_TITLES: Partial<Record<EndReason, string>> = {
  OPPONENT_LEFT: '对手离场，你获胜',
  OFFLINE_LOSS: '离线判负',
  SELF_LEFT: '你退出了对局',
  TIMEOUT_LEFT: '多次超时，判负',
  MUTUAL_OFFLINE: '双方掉线，本局中止',
  ALL_OFFLINE: '全员离线，本局作废',
  IDLE_TIMEOUT: '超时未完成',
  ABANDONED: '本局已放弃',
}

const REASON_DETAILS: Partial<Record<EndReason, string>> = {
  OPPONENT_LEFT: '对手离线超过限定时间未回来。',
  OFFLINE_LOSS: '你离线超过限定时间，本局判负。',
  SELF_LEFT: '你主动退出了对局。',
  TIMEOUT_LEFT: '多个回合超时后按离开处理。',
  MUTUAL_OFFLINE: '双方都离线超过限定时间，本局中止，不计分。',
  ALL_OFFLINE: '全员离线超过限定时间，本局作废，不计分。',
  IDLE_TIMEOUT: '超过限定时间没有走子，本局按超时未完成结束。',
  ABANDONED: '对局已放弃，棋盘仍可只读回顾。',
}

const OUTCOME_TEXT: Record<Outcome, ResultOutcome> = {
  WIN: 'win',
  LOSS: 'loss',
  DRAW: 'draw',
  UNFINISHED: 'abandoned',
}

/** 放弃优先于胜负；多人局以服务端逐席位结果为准，其余沿用服务端写入的 state.winner。 */
export function resultOutcome(match: ResultInput): ResultOutcome {
  if (match.status === 'ABANDONED') return 'abandoned'
  if (match.myOutcome) return OUTCOME_TEXT[match.myOutcome]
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

/** 优先展示服务端结算文案，缺省时按结束原因或席位名称补足，不引入额外信息。 */
export function resultTexts(match: ResultInput): ResultTexts {
  const outcome = resultOutcome(match)
  const reason = match.endReason
  // 原因码与主结果互相校验：即使服务端给的是全局原因，也不会把“对手离场”写给离开的一方。
  const reasonApplies = reason !== undefined && (
    reason === 'OPPONENT_LEFT' ? outcome === 'win'
      : reason === 'OFFLINE_LOSS' || reason === 'SELF_LEFT' || reason === 'TIMEOUT_LEFT' ? outcome === 'loss'
        : true)
  const title = (reasonApplies && reason ? REASON_TITLES[reason] : undefined) || TITLES[outcome]
  const result = (match.result ?? '').trim()
  if (result) return { title, detail: result }
  if (reasonApplies && reason && REASON_DETAILS[reason]) return { title, detail: REASON_DETAILS[reason] }
  const werewolf = match.state.werewolf
  if (werewolf) {
    const team = werewolf.winnerTeam === 'WOLVES' ? '狼人阵营' : '好人阵营'
    const winReason = werewolf.winReason ? `（${werewolf.winReason}）` : ''
    return { title, detail: `${team}获胜${winReason}。` }
  }
  if (outcome === 'win') return { title, detail: '服务端已确认你取得本局胜利。' }
  if (outcome === 'loss') {
    const winner = match.seats.find((seat) => seat.seat === match.state.winner)?.name
    return { title, detail: winner ? `${winner} 取得本局胜利。` : '对手取得本局胜利。' }
  }
  if (outcome === 'draw') return { title, detail: '本局未分胜负。' }
  return { title, detail: '对局已放弃，棋盘仍可只读回顾。' }
}
