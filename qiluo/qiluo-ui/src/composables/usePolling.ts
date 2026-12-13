import { getCurrentScope, onScopeDispose, ref, watch, type Ref } from 'vue'

export interface PollingTickContext {
  /** 本次请求发起时页面是否不可见；用于给心跳端点带 hidden 标记。 */
  hidden: boolean
}

export interface PollingErrorContext {
  /** 连续瞬时故障次数（从 1 开始）；业务错误固定为第 1 次。 */
  attempt: number
  /** 下一次重试前的等待毫秒；业务错误为 0（链路已停止）。 */
  delayMs: number
}

export interface PollingOptions {
  /** 可见时周期。 */
  intervalMs: number
  /** 隐藏时低周期；默认 intervalMs×5，且不小于 15000。 */
  hiddenIntervalMs?: number
  /** 启动时立即执行一次；否则等第一个周期。 */
  immediate?: boolean
  enabled: Readonly<Ref<boolean>>
  tick: (ctx: PollingTickContext) => Promise<'continue' | 'stop'>
  onError?: (error: unknown, ctx: PollingErrorContext) => void
}

export interface PollingHandle {
  start(): void
  stop(): void
  refreshNow(): void
  active: Ref<boolean>
}

/** 瞬时故障退避：2s → 4s → 8s → 15s 封顶；成功后清零。 */
const BACKOFF_MS = [2000, 4000, 8000, 15000] as const
const BACKOFF_CAP_MS = 15000
const MIN_HIDDEN_INTERVAL_MS = 15000

function hiddenNow(): boolean {
  return typeof document !== 'undefined' && document.hidden === true
}

function failureStatus(error: unknown): number | undefined {
  return (error as { response?: { status?: number } })?.response?.status
}

function errorCode(error: unknown): string | undefined {
  return (error as { code?: string })?.code
}

/** 瞬时故障：网络中断、超时、5xx、429/423；其余状态（400/403/404/409 等）由调用方决定去留。 */
export function isTransientPollingError(error: unknown): boolean {
  const status = failureStatus(error)
  if (status === 429 || status === 423 || (status !== undefined && status >= 500 && status < 600)) return true
  const code = errorCode(error)
  return code === 'ERR_NETWORK' || code === 'ECONNABORTED' || code === 'ETIMEDOUT'
}

function isAbortError(error: unknown): boolean {
  if (errorCode(error) === 'ERR_CANCELED') return true
  return error instanceof Error && error.name === 'AbortError'
}

function backoffFor(attempt: number): number {
  return BACKOFF_MS[Math.min(attempt, BACKOFF_MS.length) - 1] ?? BACKOFF_CAP_MS
}

/**
 * 通用串行轮询器：同一时刻只有一条请求；页面隐藏时降为低频心跳，恢复可见立即同步；
 * 瞬时故障按 2s→4s→8s→15s 退避，浏览器 online 事件立即重试并清零退避；
 * 业务错误交给 onError 后停止，不再自动回调。停止后迟到结果被丢弃。
 *
 * 调用方在 onMounted 调用 start()，在 onBeforeUnmount（或依赖的作用域销毁）自动清理；
 * tick 内不做并发保护，串行与生命周期由此处负责。
 */
