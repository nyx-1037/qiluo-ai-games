import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick, ref } from 'vue'
import { usePolling, type PollingOptions } from '@/composables/usePolling'

/** 轮询器只依赖 Vue 响应式与全局定时器；用无 DOM 的 EventTarget 替身驱动可见性与网络事件。 */
const flush = async () => { await nextTick(); await vi.advanceTimersByTimeAsync(0); await nextTick() }
const deferred = <T,>() => {
  let resolve!: (value: T) => void
  let reject!: (error: unknown) => void
  const promise = new Promise<T>((complete, fail) => { resolve = complete; reject = fail })
  return { promise, resolve, reject }
}
const networkError = () => Object.assign(new Error('网络中断'), { code: 'ERR_NETWORK' })
const statusError = (status: number) => Object.assign(new Error(`HTTP ${status}`), { response: { status } })

let doc: EventTarget & { hidden: boolean }
let win: EventTarget
beforeEach(() => {
  vi.useFakeTimers()
  doc = Object.assign(new EventTarget(), { hidden: false })
  win = new EventTarget()
  vi.stubGlobal('document', doc)
  vi.stubGlobal('window', win)
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})
function hide() { doc.hidden = true; doc.dispatchEvent(new Event('visibilitychange')) }
function show() { doc.hidden = false; doc.dispatchEvent(new Event('visibilitychange')) }
function goOnline() { win.dispatchEvent(new Event('online')) }
function startPolling(overrides: Partial<PollingOptions> & Pick<PollingOptions, 'tick'>) {
  const enabled = overrides.enabled ?? ref(true)
  const polling = usePolling({ intervalMs: 1000, immediate: true, enabled, ...overrides })
  polling.start()
  return { polling, enabled }
}

