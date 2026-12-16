import type { MenuItem } from '../types/api'
import type { GameAgent, GameCatalog, GameModel, GameQuota, GameType } from '../types/game'
import { PRESET_AGENTS } from '../constants/agents'
import type { Arena, EndReason, MatchStatus, Outcome, UnratedReason, Visibility } from '../types/lobby'

/** 所有种子均为公开模拟数据，不读取环境变量、真实凭证或网络资源。 */
export const scenarios = ['normal', 'slow', 'timeout', 'invalid', 'quota', 'offline', 'near-win', 'near-loss', 'estimated', 'model-alias', 'no-default',
  'monopoly-buy', 'monopoly-auction', 'monopoly-trade', 'monopoly-debt', 'monopoly-jail', 'monopoly-build', 'monopoly-transfer',
  'lobby-offline', 'lobby-no-join'] as const
export type Scenario = typeof scenarios[number]
export type MockUser = 'mock-admin' | 'mock-player'
/** 两个模拟账号的固定用户编号；好友与邀请接口只处理这两个真实账号。 */
export const mockUserIds: Record<MockUser, number> = { 'mock-admin': 1, 'mock-player': 2 }
/** 两个模拟账号的公开资料：显示昵称与头像；不暴露登录账号。 */
export const mockProfiles: Record<MockUser, { name: string; avatar: string | null }> = {
  'mock-admin': { name: '模拟管理员（simulated）', avatar: null },
  'mock-player': { name: '模拟玩家（simulated）', avatar: null },
}
/**
 * 真人/模拟席位无头像时按契约投影为 null（由 PlayerAvatar 回落首字徽章），AI 席位仍保留头像键。
 * GameSeat.avatar 的静态类型暂为 string，因此集中在此收口，避免各处散落类型断言。
 */
export const seatAvatar = (value: string | null): string => value as unknown as string
export const playerPermissions = ['game:plaza:list', 'game:agent:list', 'game:agent:add', 'game:agent:edit', 'game:agent:remove', 'game:match:query', 'game:match:play']

