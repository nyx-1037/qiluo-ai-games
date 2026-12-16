import type { GameModel, ReasoningEffort } from '../types/game'

export function contextTokenLimit(kind: GameModel['kind']) {
  return { min: 256, max: kind === 'TEXT' ? 1_000_000 : 65_536 }
}

/** 已声明等级时默认值必须落在其中；未指定默认值时 medium 优先，否则取声明列表首个。 */
export function defaultReasoningEffort(efforts: readonly ReasoningEffort[] | undefined, preferred = ''): string {
  const list = efforts ?? []
  if (!list.length) return preferred
  if (preferred && list.includes(preferred as ReasoningEffort)) return preferred
  return list.includes('medium') ? 'medium' : list[0]!
}

/** SystemOne 只部署在百炼业务空间专属域名，公共 dashscope 域名仅提供文本兼容接口。 */
export const SYSTEMONE_BASE_HINT = 'https://{WorkspaceId}.cn-beijing.maas.aliyuncs.com/compatible-mode/v1'
export const SYSTEMONE_SINGAPORE_BASE_HINT = 'https://{WorkspaceId}.ap-southeast-1.maas.aliyuncs.com/compatible-mode/v1'
export const SYSTEMONE_TRIAL_BASE = 'https://trial.cn-beijing.maas.aliyuncs.com/compatible-mode/v1'

export function usesPublicDashscopeHost(baseUrl: string): boolean {
  try {
    return /(^|\.)dashscope(-intl)?\.aliyuncs\.com$/i.test(new URL(baseUrl).hostname)
  } catch { return false }
}

/** 业务空间专属域名；当前华北 2 的 /systemone 预检不返回 CORS 头，需提示改用试用域名。 */
export function usesWorkspaceMaasHost(baseUrl: string): boolean {
  try {
    const host = new URL(baseUrl).hostname
    return /\.maas\.aliyuncs\.com$/i.test(host) && !/^trial\./i.test(host)
  } catch { return false }
}