describe('usePolling', () => {
  it('可见时按周期串行执行，并把 hidden=false 传给 tick', async () => {
    const tick = vi.fn(async () => 'continue' as const)
    const { polling } = startPolling({ tick })
    await flush()
    expect(tick).toHaveBeenCalledTimes(1)
    expect(tick).toHaveBeenLastCalledWith({ hidden: false })
    expect(polling.active.value).toBe(true)
    await vi.advanceTimersByTimeAsync(1000)
    expect(tick).toHaveBeenCalledTimes(2)
  })

  it('上一次请求未完成时绝不再发下一次', async () => {
    const first = deferred<'continue'>()
    const second = deferred<'continue'>()
    const tick = vi.fn()
      .mockReturnValueOnce(first.promise)
      .mockReturnValueOnce(second.promise)
    startPolling({ tick })
    await flush()
    expect(tick).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(5000)
    expect(tick).toHaveBeenCalledTimes(1)
    first.resolve('continue')
    await flush()
    expect(tick).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1000)
    expect(tick).toHaveBeenCalledTimes(2)
    second.resolve('continue')
    await flush()
  })

  it('页面隐藏后改用 15 秒低频心跳，恢复可见立即同步并回到原周期', async () => {
    const tick = vi.fn(async () => 'continue' as const)
    const { polling } = startPolling({ tick, immediate: false, intervalMs: 3000 })
    await vi.advanceTimersByTimeAsync(3000)
    expect(tick).toHaveBeenCalledTimes(1)
    expect(tick).toHaveBeenLastCalledWith({ hidden: false })
    hide()
    await vi.advanceTimersByTimeAsync(14999)
    expect(tick).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(tick).toHaveBeenCalledTimes(2)
    expect(tick).toHaveBeenLastCalledWith({ hidden: true })
    await vi.advanceTimersByTimeAsync(15000)
    expect(tick).toHaveBeenCalledTimes(3)
    show()
    await flush()
    expect(tick).toHaveBeenCalledTimes(4)
    expect(tick).toHaveBeenLastCalledWith({ hidden: false })
    await vi.advanceTimersByTimeAsync(3000)
    expect(tick).toHaveBeenCalledTimes(5)
    expect(polling.active.value).toBe(true)
  })

  it('瞬时故障按 2s→4s→8s→15s 退避，15 秒封顶且成功后清零', async () => {
    const error = networkError()
    const tick = vi.fn()
      .mockRejectedValueOnce(error)
      .mockRejectedValueOnce(error)
      .mockRejectedValueOnce(error)
      .mockRejectedValueOnce(error)
      .mockRejectedValueOnce(error)
      .mockResolvedValue('continue' as const)
    const onError = vi.fn()
    startPolling({ tick, onError })
    await flush()
    expect(onError).toHaveBeenNthCalledWith(1, error, { attempt: 1, delayMs: 2000 })
    await vi.advanceTimersByTimeAsync(2000)
    expect(onError).toHaveBeenNthCalledWith(2, error, { attempt: 2, delayMs: 4000 })
    await vi.advanceTimersByTimeAsync(4000)
    expect(onError).toHaveBeenNthCalledWith(3, error, { attempt: 3, delayMs: 8000 })
    await vi.advanceTimersByTimeAsync(8000)
    expect(onError).toHaveBeenNthCalledWith(4, error, { attempt: 4, delayMs: 15000 })
    await vi.advanceTimersByTimeAsync(15000)
    expect(onError).toHaveBeenNthCalledWith(5, error, { attempt: 5, delayMs: 15000 })
    await vi.advanceTimersByTimeAsync(15000)
    expect(tick).toHaveBeenCalledTimes(6)
    // 成功后恢复常规周期，并重新从 2 秒起步。
    tick.mockRejectedValue(error)
    await vi.advanceTimersByTimeAsync(1000)
    await flush()
    expect(tick).toHaveBeenCalledTimes(7)
    expect(onError).toHaveBeenNthCalledWith(6, error, { attempt: 1, delayMs: 2000 })
  })

  it('429/423 与 5xx 也按瞬时故障退避', async () => {
    for (const status of [429, 423, 503]) {
      const tick = vi.fn().mockRejectedValue(statusError(status))
      const onError = vi.fn()
      const { polling } = startPolling({ tick, onError })
      await flush()
      expect(onError).toHaveBeenCalledWith(expect.anything(), { attempt: 1, delayMs: 2000 })
      expect(tick).toHaveBeenCalledTimes(1)
      polling.stop()
      await flush()
    }
  })

  it('online 事件立即重试并把退避清零', async () => {
    const error = networkError()
    const tick = vi.fn().mockRejectedValue(error)
    const onError = vi.fn()
    startPolling({ tick, onError })
    await flush()
    expect(onError).toHaveBeenNthCalledWith(1, error, { attempt: 1, delayMs: 2000 })
    await vi.advanceTimersByTimeAsync(2000)
    expect(onError).toHaveBeenNthCalledWith(2, error, { attempt: 2, delayMs: 4000 })
    goOnline()
    await flush()
    expect(tick).toHaveBeenCalledTimes(3)
    expect(onError).toHaveBeenNthCalledWith(3, error, { attempt: 1, delayMs: 2000 })
  })

  it('业务错误（403/404/409/400）交给 onError 后停止，不再自动回调', async () => {
    for (const status of [400, 403, 404, 409]) {
      const error = statusError(status)
      const tick = vi.fn().mockRejectedValue(error)
      const onError = vi.fn()
      const { polling } = startPolling({ tick, onError })
      await flush()
      expect(onError).toHaveBeenCalledWith(error, { attempt: 1, delayMs: 0 })
      expect(polling.active.value).toBe(false)
      await vi.advanceTimersByTimeAsync(60000)
      expect(tick).toHaveBeenCalledTimes(1)
    }
  })

  it('stop 后丢弃在途结果且不再排程', async () => {
    const first = deferred<'continue'>()
    const tick = vi.fn().mockReturnValueOnce(first.promise)
    const { polling } = startPolling({ tick })
    await flush()
    expect(tick).toHaveBeenCalledTimes(1)
    polling.stop()
    expect(polling.active.value).toBe(false)
    first.resolve('continue')
    await flush()
    await vi.advanceTimersByTimeAsync(60000)
    expect(tick).toHaveBeenCalledTimes(1)
    // 重新 start 可以恢复。
    tick.mockResolvedValue('continue' as const)
    polling.start()
    await flush()
    expect(tick).toHaveBeenCalledTimes(2)
  })

  it('refreshNow 在途时排队执行，绝不与当前请求并发', async () => {
    const first = deferred<'continue'>()
    const second = deferred<'continue'>()
    const tick = vi.fn()
      .mockReturnValueOnce(first.promise)
      .mockReturnValueOnce(second.promise)
    const { polling } = startPolling({ tick })
    await flush()
    expect(tick).toHaveBeenCalledTimes(1)
    polling.refreshNow()
    polling.refreshNow()
    expect(tick).toHaveBeenCalledTimes(1)
    first.resolve('continue')
    await flush()
    expect(tick).toHaveBeenCalledTimes(2)
    second.resolve('continue')
    await flush()
  })

  it('stop 后立即 start 也不会与未结束的旧请求并发', async () => {
    const first = deferred<'continue'>()
    const second = deferred<'continue'>()
    const tick = vi.fn()
      .mockReturnValueOnce(first.promise)
      .mockReturnValueOnce(second.promise)
    const { polling } = startPolling({ tick })
    await flush()
    expect(tick).toHaveBeenCalledTimes(1)
    polling.stop()
    polling.start()
    await flush()
    expect(tick).toHaveBeenCalledTimes(1)
    first.resolve('continue')
    await flush()
    expect(tick).toHaveBeenCalledTimes(2)
    second.resolve('continue')
    await flush()
  })

  it('enabled=false 时不请求，重新启用后立即同步', async () => {
    const enabled = ref(false)
    const tick = vi.fn(async () => 'continue' as const)
    const polling = usePolling({ intervalMs: 1000, immediate: true, enabled, tick })
    polling.start()
    await vi.advanceTimersByTimeAsync(10000)
    expect(tick).not.toHaveBeenCalled()
    expect(polling.active.value).toBe(false)
    enabled.value = true
    await flush()
    expect(tick).toHaveBeenCalledTimes(1)
    expect(polling.active.value).toBe(true)
    enabled.value = false
    await flush()
    expect(polling.active.value).toBe(false)
    await vi.advanceTimersByTimeAsync(10000)
    expect(tick).toHaveBeenCalledTimes(1)
  })

  it('tick 返回 stop 时停止轮询', async () => {
    const tick = vi.fn(async () => 'stop' as const)
    const { polling } = startPolling({ tick })
    await flush()
    expect(tick).toHaveBeenCalledTimes(1)
    expect(polling.active.value).toBe(false)
    await vi.advanceTimersByTimeAsync(60000)
    expect(tick).toHaveBeenCalledTimes(1)
  })
})
