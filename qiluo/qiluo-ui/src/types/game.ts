/** 游戏 API 契约：生产与本地模拟共用，身份、随机结果与胜负由服务端确认。 */
import type { Arena, EndReason, MultiplayerMeta, Outcome, SeatControl, UnratedReason } from './lobby'

export type GameType = 'GOMOKU' | 'DOUDIZHU' | 'AEROPLANE' | 'MONOPOLY' | 'XIANGQI' | 'GO' | 'CHECKERS' | 'WEREWOLF'
export type AiMode = 'HYBRID' | 'TEXT_ONLY' | 'DECISION_ONLY'
export type AiPhase = 'QUEUED' | 'ANALYZING' | 'DECIDING' | 'COMPLETED' | 'FALLBACK' | 'CANCELLED'
export type ReasoningEffort = 'none' | 'minimal' | 'low' | 'medium' | 'high'

/** 目录声明的可选变体；空变体列表表示该游戏只有一种规则形态。 */
export interface GameVariant {
  value: string
  label: string
  description: string
}

/** 广场元数据与固定规则发行版本，不包含虚构在线人数。 */
export interface GameCatalog {
  type: GameType | 'ADVENTURE'
  ruleVersion: string
  name: string
  subtitle: string
  description: string
  players: string
  duration: string
  rules: string[]
  minAi: number
  maxAi: number
  defaultVariant?: string
  variants?: GameVariant[]
  /** 联机元数据；旧缓存响应可能没有该字段。 */
  multiplayer?: MultiplayerMeta
}

/** 模型编号为空表示使用管理员声明的同类默认模型，并非任意选择。 */
export interface GameAgent {
  id?: number
  name: string
  avatar: string
  personality: string
  description: string
  difficulty: number
  textModelId?: number | null
  decisionModelId?: number | null
}

/** 普通用户获得端点及凭证已清空的能力投影。 */
export interface GameModel {
  id?: number
  name: string
  kind: 'TEXT' | 'DECISION'
  provider: 'OPENAI' | 'TYPESAFE' | 'ALIYUN'
  baseUrl: string
  model: string
  enabled: boolean
  credentialType: 'ENV' | 'ENCRYPTED'
  credential: string
  configured?: boolean
  structuredOutput: 'JSON_SCHEMA' | 'JSON_OBJECT' | 'TEXT'
  thinkingType: 'NONE' | 'REASONING_EFFORT' | 'ENABLE_THINKING'
  reasoningEffort: string
  reasoningEfforts?: ReasoningEffort[]
  thinkingEnabled: boolean
  defaultModel?: boolean
  temperature?: number | null
  thinkingBudget?: number | null
  maxTokens: number
  contextTokens: number
  timeoutSeconds: number
  version?: number
}

export type MonopolyActionType = 'ESTATE_ROLL' | 'BUY_PROPERTY' | 'DECLINE_PURCHASE'
  | 'AUCTION_BID' | 'AUCTION_WITHDRAW' | 'REQUEST_BUILD' | 'FINISH_BUILD_REQUESTS'
  | 'SELL_BUILDING' | 'SELL_GROUP' | 'MORTGAGE' | 'REDEEM' | 'TRANSFER_MORTGAGE_CHOICE'
  | 'PROPOSE_TRADE' | 'ACCEPT_TRADE' | 'REJECT_TRADE' | 'COUNTER_TRADE'
  | 'PAY_JAIL' | 'USE_JAIL_CARD' | 'FINISH_MANAGEMENT' | 'DECLARE_BANKRUPTCY'

/** 金额以百分之一游戏币为单位；交易对象不是动作执行者的身份。 */
export interface MonopolyTradeInput {
  targetSeat: number
  giveCash: number
  receiveCash: number
  giveProperties: number[]
  receiveProperties: number[]
  giveCards: string[]
  receiveCards: string[]
  redeemProperties: number[]
}

export type GoActionType = 'GO_PLACE' | 'GO_PASS' | 'GO_RESIGN'
export type CheckersActionType = 'CHECKERS_MOVE'
export type WerewolfActionType = 'WEREWOLF_NIGHT' | 'WEREWOLF_SPEAK' | 'WEREWOLF_VOTE'

/** 棋盘坐标；中国跳棋使用 17×17 网格中的有效洞位。 */
export interface BoardPoint {
  row: number
  col: number
}

