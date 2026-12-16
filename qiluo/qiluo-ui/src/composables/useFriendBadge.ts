import { computed, onBeforeUnmount, onMounted, watch } from 'vue'
import { gameData } from '@/api/game'
import { getFriendSummary } from '@/api/friend'
import { isTransientPollingError, usePolling } from '@/composables/usePolling'
import { useFriendBadgeStore } from '@/stores/friendBadge'
import { useUserStore } from '@/stores/user'

/** 红点摘要轮询周期：30 秒，仅可见时轮询；隐藏时由 usePolling/enabled 暂停。 */
export const FRIEND_BADGE_POLL_INTERVAL_MS = 30000

function statusOf(error: unknown): number | undefined {
  return (error as { response?: { status?: number } } | null)?.response?.status
}

/**
 * 布局层唯一红点轮询实例（在 layout setup 调用一次）：
 * - 30 秒 + immediate，登录后启用；页面隐藏暂停，恢复可见按 usePolling 语义立即刷新；
 * - getFriendSummary 使用独立配置 { silent: true, timeout: 8000 }（见 api/friend.ts），失败不弹 Toast；
 * - 403/404 静默停止（例如缺表或权限不足的自定义角色），失败保留上次角标值不清零；
 * - 监听 store.nonce：好友页/邀请弹窗写操作成功后立即刷新摘要校准红点。
 */
export function useFriendBadge() {
  const store = useFriendBadgeStore()
  const user = useUserStore()

  const polling = usePolling({
    intervalMs: FRIEND_BADGE_POLL_INTERVAL_MS,
    immediate: true,
    enabled: computed(() => !!user.token),
    tick: async () => {
      try {
        const summary = gameData(await getFriendSummary())
        store.setSummary(summary)
        return 'continue'
      } catch (error) {
        const status = statusOf(error)
        if (status === 401 || status === 403 || status === 404) return 'stop'
        if (isTransientPollingError(error)) throw error
        // 其余业务错误静默忽略：保留上次值，等下一次轮询。
        return 'continue'
      }
    },
    onError: () => {
      // 失败静默保留上次角标，不弹 Toast、不清零。
    },
  })

  watch(() => store.nonce, () => {
    polling.refreshNow()
  })

  watch(() => user.token, (token) => {
    if (!token) store.reset()
  })

  onMounted(() => {
    polling.start()
  })

  onBeforeUnmount(() => {
    polling.stop()
  })

  return {
    total: computed(() => store.total),
    refresh: () => polling.refreshNow(),
  }
}
