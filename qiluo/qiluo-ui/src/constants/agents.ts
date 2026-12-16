import type { GameAgent } from '../types/game'

/** 头像与性格预设；新增预设时只需在这里扩展，编辑器与头像组件共用。 */
export const AGENT_AVATARS = ['orbit', 'spark', 'calm', 'stone', 'dew', 'ember', 'tide', 'nova', 'bloom', 'frost'] as const
export type AgentAvatarKey = typeof AGENT_AVATARS[number]

export const AGENT_PERSONALITIES = ['稳健', '活泼', '耐心', '谨慎', '细腻', '激进', '大局', '奇想', '温和', '冷峻'] as const

export type AgentPreset = Omit<GameAgent, 'id'>

/** 十位本地预设搭档；id 由 seedData / 迁移逻辑分配，不在此硬编码。 */
export const PRESET_AGENTS: readonly AgentPreset[] = [
  { name: '苔原', avatar: 'orbit', personality: '稳健', description: '擅长中盘缠斗，落子前会先补齐自己的弱点。', difficulty: 2, textModelId: null, decisionModelId: null },
  { name: '纸鸢', avatar: 'spark', personality: '活泼', description: '偏爱主动进攻，也愿意在劣势时尝试变化。', difficulty: 3, textModelId: null, decisionModelId: null },
  { name: '青禾', avatar: 'calm', personality: '耐心', description: '喜欢把局面拖入细水长流的节奏，等对手先着急。', difficulty: 1, textModelId: null, decisionModelId: null },
  { name: '玄石', avatar: 'stone', personality: '谨慎', description: '先算清风险再行动，很少被短期诱惑带走。', difficulty: 3, textModelId: null, decisionModelId: null },
  { name: '白露', avatar: 'dew', personality: '细腻', description: '擅长读牌与试探，喜欢用小幅变化积累优势。', difficulty: 4, textModelId: null, decisionModelId: null },
  { name: '赤霄', avatar: 'ember', personality: '激进', description: '节奏快、压迫强，愿意用风险换取主动权。', difficulty: 4, textModelId: null, decisionModelId: null },
  { name: '观澜', avatar: 'tide', personality: '大局', description: '先看整盘走势再决定局部得失，擅长长线经营。', difficulty: 5, textModelId: null, decisionModelId: null },
  { name: '星野', avatar: 'nova', personality: '奇想', description: '不按常理出牌，偶尔用意外变化打破僵局。', difficulty: 3, textModelId: null, decisionModelId: null },
  { name: '木樨', avatar: 'bloom', personality: '温和', description: '不急于求成，愿意在均势里等对手先犯错。', difficulty: 2, textModelId: null, decisionModelId: null },
  { name: '霜见', avatar: 'frost', personality: '冷峻', description: '计算精确、出手果断，擅长抓住一次机会结束对局。', difficulty: 5, textModelId: null, decisionModelId: null },
]

/** 没有任何个人智能体时的托管兜底人设；不写入个人智能体列表。 */
export const FALLBACK_HOST_AGENT: AgentPreset = {
  name: '七洛托管',
  avatar: 'orbit',
  personality: '稳健',
  description: '在本地代打你的席位，只使用该席位可见的信息与合法候选。',
  difficulty: 3,
  textModelId: null,
  decisionModelId: null,
}
