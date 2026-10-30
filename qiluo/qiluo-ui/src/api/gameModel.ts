import { gameRequest as request, mapGameResponse } from './game'
import type { ApiResponse } from '@/types/api'
import type { GameCall, GameModel, GameQuota } from '@/types/game'

/** 显式提取 DTO 字段，不回传模拟标识或管理员响应中的其他附加信息。 */
export function modelPayload(model: GameModel): GameModel {
  return {
    id: model.id, version: model.version, name: model.name, kind: model.kind, provider: model.provider,
    baseUrl: model.baseUrl, model: model.model, enabled: model.enabled, credentialType: model.credentialType,
    credential: model.credential, structuredOutput: model.structuredOutput, thinkingType: model.thinkingType,
    reasoningEffort: model.reasoningEffort ?? '', thinkingEnabled: model.thinkingEnabled,
    defaultModel: model.defaultModel, temperature: model.temperature, thinkingBudget: model.thinkingBudget,
    reasoningEfforts: model.reasoningEfforts, maxTokens: model.maxTokens,
    contextTokens: model.contextTokens, timeoutSeconds: model.timeoutSeconds,
  }
}
export const listModels = (signal?: AbortSignal) => mapGameResponse(request.get<ApiResponse<GameModel[]>>('/system/gameModel', { signal }), (models) => models.map((model) => ({ ...model, reasoningEffort: model.reasoningEffort ?? '' })))
export const saveModel = (model: GameModel, signal?: AbortSignal) => model.id != null
  ? request.put<ApiResponse<GameModel>>('/system/gameModel', modelPayload(model), { signal })
  : request.post<ApiResponse<GameModel>>('/system/gameModel', modelPayload(model), { signal })
export const deleteModel = (id: number, signal?: AbortSignal) => request.delete<ApiResponse<null>>(`/system/gameModel/${id}`, { signal })
// 固定测试不接受任意提示；仅显示脱敏消息，不显示供应商内部响应。
export const testModel = (id: number, signal?: AbortSignal) => request.post<ApiResponse<unknown>>(`/system/gameModel/${id}/test`, undefined, { signal })
export const listGameCalls = (signal?: AbortSignal) => request.get<ApiResponse<GameCall[]>>('/monitor/gameAi/calls', { signal })
export const getGameQuota = (signal?: AbortSignal) => request.get<ApiResponse<GameQuota>>('/monitor/gameAi/quota', { signal })
export const saveGameQuota = (quota: GameQuota, signal?: AbortSignal) => request.put<ApiResponse<GameQuota>>('/monitor/gameAi/quota', {
  dailyCalls: quota.dailyCalls, dailyTokens: quota.dailyTokens, rpm: quota.rpm, concurrency: quota.concurrency,
  usedCalls: quota.usedCalls, usedTokens: quota.usedTokens,
}, { signal })
