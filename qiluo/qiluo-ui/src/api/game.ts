import axios, { type AxiosRequestConfig } from 'axios'
import { getToken, removeToken } from '@/utils/auth'
import type { ApiResponse } from '@/types/api'
import type { AdventureMatch } from '@/types/adventure'
import type { CreateMatch, GameAction, GameAgent, GameCatalog, GameMatch, GameModel, GameReplay, GameType, MatchSettings } from '@/types/game'

/** 游戏请求独立处理真实 HTTP 状态与业务码，不让限流重试隐式创建付费任务。 */
const client = axios.create({ baseURL: import.meta.env.VITE_APP_BASE_API, timeout: 30000 })
/** silent 只关闭全局 Toast；HTTP 状态与错误对象照常抛给调用方（轮询自绘连接条）。 */
export interface GameRequestConfig extends AxiosRequestConfig {
  silent?: boolean
}
client.interceptors.request.use((config) => {
  const token = getToken()
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})
/** 请求失败对象形状：兼容 AxiosError 与业务码错误，不引入 any。 */
interface GameFailure {
  response?: { status?: number; data?: { msg?: unknown } }
  code?: string
  config?: GameRequestConfig
  /** 业务码错误标记：HTTP 200 但 body.code != 200，保持 body.msg 原文。 */
  business?: boolean
}
/** 服务端 4xx 原文上限：超长文本视为异常，回落中文兜底。 */
const MAX_SERVER_ERROR_TEXT = 200
/** HTTP 4xx 中文兜底：避免把 axios 英文 message 暴露给用户。 */
const CLIENT_ERROR_FALLBACK: Record<number, string> = {
  400: '操作失败，请稍后重试',
  403: '没有执行此操作的权限，请返回已授权的页面',
  404: '记录不存在或已清理，请返回列表刷新',
  409: '对局或配置已变化，请同步最新状态；在途任务或飞机移动完成后再试',
}

/**
 * 用中文 message 重建错误对象：调用方拿到的 error.message 恒为中文，
 * 同时保留 response.status / response.data / code / config 供状态分支与原文读取。
 */
function localizedFailure(error: unknown, message: string): Error {
  const source = error as GameFailure | null
  const response = source?.response
  return Object.assign(new Error(message), {
    response: response ? { status: response.status, data: response.data } : undefined,
    code: source?.code,
    config: source?.config,
    ...(source?.business === true ? { business: true } : {}),
  })
}

function rejectRequest(error: unknown): Promise<never> {
  if (axios.isCancel(error)) return Promise.reject(error)
  const message = gameErrorText(error)
  const status = (error as GameFailure | null)?.response?.status
  const config = (error as GameFailure | null)?.config
  if (status === 401) {
    removeToken()
    if (location.pathname !== '/login') location.assign(`/login?redirect=${encodeURIComponent(location.pathname + location.search)}`)
  }
  if (config?.silent !== true) window.$message?.error(message)
  return Promise.reject(localizedFailure(error, message))
}
client.interceptors.response.use((response) => {
  const body = response.data as ApiResponse<unknown>
  if (body.code !== 200) {
    // 业务码错误保留 body.msg 原文：附带 data.msg 与 business 标记，避免被 HTTP 4xx 兜底覆盖。
    const business = Object.assign(new Error(typeof body.msg === 'string' && body.msg ? body.msg : '请求失败'), {
      response: { status: body.code, data: { msg: body.msg } },
      config: response.config,
      business: true,
    })
    return rejectRequest(business)
  }
  return response
}, rejectRequest)
export const gameRequest = {
  async get<T>(url: string, config?: AxiosRequestConfig): Promise<T> { return (await client.get<T>(url, config)).data },
  async post<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> { return (await client.post<T>(url, data, config)).data },
  async put<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> { return (await client.put<T>(url, data, config)).data },
  async delete<T>(url: string, config?: AxiosRequestConfig): Promise<T> { return (await client.delete<T>(url, config)).data },
}