/** 玩家只提交动作意图，不提交骰子点数或胜负。 */
export interface GameAction extends Partial<MonopolyTradeInput> {
  type: 'PLACE' | 'BID' | 'PLAY' | 'PASS' | 'ROLL' | 'MOVE' | 'XIANGQI_MOVE' | 'XIANGQI_RESIGN' | MonopolyActionType
    | GoActionType | CheckersActionType | WerewolfActionType
  row?: number
  col?: number
  fromRow?: number
  fromCol?: number
  toRow?: number
  toCol?: number
  score?: number
  cards?: number[]
  piece?: number
  propertyId?: number
  amount?: number
  redeem?: boolean
  cardId?: string
  /** 跳棋路径：起点加每一跳落点，不能重复经过同一洞。 */
  path?: BoardPoint[]
  /** 狼人杀夜间与发言关注的目标席位。 */
  targetSeat?: number
  /** 女巫是否使用解药。 */
  save?: boolean
  /** 女巫毒药目标席位。 */
  poisonTarget?: number
  /** 发言正文，上限 240 字；AI 席位由服务端写入已校验的模型摘要。 */
  message?: string
}

export interface MonopolyPlayer {
  seat: number
  position: number
  cash: number
  jailTurns: number
  bankrupt: boolean
  jailCards: string[]
}

export interface MonopolyTile {
  id: number
  kind: 'GO' | 'STREET' | 'STATION' | 'UTILITY' | 'CHANCE' | 'COMMUNITY' | 'TAX' | 'JAIL' | 'PARKING' | 'GO_TO_JAIL'
  name: string
  group: number
  price: number
  buildingCost: number
  mortgage: number
  rents: number[]
  owner: number
  level: number
  mortgaged: boolean
}

export interface MonopolyEffect {
  kind: string
  text: string
  seat?: number
  from?: number
  to?: number
  amount?: number
  propertyId?: number
  dice?: number[]
  cardId?: string
}

export interface MonopolyAuction {
  kind: 'PROPERTY' | 'HOUSE' | 'HOTEL'
  propertyId: number
  highestBid: number
  highestSeat: number
  activeSeats: number[]
}

export interface MonopolyTrade extends MonopolyTradeInput {
  from: number
  to: number
}

export interface MonopolyDebt {
  debtor: number
  creditor: number
  amount: number
  reason: string
}

export interface MonopolyView {
  turnOwner: number
  round: number
  dice: number[]
  doubles: number
  bankHouses: number
  bankHotels: number
  players: MonopolyPlayer[]
  tiles: MonopolyTile[]
  purchaseTile: number
  auction?: MonopolyAuction | null
  trade?: MonopolyTrade | null
  debt?: MonopolyDebt | null
  effects: MonopolyEffect[]
  actions: GameAction[]
}

export interface XiangqiMove {
  fromRow: number
  fromCol: number
  toRow: number
  toCol: number
}

export interface XiangqiView {
  check: boolean
  checkedSeat: number
  ply: number
  quietPly: number
  legalMoves: GameAction[]
  captured: number[]
  lastMove: XiangqiMove | null
  notation: string
  endReason: string
}

/** 围棋：合法落点、劫点与终局数子均由服务端给出。 */
export interface GoView {
  size: 9 | 13 | 19
  /** 仅当前席位可见；非本人回合或终局时为空。 */
  legalPoints: BoardPoint[]
  captures: number[]
  koPoint: BoardPoint | null
  passes: number
  moveNumber: number
  lastMove: BoardPoint | null
  endReason: string
  notation: string
  territory?: number[][]
  score?: { black: number; white: number; komi: number; result: string }
}

export type CheckersVariant = 'CN' | 'INTL'

/** 跳棋：路径合法性与强制吃子由服务端裁决。 */
export interface CheckersView {
  variant: CheckersVariant
  size: number
  mustCapture: boolean
  /** 仅当前席位可见；非本人回合或终局时为空。 */
  legalMoves: GameAction[]
  lastMove: { path: BoardPoint[]; captures: BoardPoint[]; promoted?: boolean } | null
  captured: number[]
  /** 中国跳棋：双方已进入对方阵地的弹珠数。 */
  progress?: number[]
  /** 国际跳棋：双方王棋数。 */
  kings?: number[]
  quietPlies?: number
  ply: number
  endReason: string
  notation: string
  /** 中国跳棋双方起始三角，仅用于棋盘绘制。 */
  zones?: { startA: BoardPoint[]; startB: BoardPoint[] }
}

