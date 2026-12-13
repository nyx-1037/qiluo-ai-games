import { ref, type Ref } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'

/**
 * 进行中的多人对局与房间页的站内离开确认：导航被拦截后由页面渲染二次确认，
 * 默认“留在本页”；关标签页、刷新、切后台不经过路由守卫，因此不会拦截。
 */
export function useLeaveGuard(enabled: Readonly<Ref<boolean>>) {
  const waiting = ref(false)
  let settle: ((leave: boolean) => void) | undefined
  onBeforeRouteLeave(() => {
    if (!enabled.value) return true
    // 已有一次确认在等待时，拒绝新的导航，避免并发放行。
    if (waiting.value) return false
    waiting.value = true
    return new Promise<boolean>((resolve) => {
      settle = (leave) => {
        waiting.value = false
        settle = undefined
        resolve(leave)
      }
    })
  })
  const confirmLeave = (leave: boolean) => { settle?.(leave) }
  return { waiting, confirmLeave }
}
