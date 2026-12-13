import { computed, onBeforeUnmount, onMounted, ref, watch, type Ref } from 'vue'
import { createMatch, gameData, gameErrorText, listAgents, listCatalog } from '@/api/game'
import { cancelMatchmaking, createRoom, enqueueMatch, getLobbyMe, joinRoom, leaveRoom, listRooms, pollMatchmaking } from '@/api/lobby'
import { isTransientPollingError, usePolling } from '@/composables/usePolling'
import { rememberMatchedRoom, type MatchQueueParams } from '@/views/game/support'
import type { GameAgent, GameCatalog, GameType } from '@/types/game'
import type { CreateRoomRequest, LobbyMe, QueueRequest, QueueView, RoomSummary, RoomView } from '@/types/lobby'

/** 大厅与房间的分页口径一致：服务端默认 20、上限 100。 */
export const LOBBY_PAGE_SIZE = 20
/** 目录没有智能体时的内置人设：无模型，开局后由本地策略接管。 */
export const BUILTIN_AI_AGENT: GameAgent = { name: 'AI 搭档', avatar: 'orbit', personality: '稳健', description: '', difficulty: 3, textModelId: null, decisionModelId: null }

export interface LobbyChannel {
  type: GameType
  name: string
  /** 目录声明可联机且给出了合法人数。 */
  available: boolean
  /** 未开放时原样展示目录原因，前端不写死。 */
  reason: string
  players: number[]
  variants: { value: string; label: string }[]
  defaultVariant: string
  variantPlayers: Record<string, number>
  rated: boolean
  ranked: boolean
}

export interface LobbyConnection {
  kind: 'network' | 'busy' | 'blocked'
  retryInSeconds: number
}

function connectionOf(error: unknown, delayMs: number): LobbyConnection {
  const status = (error as { response?: { status?: number } })?.response?.status
  const retryInSeconds = Math.max(1, Math.ceil(delayMs / 1000))
  if (status === 429) return { kind: 'busy', retryInSeconds }
  if (status === 423) return { kind: 'blocked', retryInSeconds }
  return { kind: 'network', retryInSeconds }
}

/** 加入/建房失败按原因给可执行文案；服务端 400/409 的中文原因优先展示。 */
export function lobbyErrorText(error: unknown): string {
  const status = (error as { response?: { status?: number } })?.response?.status
  const message = error instanceof Error ? error.message : ''
  if (status === 404) return '没有找到这个房间，可能已解散或开局。'
  if (status === 403) return '没有执行此操作的权限，请返回游戏广场。'
  if (status === 429) return '尝试次数太多，请稍等片刻再试。'
  if (status === 423) return '访问受限，请稍后重试。'
  if (status === 400 || status === 409) return message || '暂时无法完成这次操作，请刷新后重试。'
  return message || gameErrorText(error)
}

/** 目录只提供原始字段，频道与选项全部由 multiplayer 元数据派生。 */
export function lobbyChannelOf(game: GameCatalog): LobbyChannel | null {
  const meta = game.multiplayer
  if (!meta || game.type === 'ADVENTURE') return null
  if (!meta.players.length && !meta.ranked) return null
  return {
    type: game.type,
    name: game.name,
    available: meta.available && meta.players.length > 0,
    reason: meta.reason,
    players: [...meta.players],
    variants: meta.variants.map((value) => ({ value, label: game.variants?.find((variant) => variant.value === value)?.label ?? value })),
    defaultVariant: meta.defaultVariant,
    variantPlayers: { ...meta.variantPlayers },
    rated: meta.rated,
    ranked: meta.ranked,
  }
}

export interface UseLobbyOptions {
  eligible: Readonly<Ref<boolean>>
  /** 地址栏 ?game= 指定的频道；不在目录里时回落“全部”。 */
  initialGame?: string
}

/**
 * 联机大厅：目录 → 频道与表单选项；房间列表与我的上下文 4 秒轮询（请求即心跳）；
 * 匹配等待 3 秒轮询。页面隐藏时由 usePolling 降为低频只读心跳，不停止在场。
 */
