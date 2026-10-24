/**
 * 分层限流响应守卫
 *
 * 后端限流过滤器返回业务码 429（达到验证线）时：弹全局滑块验证码弹窗，被拦请求排队，
 * 验证通过（POST /captcha/verify 授予信任期）后自动重试一次并放行；
 * 423（已封禁）由 request.ts 直接提示拒绝，不进本守卫。
 */
import { reactive } from 'vue'

import { captchaVerify } from '@/api/login'

/** 弹窗状态（RateLimitCaptchaModal 消费） */
export const rateLimitState = reactive({ visible: false })

type RetryExecutor = (config: unknown) => Promise<unknown>

interface PendingRequest {
  config: unknown
  resolve: (value: unknown) => void
  reject: (reason?: unknown) => void
}

// 重试执行器由 request.ts 注入（axios 实例在此模块不可直接依赖，避免循环引用）
let retryExecutor: RetryExecutor | null = null
let pending: PendingRequest[] = []

export function registerRetryExecutor(executor: RetryExecutor) {
  retryExecutor = executor
}

/**
 * 处理 429 响应：请求入队等待验证，弹窗开启。返回的 Promise 在验证通过并重试后 resolve，
 * 弹窗被取消时 reject（调用方按普通失败处理）。
 */
export function handleCaptchaRequired(config: unknown): Promise<unknown> {
  return new Promise((resolve, reject) => {
    pending.push({ config, resolve, reject })
    rateLimitState.visible = true
  })
}

/**
 * 弹窗内滑块验证成功：消费 ticket 换取信任期；成功则关闭弹窗并逐个重试排队请求，
 * 失败返回 false（弹窗保持，组件换图重滑）。
 */
export async function onRateLimitCaptchaSuccess(result: { ticket: string; uuid: string }): Promise<boolean> {
  try {
    await captchaVerify({ code: result.ticket, uuid: result.uuid })
  } catch {
    // 校验失败提示已由拦截器弹出；ticket 已消耗，重滑
    return false
  }
  rateLimitState.visible = false
  const waiting = pending.splice(0)
  for (const item of waiting) {
    if (retryExecutor) {
      item.resolve(retryExecutor(item.config))
    } else {
      item.reject(new Error('请求重试不可用'))
    }
  }
  return true
}

/** 弹窗被关闭/取消：拒绝全部排队请求（用户可重新操作触发新的验证流程） */
export function cancelRateLimitCaptcha() {
  rateLimitState.visible = false
  const waiting = pending.splice(0)
  for (const item of waiting) {
    item.reject(new Error('安全验证已取消'))
  }
}
