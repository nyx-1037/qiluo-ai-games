import type { AiMode, CreateMatch, GameAgent, GameModel, ReasoningEffort } from '../types/game'
import { catalog } from './fixtures'
import { command, ensure, integer, MockError, object, text } from './protocol'

const effortValues = ['none', 'minimal', 'low', 'medium', 'high']
const effort = (value: unknown) => value == null || value === '' || (typeof value === 'string' && effortValues.includes(value))

export function agentInput(input: unknown): GameAgent {
  const data = object(input)
  ensure(text(data.name, 40) && text(data.avatar, 40) && /^[a-zA-Z0-9_-]+$/.test(data.avatar) && text(data.personality, 40), '智能体名称、头像及性格须符合四十字限制')
  const description = data.description ?? ''
  ensure(typeof description === 'string' && description.length <= 500 && integer(data.difficulty, 1, 5), '智能体描述或难度不合法')
  for (const id of [data.id, data.textModelId, data.decisionModelId]) ensure(id == null || integer(id, 1, Number.MAX_SAFE_INTEGER), '编号不合法')
  return {
    ...(data.id == null ? {} : { id: data.id as number }),
    name: data.name, avatar: data.avatar, personality: data.personality, description,
    difficulty: data.difficulty, textModelId: data.textModelId as number | null | undefined ?? null,
    decisionModelId: data.decisionModelId as number | null | undefined ?? null,
  }
}

export function settingsInput(input: unknown): { mode: AiMode; reasoningEffort: string; thinkingEnabled: boolean } {
  const data = object(input)
  ensure(['HYBRID', 'TEXT_ONLY', 'DECISION_ONLY'].includes(String(data.mode)), '未知 AI 模式')
  ensure(effort(data.reasoningEffort) && (data.thinkingEnabled == null || typeof data.thinkingEnabled === 'boolean'), '思考参数不合法')
  return { mode: data.mode as AiMode, reasoningEffort: data.reasoningEffort as string | undefined ?? '', thinkingEnabled: data.thinkingEnabled === true }
}

export function createInput(input: unknown): CreateMatch {
  const data = object(input)
  const game = catalog.find((item) => item.type === data.gameType)
  ensure(game, '未知游戏类型')
  ensure(game.type !== 'ADVENTURE', '文字冒险请使用专用开局接口')
  ensure(Array.isArray(data.agents) && data.agents.length >= game.minAi && data.agents.length <= game.maxAi, '智能体席位数量不合法')
  ensure(['HUMAN', 'AI', 'RANDOM'].includes(String(data.firstPlayer)), '先手设置不合法')
  return { commandId: command(data.commandId), gameType: game.type, agents: data.agents.map(agentInput), firstPlayer: data.firstPlayer as CreateMatch['firstPlayer'], ...settingsInput(data) }
}

