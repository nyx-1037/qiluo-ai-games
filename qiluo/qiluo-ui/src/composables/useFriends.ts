import { computed, onBeforeUnmount, onMounted, ref, watch, type Ref } from 'vue'
import { gameData, gameErrorText } from '@/api/game'
import {
  acceptFriendRequest as apiAcceptFriendRequest,
  acceptRoomInvite as apiAcceptRoomInvite,
  cancelFriendRequest as apiCancelFriendRequest,
  cancelRoomInvite as apiCancelRoomInvite,
  deleteFriend as apiDeleteFriend,
  getFriends,
  inviteToRoom as apiInviteToRoom,
  rejectFriendRequest as apiRejectFriendRequest,
  rejectRoomInvite as apiRejectRoomInvite,
  requestFriend as apiRequestFriend,
  searchFriends,
} from '@/api/friend'
import { usePolling } from '@/composables/usePolling'
import { useFriendBadgeStore } from '@/stores/friendBadge'
import type { FriendOverview, FriendPresence, FriendRelation, FriendRow, FriendSearchRow, RoomView } from '@/types/lobby'

/** 契约上限常量（LobbyContracts.MAX_FRIENDS）。 */
export const MAX_FRIENDS = 200
/** 搜索关键词上限（LobbyContracts.MAX_FRIEND_KEYWORD）。 */
export const FRIEND_SEARCH_MAX_LENGTH = 64
/** 搜索防抖：输入停止 300ms 后触发；Enter 立即提交。 */
export const FRIEND_SEARCH_DEBOUNCE_MS = 300
/** 好友页可见轮询周期（15–30 秒约定内取 30 秒，隐藏时暂停；只读不扣费）。 */
export const FRIEND_POLL_INTERVAL_MS = 30000

const PRESENCE_LABELS: Record<string, string> = { IDLE: '空闲', IN_ROOM: '房间中', IN_QUEUE: '匹配中', IN_MATCH: '对局中' }

/** 状态文案：未知值回落「状态未知」，不靠颜色单独表达语义。 */
export function friendPresenceLabel(value: FriendPresence | string | null | undefined): string {
  if (!value) return '状态未知'
  return PRESENCE_LABELS[value] ?? '状态未知'
}

export type FriendPresenceTagType = 'success' | 'info' | 'warning' | 'error' | 'default'

/** 状态标签语义色：4 值各用一种 Naive 语义色，并与文字同时呈现。 */
export function friendPresenceTagType(value: FriendPresence | string | null | undefined): FriendPresenceTagType {
  if (value === 'IDLE') return 'success'
  if (value === 'IN_ROOM') return 'info'
  if (value === 'IN_QUEUE') return 'warning'
  if (value === 'IN_MATCH') return 'error'
  return 'default'
}

/** 忙碌占用提示（邀请弹窗与邀请成功反馈共用）；空闲返回空串。 */
export function friendBusyHint(value: FriendPresence | string | null | undefined): string {
  if (value === 'IN_ROOM') return '对方正在房间中，可能无法立即加入'
  if (value === 'IN_QUEUE') return '对方正在匹配中，可能无法立即加入'
  if (value === 'IN_MATCH') return '对方正在对局中，可能无法立即加入'
  return ''
}

/** 读取 HTTP 状态码（兼容 axios 错误与拦截器构造的业务码错误）。 */
export function requestStatus(error: unknown): number | undefined {
  return (error as { response?: { status?: number } } | null)?.response?.status
}

/** 优先取服务端返回的中文 msg，退回 Error.message（不在这里做 Toast/展示）。 */
export function requestServerMessage(error: unknown): string {
  const responseMessage = (error as { response?: { data?: { msg?: unknown } } } | null)?.response?.data?.msg
  if (typeof responseMessage === 'string' && responseMessage.trim()) return responseMessage.trim()
  return error instanceof Error ? error.message : ''
}