export type WerewolfRole = 'WOLF' | 'SEER' | 'WITCH' | 'VILLAGER'
export type WerewolfChatKind = 'NIGHT' | 'DEATH' | 'SPEECH' | 'VOTE' | 'SYSTEM' | 'REVEAL'

export interface WerewolfPlayer {
  seat: number
  alive: boolean
  votes: number
  /** 仅在出局或终局后公开。 */
  role?: WerewolfRole
}

export interface WerewolfChatMessage {
  id: number
  kind: WerewolfChatKind
  day: number
  text: string
  seat?: number
  targetSeat?: number
  /** 可选时间戳；服务端未写入时聊天行不展示时间。 */
  at?: string
}

export interface WerewolfPrivateInfo {
  role: WerewolfRole
  teammates: number[]
  seerChecks: { seat: number; wolf: boolean; day: number }[]
  witch: { antidote: boolean; poison: boolean }
  /** 女巫夜晚可见的当夜袭击目标。 */
  witchVictim?: number
}

/** 狼人杀：身份、查验、药水与夜间目标只按席位投影。 */
export interface WerewolfView {
  day: number
  phase: 'NIGHT' | 'DISCUSSION' | 'VOTE' | 'FINISHED'
  /** 夜晚子阶段：狼人袭击 → 预言家查验 → 女巫用药；非夜晚为 null。 */
  step?: 'WOLF' | 'SEER' | 'WITCH' | null
  alive: boolean[]
  players: WerewolfPlayer[]
  chat: WerewolfChatMessage[]
  speechOrder: number[]
  voteOrder: number[]
  votes: Record<string, number>
  lastDeaths: number[]
  winReason: string
  winnerTeam?: 'WOLVES' | 'VILLAGE' | null
  you: WerewolfPrivateInfo
  /** 仅本人回合可见的合法动作。 */
  actions: GameAction[]
}

/** 游戏公开状态：其他席位手牌始终隐藏。 */
export interface GameState {
  type: GameType
  ruleVersion?: string
  turn: number
  phase: string
  winner: number
  finished: boolean
  board?: number[][]
  lastMove?: { row: number; col: number }
  winningLine?: { row: number; col: number }[]
  hands?: number[][]
  handCounts?: number[]
  bottom?: number[]
  landlord?: number
  highestBid?: number
  lastCards?: number[]
  lastSeat?: number
  passes?: number
  multiplier?: number
  pieces?: number[][]
  dice?: number
  consecutiveSixes?: number
  movablePieces?: number[]
  monopoly?: MonopolyView
  xiangqi?: XiangqiView
  go?: GoView
  checkers?: CheckersView
  werewolf?: WerewolfView
}

export interface MatchPreferences {
  mode: AiMode
  reasoningEffort: string
  thinkingEnabled: boolean
}

/** 创建请求使用稳定命令编号保证重试幂等。 */
export interface CreateMatch extends MatchPreferences {
  commandId: string
  gameType: GameType
  agents: GameAgent[]
  firstPlayer: 'HUMAN' | 'AI' | 'RANDOM'
  /** 目录声明的变体编号；留空使用目录默认变体。 */
  variant?: string
}

/** 仅在回合边界提交；省略 agents 保留原席位配置。 */
export interface MatchSettings extends MatchPreferences {
  commandId: string
  expectedVersion: number
  agents?: GameAgent[]
}

export interface GameSeat {
  seat: number
  name: string
  avatar: string
  human: boolean
  personality: string
  /** 席位控制状态；单人局缺失时按本人/其他真人处理。 */
  control?: SeatControl
  /** 该席位当前由系统代管。 */
  hosted?: boolean
  /** null = 在场未知，按在线处理。 */
  online?: boolean | null
  /** 离线起始时刻（epoch 毫秒）。 */
  offlineSince?: number | null
}

/** 进行中仅公开动作，moves 是最近至多一百条，不是完整回放。 */
export interface GameMove {
  seq: number
  seat: number
  text: string
  action: GameAction
  /** 来源：HUMAN/MODEL/LOCAL/SYSTEM/TIMEOUT；多人局的超时代走使用 TIMEOUT。 */
  source: string
  /** 该步由 AI 托管代打人类席位；source 仍保留模型/规则来源。 */
  hosted?: boolean
  createdAt: string
}

export interface GameJob {
  id: string
  phase: AiPhase
  source: string
  message: string
  startedAt: string
  elapsedMs: number
  /** 本任务实际操作的席位；托管任务为 humanSeat。 */
  seat?: number
  /** 创建任务时的对局版本，前端据此判断被取消的托管是否仍占用当前回合。 */
  version?: number
  /** 该任务由 AI 托管代替玩家发起。 */
  autopilot?: boolean
}