/** 永远丢弃输入凭证正文，只保留是否配置的模拟标志。 */
export function modelInput(input: unknown, previous?: GameModel): GameModel {
  const data = object(input)
  const allowed = ['id', 'version', 'name', 'kind', 'provider', 'baseUrl', 'model', 'enabled', 'credentialType', 'credential', 'configured', 'structuredOutput', 'thinkingType', 'reasoningEffort', 'thinkingEnabled', 'maxTokens', 'contextTokens', 'timeoutSeconds', 'defaultModel', 'temperature', 'thinkingBudget', 'reasoningEfforts']
  ensure(Object.keys(data).every((key) => allowed.includes(key)), '不允许额外模型参数')
  ensure(text(data.name, 60) && text(data.model, 100), '模型名称与标识不能为空')
  ensure(['TEXT', 'DECISION'].includes(String(data.kind)) && ['OPENAI', 'TYPESAFE', 'ALIYUN'].includes(String(data.provider)), '模型种类或提供方不合法')
  ensure(data.kind === 'TEXT' ? data.provider === 'OPENAI' : data.provider !== 'OPENAI', '模型种类与协议不匹配')
  ensure(['ENV', 'ENCRYPTED'].includes(String(data.credentialType)), '凭证类型不合法')
  const credential = data.credential ?? ''
  ensure(typeof credential === 'string' && credential.length <= 4096, '凭证字段不合法')
  ensure(text(data.baseUrl, 500), '模型端点不合法')
  let endpoint: URL
  try { endpoint = new URL(data.baseUrl) } catch { throw new MockError(400, '模拟模型端点格式错误') }
  ensure(['http:', 'https:'].includes(endpoint.protocol) && !endpoint.username && !endpoint.password && !endpoint.search && !endpoint.hash, '端点不能包含凭证、查询参数或片段')
  ensure(['JSON_SCHEMA', 'JSON_OBJECT', 'TEXT'].includes(String(data.structuredOutput)), '输出格式不合法')
  ensure(['NONE', 'REASONING_EFFORT', 'ENABLE_THINKING'].includes(String(data.thinkingType)), '思考类型不合法')
  ensure(typeof data.enabled === 'boolean' && typeof data.thinkingEnabled === 'boolean' && effort(data.reasoningEffort), '模型开关不合法')
  ensure(integer(data.maxTokens, 16, 8192) && integer(data.contextTokens, 256, 32768) && integer(data.timeoutSeconds, 1, 40), '模型令牌或超时限制不合法')
  const textModel = data.kind === 'TEXT'
  const defaultModel = data.defaultModel ?? previous?.defaultModel ?? false
  const temperature = data.temperature ?? previous?.temperature
  const thinkingBudget = data.thinkingBudget ?? previous?.thinkingBudget ?? 0
  const reasoningEfforts = data.reasoningEfforts ?? previous?.reasoningEfforts ?? (data.thinkingType === 'REASONING_EFFORT' ? ['low', 'medium', 'high'] : [])
  const preferred = data.reasoningEffort ?? ''
  ensure(typeof defaultModel === 'boolean' && (!defaultModel || data.enabled), '默认模型必须开放')
  ensure(textModel || data.thinkingType === 'NONE', 'System One 不支持文本思考参数')
  ensure(temperature == null || (textModel && typeof temperature === 'number' && Number.isFinite(temperature) && temperature >= 0 && temperature <= 2), '温度参数不符合模型协议')
  ensure(integer(thinkingBudget, 0, data.maxTokens) && (thinkingBudget === 0 || (textModel && data.thinkingType === 'ENABLE_THINKING')), '思考预算不合法')
  ensure(Array.isArray(reasoningEfforts) && reasoningEfforts.length <= 5 && reasoningEfforts.every((value) => typeof value === 'string' && effortValues.includes(value)) && new Set(reasoningEfforts).size === reasoningEfforts.length, '思考等级配置无效')
  ensure(data.thinkingType === 'REASONING_EFFORT' || reasoningEfforts.length === 0, '当前模型不支持推理等级')
  ensure(preferred === '' || (data.thinkingType === 'REASONING_EFFORT' && reasoningEfforts.includes(preferred)), '默认等级未在模型能力中声明')
  const configured = credential.length > 0 || previous?.configured === true
  return {
    name: data.name, model: data.model, kind: data.kind as GameModel['kind'], provider: data.provider as GameModel['provider'],
    baseUrl: data.baseUrl, enabled: data.enabled, credentialType: data.credentialType as GameModel['credentialType'],
    credential: configured ? '******' : '', configured, structuredOutput: data.structuredOutput as GameModel['structuredOutput'],
    thinkingType: data.thinkingType as GameModel['thinkingType'], reasoningEffort: preferred as string,
    thinkingEnabled: data.thinkingEnabled, maxTokens: data.maxTokens, contextTokens: data.contextTokens,
    timeoutSeconds: data.timeoutSeconds, version: (previous?.version ?? -1) + 1,
    defaultModel, temperature: temperature as number | undefined, thinkingBudget, reasoningEfforts: reasoningEfforts as ReasoningEffort[],
  }
}