export const catalog: GameCatalog[] = [
  { type: 'GOMOKU', ruleVersion: 'gomoku-free-15-v1', name: '五子棋', subtitle: '本地模拟 · simulated', description: '15 × 15 自由五子棋，所有对手均为本地规则模拟。', players: '2 人', duration: '5–15 分钟', minAi: 1, maxAi: 1, rules: ['黑棋先行，轮流落子。', '横、竖或斜向连续至少五子获胜；满盘无五子为和棋。'], multiplayer: { available: true, reason: '', players: [2], variants: [], defaultVariant: '', variantPlayers: {}, turnSeconds: null, rated: true, ranked: true } },
  { type: 'DOUDIZHU', ruleVersion: 'doudizhu-classic-v1', name: '斗地主', subtitle: '本地模拟 · simulated', description: '一位玩家与两位本地模拟对手进行叫分、出牌与结算。', players: '3 人', duration: '5–15 分钟', minAi: 2, maxAi: 2, rules: ['每人十七张，三张底牌归地主；叫三分立即确定地主，全不叫重新发牌。', '支持单、对、三带、顺子、连对、飞机、四带二、炸弹与王炸。', '飞机单翅可带对子但不与主体同点，对翅须为不同点数的对子；四带二单牌可带一对。', '连续两家不出后重置领出；地主或任一农民先出完即结束，结算包含春天倍数。'], multiplayer: { available: true, reason: '', players: [3], variants: [], defaultVariant: '', variantPlayers: {}, turnSeconds: null, rated: true, ranked: true } },
  { type: 'AEROPLANE', ruleVersion: 'aeroplane-qiluo-v1', name: '飞行棋', subtitle: '本地模拟 · simulated', description: '每方四架飞机，骰子完全由本地模拟服务产生。', players: '2–4 人', duration: '10–25 分钟', minAi: 1, maxAi: 3, rules: ['六点从机场起飞至零；六点奖励掷骰，连续三次六点跳过本回合。', '相对格余四为三且加四小于五十二时跳四格，每步仅跳一次；十八至三十为捷径。', '只撞最终公共落点；超过五十七反弹；全部抵达五十七获胜。'], multiplayer: { available: true, reason: '', players: [2, 3, 4], variants: [], defaultVariant: '', variantPlayers: {}, turnSeconds: null, rated: true, ranked: true } },
  { type: 'MONOPOLY', ruleVersion: 'monopoly-qiluo-classic-v1', name: '海湾大亨', subtitle: '本地模拟 · simulated', description: '经典大富翁公开协议的 UI 开发模拟：四十格海湾地图、地产交易与债务救援，不连接真实模型。', players: '2–4 人', duration: '45–120 分钟', minAi: 1, maxAi: 3, rules: ['每人初始 1500 游戏币，经过出发港获得 200；金额以整数 cent 记账。', '拒买立即轮流竞拍，建设须完整色组并均匀建设；抵押与交易均收取规则费用。', '监狱、卡牌、债务与破产均有独立决策阶段，最后存活玩家获胜。', 'simulated：用于界面开发；卡组和建房申请采用简化模拟，不替代服务端权威规则。'], multiplayer: { available: true, reason: '', players: [2, 3, 4], variants: [], defaultVariant: '', variantPlayers: {}, turnSeconds: 300, rated: true, ranked: true } },
  { type: 'XIANGQI', ruleVersion: 'xiangqi-qiluo-classic-v1', name: '中国象棋', subtitle: '楚河汉界 · simulated', description: '标准三十二子棋盘，选子预览、将军提示与棋谱回放；对手为本地模拟策略。', players: '1 人 + 1 AI', duration: '15–40 分钟', minAi: 1, maxAi: 1, rules: ['红方先行，马腿象眼、九宫河界、炮隔子吃子，将帅不得照面。', '不能自陷将军，将死或困毙判负，可认输与回放。', 'simulated：规则模拟用于界面验证，不替代服务端循环局面裁决。'], multiplayer: { available: true, reason: '', players: [2], variants: [], defaultVariant: '', variantPlayers: {}, turnSeconds: 300, rated: true, ranked: true } },
  { type: 'GO', ruleVersion: 'go-qiluo-v1', name: '围棋', subtitle: '本地模拟 · simulated', description: '9 / 13 / 19 路可选；本地模拟提供最小可玩引擎（落子、提子、虚着与认输），规则以服务端为准。', players: '1 人 + 1 AI', duration: '10–60 分钟', minAi: 1, maxAi: 1, defaultVariant: '9', rules: ['黑棋先行，交替落子；禁止自杀与立即回提。', '连续两次虚着进入终局，按棋子与围空数子。', 'simulated：目录与入口用于界面验证，对局规则以服务端为准。'], variants: [
    { value: '9', label: '9 路 · 快棋', description: '节奏紧凑，适合快速对局。' },
    { value: '13', label: '13 路 · 中盘', description: '兼顾布局与战斗。' },
    { value: '19', label: '19 路 · 标准', description: '完整标准棋盘。' },
  ], multiplayer: { available: true, reason: '', players: [2], variants: ['9', '13', '19'], defaultVariant: '9', variantPlayers: {}, turnSeconds: 300, rated: true, ranked: true } },
  { type: 'CHECKERS', ruleVersion: 'checkers-qiluo-v1', name: '跳棋', subtitle: '本地模拟 · simulated', description: '中国跳棋与 8×8 国际跳棋双形态；本地模拟提供最小可玩引擎（走子/跳跃/强制吃子与升王），规则以服务端为准。', players: '1 人 + 1 AI', duration: '10–30 分钟', minAi: 1, maxAi: 1, defaultVariant: 'CN', rules: ['中国跳棋 2 人对角开局，先填满对方阵地者胜。', '国际跳棋强制吃子、连吃与升王。', 'simulated：目录与入口用于界面验证，对局规则以服务端为准。'], variants: [
    { value: 'CN', label: '中国跳棋 · 六角星盘', description: '2 人对角，弹珠先填满对方阵地者胜。' },
    { value: 'INTL', label: '国际跳棋 · 8×8', description: '斜向走子、强制连吃、升王。' },
  ], multiplayer: { available: true, reason: '', players: [2], variants: ['CN', 'INTL'], defaultVariant: 'CN', variantPlayers: {}, turnSeconds: null, rated: true, ranked: true } },
  { type: 'WEREWOLF', ruleVersion: 'werewolf-qiluo-v1', name: 'AI 狼人杀', subtitle: '本地模拟 · simulated', description: '6 / 8 人村庄局；模拟目录标记为多人修复中，只保留人机房与排行榜页签。', players: '1 人 + 5–7 AI', duration: '15–30 分钟', minAi: 5, maxAi: 7, defaultVariant: '6', rules: ['6 人局 2 狼人、8 人局 3 狼人，身份由服务端随机分配。', '夜间按狼人、预言家、女巫依次行动；白天发言后投票放逐。', 'simulated：多人暂未开放，目录原因原样展示。'], variants: [
    { value: '6', label: '6 人局 · 2 狼人', description: '1 预言家、1 女巫、2 村民。' },
    { value: '8', label: '8 人局 · 3 狼人', description: '1 预言家、1 女巫、3 村民。' },
  ], multiplayer: { available: false, reason: '联机修复中', players: [6, 8], variants: ['6', '8'], defaultVariant: '6', variantPlayers: { '6': 6, '8': 8 }, turnSeconds: null, rated: false, ranked: true } },
  { type: 'ADVENTURE', ruleVersion: 'adventure-qiluo-v1', name: '文字冒险', subtitle: '万象故事 · 私人世界', description: '从原创剧本出发，探索有目标、有状态和多结局的故事；模拟模式不调用真实模型。', players: '单人冒险', duration: '短篇 / 三章标准篇', minAi: 0, maxAi: 0, rules: ['选择内置剧本，或定义私人世界观；模型生成与内置文本明确标识。', '点选行动或描述意图，规则决定代价、线索和进度，不接受玩家指定成功结果。', 'simulated：使用本地文本演示，不代表真实生成、内容审核或上线合规。'], multiplayer: { available: false, reason: '文字冒险为单人叙事，不设联机与排行榜', players: [], variants: [], defaultVariant: '', variantPlayers: {}, turnSeconds: null, rated: false, ranked: false } },
]

