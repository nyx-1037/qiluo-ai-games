// 系统监控扩展接口（数据清理）
import request from '@/utils/request'
import type { ApiResponse } from '@/types/api'

// 库表体量信息（行数为 InnoDB 估算值，大小为字节）
export interface CleanupTableInfo {
  tableName?: string
  tableComment?: string
  tableRows?: number
  dataLength?: number
  indexLength?: number
  totalSize?: number
  [key: string]: unknown
}

// 清理目标（key 对应 sys_config 策略键 sys.cleanup.<key>，值为保留天数，0 停用）
export interface CleanupTarget {
  key?: string
  tableName?: string
  description?: string
  retainDays?: number
  enabled?: boolean
  [key: string]: unknown
}

// 全库表体量清单
export function getCleanupTables() {
  return request.get<ApiResponse<CleanupTableInfo[]>>('/monitor/cleanup/tables')
}

// 已注册清理目标清单
export function getCleanupTargets() {
  return request.get<ApiResponse<CleanupTarget[]>>('/monitor/cleanup/targets')
}

// 修改清理策略（保留天数，0 为停用）
export function updateCleanupPolicy(key: string, retainDays: number) {
  return request.put<ApiResponse<null>>(`/monitor/cleanup/policy/${key}`, null, {
    params: { retainDays },
  })
}

// 立即执行清理（keys 为空执行全部已启用目标），返回 key → 删除行数（-1 为跳过）
export function runCleanup(keys?: string[]) {
  return request.post<ApiResponse<Record<string, number>>>('/monitor/cleanup/run', keys ?? [])
}

// ============ 访问限流（分层限流管控） ============

// 角色 RPM 配置项（rpm=null 表示未单独配置，跟随 defaultRpm；0 为不限流）
export interface RoleRateLimit {
  roleId?: number
  roleName?: string
  roleKey?: string
  status?: string
  rpm?: number | null
  [key: string]: unknown
}

// 限流配置：全局阈值 + 角色列表（阈值均为整数；captchaRatio/banRatio 为 RPM 的百分比；黑白名单分号分隔支持 * 通配）
export interface RateLimitConfig {
  enabled?: boolean
  defaultRpm?: number
  ipRpm?: number
  captchaRatio?: number
  banRatio?: number
  banMinutes?: number
  captchaPassMinutes?: number
  ipWhitelist?: string
  ipBlacklist?: string
  roles?: RoleRateLimit[]
  [key: string]: unknown
}

// 活跃封禁记录（type: user/ip，value 为用户ID或IP地址；实时扫描非历史台账）
export interface RateLimitBan {
  type?: string
  value?: string
  banTime?: string
  remainSeconds?: number
  [key: string]: unknown
}

// 查询限流配置（全局阈值 + 全部角色）
export function getRateLimitConfig() {
  return request.get<ApiResponse<RateLimitConfig>>('/monitor/ratelimit/config')
}

// 保存限流配置（全局阈值 + 各角色 RPM，写 sys_config 即时生效）
export function updateRateLimitConfig(data: RateLimitConfig) {
  return request.put<ApiResponse<null>>('/monitor/ratelimit/config', data)
}

// 查询当前活跃封禁
export function listRateLimitBans() {
  return request.get<ApiResponse<RateLimitBan[]>>('/monitor/ratelimit/bans')
}

// 手动解禁（type: user/ip）
export function unbanRateLimit(type: string, value: string) {
  return request.delete<ApiResponse<null>>(`/monitor/ratelimit/bans/${type}/${encodeURIComponent(value)}`)
}

// 限流日志（type 对应 RATE_LIMIT_LOG_TYPE：1 验证码挑战 / 2 临时封禁 / 3 黑名单拒绝）
export interface RateLimitLog {
  logId?: number
  type?: string
  userName?: string
  ipaddr?: string
  uri?: string
  msg?: string
  logTime?: string
  [key: string]: unknown
}

// 查询限流日志（分页）
export function listRateLimitLogs(params: {
  pageNum?: number
  pageSize?: number
  type?: string
  userName?: string
  ipaddr?: string
}) {
  return request.list<RateLimitLog>('/monitor/ratelimit/log/list', { params })
}

// 清空限流日志
export function cleanRateLimitLogs() {
  return request.delete<ApiResponse<null>>('/monitor/ratelimit/log/clean')
}
