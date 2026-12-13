import { gameRequest, type GameRequestConfig } from './game'
import type { ApiResponse } from '@/types/api'
import type { GameType } from '@/types/game'
import type {
  Arena, Board, CancelQueueResult, CreateRoomRequest, EnqueueResult, HistoryPage, HistoryStats, JoinRoomRequest,
  Leaderboard, LeaveRoomResult, LobbyMe, MatchStatus, Outcome, QueueHeartbeat, QueueRequest, RoomPage, RoomView,
  SessionSummary, StartRoomResult,
} from '@/types/lobby'

/**
 * 联机大厅 API：只复用游戏专用无重试实例，不引入全局重试或验证码重试。
 * 轮询端点（房间列表、我的上下文、房间详情、匹配心跳）以 silent 请求执行：
 * 瞬时故障由页面的连接条呈现，不逐次弹全局 Toast；错误对象与状态码照常抛给调用方。
 */
const base = '/game'
/** 轮询即心跳：静默 + 约 8 秒超时，避免挂起的请求吃掉房间/掉线判定窗口。 */
const polling = (signal?: AbortSignal): GameRequestConfig => ({ signal, silent: true, timeout: 8000 })
const roomPath = (id: string) => `${base}/rooms/${encodeURIComponent(id)}`
type ParamValue = string | number | boolean
/** 省略缺省参数：空串与 undefined 不下发，枚举空值不会触发服务端参数绑定错误。 */
function compact(params: Record<string, ParamValue | undefined>): Record<string, ParamValue> {
  const result: Record<string, ParamValue> = {}
  for (const [key, value] of Object.entries(params)) if (value !== undefined && value !== '') result[key] = value
  return result
}

export interface RoomQuery {
  gameType?: GameType
  page?: number
  pageSize?: number
}

export interface LeaderboardQuery {
  gameType: GameType
  /** 默认 RATED（服务端默认值，前端不重复声明口径）。 */
  board?: Board
  page?: number
  pageSize?: number
}

export interface HistoryQuery {
  gameType?: GameType | 'ADVENTURE'
  status?: MatchStatus
  outcome?: Outcome
  arena?: Arena
  keyword?: string
  page?: number
  pageSize?: number
}

/* ---------- 大厅与房间（#1–#10） ---------- */

/** #1 公开房间列表（轮询；请求即心跳，但大厅列表本身不承担在场）。 */
export const listRooms = (query: RoomQuery = {}, signal?: AbortSignal) => gameRequest.get<ApiResponse<RoomPage>>(`${base}/lobby/rooms`, {
  ...polling(signal),
  params: compact({ gameType: query.gameType, page: query.page, pageSize: query.pageSize }),
})
/** #2 我的联机上下文（轮询；刷新后恢复房间、队列与进行中对局）。 */
export const getLobbyMe = (signal?: AbortSignal) => gameRequest.get<ApiResponse<LobbyMe>>(`${base}/lobby/me`, polling(signal))
/** #3 创建房间。房间上下文互斥由服务端唯一键兜底，因此不需要 commandId。 */
export const createRoom = (data: CreateRoomRequest, signal?: AbortSignal) => gameRequest.post<ApiResponse<RoomView>>(`${base}/lobby/rooms`, compact({
  gameType: data.gameType, visibility: data.visibility, players: data.players, variant: data.variant, aiFill: data.aiFill,
}), { signal })
/** #4 凭 6 位房间号加入；房间号原样提交（保留前导 0，不做 trim）。 */
export const joinRoom = (data: JoinRoomRequest, signal?: AbortSignal) => gameRequest.post<ApiResponse<RoomView>>(`${base}/lobby/rooms/join`, { code: data.code }, { signal })
/** #5 房间详情（轮询即在场心跳）；hidden=1 表示页面不可见，只降频不判离线。 */
export const getRoom = (id: string, hidden = false, signal?: AbortSignal) => gameRequest.get<ApiResponse<RoomView>>(roomPath(id), {
  ...polling(signal),
  params: { hidden: hidden ? 1 : 0 },
})
/** #6 准备开关（表示参加下一局）；同状态重复提交幂等。 */
export const readyRoom = (id: string, ready: boolean, signal?: AbortSignal) => gameRequest.post<ApiResponse<RoomView>>(`${roomPath(id)}/ready`, { ready }, { signal })
/** #7 房主切换 AI 补位；成员只读。 */
export const setRoomAiFill = (id: string, enabled: boolean, signal?: AbortSignal) => gameRequest.post<ApiResponse<RoomView>>(`${roomPath(id)}/ai-fill`, { enabled }, { signal })
/** #8 离开房间；房主离开触发转移或解散。 */
export const leaveRoom = (id: string, signal?: AbortSignal) => gameRequest.post<ApiResponse<LeaveRoomResult>>(`${roomPath(id)}/leave`, undefined, { signal })
/** #9 房主开局；重复调用返回同一对局号。 */
export const startRoom = (id: string, signal?: AbortSignal) => gameRequest.post<ApiResponse<StartRoomResult>>(`${roomPath(id)}/start`, undefined, { signal })
/** #10 房主取消自动开局倒计时。 */
export const cancelRoomStart = (id: string, signal?: AbortSignal) => gameRequest.post<ApiResponse<RoomView>>(`${roomPath(id)}/cancel-start`, undefined, { signal })

