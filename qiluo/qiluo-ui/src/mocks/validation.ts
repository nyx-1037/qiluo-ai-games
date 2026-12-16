import type { AiMode, CreateMatch, GameAgent, GameModel, ReasoningEffort } from '../types/game'
import type { AiFillRequest, CreateRoomRequest, JoinRoomRequest, QueueRequest, ReadyRequest } from '../types/lobby'
import { catalog } from './fixtures'
import { command, ensure, integer, MockError, object, text } from './protocol'

const effortValues = ['none', 'minimal', 'low', 'medium', 'high']
const effort = (value: unknown) => value == null || value === '' || (typeof value === 'string' && effortValues.includes(value))
const keys = (data: Record<string, unknown>, allowed: string[]) => ensure(Object.keys(data).every((key) => allowed.includes(key)), '请求包含不允许的字段')
const variantValue = (value: unknown) => value == null || (typeof value === 'string' && /^[a-zA-Z0-9_-]{0,16}$/.test(value))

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
  ensure(variantValue(data.variant), '不支持的游戏变体')
  return { commandId: command(data.commandId), gameType: game.type, agents: data.agents.map(agentInput), firstPlayer: data.firstPlayer as CreateMatch['firstPlayer'],
    variant: typeof data.variant === 'string' ? data.variant : '', ...settingsInput(data) }
}

/** 好友与邀请请求体 FriendTarget：仅允许 userId 一个键且必须是安全整数，未知键/字符串数字/浮点一律 400。 */
export function friendTargetInput(input: unknown): { userId: number } {
  ensure(input !== null && typeof input === 'object' && !Array.isArray(input), '请求参数或动作格式不符合契约')
  const data = input as Record<string, unknown>
  ensure(Object.keys(data).length === 1 && Object.hasOwn(data, 'userId'), '请求参数或动作格式不符合契约')
  ensure(typeof data.userId === 'number' && Number.isSafeInteger(data.userId), '请求参数或动作格式不符合契约')
  return { userId: Number(data.userId) }
}

/** 路径编号按 Java Long 语义解析：仅十进制整数（可负）且落在安全整数范围内；≤0 交给业务按不存在处理。 */
export function pathId(value: string): number {
  ensure(/^-?\d{1,19}$/.test(value), '请求参数或动作格式不符合契约')
  const parsed = Number(value)
  ensure(Number.isSafeInteger(parsed), '请求参数或动作格式不符合契约')
  return parsed
}

/** 建房：严格键集 + 枚举/人数/变体形状校验；是否开放联机由大厅按目录元数据裁决。 */
export function createRoomInput(input: unknown): CreateRoomRequest {
  const data = object(input)
  keys(data, ['gameType', 'visibility', 'players', 'variant', 'aiFill'])
  const game = catalog.find((item) => item.type === data.gameType)
  ensure(game && game.type !== 'ADVENTURE', '未知游戏类型')
  ensure(data.visibility === 'PUBLIC' || data.visibility === 'PRIVATE', '房间可见性不合法')
  ensure(data.players == null || integer(data.players, 2, 8), '该游戏不支持该人数联机')
  ensure(variantValue(data.variant), '不支持的游戏变体')
  ensure(data.aiFill == null || typeof data.aiFill === 'boolean', 'AI 补位开关不合法')
  return { gameType: game.type as CreateRoomRequest['gameType'], visibility: data.visibility, players: data.players as number | undefined,
    variant: data.variant as string | undefined, aiFill: data.aiFill === true }
}

/** 房间号必须是字符串，保留前导 0；数字、空格、长度不符一律拒绝。 */
export function joinRoomInput(input: unknown): JoinRoomRequest {
  const data = object(input)
  keys(data, ['code'])
  ensure(typeof data.code === 'string' && /^\d{6}$/.test(data.code), '房间号须为 6 位数字')
  return { code: data.code }
}

export function readyInput(input: unknown): ReadyRequest {
  const data = object(input)
  keys(data, ['ready'])
  ensure(data.ready == null || typeof data.ready === 'boolean', '准备状态不合法')
  return { ready: data.ready === true }
}

export function aiFillInput(input: unknown): AiFillRequest {
  const data = object(input)
  keys(data, ['enabled'])
  ensure(data.enabled == null || typeof data.enabled === 'boolean', 'AI 补位开关不合法')
  return { enabled: data.enabled === true }
}

export function queueInput(input: unknown): QueueRequest {
  const data = object(input)
  keys(data, ['gameType', 'variant', 'players'])
  const game = catalog.find((item) => item.type === data.gameType)
  ensure(game && game.type !== 'ADVENTURE', '未知游戏类型')
  ensure(variantValue(data.variant), '不支持的游戏变体')
  ensure(data.players == null || integer(data.players, 2, 8), '该游戏不支持该人数联机')
  return { gameType: game.type as QueueRequest['gameType'], variant: data.variant as string | undefined, players: data.players as number | undefined }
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