/* ---------- 联机大厅种子：两个公开房 + 榜单 + 历史 + 会话 ---------- */

export interface LobbyRoomSeed {
  code: string
  gameType: GameType
  players: number
  variant: string
  visibility: Visibility
  aiFill: boolean
  /** 首位成员是房主；其余为已经入座的模拟玩家。 */
  members: { name: string; avatar: string | null; ready: boolean }[]
  ageSeconds: number
}

/** 两个公开房：不同游戏、不同人数上限；012345 专门验证前导 0。 */
export const lobbyRoomSeeds: LobbyRoomSeed[] = [
  { code: '482916', gameType: 'AEROPLANE', players: 4, variant: '', visibility: 'PUBLIC', aiFill: true,
    members: [{ name: '棋友阿岚', avatar: null, ready: true }, { name: '玩家三号', avatar: null, ready: true }], ageSeconds: 180 },
  { code: '012345', gameType: 'XIANGQI', players: 2, variant: '', visibility: 'PUBLIC', aiFill: false,
    members: [{ name: '玩家四号', avatar: null, ready: true }], ageSeconds: 60 },
]

export interface RankSeed {
  name: string
  avatar: string | null
  rating: number
  played: number
  wins: number
  losses: number
  draws: number
  aiWins: number
}

/** 榜单种子；CHECKERS/WEREWOLF 故意为空，用于演示“暂无上榜玩家”。 */
export const leaderboardSeeds: Partial<Record<GameType, { rated: RankSeed[]; ai: RankSeed[] }>> = {
  GOMOKU: {
    rated: [
      { name: '棋友青岚', avatar: null, rating: 1382, played: 24, wins: 18, losses: 4, draws: 2, aiWins: 0 },
      { name: '棋友白露', avatar: null, rating: 1320, played: 21, wins: 15, losses: 5, draws: 1, aiWins: 0 },
      { name: '棋友长风', avatar: null, rating: 1288, played: 19, wins: 12, losses: 6, draws: 1, aiWins: 0 },
      { name: '棋友远山', avatar: null, rating: 1264, played: 17, wins: 10, losses: 6, draws: 1, aiWins: 0 },
      { name: '棋友微雨', avatar: null, rating: 1222, played: 14, wins: 7, losses: 6, draws: 1, aiWins: 0 },
      { name: '棋友小满', avatar: null, rating: 1188, played: 12, wins: 5, losses: 6, draws: 1, aiWins: 0 },
    ],
    ai: [
      { name: '棋友青岚', avatar: null, rating: 0, played: 16, wins: 12, losses: 3, draws: 1, aiWins: 12 },
      { name: '棋友白露', avatar: null, rating: 0, played: 14, wins: 9, losses: 4, draws: 1, aiWins: 9 },
      { name: '棋友长风', avatar: null, rating: 0, played: 11, wins: 7, losses: 4, draws: 0, aiWins: 7 },
      { name: '棋友远山', avatar: null, rating: 0, played: 9, wins: 5, losses: 4, draws: 0, aiWins: 5 },
    ],
  },
  XIANGQI: {
    rated: [
      { name: '棋友陈舟', avatar: null, rating: 1316, played: 18, wins: 12, losses: 5, draws: 1, aiWins: 0 },
      { name: '棋友胡杨', avatar: null, rating: 1274, played: 15, wins: 9, losses: 5, draws: 1, aiWins: 0 },
      { name: '棋友林间', avatar: null, rating: 1240, played: 13, wins: 7, losses: 5, draws: 1, aiWins: 0 },
      { name: '棋友石桥', avatar: null, rating: 1204, played: 10, wins: 5, losses: 5, draws: 0, aiWins: 0 },
    ],
    ai: [
      { name: '棋友陈舟', avatar: null, rating: 0, played: 8, wins: 5, losses: 3, draws: 0, aiWins: 5 },
      { name: '棋友胡杨', avatar: null, rating: 0, played: 6, wins: 3, losses: 3, draws: 0, aiWins: 3 },
    ],
  },
  AEROPLANE: {
    rated: [
      { name: '棋友南星', avatar: null, rating: 1296, played: 16, wins: 10, losses: 5, draws: 1, aiWins: 0 },
      { name: '棋友北辰', avatar: null, rating: 1258, played: 12, wins: 7, losses: 4, draws: 1, aiWins: 0 },
      { name: '棋友云帆', avatar: null, rating: 1210, played: 9, wins: 4, losses: 4, draws: 1, aiWins: 0 },
    ],
    ai: [
      { name: '棋友南星', avatar: null, rating: 0, played: 10, wins: 6, losses: 3, draws: 1, aiWins: 6 },
      { name: '棋友北辰', avatar: null, rating: 0, played: 8, wins: 5, losses: 3, draws: 0, aiWins: 5 },
      { name: '棋友云帆', avatar: null, rating: 0, played: 7, wins: 3, losses: 4, draws: 0, aiWins: 3 },
    ],
  },
  DOUDIZHU: {
    rated: [
      { name: '棋友花椒', avatar: null, rating: 1302, played: 20, wins: 12, losses: 7, draws: 1, aiWins: 0 },
      { name: '棋友青豆', avatar: null, rating: 1266, played: 16, wins: 9, losses: 6, draws: 1, aiWins: 0 },
      { name: '棋友米线', avatar: null, rating: 1228, played: 11, wins: 6, losses: 5, draws: 0, aiWins: 0 },
    ],
    ai: [
      { name: '棋友花椒', avatar: null, rating: 0, played: 12, wins: 8, losses: 4, draws: 0, aiWins: 8 },
      { name: '棋友青豆', avatar: null, rating: 0, played: 9, wins: 5, losses: 4, draws: 0, aiWins: 5 },
    ],
  },
  MONOPOLY: {
    rated: [
      { name: '棋友海港', avatar: null, rating: 1284, played: 8, wins: 5, losses: 3, draws: 0, aiWins: 0 },
      { name: '棋友灯塔', avatar: null, rating: 1236, played: 6, wins: 3, losses: 3, draws: 0, aiWins: 0 },
    ],
    ai: [{ name: '棋友海港', avatar: null, rating: 0, played: 5, wins: 3, losses: 2, draws: 0, aiWins: 3 }],
  },
  GO: {
    rated: [
      { name: '棋友松风', avatar: null, rating: 1332, played: 17, wins: 12, losses: 4, draws: 1, aiWins: 0 },
      { name: '棋友竹影', avatar: null, rating: 1276, played: 13, wins: 8, losses: 4, draws: 1, aiWins: 0 },
      { name: '棋友泉声', avatar: null, rating: 1194, played: 8, wins: 3, losses: 5, draws: 0, aiWins: 0 },
    ],
    ai: [{ name: '棋友松风', avatar: null, rating: 0, played: 6, wins: 4, losses: 2, draws: 0, aiWins: 4 }],
  },
  CHECKERS: { rated: [], ai: [] },
  WEREWOLF: { rated: [], ai: [] },
}