export function useLobby(options: UseLobbyOptions) {
  const catalog = ref<GameCatalog[]>([])
  const catalogLoading = ref(false)
  const catalogError = ref('')
  const channels = computed(() => catalog.value.flatMap((game) => {
    const channel = lobbyChannelOf(game)
    return channel ? [channel] : []
  }))
  const playableChannels = computed(() => channels.value.filter((channel) => channel.available))

  const selectedGame = ref<GameType | 'ALL'>('ALL')
  const page = ref(1)
  const rooms = ref<RoomSummary[]>([])
  const roomTotal = ref(0)
  const roomsLoading = ref(true)
  const roomsError = ref('')
  const roomsLoaded = ref(false)
  const me = ref<LobbyMe | null>(null)
  const meError = ref('')
  /** 状态条动作（离开房间）失败：页面级可见并保留原状态。 */
  const meActionError = ref('')
  const connection = ref<LobbyConnection | null>(null)

  const queue = ref<QueueView | null>(null)
  const matchedRoom = ref<RoomView | null>(null)
  const queueError = ref('')
  /** 取消成功后的页面级提示（含“重新匹配”入口），与失败原因分开。 */
  const queueNotice = ref('')
  const cancelFailed = ref(false)
  const queueLost = ref(false)
  const enqueueing = ref(false)
  const cancelling = ref(false)
  const waitedMs = ref(0)
  const waitedAt = ref(0)
  /** 最近一次入队/等待中的参数：取消后“重新匹配”与退出匹配房“重新入队”复用。 */
  const lastQueue = ref<MatchQueueParams | null>(null)

  const submitting = ref(false)
  const submitError = ref('')
  const submittingAction = ref('')

  /** 只用于本地走秒的显示时钟，不承担任何请求。 */
  const clock = ref(Date.now())
  let clockTimer: ReturnType<typeof setInterval> | undefined

  async function loadCatalog() {
    if (catalogLoading.value) return
    catalogLoading.value = true
    catalogError.value = ''
    try {
      const games = gameData(await listCatalog())
      catalog.value = games
    } catch (error) {
      catalogError.value = gameErrorText(error)
    } finally {
      catalogLoading.value = false
    }
  }

  function selectGame(type: GameType | 'ALL') {
    if (type !== 'ALL' && !playableChannels.value.some((channel) => channel.type === type)) return
    if (selectedGame.value === type && page.value === 1) return
    selectedGame.value = type
    page.value = 1
    roomsError.value = ''
    polling.refreshNow()
  }

  function setPage(value: number) {
    const next = Math.max(1, Math.round(value))
    if (next === page.value) return
    page.value = next
    polling.refreshNow()
  }

  function retry() {
    roomsError.value = ''
    if (!catalog.value.length) void loadCatalog()
    polling.start()
  }

  function applyMe(context: LobbyMe) {
    me.value = context
    // 刷新后恢复排队面板：上下文里的队列是本机之外（或本机刷新前）留下的唯一线索。
    if (!queue.value && context.queue && !context.room) {
      queue.value = context.queue
      waitedMs.value = context.queue.waitedMs
      waitedAt.value = clock.value
      lastQueue.value = { gameType: context.queue.gameType, variant: context.queue.variant, players: context.queue.players }
    }
    meError.value = ''
  }

  /**
   * 房间列表与“我的上下文”是两个独立请求：任一失败只影响对应区域。
   * 房间列表失败沿用轮询退避与连接条（抛出交给 usePolling）；
   * 我的上下文失败只落在 meError，由页面原位重试，不阻挡房间列表。
   */
  async function tick() {
    const requestedGame = selectedGame.value
    const requestedPage = page.value
    const query = requestedGame === 'ALL' ? {} : { gameType: requestedGame }
    const [roomsResult, meResult] = await Promise.allSettled([
      listRooms({ ...query, page: requestedPage, pageSize: LOBBY_PAGE_SIZE }),
      getLobbyMe(),
    ])
    if (meResult.status === 'fulfilled') {
      try { applyMe(gameData(meResult.value)) } catch (error) { meError.value = lobbyErrorText(error) }
    } else {
      meError.value = lobbyErrorText(meResult.reason)
    }
    if (roomsResult.status === 'rejected') throw roomsResult.reason
    const roomsPage = gameData(roomsResult.value)
    // 频道或页码在请求期间变化：丢弃旧条件的快照，避免列表短暂跳回上一个频道。
    if (requestedGame !== selectedGame.value || requestedPage !== page.value) return 'continue'
    rooms.value = roomsPage.rows
    roomTotal.value = roomsPage.total
    if (roomsPage.page > 0 && roomsPage.page !== page.value) page.value = roomsPage.page
    roomsError.value = ''
    roomsLoaded.value = true
    roomsLoading.value = false
    connection.value = null
    return 'continue' as const
  }

  /** “我的上下文”单独重试：只改这一块，房间列表保持现状。 */
  async function retryMe() {
    meError.value = ''
    try {
      applyMe(gameData(await getLobbyMe()))
    } catch (error) {
      meError.value = lobbyErrorText(error)
    }
  }

  const polling = usePolling({
    intervalMs: 4000,
    hiddenIntervalMs: 15000,
    immediate: true,
    enabled: computed(() => options.eligible.value),
    tick,
    onError: (error, ctx) => {
      roomsLoading.value = false
      if (isTransientPollingError(error)) {
        connection.value = connectionOf(error, ctx.delayMs)
        if (!roomsLoaded.value) roomsError.value = gameErrorText(error)
        return
      }
      connection.value = null
      roomsError.value = lobbyErrorText(error)
    },
  })

  function trackQueue(source: Pick<QueueView, 'gameType' | 'variant' | 'players'>) {
    lastQueue.value = { gameType: source.gameType, variant: source.variant, players: source.players }
  }

  /** 配对成功：记住队列参数，房间页退出后可“重新入队”。 */
  function enterMatchedRoom(room: RoomView) {
    matchedRoom.value = room
    if (lastQueue.value) rememberMatchedRoom(room.id, lastQueue.value)
    queue.value = null
    waitedMs.value = 0
    queueNotice.value = ''
  }

  const queuePolling = usePolling({
    intervalMs: 3000,
    immediate: false,
    enabled: computed(() => options.eligible.value && queue.value !== null && matchedRoom.value === null),
    tick: async ({ hidden }) => {
      const data = gameData(await pollMatchmaking(hidden))
      if (data.status === 'MATCHED') {
        enterMatchedRoom(data.room)
        return 'stop'
      }
      queue.value = data
      trackQueue(data)
      waitedMs.value = data.waitedMs
      waitedAt.value = clock.value
      queueLost.value = false
      connection.value = null
      return 'continue'
    },
    onError: (error, ctx) => {
      if (isTransientPollingError(error)) {
        connection.value = connectionOf(error, ctx.delayMs)
        return
      }
      queue.value = null
      waitedMs.value = 0
      queueLost.value = true
      queueError.value = '你离开太久，已自动退出匹配队列。'
    },
  })

  async function startMatchmaking(request: QueueRequest): Promise<'QUEUED' | 'MATCHED' | 'FAILED'> {
    if (enqueueing.value) return 'FAILED'
    enqueueing.value = true
    submitError.value = ''
    queueError.value = ''
    queueNotice.value = ''
    cancelFailed.value = false
    const params: MatchQueueParams = { gameType: request.gameType, variant: request.variant ?? '', players: request.players ?? 0 }
    try {
      const data = gameData(await enqueueMatch(request))
      lastQueue.value = params
      if (data.status === 'MATCHED') {
        enterMatchedRoom(data.room)
        return 'MATCHED'
      }
      queue.value = data.queue
      waitedMs.value = data.queue.waitedMs
      waitedAt.value = clock.value
      queueLost.value = false
      return 'QUEUED'
    } catch (error) {
      queueError.value = lobbyErrorText(error)
      return 'FAILED'
    } finally {
      enqueueing.value = false
    }
  }

  async function cancelMatchmakingWait(): Promise<'CANCELLED' | 'MATCHED' | 'FAILED'> {
    if (cancelling.value) return 'FAILED'
    cancelling.value = true
    queueError.value = ''
    queueNotice.value = ''
    try {
      const data = gameData(await cancelMatchmaking())
      if (data.status === 'MATCHED') {
        enterMatchedRoom(data.room)
        return 'MATCHED'
      }
      queue.value = null
      waitedMs.value = 0
      if (me.value?.queue) me.value = { ...me.value, queue: null }
      cancelFailed.value = false
      return 'CANCELLED'
    } catch (error) {
      queueError.value = lobbyErrorText(error)
      cancelFailed.value = true
      return 'FAILED'
    } finally {
      cancelling.value = false
    }
  }

  async function create(payload: CreateRoomRequest): Promise<RoomView | null> {
    if (submitting.value) return null
    submitting.value = true
    submittingAction.value = 'create'
    submitError.value = ''
    try {
      const room = gameData(await createRoom(payload))
      return room
    } catch (error) {
      submitError.value = lobbyErrorText(error)
      return null
    } finally {
      submitting.value = false
      submittingAction.value = ''
    }
  }

  async function join(code: string): Promise<RoomView | null> {
    if (submitting.value) return null
    if (!/^\d{6}$/.test(code)) {
      submitError.value = '房间号是 6 位数字。'
      return null
    }
    submitting.value = true
    submittingAction.value = 'join'
    submitError.value = ''
    try {
      const room = gameData(await joinRoom({ code }))
      return room
    } catch (error) {
      submitError.value = lobbyErrorText(error)
      return null
    } finally {
      submitting.value = false
      submittingAction.value = ''
    }
  }

  /**
   * 等待 60 秒后的出口：先退出匹配，再复用既有建局接口开一局人机；
   * 智能体取账号第一个，没有则用内置无模型人设。
   */
  async function quickAiMatch(gameType: GameType, variant = ''): Promise<string | null> {
    if (submitting.value) return null
    submitting.value = true
    submittingAction.value = 'quick'
    submitError.value = ''
    queueError.value = ''
    try {
      if (queue.value) {
        const cancelled = gameData(await cancelMatchmaking())
        if (cancelled.status === 'MATCHED') {
          enterMatchedRoom(cancelled.room)
          return null
        }
      }
      queue.value = null
      const game = catalog.value.find((item) => item.type === gameType)
      if (!game || !Number.isInteger(game.minAi) || game.minAi < 1) throw new Error('游戏目录暂时不可用，请刷新后重试')
      const saved = gameData(await listAgents())
      const base: GameAgent = saved[0] ? { ...saved[0] } : { ...BUILTIN_AI_AGENT }
      const agents = Array.from({ length: game.minAi }, () => ({ ...base }))
      const match = gameData(await createMatch({
        commandId: crypto.randomUUID(), gameType, agents, firstPlayer: 'HUMAN', mode: 'HYBRID',
        reasoningEffort: '', thinkingEnabled: false, variant: variant || game.multiplayer?.defaultVariant || '',
      }))
      return match.id
    } catch (error) {
      // 失败原因落在匹配面板/页面级提示，不只写进建房与加入弹窗共用的 submitError。
      queueError.value = lobbyErrorText(error)
      return null
    } finally {
      submitting.value = false
      submittingAction.value = ''
    }
  }

  async function leaveMyRoom(): Promise<boolean> {
    const room = me.value?.room
    if (!room || submitting.value) return false
    submitting.value = true
    submittingAction.value = 'leave'
    meActionError.value = ''
    submitError.value = ''
    try {
      await gameData(await leaveRoom(room.id))
      me.value = me.value ? { ...me.value, room: null } : null
      polling.refreshNow()
      return true
    } catch (error) {
      meActionError.value = lobbyErrorText(error)
      return false
    } finally {
      submitting.value = false
      submittingAction.value = ''
    }
  }

  /** 已等待时长 = 服务端快照 + 两次快照之间的本地走秒，不拿客户端时钟减服务端时间戳。 */
  const waitedDisplayMs = computed(() => {
    if (!queue.value) return 0
    return Math.max(0, waitedMs.value + Math.max(0, clock.value - waitedAt.value))
  })
  const showWaitingExits = computed(() => waitedDisplayMs.value >= 60000)

  watch(channels, (list) => {
    const requested = options.initialGame?.toUpperCase()
    if (requested && list.some((channel) => channel.type === requested && channel.available)) {
      if (selectedGame.value !== requested) {
        selectedGame.value = requested as GameType
        page.value = 1
      }
      return
    }
    if (selectedGame.value !== 'ALL' && !list.some((channel) => channel.type === selectedGame.value && channel.available)) {
      selectedGame.value = 'ALL'
      page.value = 1
    }
  }, { immediate: true })

  onMounted(() => {
    void loadCatalog()
    polling.start()
    queuePolling.start()
    clockTimer = setInterval(() => { clock.value = Date.now() }, 1000)
  })
  onBeforeUnmount(() => { if (clockTimer !== undefined) clearInterval(clockTimer) })

  return {
    catalog, catalogLoading, catalogError, channels, playableChannels, loadCatalog,
    selectedGame, selectGame, page, setPage, pageSize: LOBBY_PAGE_SIZE, rooms, roomTotal, roomsLoading, roomsError, roomsLoaded, retry,
    me, meError, meActionError, retryMe, connection, refresh: () => polling.refreshNow(),
    queue, matchedRoom, queueError, queueNotice, cancelFailed, queueLost, enqueueing, cancelling, waitedMs: waitedDisplayMs, showWaitingExits,
    lastQueue,
    startMatchmaking, cancelMatchmakingWait, create, join, quickAiMatch, leaveMyRoom,
    submitting, submittingAction, submitError,
  }
}
