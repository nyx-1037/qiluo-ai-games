// src/types/lobby.ts —— 由 reports/02-技术架构.md 定稿；字段名与后端 DTO 逐字一致。
// 严禁增删键名或改变可空性：后端严格 JSON 会拒绝未知字段，历史/榜单行缺键会让界面读到
// undefined（本契约要求一级键恒存在，可空字段用 null）。
import type { GameType } from './game'

/* ---------- 枚举（与 com.qiluo.common.game.LobbyContracts 一一对应） ---------- */

export type Visibility = 'PUBLIC' | 'PRIVATE'
export type RoomStatus = 'WAITING' | 'COUNTDOWN' | 'PLAYING'
export type QueueStatus = 'QUEUED' | 'MATCHED'
export type Arena = 'SOLO' | 'MULTI'
export type MatchStatus = 'PLAYING' | 'FINISHED' | 'ABANDONED'
export type Outcome = 'WIN' | 'LOSS' | 'DRAW' | 'UNFINISHED'
export type Board = 'RATED' | 'AI'
export type SeatControl = 'SELF' | 'HUMAN' | 'SYSTEM' | 'AI'
export type EndReason =
  | 'NORMAL'
  | 'OPPONENT_LEFT'
  | 'OFFLINE_LOSS'
  | 'SELF_LEFT'
  | 'TIMEOUT_LEFT'
  | 'MUTUAL_OFFLINE'
  | 'ALL_OFFLINE'
  | 'IDLE_TIMEOUT'
  | 'ABANDONED'
export type UnratedReason =
  | 'SINGLE_HUMAN'
  | 'NO_HUMAN_OPPONENT'
  | 'ALL_OFFLINE_VOID'
  | 'TIMEOUT_UNFINISHED'
  | 'SAME_OPPONENT_CAP'
export type JoinBlockedCode = 'FULL' | 'STARTED' | 'COUNTDOWN'
export type StartBlockedCode = 'NOT_ENOUGH_PLAYERS' | 'MEMBER_NOT_READY'
export type LastRoomReason = 'REMOVED' | 'EXCLUDED' | 'DISSOLVED' | 'STARTED'
export type MoveSource = 'HUMAN' | 'MODEL' | 'LOCAL' | 'SYSTEM' | 'TIMEOUT'

/* ---------- 目录元数据扩展（追加到 GameCatalog；`?` 兼容旧缓存响应） ---------- */

export interface MultiplayerMeta {
  available: boolean
  /** 未开放时的玩家术语原因，原样展示（如“联机修复中”） */
  reason: string
  /** 合法桌面人数，升序；空数组表示不支持联机 */
  players: number[]
  /** 合法变体取值；标签从同目录项的 variants[].label 查 */
  variants: string[]
  defaultVariant: string
  /** 变体固定人数（狼人杀 {"6":6,"8":8}）；无绑定关系时为空对象 */
  variantPlayers: Record<string, number>
  /** 回合时限覆盖；null = 用全局配置 */
  turnSeconds: number | null
  /** 多人对局是否计天梯分 */
  rated: boolean
  /** 是否设排行榜页签（文字冒险 false） */
  ranked: boolean
}

/* ---------- 请求体（严格 JSON：不得包含未列出的键） ---------- */

export interface CreateRoomRequest {
  gameType: GameType
  visibility: Visibility
  /** 省略 = 该游戏最大合法人数 */
  players?: number
  /** 省略 = 目录默认变体 */
  variant?: string
  aiFill: boolean
}

export interface JoinRoomRequest {
  /** 必须是 6 位数字字符串，保留前导 0 */
  code: string
}

export interface ReadyRequest {
  ready: boolean
}

export interface AiFillRequest {
  enabled: boolean
}

export interface QueueRequest {
  gameType: GameType
  variant?: string
  /** 省略 = 该游戏最大合法人数 */
  players?: number
}

/* ---------- 房间 ---------- */

export interface RoomSummary {
  id: string
  code: string
  gameType: GameType
  gameName: string
  variant: string
  variantLabel: string
  players: number
  joined: number
  status: RoomStatus
  aiFill: boolean
  hostName: string
  hostAvatar: string | null
  joinable: boolean
  joinBlockedCode: JoinBlockedCode | null
  createdAt: string
}