export function usePolling(options: PollingOptions): PollingHandle {
  const active = ref(false)
  const hiddenIntervalMs = options.hiddenIntervalMs ?? Math.max(options.intervalMs * 5, MIN_HIDDEN_INTERVAL_MS)
  let wanted = false
  let listening = false
  let disposed = false
  /** 真实的在途 tick；跨 stop/start 也不允许并发，只有 tick 结算才清零。 */
  let pending = false
  let refreshQueued = false
  let attempts = 0
  let epoch = 0
  let timer: ReturnType<typeof setTimeout> | undefined

  const intervalFor = (hidden: boolean) => hidden ? hiddenIntervalMs : options.intervalMs

  function clearTimer() {
    if (timer !== undefined) {
      clearTimeout(timer)
      timer = undefined
    }
  }

  function schedule(delay: number) {
    clearTimer()
    if (!active.value || disposed) return
    timer = setTimeout(() => {
      timer = undefined
      void run()
    }, Math.max(0, delay))
  }

  /** 停止调度并作废在途结果；不改变 wanted，供 enabled 暂停复用。 */
  function pause() {
    active.value = false
    clearTimer()
    epoch += 1
    refreshQueued = false
  }

  function report(error: unknown, attempt: number, delayMs: number) {
    try {
      options.onError?.(error, { attempt, delayMs })
    } catch {
      // 调用方回调异常不改变轮询状态，避免吞掉后续重试。
    }
  }

  async function run() {
    if (!active.value || pending || disposed || !options.enabled.value) return
    clearTimer()
    const ticket = epoch
    const hidden = hiddenNow()
    pending = true
    let nextDelay: number | undefined
    let halted = false
    try {
      const result = await options.tick({ hidden })
      if (ticket !== epoch || disposed) return
      if (result === 'stop') {
        halted = true
        wanted = false
        pause()
        return
      }
      attempts = 0
      nextDelay = intervalFor(hiddenNow())
    } catch (error) {
      if (ticket !== epoch || disposed || isAbortError(error)) return
      if (isTransientPollingError(error)) {
        attempts += 1
        const delay = backoffFor(attempts)
        report(error, attempts, delay)
        nextDelay = delay
      } else {
        report(error, attempts + 1, 0)
        halted = true
        wanted = false
        pause()
      }
    } finally {
      pending = false
      if (ticket === epoch && !halted) {
        if (!active.value || disposed) return
        if (refreshQueued) {
          refreshQueued = false
          clearTimer()
          void run()
        } else if (nextDelay !== undefined) {
          schedule(nextDelay)
        }
      } else if (active.value && !disposed && !halted) {
        // stop/暂停后已重新启动：旧请求结算前不允许并发，结算后立刻补一次同步。
        refreshQueued = false
        void run()
      }
    }
  }

  function start() {
    if (disposed) return
    if (wanted && active.value) return
    wanted = true
    attach()
    if (!options.enabled.value) return
    active.value = true
    attempts = 0
    clearTimer()
    if (options.immediate) void run()
    else schedule(intervalFor(hiddenNow()))
  }

  function stop() {
    wanted = false
    pause()
  }

  /** 手动同步：清零退避立即执行；在途时排到当前请求结束之后，绝不并发重叠。 */
  function refreshNow() {
    if (disposed || !wanted || !options.enabled.value) return
    attempts = 0
    if (pending) {
      refreshQueued = true
      return
    }
    clearTimer()
    void run()
  }

  function onVisibility() {
    if (!wanted || !options.enabled.value || disposed) return
    if (hiddenNow()) {
      clearTimer()
      schedule(hiddenIntervalMs)
    } else refreshNow()
  }

  function onOnline() {
    if (!wanted || !options.enabled.value || disposed) return
    attempts = 0
    if (pending) {
      refreshQueued = true
      return
    }
    clearTimer()
    void run()
  }

  function attach() {
    if (listening || disposed) return
    listening = true
    if (typeof document !== 'undefined') document.addEventListener('visibilitychange', onVisibility)
    if (typeof window !== 'undefined') window.addEventListener('online', onOnline)
  }

  function detach() {
    if (!listening) return
    listening = false
    if (typeof document !== 'undefined') document.removeEventListener('visibilitychange', onVisibility)
    if (typeof window !== 'undefined') window.removeEventListener('online', onOnline)
  }

  watch(options.enabled, (enabled) => {
    if (disposed) return
    if (!enabled) {
      pause()
      return
    }
    if (!wanted) return
    active.value = true
    attempts = 0
    if (pending) {
      refreshQueued = true
      return
    }
    clearTimer()
    void run()
  }, { flush: 'sync' })

  if (getCurrentScope()) {
    onScopeDispose(() => {
      disposed = true
      wanted = false
      pause()
      detach()
    })
  }

  return { start, stop, refreshNow, active }
}
