import type { ApiResponse } from '../types/api'

export class MockError extends Error {
  readonly status: number
  constructor(status: number, message: string) { super(message); this.status = status }
}
export function ensure(value: unknown, message: string, status = 400): asserts value {
  if (!value) throw new MockError(status, message)
}
export function object(value: unknown): Record<string, unknown> {
  ensure(value !== null && typeof value === 'object' && !Array.isArray(value), '请求需要 JSON 对象')
  return value as Record<string, unknown>
}
export function integer(value: unknown, min: number, max: number): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= min && value <= max
}
export function text(value: unknown, max = 200): value is string {
  return typeof value === 'string' && value.trim().length > 0 && value.length <= max
}
export function command(value: unknown): string {
  ensure(typeof value === 'string' && /^[a-zA-Z0-9_-]{1,64}$/.test(value), 'commandId 须为一至六十四个英文字母、数字、下划线或连字符')
  return value
}
/** 按键排序，重试不受 JSON 字段顺序影响；不将敏感输入写入日志。 */
export function signature(value: unknown): string {
  if (Array.isArray(value)) return `[${value.map(signature).join(',')}]`
  if (value !== null && typeof value === 'object') {
    const record = value as Record<string, unknown>
    return `{${Object.keys(record).sort().map((key) => `${JSON.stringify(key)}:${signature(record[key])}`).join(',')}}`
  }
  return JSON.stringify(value) ?? 'null'
}
export interface MockResponse { status: number; body: ApiResponse }
export function success(data: unknown = null, extra: Record<string, unknown> = {}): MockResponse {
  return { status: 200, body: structuredClone({ code: 200, msg: '本地模拟成功（simulated，不联网、不计真实费用）', data, ...extra, simulated: true }) }
}
export function failure(error: unknown): MockResponse {
  const status = error instanceof MockError ? error.status : 500
  return { status, body: { code: status, msg: `simulated · ${error instanceof MockError ? error.message : '模拟服务暂时繁忙'}`, data: null, simulated: true } }
}