export interface RoomPage {
  total: number
  page: number
  pageSize: number
  rows: RoomSummary[]
}

export interface RoomMember {
  seat: number
  name: string
  avatar: string | null
  host: boolean
  me: boolean
  ready: boolean
  /** null = 在场未知，按在线处理 */
  online: boolean | null
  offlineSince: number | null
}

export interface RoomView {
  id: string
  code: string
  gameType: GameType
  gameName: string
  variant: string
  variantLabel: string
  players: number
  visibility: Visibility
  status: RoomStatus
  aiFill: boolean
  amHost: boolean
  amMember: boolean
  mySeat: number
  myReady: boolean
  canStart: boolean
  startBlockedCode: StartBlockedCode | null
  startBlockedNames: string[]
  autoStartAt: string | null
  autoStartSeconds: number | null
  matchId: string | null
  /** 长度 = players，空位为 null */
  members: (RoomMember | null)[]
  seatsFilled: number
  seatsEmpty: number
  createdAt: string
  updatedAt: string
}

export interface LeaveRoomResult {
  status: 'LEFT'
  roomDeleted: boolean
  hostTransferred: boolean
}

export interface StartRoomResult {
  matchId: string
}

/* ---------- 匹配 ---------- */

export interface QueueView {
  status: 'QUEUED'
  gameType: GameType
  gameName: string
  variant: string
  variantLabel: string
  players: number
  waitedMs: number
  /** 同池排队总人数（含我、含后台） */
  poolSize: number
  hidden: boolean
  enqueuedAt: string
}

export type EnqueueResult =
  | { status: 'QUEUED'; queue: QueueView; room: null }
  | { status: 'MATCHED'; queue: null; room: RoomView }

export type QueueHeartbeat =
  | QueueView
  | { status: 'MATCHED'; room: RoomView }

export type CancelQueueResult =
  | { status: 'CANCELLED' }
  | { status: 'MATCHED'; room: RoomView }

/* ---------- 会话 ---------- */

export interface SessionSummary {
  matchId: string
  gameType: GameType | 'ADVENTURE'
  gameName: string
  arena: Arena
  status: 'PLAYING'
  mySeat: number | null
  myTurn: boolean | null
  hosted: boolean
  version: number
  opponentCount: number
  title: string | null
  chapter: number | null
  updatedAt: string
}

export interface LastRoom {
  code: string
  reason: LastRoomReason
  at: string
}

export interface LobbyMe {
  room: RoomView | null
  queue: QueueView | null
  liveMatch: SessionSummary | null
  lastRoom: LastRoom | null
}

/* ---------- 排行榜 ---------- */

export interface RankRow {
  rank: number
  name: string
  avatar: string | null
  me: boolean
  rating: number | null
  played: number
  wins: number
  losses: number
  draws: number
  /** (wins + 0.5*draws)/played，0–1；played=0 时 null */
  winRate: number | null
  aiWins: number | null
}

export interface RankMe extends RankRow {
  ratedGames: number
  minRatedGames: number
  remaining: number
  provisional: boolean
}

export interface Leaderboard {
  gameType: GameType
  board: Board
  total: number
  page: number
  pageSize: number
  minRatedGames: number
  rows: RankRow[]
  me: RankMe
}

/* ---------- 历史与统计 ---------- */

export interface HistoryRow {
  id: string
  gameType: GameType | 'ADVENTURE'
  gameName: string
  variant: string
  variantLabel: string
  arena: Arena
  source: 'ROOM' | 'MATCH' | null
  status: MatchStatus
  outcome: Outcome | null
  endReason: EndReason | null
  mySeat: number | null
  seatCount: number | null
  opponents: string[]
  opponentCount: number
  moveCount: number | null
  durationMs: number
  rated: boolean | null
  ratingDelta: number | null
  ratingAfter: number | null
  unratedReason: UnratedReason | null
  replayable: boolean
  title: string | null
  chapter: number | null
  createdAt: string
  updatedAt: string
  /** 第 1 轮追加（可选）：≥3 人局中途离场标记，由后端 B-F5 输出；接口暂未返回时按缺省处理。 */
  leftEarly?: boolean
}

