/** 游戏 API 契约：生产与本地模拟共用，身份、随机结果与胜负由服务端确认。 */
export type GameType = 'GOMOKU' | 'DOUDIZHU' | 'AEROPLANE' | 'MONOPOLY' | 'XIANGQI'
export type AiMode = 'HYBRID' | 'TEXT_ONLY' | 'DECISION_ONLY'
export type AiPhase = 'QUEUED' | 'ANALYZING' | 'DECIDING' | 'COMPLETED' | 'FALLBACK' | 'CANCELLED'
export type ReasoningEffort = 'none' | 'minimal' | 'low' | 'medium' | 'high'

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

/** 玩家只提交动作意图，不提交骰子点数或胜负。 */
export interface GameAction extends Partial<MonopolyTradeInput> {
  type: 'PLACE' | 'BID' | 'PLAY' | 'PASS' | 'ROLL' | 'MOVE' | 'XIANGQI_MOVE' | 'XIANGQI_RESIGN' | MonopolyActionType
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
}

/** 进行中仅公开动作，moves 是最近至多一百条，不是完整回放。 */
export interface GameMove {
  seq: number
  seat: number
  text: string
  action: GameAction
  source: string
  createdAt: string
}

export interface GameJob {
  id: string
  phase: AiPhase
  source: string
  message: string
  startedAt: string
  elapsedMs: number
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
  canConfigure: boolean
  createdAt: string
  updatedAt: string
  moves: GameMove[]
  job?: GameJob | null
  result?: string
  simulated?: boolean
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