/** 只发送契约字段，避免把模拟标志或响应投影回传给严格 DTO。 */
export function normalizeAgent(agent: GameAgent): GameAgent {
  return { id: agent.id, name: agent.name, avatar: agent.avatar, personality: agent.personality,
    description: agent.description ?? '', difficulty: agent.difficulty,
    textModelId: agent.textModelId ?? null, decisionModelId: agent.decisionModelId ?? null }
}
export const normalizeMatch = (match: GameMatch): GameMatch => ({ ...match, reasoningEffort: match.reasoningEffort ?? '' })
export async function mapGameResponse<T, U>(response: Promise<ApiResponse<T>>, transform: (data: T) => U): Promise<ApiResponse<U>> {
  const result = await response
  return { ...result, data: transform(gameData(result)) }
}
const path = (id: string) => `/game/matches/${encodeURIComponent(id)}`
const matchResponse = (response: Promise<ApiResponse<GameMatch>>) => mapGameResponse(response, normalizeMatch)
export const listCatalog = (signal?: AbortSignal) => gameRequest.get<ApiResponse<GameCatalog[]>>('/game/catalog', { signal })
export const getCatalog = (type: GameType | 'ADVENTURE', signal?: AbortSignal) => gameRequest.get<ApiResponse<GameCatalog>>(`/game/catalog/${type}`, { signal })
export const listGameModels = (signal?: AbortSignal) => mapGameResponse(gameRequest.get<ApiResponse<GameModel[]>>('/game/models', { signal }), (models) => models.map((model) => ({ ...model, reasoningEffort: model.reasoningEffort ?? '' })))
export const listAgents = (signal?: AbortSignal) => mapGameResponse(gameRequest.get<ApiResponse<GameAgent[]>>('/game/agents', { signal }), (agents) => agents.map(normalizeAgent))
export const saveAgent = (agent: GameAgent, signal?: AbortSignal) => mapGameResponse(agent.id != null
  ? gameRequest.put<ApiResponse<GameAgent>>('/game/agents', normalizeAgent(agent), { signal })
  : gameRequest.post<ApiResponse<GameAgent>>('/game/agents', normalizeAgent(agent), { signal }), normalizeAgent)
export const deleteAgent = (id: number, signal?: AbortSignal) => gameRequest.delete<ApiResponse<null>>(`/game/agents/${id}`, { signal })
export type ListedMatch = GameMatch | AdventureMatch
export const listMatches = (signal?: AbortSignal) => mapGameResponse(gameRequest.get<ApiResponse<ListedMatch[]>>('/game/matches', { signal }), (matches) => matches.map((match) => match.gameType === 'ADVENTURE' ? match : normalizeMatch(match)))
export const createMatch = (data: CreateMatch, signal?: AbortSignal) => matchResponse(gameRequest.post<ApiResponse<GameMatch>>('/game/matches', {
  commandId: data.commandId, gameType: data.gameType, firstPlayer: data.firstPlayer,
  agents: data.agents.map(normalizeAgent), mode: data.mode,
  reasoningEffort: data.reasoningEffort ?? '', thinkingEnabled: data.thinkingEnabled,
  variant: data.variant ?? '',
}, { signal }))
export const getMatch = (id: string, signal?: AbortSignal, config: GameRequestConfig = {}) => matchResponse(gameRequest.get<ApiResponse<GameMatch>>(path(id), { ...config, signal }))
export const getMatchUpdates = (id: string, afterSeq: number, signal?: AbortSignal, config: GameRequestConfig = {}) => matchResponse(gameRequest.get<ApiResponse<GameMatch>>(`${path(id)}/updates`, { ...config, params: { afterSeq }, signal }))
export const submitAction = (id: string, data: { commandId: string; expectedVersion: number; action: GameAction }, signal?: AbortSignal, config: GameRequestConfig = {}) => matchResponse(gameRequest.post<ApiResponse<GameMatch>>(`${path(id)}/actions`, data, { ...config, signal }))
export const requestAiTurn = (id: string, expectedVersion: number, signal?: AbortSignal, config: GameRequestConfig = {}) => matchResponse(gameRequest.post<ApiResponse<GameMatch>>(`${path(id)}/ai-turns`, { expectedVersion }, { ...config, signal }))
/** 托管开关由服务端按版本守卫且天然幂等：只发送契约字段，不携带命令编号。 */
export const setAutopilot = (id: string, data: { expectedVersion: number; enabled: boolean; agentId?: number }, signal?: AbortSignal) => matchResponse(gameRequest.post<ApiResponse<GameMatch>>(`${path(id)}/autopilot`, data, { signal }))
export const changeMatchSettings = (id: string, data: MatchSettings, signal?: AbortSignal) => matchResponse(gameRequest.post<ApiResponse<GameMatch>>(`${path(id)}/settings`, {
  commandId: data.commandId, expectedVersion: data.expectedVersion, mode: data.mode,
  reasoningEffort: data.reasoningEffort ?? '', thinkingEnabled: data.thinkingEnabled,
  agents: data.agents?.map(normalizeAgent),
}, { signal }))
export const abandonMatch = (id: string, signal?: AbortSignal) => matchResponse(gameRequest.post<ApiResponse<GameMatch>>(`${path(id)}/abandon`, undefined, { signal }))
export const getReplay = (id: string, signal?: AbortSignal) => mapGameResponse(gameRequest.get<ApiResponse<GameReplay>>(`${path(id)}/replay`, { signal }), (replay) => ({ ...replay, match: normalizeMatch(replay.match) }))

