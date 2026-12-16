import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { FriendSummary } from '@/types/lobby'

/** 把服务端计数收敛为非负整数，避免异常响应把角标渲染成 NaN/负数。 */
function safeCount(value: unknown): number {
  const number = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(number) || number <= 0) return 0
  return Math.trunc(number)
}

/**
 * 好友红点共享状态：布局层轮询写入 summary，好友页/邀请弹窗写操作后更新或 requestRefresh。
 * 红点总数只等于 incomingRequests + invites（pending 不参与红点，语义见 02 Q-01）。
 */
export const useFriendBadgeStore = defineStore('friendBadge', () => {
  /** 最近一次成功读取的摘要；null 表示尚未取得（首次加载静默，不闪 0）。 */
  const summary = ref<FriendSummary | null>(null)
  /** 非持久化递增触发号：写操作成功后由页面调用 requestRefresh，布局层监听并立即刷新摘要。 */
  const nonce = ref(0)
  const total = computed(() => {
    const current = summary.value
    if (!current) return 0
    return safeCount(current.incomingRequests) + safeCount(current.invites)
  })

  function setSummary(next: FriendSummary | null): void {
    if (!next) {
      summary.value = null
      return
    }
    summary.value = {
      incomingRequests: safeCount(next.incomingRequests),
      invites: safeCount(next.invites),
      pending: safeCount(next.pending),
    }
  }

  function requestRefresh(): void {
    nonce.value += 1
  }

  function reset(): void {
    summary.value = null
  }

  return { summary, nonce, total, setSummary, requestRefresh, reset }
})