export interface RatingSeed {
  rating: number
  ratedGames: number
  ratedPlayed: number
  ratedWins: number
  ratedLosses: number
  ratedDraws: number
  aiPlayed: number
  aiWins: number
  aiLosses: number
  aiDraws: number
}

/** 排行榜与定级按游戏隔离：仅 GOMOKU 有历史数据，其余游戏无记录（缺省 = 1200 / 0 场，定级中、不上榜）。 */
export const ratingSeeds: Record<MockUser, Partial<Record<GameType, RatingSeed>>> = {
  'mock-player': { GOMOKU: { rating: 1236, ratedGames: 3, ratedPlayed: 3, ratedWins: 2, ratedLosses: 1, ratedDraws: 0, aiPlayed: 9, aiWins: 4, aiLosses: 4, aiDraws: 1 } },
  'mock-admin': { GOMOKU: { rating: 1244, ratedGames: 6, ratedPlayed: 6, ratedWins: 4, ratedLosses: 2, ratedDraws: 0, aiPlayed: 5, aiWins: 3, aiLosses: 2, aiDraws: 0 } },
}

export interface HistorySeed {
  id: string
  gameType: GameType | 'ADVENTURE'
  variant?: string
  variantLabel?: string
  arena: Arena
  source: 'ROOM' | 'MATCH' | null
  status: MatchStatus
  outcome: Outcome | null
  endReason: EndReason | null
  mySeat: number | null
  seatCount: number | null
  opponents: string[]
  opponentCount?: number
  moveCount: number | null
  durationMs: number
  ageMinutes: number
  rated: boolean | null
  ratingDelta: number | null
  ratingAfter: number | null
  unratedReason: UnratedReason | null
  title?: string
  chapter?: number
}