/** 不把缺失数据静默转换为空列表或成功页面。 */
export function gameData<T>(response: ApiResponse<T>): T {
  if (response.data == null) throw new Error('服务端未返回完整数据，请刷新重试')
  return response.data
}

/** 业务码错误只有 message；真实 HTTP 错误需从响应体读取服务端原文。 */
function serverErrorText(error: unknown): string {
  const msg = (error as GameFailure | null)?.response?.data?.msg
  if (typeof msg === 'string' && msg) return msg
  return error instanceof Error ? error.message : ''
}

/** HTTP 4xx 服务端中文原文：必须是 trim 后非空且不超过 200 字的字符串，按纯文本使用。 */
function readableServerText(error: unknown): string {
  const msg = (error as GameFailure | null)?.response?.data?.msg
  if (typeof msg !== 'string') return ''
  const trimmed = msg.trim()
  return trimmed && trimmed.length <= MAX_SERVER_ERROR_TEXT ? trimmed : ''
}

/** 页面保留可重试提示，认证跳转由统一拦截器处理。 */
export function gameErrorText(error: unknown): string {
  const failure = error as GameFailure | null
  const status = failure?.response?.status
  if (status === 401) return '登录已过期，请重新登录后继续'
  if (status === 429) return '请求过于频繁，正在自动重试'
  if (status === 423) {
    const minutes = /(\d+)\s*分钟/.exec(serverErrorText(error))
    return minutes ? `访问受限，约 ${minutes[1]} 分钟后恢复` : '访问受限，正在等待限制解除'
  }
  if (status && status >= 500 && status < 600) return '系统暂时繁忙，请稍后同步重试'
  // 业务码错误（HTTP 200 且 body.code != 200）保持服务端 msg 原文。
  if (failure?.business === true) return serverErrorText(error) || '操作失败，请稍后重试'
  // 其余 HTTP 4xx 优先展示服务端中文 msg，缺失/非字符串/超长回落对应中文兜底。
  if (status && status >= 400 && status < 500) {
    return readableServerText(error) || CLIENT_ERROR_FALLBACK[status] || '操作失败，请稍后重试'
  }
  if (failure?.code === 'ERR_NETWORK') return '网络连接中断，请先同步状态，未确认的操作请勿重复提交'
  if (failure?.code === 'ECONNABORTED' || failure?.code === 'ETIMEDOUT') return '请求超时，操作结果尚未确认，请先同步最新状态'
  return serverErrorText(error) || '暂时无法连接，请稍后重试'
}
