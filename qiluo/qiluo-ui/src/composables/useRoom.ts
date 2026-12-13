import { computed, onBeforeUnmount, onMounted, ref, watch, type Ref } from 'vue'
import { gameData } from '@/api/game'
import { cancelRoomStart, getLobbyMe, getRoom, joinRoom, leaveRoom, readyRoom, setRoomAiFill, startRoom } from '@/api/lobby'
import { isTransientPollingError, usePolling } from '@/composables/usePolling'
import type { GameType } from '@/types/game'
import type { LastRoom, RoomMember, RoomView } from '@/types/lobby'

export interface RoomConnection {
  kind: 'network' | 'busy' | 'blocked'
  retryInSeconds: number
}

function connectionOf(error: unknown, delayMs: number): RoomConnection {
  const status = (error as { response?: { status?: number } })?.response?.status
  const retryInSeconds = Math.max(1, Math.ceil(delayMs / 1000))
  if (status === 429) return { kind: 'busy', retryInSeconds }
  if (status === 423) return { kind: 'blocked', retryInSeconds }
  return { kind: 'network', retryInSeconds }
}

/** 被移出/被排除/解散的原因码来自服务端 lastRoom；文案按原因区分，不靠猜测。 */
export const lastRoomReasonText: Record<LastRoom['reason'], string> = {
  REMOVED: '你离线超时，已被移出房间。',
  EXCLUDED: '本局已开始，你未准备或当时已离线，未加入本局。',
  DISSOLVED: '房间已解散（成员都已离开）。',
  STARTED: '本局已开始，你未准备或当时已离线，未加入本局。',
}

export interface RoomNotice {
  id: number
  text: string
}

export type RoomAction = 'ready' | 'aiFill' | 'start' | 'cancel' | 'leave' | 'rejoin'