export const historySeeds: Record<MockUser, HistorySeed[]> = {
  'mock-player': [
    { id: 'simulated-session-solo', gameType: 'GOMOKU', arena: 'SOLO', source: null, status: 'PLAYING', outcome: null, endReason: null,
      mySeat: 0, seatCount: 1, opponents: [], moveCount: 12, durationMs: 300000, ageMinutes: 4, rated: null, ratingDelta: null, ratingAfter: null, unratedReason: null },
    { id: 'simulated-history-xiangqi', gameType: 'XIANGQI', arena: 'MULTI', source: 'ROOM', status: 'FINISHED', outcome: 'WIN', endReason: 'NORMAL',
      mySeat: 0, seatCount: 2, opponents: ['玩家二号'], moveCount: 8, durationMs: 1080000, ageMinutes: 90, rated: true, ratingDelta: 18, ratingAfter: 1254, unratedReason: null },
    { id: 'simulated-history-aeroplane', gameType: 'AEROPLANE', arena: 'SOLO', source: null, status: 'FINISHED', outcome: 'LOSS', endReason: 'NORMAL',
      mySeat: 0, seatCount: 2, opponents: [], moveCount: 68, durationMs: 900000, ageMinutes: 240, rated: false, ratingDelta: null, ratingAfter: null, unratedReason: 'SINGLE_HUMAN' },
    { id: 'simulated-history-doudizhu', gameType: 'DOUDIZHU', arena: 'SOLO', source: null, status: 'ABANDONED', outcome: 'UNFINISHED', endReason: 'ABANDONED',
      mySeat: 0, seatCount: 3, opponents: [], moveCount: 9, durationMs: 300000, ageMinutes: 1500, rated: false, ratingDelta: null, ratingAfter: null, unratedReason: 'SINGLE_HUMAN' },
    { id: 'simulated-history-monopoly', gameType: 'MONOPOLY', arena: 'MULTI', source: 'MATCH', status: 'FINISHED', outcome: 'DRAW', endReason: 'NORMAL',
      mySeat: 2, seatCount: 4, opponents: ['玩家二号', '玩家三号', '玩家四号'], opponentCount: 3, moveCount: 120, durationMs: 3600000, ageMinutes: 3000, rated: true, ratingDelta: 0, ratingAfter: 1236, unratedReason: null },
    { id: 'simulated-adventure', gameType: 'ADVENTURE', arena: 'SOLO', source: null, status: 'FINISHED', outcome: null, endReason: null,
      mySeat: null, seatCount: null, opponents: [], moveCount: null, durationMs: 600000, ageMinutes: 45, rated: null, ratingDelta: null, ratingAfter: null, unratedReason: null,
      title: '雾港来信', chapter: 2 },
  ],
  'mock-admin': [
    { id: 'simulated-session-multi-1', gameType: 'GOMOKU', arena: 'MULTI', source: 'ROOM', status: 'PLAYING', outcome: null, endReason: null,
      mySeat: 0, seatCount: 2, opponents: ['玩家二号'], moveCount: 8, durationMs: 180000, ageMinutes: 1, rated: null, ratingDelta: null, ratingAfter: null, unratedReason: null },
    { id: 'simulated-session-multi-2', gameType: 'XIANGQI', arena: 'MULTI', source: 'MATCH', status: 'PLAYING', outcome: null, endReason: null,
      mySeat: 0, seatCount: 2, opponents: ['玩家三号'], moveCount: 3, durationMs: 120000, ageMinutes: 2, rated: null, ratingDelta: null, ratingAfter: null, unratedReason: null },
    { id: 'simulated-session-solo-admin', gameType: 'GOMOKU', arena: 'SOLO', source: null, status: 'PLAYING', outcome: null, endReason: null,
      mySeat: 0, seatCount: 1, opponents: [], moveCount: 21, durationMs: 480000, ageMinutes: 6, rated: null, ratingDelta: null, ratingAfter: null, unratedReason: null },
    { id: 'simulated-history-admin-doudizhu', gameType: 'DOUDIZHU', arena: 'MULTI', source: 'ROOM', status: 'FINISHED', outcome: 'WIN', endReason: 'NORMAL',
      mySeat: 1, seatCount: 3, opponents: ['玩家二号', '玩家三号'], opponentCount: 2, moveCount: 36, durationMs: 720000, ageMinutes: 120, rated: true, ratingDelta: 16, ratingAfter: 1244, unratedReason: null },
  ],
}