/** 对局视图里的托管状态；不包含托管智能体的模型编号与描述。 */
export interface AutopilotView {
  enabled: boolean
  id?: number
  name: string
  avatar: string
  personality: string
}

export interface GameMatch extends MatchPreferences {
  id: string
  gameType: GameType
  ruleVersion: string
  status: 'PLAYING' | 'FINISHED' | 'ABANDONED'
  version: number
  humanSeat: number
  seats: GameSeat[]
  state: GameState
  /** null 表示本局从未开启托管。 */
  autopilot?: AutopilotView | null
  canConfigure: boolean
  createdAt: string
  updatedAt: string
  moves: GameMove[]
  job?: GameJob | null
  result?: string
  simulated?: boolean
  /** 联机模式；旧存档缺失时按 SOLO 处理。 */
  arena?: Arena
  /** 请求者在引擎中的席位；SOLO 等于 humanSeat。 */
  mySeat?: number
  /** 当前回合是否由自动策略执行（AI 席位、系统代管或托管）。 */
  turnAutomated?: boolean
  /** 当前回合截止时刻；null 表示未启用回合时限。 */
  turnDeadline?: string | null
  /** 服务端计算的当前回合剩余毫秒；旧后端缺失时前端按 turnSeconds 回落。 */
  turnRemainingMs?: number
  /** 掉线判定阈值（秒）；SOLO 为 0。 */
  offlineSeconds?: number
  /** 回合时限（秒）；0 表示关闭。 */
  turnSeconds?: number
  /** 我的席位累计回合超时次数。 */
  timeoutCount?: number
  /** 回合超时判负/代管的阈值（默认 3）。 */
  timeoutLimit?: number
  /** 我的席位被系统代走的步数。 */
  hostedSteps?: number
  /** 我的主结果；进行中为 null。 */
  myOutcome?: Outcome | null
  /** 终局原因码；进行中为 null。 */
  endReason?: EndReason | null
  /** 是否计入天梯分；未结算为 null。 */
  rated?: boolean | null
  /** 本局积分变化；未计分为 null。 */
  ratingDelta?: number | null
  /** 结算后积分；未计分为 null。 */
  ratingAfter?: number | null
  /** 不计分原因；计分或未结算为 null。 */
  unratedReason?: UnratedReason | null
}

/** 与 frames 按数组位置一一对应，seq 不一定等于动作数量。 */
export interface GameReplayEvent {
  seq: number
  eventType: 'INITIAL' | 'ACTION' | 'SETTINGS' | 'ABANDON'
  ruleVersion: string
  configVersion: number
  move?: GameMove
  randomEvent?: { dice?: number; diceValues?: number[] }
  effects?: MonopolyEffect[]
}

/** 仅结束后公开的已校验摘要与候选分布；不包含私有思考链。 */
export interface GameDecisionAnswer {
  actionId: string
  summary?: string
  probabilities?: Record<string, number>
  confidence?: number
}
export interface GameDecisionDetail {
  text?: GameDecisionAnswer
  decision?: GameDecisionAnswer
  textFailure?: string
  decisionFailure?: string
  candidates?: { id: string; action: GameAction }[]
}
export interface GameReplay {
  match: GameMatch
  frames: GameState[]
  events: GameReplayEvent[]
  decisions: { seq: number; detail: GameDecisionDetail }[]
}

/** estimated 为估算计量；actualRequest 缺省表示在途、尚未确认。 */
export interface GameCall {
  id: number
  userName: string
  model: string
  requestedModel?: string
  actualModelKnown?: boolean
  actualRequest?: boolean
  estimated?: boolean
  requestId?: string
  configVersion?: number
  jobId?: string
  provider: string
  status: string
  inputTokens: number
  outputTokens: number
  latencyMs: number
  message: string
  createdAt: string
  simulated?: boolean
}

/** 每用户额度，管理员不自动豁免，用量只由服务端写入。 */
export interface GameQuota {
  dailyCalls: number
  dailyTokens: number
  rpm: number
  concurrency: number
  usedCalls: number
  usedTokens: number
}
export const gameQuotaBounds = {
  dailyCalls: { min: 1, max: 100000 },
  dailyTokens: { min: 1024, max: 1000000000 },
  rpm: { min: 1, max: 600 },
  concurrency: { min: 1, max: 8 },
} as const
