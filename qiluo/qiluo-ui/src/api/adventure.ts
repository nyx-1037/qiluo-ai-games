import { gameRequest } from './game'
import type { ApiResponse } from '@/types/api'
import type { AbandonAdventure, AdventureAction, AdventureContentPage, AdventureMatch, AdventureScript, CreateAdventure } from '@/types/adventure'

/** 复用游戏专用无重试请求实例；401、服务繁忙与业务错误仍由统一拦截器处理。 */
const base = '/game/adventures'
const path = (id: string) => `${base}/${encodeURIComponent(id)}`
export const listAdventureScripts = (signal?: AbortSignal) => gameRequest.get<ApiResponse<AdventureScript[]>>(`${base}/scripts`, { signal })
export const getAdventure = (id: string, signal?: AbortSignal) => gameRequest.get<ApiResponse<AdventureMatch>>(path(id), { signal })
export const getAdventureUpdates = (id: string, signal?: AbortSignal) => gameRequest.get<ApiResponse<AdventureMatch>>(`${path(id)}/updates`, { signal })
/** 只读正文游标分页不会创建或重新执行模型任务。 */
export const getAdventureContent = (id: string, afterSeq = -1, limit = 20, signal?: AbortSignal) => gameRequest.get<ApiResponse<AdventureContentPage>>(`${path(id)}/content`, { params: { afterSeq, limit }, signal })
export const createAdventure = (data: CreateAdventure, signal?: AbortSignal) => gameRequest.post<ApiResponse<AdventureMatch>>(base, {
  commandId: data.commandId, scriptId: data.scriptId,
  world: { name: data.world.name, genre: data.world.genre, role: data.world.role, lore: data.world.lore, exclusions: data.world.exclusions },
  length: data.length, textModelId: data.textModelId, useModel: data.useModel,
}, { signal })
export const actAdventure = (id: string, data: AdventureAction, signal?: AbortSignal) => gameRequest.post<ApiResponse<AdventureMatch>>(`${path(id)}/actions`, {
  commandId: data.commandId, expectedVersion: data.expectedVersion, choiceId: data.choiceId, text: data.text,
}, { signal })
export const abandonAdventure = (id: string, data: AbandonAdventure, signal?: AbortSignal) => gameRequest.post<ApiResponse<AdventureMatch>>(`${path(id)}/abandon`, {
  commandId: data.commandId, expectedVersion: data.expectedVersion,
}, { signal })