export function seedAgents(): GameAgent[] {
  // 与纯前端版本对齐：10 位预设个人智能体（名称、头像、性格与难度各不相同）。
  return PRESET_AGENTS.map((agent, index) => ({ ...agent, id: index + 1 }))
}

export function seedModels(): GameModel[] {
  const base: GameModel = {
    name: '文本模型（simulated）', kind: 'TEXT', provider: 'OPENAI', baseUrl: 'https://simulated.invalid/v1', model: 'simulated-text',
    enabled: true, credentialType: 'ENV', credential: '', configured: true, structuredOutput: 'JSON_SCHEMA',
    thinkingType: 'REASONING_EFFORT', reasoningEffort: 'low', reasoningEfforts: ['minimal', 'low', 'high'], thinkingEnabled: false,
    defaultModel: true, temperature: 0.7, thinkingBudget: 0, maxTokens: 2048, contextTokens: 8192, timeoutSeconds: 30, version: 0,
  }
  return [
    { ...base, id: 1 },
    { ...base, id: 2, name: '决策模型（simulated）', kind: 'DECISION', provider: 'TYPESAFE', model: 'simulated-decision', baseUrl: 'https://simulated.invalid/v1/systemone', structuredOutput: 'TEXT', thinkingType: 'NONE', reasoningEffort: '', reasoningEfforts: [], temperature: null, timeoutSeconds: 10 },
    { ...base, id: 3, name: '预算思考模型（simulated）', model: 'simulated-thinking', defaultModel: false, structuredOutput: 'JSON_OBJECT', thinkingType: 'ENABLE_THINKING', reasoningEffort: '', reasoningEfforts: [], thinkingEnabled: true, thinkingBudget: 512 },
    { ...base, id: 4, name: '普通文本模型（simulated）', model: 'simulated-plain', defaultModel: false, structuredOutput: 'TEXT', thinkingType: 'NONE', reasoningEffort: '', reasoningEfforts: [], temperature: null },
    { ...base, id: 5, name: '已停用模型（simulated）', model: 'simulated-disabled', enabled: false, defaultModel: false },
  ]
}