/* ---------- 匹配（#11–#13） ---------- */

/** #11 入队；每次调用触发一次配对尝试，成功后同一响应带回房间。 */
export const enqueueMatch = (data: QueueRequest, signal?: AbortSignal) => gameRequest.post<ApiResponse<EnqueueResult>>(`${base}/matchmaking`, compact({
  gameType: data.gameType, variant: data.variant, players: data.players,
}), { signal })
/** #12 匹配心跳（轮询）：QUEUED 或已配对时返回房间。 */
export const pollMatchmaking = (hidden = false, signal?: AbortSignal) => gameRequest.get<ApiResponse<QueueHeartbeat>>(`${base}/matchmaking`, {
  ...polling(signal),
  params: { hidden: hidden ? 1 : 0 },
})
/** #13 取消匹配；若取消前已配对成功，响应带回房间。 */
export const cancelMatchmaking = (signal?: AbortSignal) => gameRequest.delete<ApiResponse<CancelQueueResult>>(`${base}/matchmaking`, { signal })

/* ---------- 排行、历史与会话（#14–#17） ---------- */

/** #14 分页榜单；响应自带“我的名次”，前端不得二次排序。 */
export const getLeaderboard = (query: LeaderboardQuery, signal?: AbortSignal) => gameRequest.get<ApiResponse<Leaderboard>>(`${base}/leaderboard`, {
  signal,
  params: compact({ gameType: query.gameType, board: query.board, page: query.page, pageSize: query.pageSize }),
})
/** #15 对局历史（棋类与文字冒险混排），服务端分页并给出总数。 */
export const getHistory = (query: HistoryQuery = {}, signal?: AbortSignal) => gameRequest.get<ApiResponse<HistoryPage>>(`${base}/history`, {
  signal,
  params: compact({
    gameType: query.gameType, status: query.status, outcome: query.outcome,
    arena: query.arena, keyword: query.keyword, page: query.page, pageSize: query.pageSize,
  }),
})
/** #16 我的统计；人机与联机分开计数、不混算。 */
export const getHistoryStats = (signal?: AbortSignal) => gameRequest.get<ApiResponse<HistoryStats>>(`${base}/history/stats`, { signal })
/** #17 我全部进行中的对局（含文字冒险），供“继续对局”入口。 */
export const listSessions = (signal?: AbortSignal) => gameRequest.get<ApiResponse<SessionSummary[]>>(`${base}/sessions`, { signal })