/** 房间页：3 秒轮询即在场心跳；快照差异转成动态提示；倒计时只用服务端剩余秒数本地走秒。 */
export function useRoom(roomId: Readonly<Ref<string>>, eligible: Readonly<Ref<boolean>>) {
  const room = ref<RoomView | null>(null)
  const loading = ref(true)
  const fatal = ref('')
  const fatalCode = ref<number | null>(null)
  const lastRoom = ref<LastRoom | null>(null)
  /** 最后一次已知的游戏类型：被移出/解散后用于“重新创建”。 */
  const lastGameType = ref<GameType | ''>('')
  const connection = ref<RoomConnection | null>(null)
  const notices = ref<RoomNotice[]>([])
  const actionBusy = ref<RoomAction | ''>('')
  const actionError = ref('')
  const autoSeconds = ref<number | null>(null)

  let noticeId = 0
  let previous: RoomView | null = null
  let autoTimer: ReturnType<typeof setInterval> | undefined

  function pushNotice(text: string) {
    notices.value = [...notices.value, { id: ++noticeId, text }].slice(-3)
  }

  function memberMap(roomView: RoomView) {
    const map = new Map<number, RoomMember>()
    for (const member of roomView.members) if (member) map.set(member.seat, member)
    return map
  }

  function diff(next: RoomView) {
    const before = previous
    previous = next
    if (!before || before.id !== next.id) return
    const oldMembers = memberMap(before)
    const newMembers = memberMap(next)
    const added = [...newMembers.values()].filter((member) => {
      const old = oldMembers.get(member.seat)
      return !old || old.name !== member.name
    })
    const removed = [...oldMembers.values()].filter((member) => {
      const current = newMembers.get(member.seat)
      return !current || current.name !== member.name
    })
    const readyReset = added.length > 0 && [...newMembers.values()].some((member) => {
      const old = oldMembers.get(member.seat)
      return old && old.name === member.name && old.ready && !member.ready
    })
    for (const member of added) {
      pushNotice(readyReset
        ? `${member.name} 加入了房间 · 所有成员的准备已重置，请重新确认是否参加下一局。`
        : `${member.name} 加入了房间。`)
    }
    // 同房成员消失：按上一次已知的在线状态区分“离线超时被移出”与“主动离开”。
    for (const member of removed) {
      pushNotice(member.online === false ? `${member.name} 离线超时被移出房间。` : `${member.name} 离开了房间。`)
    }
    const oldHost = [...oldMembers.values()].find((member) => member.host)
    const newHost = [...newMembers.values()].find((member) => member.host)
    if (newHost && oldHost && (oldHost.seat !== newHost.seat || oldHost.name !== newHost.name)) {
      pushNotice(next.amHost ? '你成为新房主，可以开局了。' : `房主已转给 ${newHost.name}。`)
    }
    if (before.status === 'COUNTDOWN' && next.status === 'WAITING') {
      pushNotice('自动开局已取消：房间回到等待状态，由房主手动开局。')
    }
    for (const member of newMembers.values()) {
      const old = oldMembers.get(member.seat)
      if (old && old.name === member.name && old.online === true && member.online === false) {
        pushNotice(`${member.name} 已离线，超时将被移出房间。`)
      }
    }
  }

  function applyRoom(next: RoomView) {
    diff(next)
    room.value = next
    lastGameType.value = next.gameType
    autoSeconds.value = next.autoStartSeconds
    loading.value = false
    fatal.value = ''
    fatalCode.value = null
    lastRoom.value = null
  }

  async function loadLastRoom() {
    try {
      const context = gameData(await getLobbyMe())
      lastRoom.value = context.lastRoom
    } catch {
      lastRoom.value = null
    }
  }

  const polling = usePolling({
    intervalMs: 3000,
    immediate: true,
    enabled: computed(() => eligible.value && !!roomId.value && !fatal.value),
    tick: async ({ hidden }) => {
      try {
        const data = gameData(await getRoom(roomId.value, hidden))
        if (data.id !== roomId.value) return 'stop'
        applyRoom(data)
        connection.value = null
        return data.status === 'PLAYING' && data.matchId ? 'stop' : 'continue'
      } catch (error) {
        loading.value = false
        if (isTransientPollingError(error)) throw error
        const status = (error as { response?: { status?: number } })?.response?.status ?? null
        const serverMessage = error instanceof Error ? error.message : ''
        fatalCode.value = status
        if (status === 404) {
          // 房间在轮询间隙被解散/移出：先记住已知游戏类型，再清掉旧快照，否则 fatal 文案与重新加入入口会被旧数据挡住。
          lastGameType.value = room.value?.gameType ?? lastGameType.value
          room.value = null
          previous = null
          await loadLastRoom()
        }
        fatal.value = status === 403
          ? '没有查看这间房间的权限，请返回游戏广场。'
          : serverMessage || (status === 404 ? '房间已不存在，可能已解散或开局。' : '房间状态暂时无法读取，请刷新后重试。')
        return 'stop'
      }
    },
    onError: (error, ctx) => {
      if (isTransientPollingError(error)) connection.value = connectionOf(error, ctx.delayMs)
    },
  })

  async function runAction(action: RoomAction, work: () => Promise<RoomView | null>): Promise<RoomView | null> {
    if (actionBusy.value || !eligible.value) return null
    actionBusy.value = action
    actionError.value = ''
    connection.value = null
    try {
      const next = await work()
      if (next) applyRoom(next)
      return next
    } catch (error) {
      actionError.value = (error as { response?: { status?: number } })?.response?.status === 404
        ? '房间已不存在，可能已解散或开局。'
        : error instanceof Error ? error.message : '操作未完成，请重试。'
      return null
    } finally {
      actionBusy.value = ''
    }
  }

  const setReady = (ready: boolean) => runAction('ready', async () => gameData(await readyRoom(roomId.value, ready)))
  const setAiFill = (enabled: boolean) => runAction('aiFill', async () => gameData(await setRoomAiFill(roomId.value, enabled)))
  const cancelAutoStart = () => runAction('cancel', async () => gameData(await cancelRoomStart(roomId.value)))

  async function start(): Promise<string | null> {
    if (actionBusy.value || !eligible.value) return null
    actionBusy.value = 'start'
    actionError.value = ''
    try {
      const result = gameData(await startRoom(roomId.value))
      return result.matchId
    } catch (error) {
      actionError.value = error instanceof Error ? error.message : '开局未完成，请重试。'
      polling.refreshNow()
      return null
    } finally {
      actionBusy.value = ''
    }
  }

  async function leave(): Promise<boolean> {
    if (actionBusy.value || !eligible.value) return false
    actionBusy.value = 'leave'
    actionError.value = ''
    try {
      await gameData(await leaveRoom(roomId.value))
      return true
    } catch (error) {
      // 房间已经不存在（被移出/解散）：离开意图已达成，页面可以直接回大厅。
      if ((error as { response?: { status?: number } })?.response?.status === 404) return true
      actionError.value = error instanceof Error ? error.message : '离开房间未完成，请重试。'
      return false
    } finally {
      actionBusy.value = ''
    }
  }

  async function rejoin(code: string): Promise<string | null> {
    if (!/^\d{6}$/.test(code) || actionBusy.value) return null
    actionBusy.value = 'rejoin'
    actionError.value = ''
    try {
      const next = gameData(await joinRoom({ code }))
      return next.id
    } catch (error) {
      actionError.value = (error as { response?: { status?: number } })?.response?.status === 409
        ? '房间已满或已经开局，暂时进不去。'
        : error instanceof Error ? error.message : '重新加入未完成，请重试。'
      return null
    } finally {
      actionBusy.value = ''
    }
  }

  function retry() {
    fatal.value = ''
    fatalCode.value = null
    loading.value = true
    polling.start()
  }

  /** 被移出/被排除/解散的标题与原因只来自服务端原因码，不再叠加互相冲突的“房间不存在”。 */
  const fatalTitle = computed(() => {
    if (fatalCode.value === 403) return '没有查看这间房间的权限'
    const reason = lastRoom.value?.reason
    if (reason === 'REMOVED') return '你已被移出房间'
    if (reason === 'EXCLUDED' || reason === 'STARTED') return '你未加入本局'
    if (reason === 'DISSOLVED') return '房间已解散'
    if (fatalCode.value === 404) return '房间已不存在'
    return '无法继续留在房间'
  })
  const fatalDetail = computed(() => {
    if (fatalCode.value === 403) return fatal.value
    const reason = lastRoom.value?.reason
    return reason ? lastRoomReasonText[reason] : fatal.value
  })

  watch(() => roomId.value, () => {
    previous = null
    room.value = null
    notices.value = []
    fatal.value = ''
    fatalCode.value = null
    lastGameType.value = ''
    loading.value = true
    autoSeconds.value = null
    polling.start()
  }, { flush: 'sync' })

  onMounted(() => {
    polling.start()
    autoTimer = setInterval(() => {
      if (autoSeconds.value == null) return
      autoSeconds.value = autoSeconds.value > 0 ? autoSeconds.value - 1 : 0
    }, 1000)
  })
  onBeforeUnmount(() => { if (autoTimer !== undefined) clearInterval(autoTimer) })

  return {
    room, loading, fatal, fatalCode, fatalTitle, fatalDetail, lastRoom, lastGameType, connection, notices, actionBusy, actionError, autoSeconds,
    setReady, setAiFill, cancelAutoStart, start, leave, rejoin, retry,
    refreshNow: () => polling.refreshNow(),
  }
}