export interface HistoryPage {
  total: number
  page: number
  pageSize: number
  rows: HistoryRow[]
}

export interface StatsBucket {
  played: number
  wins: number
  losses: number
  draws: number
  /** 放弃 + 超时未完成 + 作废，与 played 不重叠 */
  unfinished: number
  winRate: number | null
}

export interface GameStats {
  gameType: GameType        // 8 个引擎游戏；文字冒险不写统计
  gameName: string
  solo: StatsBucket
  multi: StatsBucket
}

export interface HistoryStats {
  total: StatsBucket
  solo: StatsBucket
  multi: StatsBucket
  /** 恒 8 项、按目录顺序、不含 ADVENTURE */
  games: GameStats[]
}

/* ---------- 对局视图增量（追加到 types/game.ts 的 GameMatch / GameSeat / GameMove） ---------- */

export interface MatchExtras {
  arena: Arena
  mySeat: number
  turnAutomated: boolean
  turnDeadline: string | null
  offlineSeconds: number
  turnSeconds: number
  myOutcome: Outcome | null
  endReason: EndReason | null
  rated: boolean | null
  ratingDelta: number | null
  ratingAfter: number | null
  unratedReason: UnratedReason | null
}

export interface SeatExtras {
  control: SeatControl
  hosted: boolean
  online: boolean | null
  offlineSince: number | null
}

/** 后端恒给这些字段；用 Partial 只为兼容 mock 与旧缓存响应 */
export type BoardMatch = import('./game').GameMatch & Partial<MatchExtras>
export type BoardSeat = import('./game').GameSeat & Partial<SeatExtras>

/* ---------- 好友与房间邀请（追加，字段名与 com.qiluo.common.game.LobbyContracts 逐字一致） ---------- */

/** 搜索结果里我与对方的关系：无关系 / 已是好友 / 我已申请 / 对方已申请我。 */
export type FriendRelation = 'NONE' | 'FRIEND' | 'OUTGOING' | 'INCOMING'
/** 好友联机活动状态（由服务端按房间/队列/对局推断，不代表是否登录）。 */
export type FriendPresence = 'IDLE' | 'IN_ROOM' | 'IN_QUEUE' | 'IN_MATCH'

/** 好友/申请用户行；`friends` 行另含 `presence`（见 FriendRow），可空字段用 null。 */
export interface FriendUserRow { userId: number; nickName: string; avatar: string | null; createdAt: string }
/** 我的好友行 = FriendUserRow + 联机活动状态（结构等价于 02 的 `FriendUserRow & { presence: FriendPresence }`）。 */
export type FriendRow = FriendUserRow & { presence: FriendPresence }
/** 收到的有效房间邀请行；`roomCode` 为 6 位字符串，保留前导 0。 */
export interface FriendInviteRow { roomId: string; roomCode: string; gameType: GameType; gameName: string; fromUserId: number; fromNickName: string; fromAvatar: string | null; createdAt: string }
/** 我发出的有效房间邀请行（不含 gameType/gameName/from*）。 */
export interface SentInviteRow { roomId: string; roomCode: string; toUserId: number; toNickName: string; toAvatar: string | null; createdAt: string }
/** 红点摘要：红点只计 `incomingRequests + invites`；`pending` 不参与红点（语义见 02 Q-01）。 */
export interface FriendSummary { incomingRequests: number; invites: number; pending: number }
/** 好友总览：friends ≤200、incoming/outgoing ≤100、invites/sentInvites ≤100（仅有效项）。 */
export interface FriendOverview { friends: FriendRow[]; incoming: FriendUserRow[]; outgoing: FriendUserRow[]; invites: FriendInviteRow[]; sentInvites: SentInviteRow[]; summary: FriendSummary }
/** 搜索行：只含公开字段与关系，不含登录账号/邮箱/手机。 */
export interface FriendSearchRow { userId: number; nickName: string; avatar: string | null; relation: FriendRelation }
/** 搜索结果：items ≤20；truncated=true 表示命中超过上限，需提示用户细化关键词。 */
export interface FriendSearchResult { items: FriendSearchRow[]; truncated: boolean }
