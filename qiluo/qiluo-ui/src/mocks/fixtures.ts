import type { MenuItem } from '../types/api'
import type { GameAgent, GameCatalog, GameModel, GameQuota } from '../types/game'

/** 所有种子均为公开模拟数据，不读取环境变量、真实凭证或网络资源。 */
export const scenarios = ['normal', 'slow', 'timeout', 'invalid', 'quota', 'offline', 'near-win', 'near-loss', 'estimated', 'model-alias', 'no-default',
  'monopoly-buy', 'monopoly-auction', 'monopoly-trade', 'monopoly-debt', 'monopoly-jail', 'monopoly-build', 'monopoly-transfer'] as const
export type Scenario = typeof scenarios[number]
export type MockUser = 'mock-admin' | 'mock-player'
export const playerPermissions = ['game:plaza:list', 'game:agent:list', 'game:agent:add', 'game:agent:edit', 'game:agent:remove', 'game:match:query', 'game:match:play']

export const catalog: GameCatalog[] = [
  { type: 'XIANGQI', ruleVersion: 'xiangqi-qiluo-classic-v1', name: '中国象棋', subtitle: '楚河汉界 · simulated', description: '标准三十二子棋盘，选子预览、将军提示与棋谱回放；对手为本地模拟策略。', players: '1 人 + 1 AI', duration: '15–40 分钟', minAi: 1, maxAi: 1, rules: ['红方先行，马腿象眼、九宫河界、炮隔子吃子，将帅不得照面。', '不能自陷将军，将死或困毙判负，可认输与回放。', 'simulated：规则模拟用于界面验证，不替代服务端循环局面裁决。'] },
  { type: 'GOMOKU', ruleVersion: 'gomoku-free-15-v1', name: '五子棋', subtitle: '本地模拟 · simulated', description: '15 × 15 自由五子棋，所有对手均为本地规则模拟。', players: '2 人', duration: '5–15 分钟', minAi: 1, maxAi: 1, rules: ['黑棋先行，轮流落子。', '横、竖或斜向连续至少五子获胜；满盘无五子为和棋。'] },
  { type: 'DOUDIZHU', ruleVersion: 'doudizhu-classic-v1', name: '斗地主', subtitle: '本地模拟 · simulated', description: '一位玩家与两位本地模拟对手进行叫分、出牌与结算。', players: '3 人', duration: '5–15 分钟', minAi: 2, maxAi: 2, rules: ['每人十七张，三张底牌归地主；叫三分立即确定地主，全不叫重新发牌。', '支持单、对、三带、顺子、连对、飞机、四带二、炸弹与王炸。', '飞机单翅可带对子但不与主体同点，对翅须为不同点数的对子；四带二单牌可带一对。', '连续两家不出后重置领出；地主或任一农民先出完即结束，结算包含春天倍数。'] },
  { type: 'AEROPLANE', ruleVersion: 'aeroplane-qiluo-v1', name: '飞行棋', subtitle: '本地模拟 · simulated', description: '每方四架飞机，骰子完全由本地模拟服务产生。', players: '2–4 人', duration: '10–25 分钟', minAi: 1, maxAi: 3, rules: ['六点从机场起飞至零；六点奖励掷骰，连续三次六点跳过本回合。', '相对格余四为三且加四小于五十二时跳四格，每步仅跳一次；十八至三十为捷径。', '只撞最终公共落点；超过五十七反弹；全部抵达五十七获胜。'] },
  { type: 'MONOPOLY', ruleVersion: 'monopoly-qiluo-classic-v1', name: '海湾大亨', subtitle: '本地模拟 · simulated', description: '经典大富翁公开协议的 UI 开发模拟：四十格海湾地图、地产交易与债务救援，不连接真实模型。', players: '2–4 人', duration: '45–120 分钟', minAi: 1, maxAi: 3, rules: ['每人初始 1500 游戏币，经过出发港获得 200；金额以整数 cent 记账。', '拒买立即轮流竞拍，建设须完整色组并均匀建设；抵押与交易均收取规则费用。', '监狱、卡牌、债务与破产均有独立决策阶段，最后存活玩家获胜。', 'simulated：用于界面开发；卡组和建房申请采用简化模拟，不替代服务端权威规则。'] },
  { type: 'ADVENTURE', ruleVersion: 'adventure-qiluo-v1', name: '文字冒险', subtitle: '万象故事 · 私人世界', description: '从原创剧本出发，探索有目标、有状态和多结局的故事；模拟模式不调用真实模型。', players: '单人冒险', duration: '短篇 / 三章标准篇', minAi: 0, maxAi: 0, rules: ['选择内置剧本，或定义私人世界观；模型生成与内置文本明确标识。', '点选行动或描述意图，规则决定代价、线索和进度，不接受玩家指定成功结果。', 'simulated：使用本地文本演示，不代表真实生成、内容审核或上线合规。'] },
]

export function seedAgents(): GameAgent[] {
  return [
    { id: 1, name: '模拟棋友', avatar: 'orbit', personality: '稳健', description: 'simulated · 本地规则对手，不连接模型', difficulty: 2, textModelId: 1, decisionModelId: 2 },
    { id: 2, name: '模拟搭档', avatar: 'spark', personality: '活泼', description: 'simulated · 仅供联调', difficulty: 2, textModelId: 3, decisionModelId: null },
    { id: 3, name: '模拟领航员', avatar: 'leaf', personality: '耐心', description: 'simulated · 沿用管理员默认配置', difficulty: 1, textModelId: null, decisionModelId: null },
  ]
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
  const page = (name: string, path: string, component: string, title: string, hidden = false): MenuItem => ({
    name, path, component, hidden, meta: { title, icon: 'game', noCache: true },
  })
  const routes: MenuItem[] = [{
    name: 'Game', path: '/game', component: 'Layout', redirect: '/game/plaza', alwaysShow: true,
    meta: { title: '游戏空间（模拟）', icon: 'game' },
    children: [
      page('GamePlaza', 'plaza', 'game/plaza/index', '游戏广场'),
      page('GameDetail', 'detail/:gameType', 'game/detail/index', '游戏详情', true),
      page('GamePlay', 'play/:id', 'game/play/index', '游戏对局', true),
      page('AdventureCreate', 'adventure/create', 'game/adventure/index', '冒险工坊', true),
      page('AdventurePlay', 'adventure/play/:id', 'game/adventure/play', '文字冒险', true),
      page('GameAgents', 'agents', 'game/agents/index', '我的智能体'),
      page('GameHistory', 'history', 'game/history/index', '对局记录'),
    ],
  }]
  if (admin) routes.push(
    { name: 'System', path: '/system', component: 'Layout', meta: { title: '系统管理', icon: 'system' }, children: [page('GameModel', 'gameModel', 'system/gameModel/index', '游戏模型（模拟）')] },
    { name: 'Monitor', path: '/monitor', component: 'Layout', meta: { title: '系统监控', icon: 'monitor' }, children: [page('GameAiMonitor', 'gameAi', 'monitor/gameAi/index', 'AI 调用监控（模拟）')] },
  )
  return routes
}