export function seedQuota(): GameQuota {
  return { dailyCalls: 1000, dailyTokens: 1000000, rpm: 30, concurrency: 1, usedCalls: 0, usedTokens: 0 }
}

export function gameRoutes(admin: boolean): MenuItem[] {
  const page = (name: string, path: string, component: string, title: string, hidden = false, icon = 'game'): MenuItem => ({
    name, path, component, hidden, meta: { title, icon, noCache: true },
  })
  const routes: MenuItem[] = [{
    name: 'Game', path: '/game', component: 'Layout', redirect: '/game/plaza', alwaysShow: true,
    meta: { title: '游戏空间（模拟）', icon: 'sparkles' },
    children: [
      page('GamePlaza', 'plaza', 'game/plaza/index', '游戏广场', false, 'sparkles'),
      page('GameDetail', 'detail/:gameType', 'game/detail/index', '游戏详情', true),
      page('GamePlay', 'play/:id', 'game/play/index', '游戏对局', true),
      page('AdventureCreate', 'adventure/create', 'game/adventure/index', '冒险工坊', true),
      page('AdventurePlay', 'adventure/play/:id', 'game/adventure/play', '文字冒险', true),
      page('GameAgents', 'agents', 'game/agents/index', '我的智能体', false, 'peoples'),
      page('GameHistory', 'history', 'game/history/index', '对局记录', false, 'log'),
      page('GameLobby', 'lobby', 'game/lobby/index', '联机大厅', false, 'online'),
      page('GameLeaderboard', 'leaderboard', 'game/leaderboard/index', '排行榜', false, 'screen'),
      page('GameRoom', 'room/:id', 'game/room/index', '房间', true, 'online'),
      page('GameFriends', 'friends', 'game/friends/index', '好友', false, 'peoples'),
    ],
  }]
  if (admin) routes.push(
    { name: 'System', path: '/system', component: 'Layout', meta: { title: '系统管理', icon: 'system' }, children: [page('GameModel', 'gameModel', 'system/gameModel/index', '游戏模型（模拟）')] },
    { name: 'Monitor', path: '/monitor', component: 'Layout', meta: { title: '系统监控', icon: 'monitor' }, children: [page('GameAiMonitor', 'gameAi', 'monitor/gameAi/index', 'AI 调用监控（模拟）')] },
  )
  return routes
}
