import { onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, type Ref } from 'vue'
import { gameData, gameErrorText } from '@/api/game'
import { listSessions } from '@/api/lobby'
import type { SessionSummary } from '@/types/lobby'

/**
 * 我全部进行中的对局（含文字冒险）。服务端已按“联机轮到我 → 联机 → 单人”排序，
 * 前端不再二次排序；页面重新可见或再次激活时刷新一次，不做实时轮询。
 */
export function useMatchSession(enabled: Readonly<Ref<boolean>> = ref(true)) {
  const sessions = ref<SessionSummary[]>([])
  const loading = ref(false)
  const error = ref('')
  const active = ref(false)
  let mounted = false
  let generation = 0
  let controller: AbortController | undefined
  const reload = async () => {
    if (!mounted || !enabled.value || document.hidden || loading.value) return
    controller?.abort()
    const current = new AbortController()
    controller = current
    const ticket = ++generation
    loading.value = true
    error.value = ''
    try {
      const response = await listSessions(current.signal)
      if (current.signal.aborted || ticket !== generation) return
      sessions.value = gameData(response)
    } catch (e) {
      if (!current.signal.aborted && ticket === generation) error.value = gameErrorText(e)
    } finally {
      if (ticket === generation) { loading.value = false; controller = undefined }
    }
  }
  const start = () => {
    if (!mounted || !enabled.value || document.hidden || active.value) return
    active.value = true
    void reload()
  }
  const stop = () => {
    active.value = false
    ++generation
    controller?.abort()
    controller = undefined
    loading.value = false
  }
  const visibility = () => { if (document.hidden) stop(); else start() }
  onMounted(() => { mounted = true; document.addEventListener('visibilitychange', visibility); start() })
  onActivated(() => { mounted = true; start() })
  onDeactivated(() => { mounted = false; stop() })
  onBeforeUnmount(() => { mounted = false; stop(); document.removeEventListener('visibilitychange', visibility) })
  return { sessions, loading, error, reload, active }
}