/** 接受邀请时“已在其他联机上下文”的 409 文案特征：此类错误保留邀请卡片，仅展示原因。 */
const OCCUPIED_INVITE_PATTERN = /(你已在房间|你正在匹配|联机对局正在进行|已在其他联机)/

/**
 * 邀请失效判定：404，或 409 且不是“占用类”原因（邀请已失效 / 房间不存在 / 已开局 / 已满）。
 * 页面据此移除失效卡片并刷新 overview；占用类错误保留卡片以便用户处理后重试。
 */
export function isInviteGoneError(error: unknown): boolean {
  const status = requestStatus(error)
  if (status === 404) return true
  if (status !== 409) return false
  return !OCCUPIED_INVITE_PATTERN.test(requestServerMessage(error))
}

export interface FriendActionResult {
  ok: boolean
  /** 中文原因；防重复提交被忽略时为空串，调用方据此不显示错误。 */
  error: string
  status?: number
  /** 仅 acceptInvite 成功时返回。 */
  room?: RoomView
  /** 仅邀请类动作失败时给出：true=邀请已失效（应移除卡片并刷新）。 */
  inviteGone?: boolean
}

export interface UseFriendsOptions {
  /** 页面/弹窗可见且已登录：false 时暂停轮询与写操作。 */
  eligible: Readonly<Ref<boolean>>
  /** 是否启用 30 秒只读轮询（默认启用；房间邀请弹窗传 false，只按打开时机加载）。 */
  poll?: boolean
}

type SearchRelationTransform = (relation: FriendRelation) => FriendRelation

/**
 * 好友页与邀请弹窗共用的数据/动作层：
 * - 读取 overview：首载失败显示区级错误，刷新失败保留旧数据并给出原因与更新时间戳；
 * - 搜索：trim 后为空不发请求，300ms 防抖 + Enter，请求序号防竞态；
 * - 写操作：逐行 busy 防重复提交，成功后用返回的 FriendOverview 更新并触发红点刷新；
 * - 错误只返回中文原因（拦截器已统一 Toast 一次），组件只负责行内 role=alert 展示，绝不重复弹。
 */
export function useFriends(options: UseFriendsOptions) {
  const store = useFriendBadgeStore()
  const pollEnabled = options.poll !== false

  const overview = ref<FriendOverview | null>(null)
  const loading = ref(true)
  /** 首载（无旧数据）失败原因。 */
  const error = ref('')
  /** 刷新失败原因：保留旧数据，由页面组合“当前显示 HH:mm 的数据”提示。 */
  const refreshError = ref('')
  /** 最后一次成功取得 overview 的本地时间戳（用于“上次更新”与刷新失败条）。 */
  const updatedAt = ref(0)
  const refreshing = ref(false)

  const busyKeys = ref<Record<string, boolean>>({})
  const busyAny = computed(() => Object.values(busyKeys.value).some(Boolean))

  let generation = 0
  let disposed = false

  function applyOverview(next: FriendOverview): void {
    overview.value = next
    updatedAt.value = Date.now()
    error.value = ''
    refreshError.value = ''
    store.setSummary(next.summary)
  }

  /** 写操作成功：先作废在途轮询结果，再应用最新 overview 并请求布局层校准红点。 */
  function commitOverview(next: FriendOverview): void {
    generation += 1
    applyOverview(next)
    store.requestRefresh()
  }

  /* ---------- 读取与轮询 ---------- */

  /** 真正发起 overview 读取；错误写入状态后继续抛出，让 usePolling 决定退避/停止。 */
  async function loadOnce(): Promise<void> {
    if (!options.eligible.value) {
      loading.value = false
      return
    }
    const ticket = ++generation
    if (!overview.value) loading.value = true
    try {
      const next = gameData(await getFriends())
      if (ticket !== generation || disposed) return
      applyOverview(next)
    } catch (err) {
      if (ticket !== generation || disposed) return
      const reason = gameErrorText(err) || '加载失败，请稍后重试'
      if (overview.value) refreshError.value = reason
      else error.value = reason
      throw err
    } finally {
      if (ticket === generation) loading.value = false
    }
  }

  /** 手动刷新（刷新按钮/弹窗打开）：不抛错，保留旧数据并刷新失败条。 */
  async function refreshNow(): Promise<void> {
    if (refreshing.value) return
    refreshing.value = true
    error.value = ''
    refreshError.value = ''
    if (!overview.value) loading.value = true
    try {
      await loadOnce()
    } catch {
      // loadOnce 已将原因写入 error/refreshError。
    } finally {
      refreshing.value = false
      loading.value = false
    }
  }

  const visible = ref(typeof document === 'undefined' ? true : !document.hidden)
  function syncVisibility(): void {
    visible.value = typeof document === 'undefined' ? true : !document.hidden
  }

  const polling = pollEnabled
    ? usePolling({
      intervalMs: FRIEND_POLL_INTERVAL_MS,
      immediate: true,
      enabled: computed(() => options.eligible.value && visible.value),
      tick: async () => {
        await loadOnce()
        return 'continue'
      },
      onError: () => {
        // 页面已写入错误态；瞬时故障由 usePolling 退避重试，这里静默。
      },
    })
    : null

  /** 错误条重试：轮询还在则立即同步，已停止（业务错误/403 等）则重新启动轮询。 */
  function retry(): void {
    error.value = ''
    refreshError.value = ''
    if (!overview.value) loading.value = true
    if (polling) {
      if (polling.active.value) polling.refreshNow()
      else polling.start()
      return
    }
    void refreshNow()
  }

  /* ---------- 搜索 ---------- */

  const keyword = ref('')
  const submittedKeyword = ref('')
  const searchItems = ref<FriendSearchRow[]>([])
  const searchTruncated = ref(false)
  const searchLoading = ref(false)
  const searchError = ref('')
  const searchHint = ref('')
  const searched = ref(false)
  let searchSequence = 0
  let searchTimer: ReturnType<typeof setTimeout> | undefined

  function clearSearchTimer(): void {
    if (searchTimer !== undefined) {
      clearTimeout(searchTimer)
      searchTimer = undefined
    }
  }

  function resetSearchState(hint = ''): void {
    searchSequence += 1
    submittedKeyword.value = ''
    searchItems.value = []
    searchTruncated.value = false
    searchError.value = ''
    searchLoading.value = false
    searched.value = false
    searchHint.value = hint
  }

  async function executeSearch(raw: string): Promise<void> {
    const text = raw.trim()
    if (!text) {
      resetSearchState('请输入昵称或用户ID')
      return
    }
    if (text.length > FRIEND_SEARCH_MAX_LENGTH) {
      resetSearchState('搜索关键词过长')
      return
    }
    const ticket = ++searchSequence
    submittedKeyword.value = text
    searched.value = true
    searchLoading.value = true
    searchError.value = ''
    searchHint.value = ''
    try {
      const result = gameData(await searchFriends(text))
      if (ticket !== searchSequence) return
      searchItems.value = result.items
      searchTruncated.value = result.truncated
    } catch (err) {
      if (ticket !== searchSequence) return
      searchItems.value = []
      searchTruncated.value = false
      searchError.value = gameErrorText(err) || '搜索失败，请稍后重试'
    } finally {
      if (ticket === searchSequence) searchLoading.value = false
    }
  }

  watch(keyword, () => {
    clearSearchTimer()
    if (!keyword.value.trim()) {
      // 清空输入：作废旧响应，回到“未搜索”空闲态，不发请求。
      resetSearchState('')
      return
    }
    searchTimer = setTimeout(() => {
      searchTimer = undefined
      void executeSearch(keyword.value)
    }, FRIEND_SEARCH_DEBOUNCE_MS)
  })

  /** Enter 提交：立即搜索；空/纯空白只给校验提示不发请求。 */
  function submitSearch(): void {
    clearSearchTimer()
    const text = keyword.value.trim()
    if (!text) {
      resetSearchState('请输入昵称或用户ID')
      return
    }
    void executeSearch(text)
  }

  /** 搜索错误条重试：重放同一关键词（已提交词优先）。 */
  function retrySearch(): void {
    clearSearchTimer()
    void executeSearch(submittedKeyword.value || keyword.value)
  }

  /** 写操作成功后同步搜索结果里的关系，避免同一对象两处状态分叉。 */
  function patchSearchRelation(userId: number, transform: SearchRelationTransform): void {
    if (!searchItems.value.some((item) => item.userId === userId)) return
    searchItems.value = searchItems.value.map((item) => (item.userId === userId ? { ...item, relation: transform(item.relation) } : item))
  }

  /* ---------- 写操作（逐行 busy 防重复提交） ---------- */

  function isBusy(key: string): boolean {
    return busyKeys.value[key] === true
  }

  function setBusy(key: string, value: boolean): void {
    const next = { ...busyKeys.value }
    if (value) next[key] = true
    else delete next[key]
    busyKeys.value = next
  }

  interface RunResult<T> {
    ok: boolean
    data?: T
    error: string
    status?: number
  }

  async function runAction<T>(key: string, work: () => Promise<T>): Promise<RunResult<T>> {
    if (!options.eligible.value) return { ok: false, error: '当前页面不可用，请刷新后重试。' }
    if (busyKeys.value[key]) return { ok: false, error: '' }
    setBusy(key, true)
    try {
      const data = await work()
      return { ok: true, data, error: '' }
    } catch (err) {
      return {
        ok: false,
        error: gameErrorText(err) || '操作失败，请稍后重试',
        status: requestStatus(err),
      }
    } finally {
      setBusy(key, false)
    }
  }

  /** #4 发起好友申请。 */
  async function sendFriendRequest(userId: number): Promise<FriendActionResult> {
    const result = await runAction(`request:${userId}`, async () => gameData(await apiRequestFriend(userId)))
    if (!result.ok || !result.data) {
      return { ok: false, error: result.error, status: result.status }
    }
    commitOverview(result.data)
    patchSearchRelation(userId, (relation) => (relation === 'NONE' ? 'OUTGOING' : relation))
    return { ok: true, error: '' }
  }

  /** #5 同意好友申请。 */
  async function acceptFriendRequest(userId: number): Promise<FriendActionResult> {
    const result = await runAction(`accept:${userId}`, async () => gameData(await apiAcceptFriendRequest(userId)))
    if (!result.ok || !result.data) {
      return { ok: false, error: result.error, status: result.status }
    }
    commitOverview(result.data)
    patchSearchRelation(userId, () => 'FRIEND')
    return { ok: true, error: '' }
  }

  /** #6 拒绝好友申请。 */
  async function rejectFriendRequest(userId: number): Promise<FriendActionResult> {
    const result = await runAction(`reject:${userId}`, async () => gameData(await apiRejectFriendRequest(userId)))
    if (!result.ok || !result.data) {
      return { ok: false, error: result.error, status: result.status }
    }
    commitOverview(result.data)
    patchSearchRelation(userId, (relation) => (relation === 'INCOMING' ? 'NONE' : relation))
    return { ok: true, error: '' }
  }

  /** #7 撤回我发出的好友申请（搜索行与发出的申请列表共用）。 */
  async function cancelFriendRequest(userId: number): Promise<FriendActionResult> {
    const result = await runAction(`withdraw:${userId}`, async () => gameData(await apiCancelFriendRequest(userId)))
    if (!result.ok || !result.data) {
      return { ok: false, error: result.error, status: result.status }
    }
    commitOverview(result.data)
    patchSearchRelation(userId, (relation) => (relation === 'OUTGOING' ? 'NONE' : relation))
    return { ok: true, error: '' }
  }

  /** #8 删除好友。 */
  async function deleteFriend(userId: number): Promise<FriendActionResult> {
    const result = await runAction(`delete:${userId}`, async () => gameData(await apiDeleteFriend(userId)))
    if (!result.ok || !result.data) {
      return { ok: false, error: result.error, status: result.status }
    }
    commitOverview(result.data)
    patchSearchRelation(userId, () => 'NONE')
    return { ok: true, error: '' }
  }

  /** #9 邀请好友加入房间。 */
  async function inviteFriend(roomId: string, userId: number): Promise<FriendActionResult> {
    const result = await runAction(`invite:${roomId}:${userId}`, async () => gameData(await apiInviteToRoom(roomId, userId)))
    if (!result.ok || !result.data) {
      return { ok: false, error: result.error, status: result.status }
    }
    commitOverview(result.data)
    return { ok: true, error: '' }
  }

  /** #10 撤回房间邀请。 */
  async function cancelInvite(roomId: string, userId: number): Promise<FriendActionResult> {
    const result = await runAction(`cancel-invite:${roomId}:${userId}`, async () => gameData(await apiCancelRoomInvite(roomId, userId)))
    if (!result.ok || !result.data) {
      return { ok: false, error: result.error, status: result.status }
    }
    commitOverview(result.data)
    return { ok: true, error: '' }
  }

  /** #11 接受房间邀请：成功返回 RoomView，并后台重新拉取 overview 校准列表与红点。 */
  async function acceptInvite(roomId: string): Promise<FriendActionResult> {
    if (!options.eligible.value) return { ok: false, error: '当前页面不可用，请刷新后重试。' }
    const key = `accept-invite:${roomId}`
    if (busyKeys.value[key]) return { ok: false, error: '' }
    setBusy(key, true)
    try {
      const room = gameData(await apiAcceptRoomInvite(roomId))
      store.requestRefresh()
      void refreshNow()
      return { ok: true, error: '', room }
    } catch (err) {
      return {
        ok: false,
        error: gameErrorText(err) || '操作失败，请稍后重试',
        status: requestStatus(err),
        inviteGone: isInviteGoneError(err),
      }
    } finally {
      setBusy(key, false)
    }
  }

  /** #12 拒绝房间邀请。 */
  async function rejectInvite(roomId: string): Promise<FriendActionResult> {
    const result = await runAction(`reject-invite:${roomId}`, async () => gameData(await apiRejectRoomInvite(roomId)))
    if (!result.ok || !result.data) {
      const status = result.status
      return { ok: false, error: result.error, status, inviteGone: status === 404 || status === 409 }
    }
    commitOverview(result.data)
    return { ok: true, error: '' }
  }

  /** 请求布局层立即重新拉取红点摘要（弹窗关闭/写操作后调用）。 */
  function refreshBadge(): void {
    store.requestRefresh()
  }

  onMounted(() => {
    if (!pollEnabled) return
    document.addEventListener('visibilitychange', syncVisibility)
    polling?.start()
  })

  onBeforeUnmount(() => {
    disposed = true
    clearSearchTimer()
    if (!pollEnabled) return
    document.removeEventListener('visibilitychange', syncVisibility)
  })

  return {
    overview, loading, error, refreshError, updatedAt, refreshing, busyKeys, busyAny,
    refreshNow, retry, refreshBadge,
    keyword, submittedKeyword, searchItems, searchTruncated, searchLoading, searchError, searchHint, searched,
    submitSearch, retrySearch,
    isBusy, sendFriendRequest, acceptFriendRequest, rejectFriendRequest, cancelFriendRequest, deleteFriend,
    inviteFriend, cancelInvite, acceptInvite, rejectInvite,
    friendsList: computed<FriendRow[]>(() => overview.value?.friends ?? []),
  }
}
