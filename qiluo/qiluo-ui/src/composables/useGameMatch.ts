import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch, type Ref } from 'vue'
import { abandonMatch, changeMatchSettings, gameData, gameErrorText, getMatch, getMatchUpdates, requestAiTurn, setAutopilot, submitAction } from '@/api/game'
import { isTransientPollingError, usePolling, type PollingErrorContext } from '@/composables/usePolling'
import type { Arena } from '@/types/lobby'
import type { GameAction, GameMatch, MatchSettings } from '@/types/game'

const pendingPhases = new Set(['QUEUED', 'ANALYZING', 'DECIDING'])
type SettingsDraft = Omit<MatchSettings, 'commandId' | 'expectedVersion'>

/** 对局轮询周期：可见 2 秒；隐藏时低频只读心跳 15 秒（由 usePolling 负责）。 */
const POLL_INTERVAL_MS = 2000
/** 多人局轮到自己时只做低速在场心跳，不再每 2 秒请求。 */
const MULTI_HEARTBEAT_MS = 10000
/** 单人局的既有保护：长时间无推进时停链，要求手动同步。 */
const SOLO_STALL_MS = 120000
/** 对局轮询统一 8 秒超时并关闭全局 Toast；瞬时故障只由页面连接条呈现。 */
const POLL_REQUEST = { silent: true, timeout: 8000 } as const

/** 连接条只表达瞬时故障；业务错误仍走页面错误条。 */
export interface MatchConnection {
  kind: 'network' | 'busy' | 'blocked'
  retryInSeconds: number
  /** 423 响应会带“请于 N 分钟后再试”，取不到时按未知处理。 */
  blockedMinutes: number | null
}

function errorStatus(error: unknown): number | undefined {
  return (error as { response?: { status?: number } })?.response?.status
}

function isAbortError(error: unknown): boolean {
  return (error as { code?: string })?.code === 'ERR_CANCELED'
}

/** 业务码错误只有 message；真实 HTTP 错误需从响应体读取服务端原文。 */
function serverMessage(error: unknown): string {
  const msg = (error as { response?: { data?: { msg?: unknown } } })?.response?.data?.msg
  if (typeof msg === 'string' && msg) return msg
  return error instanceof Error ? error.message : ''
}

function connectionFor(error: unknown, delayMs: number): MatchConnection {
  const status = errorStatus(error)
  if (status === 423) {
    const minutes = /(\d+)\s*分钟/.exec(serverMessage(error))
    return { kind: 'blocked', retryInSeconds: Math.ceil(delayMs / 1000), blockedMinutes: minutes ? Number(minutes[1]) : null }
  }
  if (status === 429) return { kind: 'busy', retryInSeconds: Math.ceil(delayMs / 1000), blockedMinutes: null }
  return { kind: 'network', retryInSeconds: Math.ceil(delayMs / 1000), blockedMinutes: null }
}

/** 可见且已授权页面仅运行一条串行请求链；设置面板只暂停新 AI 任务。 */
export function useGameMatch(id: Ref<string>, enabled: Readonly<Ref<boolean>> = ref(true), pauseAi: Readonly<Ref<boolean>> = ref(false)) {
  const match = ref<GameMatch>()
  const loading = ref(false)
  const submitting = ref(false)
  const error = ref('')
  const notice = ref('')
  const connection = ref<MatchConnection>()
  const active = ref(false)
  const elapsed = ref(0)
  const clockTick = ref(Date.now())
  const inflight = ref(false)
  let mounted = false
  let epoch = 0
  let controller: AbortController | undefined
  let clock: ReturnType<typeof setInterval> | undefined
  let attempted = new Set<string>()
  let unconfirmedPost: string | undefined
  let pendingCommand: { signature: string; commandId: string } | undefined
  let unchangedSince = 0
  let elapsedBase = 0
  let receivedAt = 0
  // 回合倒计时只在两次服务端快照之间本地走秒：版本或回合变化时重新锚定。
  let turnKey = ''
  let turnAnchor = 0
  // 服务端快照随附的剩余毫秒与接收时刻：两次快照之间本地递减，刷新后不回到满额。
  let turnRemainingBase: number | null = null
  let turnRemainingAt = 0
  let needSync = false
  let forceSync = false
  // 提交动作遇到瞬时故障时记下提交版本，恢复同步后按服务端版本明示是否生效。
  let pendingConfirm: { version: number } | undefined
  let lastHidden: boolean | null = null
  const playing = computed(() => match.value?.status === 'PLAYING' && !match.value.state.finished)
  const arena = computed<Arena>(() => match.value?.arena ?? 'SOLO')
  const isMulti = computed(() => arena.value === 'MULTI')
  // 人类破产或狼人杀出局不代表整局结束；默认暂停新收费任务，允许在途任务只读收尾。
  const spectating = ref(false)
  const humanEliminated = computed(() => playing.value && match.value !== undefined && (
    (match.value.gameType === 'MONOPOLY'
      && match.value.state.monopoly?.players.some((player) => player.seat === match.value?.humanSeat && player.bankrupt) === true)
    || (match.value.gameType === 'WEREWOLF'
      && match.value.state.werewolf?.alive[match.value.humanSeat] === false)))
  const spectatorPaused = computed(() => humanEliminated.value && !spectating.value && !isMulti.value)
  const aiPaused = computed(() => pauseAi.value || spectatorPaused.value)
  const jobPending = computed(() => playing.value && !!match.value?.job && pendingPhases.has(match.value.job.phase))
  const myTurn = computed(() => !!match.value && playing.value && match.value.state.turn === match.value.humanSeat && !jobPending.value)
  const autopilot = computed(() => match.value?.autopilot?.enabled === true)
  // 回合分类以服务端声明为准；旧后端缺该字段时回落到“非我席位或我已托管”。
  const turnAutomated = computed(() => {
    const value = match.value
    if (!value || !playing.value) return false
    if (typeof value.turnAutomated === 'boolean') return value.turnAutomated
    return value.state.turn !== value.humanSeat || value.autopilot?.enabled === true
  })
  const idle = computed(() => active.value && enabled.value && match.value?.id === id.value && !loading.value && !submitting.value && !inflight.value && !error.value)
  const canAct = computed(() => idle.value && myTurn.value && !pauseAi.value && !humanEliminated.value && !autopilot.value && !connection.value && !(isMulti.value && turnAutomated.value))
  // 各游戏的安全窗口由规则引擎声明，不再以某一游戏的 MOVE 阶段猜测。
  const canConfigure = computed(() => idle.value && playing.value && !jobPending.value && match.value?.canConfigure === true && !connection.value)
  // 多人局即使轮到自己也要在场：可见 10 秒低速心跳；请求恒串行。
  const pollEnabled = computed(() => active.value && enabled.value && playing.value && !error.value
    && (jobPending.value || (isMulti.value && !aiPaused.value) || (turnAutomated.value && !aiPaused.value)))
  const available = () => active.value && enabled.value && !document.hidden
  const valid = (ticket: number, signal: AbortSignal) => available() && epoch === ticket && !signal.aborted
  // 隐藏页面的只读心跳同样要接收结果，但不能启动动作或任务。
  const validTick = (ticket: number, signal: AbortSignal) => active.value && enabled.value && epoch === ticket && !signal.aborted
  const measuredElapsed = () => elapsedBase + Math.max(0, Date.now() - receivedAt)
  const matchKey = (value: GameMatch) => `${value.id}:${value.version}:${value.state.turn}`
  const merge = (next: GameMatch) => {
    if (next.id !== id.value) throw new Error('返回的对局编号不一致，请重新同步')
    if (!next.state || next.state.type !== next.gameType || !Number.isSafeInteger(next.version) || next.version < 0 || !Array.isArray(next.moves)) throw new Error('返回的对局状态不完整，请重新同步')
    const previous = match.value
    if (previous?.id === next.id && next.version < previous.version) return
    if (!previous || previous.version !== next.version) unchangedSince = Date.now()
    const nextTurnKey = `${next.version}:${next.state.turn}`
    if (nextTurnKey !== turnKey) { turnKey = nextTurnKey; turnAnchor = Date.now() }
    // 去重集合只保留当前版本，不随长对局无限增长。
    attempted = new Set([...attempted].filter((attempt) => attempt === matchKey(next)))
    const observed = next.job && Number.isFinite(next.job.elapsedMs) ? Math.max(0, next.job.elapsedMs) : 0
    elapsed.value = next.job && previous?.job?.id === next.job.id && pendingPhases.has(next.job.phase)
      ? Math.max(elapsed.value, measuredElapsed(), observed) : observed
    elapsedBase = elapsed.value
    receivedAt = Date.now()
    clockTick.value = receivedAt
    // 只信任服务端给出的剩余毫秒；缺失时回落到“回合起点 + turnSeconds”的旧口径。
    turnRemainingBase = typeof next.turnRemainingMs === 'number' && Number.isFinite(next.turnRemainingMs)
      ? Math.max(0, Math.floor(next.turnRemainingMs)) : null
    turnRemainingAt = receivedAt
    connection.value = undefined
    // 最近动作仅用于当前活动面板；完整时间线由回放 events 提供。
    match.value = { ...next, reasoningEffort: next.reasoningEffort ?? '', moves: [...new Map(next.moves.map((move) => [move.seq, move])).values()].sort((a, b) => a.seq - b.seq).slice(-100) }
  }
  async function pollTick({ hidden }: { hidden: boolean }): Promise<'continue' | 'stop'> {
    const value = match.value
    if (!value || !playing.value || !active.value || !enabled.value) return 'stop'
    if (!isMulti.value && document.hidden) return 'stop'
    const switched = lastHidden !== null && lastHidden !== hidden
    lastHidden = hidden
    // 多人局轮到自己且本回合确由本人操作时，保持约 10 秒的低速在场心跳；隐藏页面的 15 秒节奏由 usePolling 提供。
    if (!hidden && isMulti.value && myTurn.value && !turnAutomated.value && !needSync && !forceSync && !connection.value && !switched
      && Date.now() - receivedAt < MULTI_HEARTBEAT_MS) return 'continue'
    forceSync = false
    const ticket = epoch
    const current = new AbortController()
    controller = current
    inflight.value = true
    try {
      if (needSync || hidden) {
        // 隐藏页面只读：绝不 POST ai-turns、绝不提交动作。
        const response = await getMatchUpdates(value.id, value.version, current.signal, POLL_REQUEST)
        if (!validTick(ticket, current.signal)) return 'stop'
        const next = gameData(response)
        merge(next)
        needSync = false
        // 提交失败后的首次同步：服务端版本已前进说明动作已落地，否则提示重新落子。
        if (pendingConfirm) {
          const confirm = pendingConfirm
          pendingConfirm = undefined
          notice.value = next.version > confirm.version ? '刚才那一步已生效。' : '刚才那一步未生效，请重新落子。'
        }
      } else if (turnAutomated.value && !jobPending.value && !aiPaused.value) {
        const key = matchKey(value)
        if (attempted.has(key)) {
          const response = await getMatchUpdates(value.id, value.version, current.signal, POLL_REQUEST)
          if (!validTick(ticket, current.signal)) return 'stop'
          merge(gameData(response))
        } else {
          unconfirmedPost = key
          attempted.add(key)
          const response = await requestAiTurn(value.id, value.version, current.signal, POLL_REQUEST)
          if (!validTick(ticket, current.signal)) return 'stop'
          merge(gameData(response))
          unconfirmedPost = undefined
        }
      } else {
        const response = await getMatchUpdates(value.id, value.version, current.signal, POLL_REQUEST)
        if (!validTick(ticket, current.signal)) return 'stop'
        merge(gameData(response))
      }
      connection.value = undefined
      if (!isMulti.value && Date.now() - unchangedSince > SOLO_STALL_MS && (turnAutomated.value || jobPending.value)) {
        error.value = '这一回合等待时间较长。已暂停自动请求，请同步状态后继续。'
        return 'stop'
      }
      return 'continue'
    } catch (e) {
      if (current.signal.aborted || isAbortError(e)) throw e
      if (unconfirmedPost) { attempted.delete(unconfirmedPost); unconfirmedPost = undefined }
      if (isTransientPollingError(e)) {
        // 瞬时故障先重新同步，再由下一次轮询按原 expectedVersion 继续。
        needSync = true
        throw e
      }
      // 多人局版本冲突不打断链路：自动同步后继续。
      if (isMulti.value && errorStatus(e) === 409) {
        needSync = true
        notice.value = '局面已更新，已同步到最新。'
        return 'continue'
      }
      throw e
    } finally {
      if (controller === current) { controller = undefined; inflight.value = false }
    }
  }
  function pollError(e: unknown, context: PollingErrorContext) {
    if (context.delayMs > 0) {
      connection.value = connectionFor(e, context.delayMs)
      return
    }
    connection.value = undefined
    error.value = gameErrorText(e)
  }
  const polling = usePolling({ intervalMs: POLL_INTERVAL_MS, hiddenIntervalMs: 15000, immediate: false, enabled: pollEnabled, tick: pollTick, onError: pollError })
  function cancelChain() {
    ++epoch
    controller?.abort()
    controller = undefined
    polling.stop()
    // 未确认送达时，恢复先查询，再以原 expectedVersion 重试。
    if (unconfirmedPost) attempted.delete(unconfirmedPost)
    unconfirmedPost = undefined
    inflight.value = false
  }
  function resumePolling() {
    if (pollEnabled.value) polling.start()
    else polling.stop()
  }
  async function refresh() {
    if (!available() || submitting.value) return
    cancelChain()
    const ticket = epoch
    const current = new AbortController()
    controller = current
    inflight.value = true
    loading.value = true
    error.value = ''
    unchangedSince = Date.now()
    try {
      if (!id.value) throw new Error('缺少对局编号，请从游戏广场重新进入')
      const response = await getMatch(id.value, current.signal, POLL_REQUEST)
      if (!valid(ticket, current.signal)) return
      merge(gameData(response))
      needSync = false
    } catch (e) {
      if (valid(ticket, current.signal)) {
        if (isTransientPollingError(e) && match.value) connection.value = connectionFor(e, POLL_INTERVAL_MS)
        else error.value = gameErrorText(e)
      }
    } finally { if (ticket === epoch) { loading.value = false; inflight.value = false; controller = undefined; resumePolling() } }
  }
  async function mutate(kind: 'action' | 'settings' | 'abandon' | 'autopilot', action?: GameAction, settings?: SettingsDraft,
    autopilotInput?: { enabled: boolean; agentId?: number }) {
    if (!available() || !match.value || !playing.value || submitting.value) return false
    if (kind === 'action' && !canAct.value) return false
    if (kind === 'settings' && !canConfigure.value) return false
    if (kind === 'autopilot' && (!autopilotInput || loading.value)) return false
    // 放弃/托管开关可中断读请求；迟到响应不能覆盖放弃或接管结果。
    if (kind === 'abandon' || kind === 'autopilot') cancelChain()
    else polling.stop()
    const value = match.value
    const ticket = epoch
    const current = new AbortController()
    controller = current
    submitting.value = true
    loading.value = false
    inflight.value = true
    error.value = ''
    pendingConfirm = undefined
    try {
      const signature = JSON.stringify([value.id, value.version, kind, action, settings, autopilotInput])
      if (pendingCommand?.signature !== signature) pendingCommand = { signature, commandId: crypto.randomUUID() }
      const command = { commandId: pendingCommand.commandId, expectedVersion: value.version }
      const response = kind === 'action' && action
        ? await submitAction(value.id, { ...command, action }, current.signal, POLL_REQUEST)
        : kind === 'settings' && settings
          ? await changeMatchSettings(value.id, { ...settings, ...command }, current.signal)
          : kind === 'autopilot' && autopilotInput
            ? await setAutopilot(value.id, { expectedVersion: value.version, ...autopilotInput }, current.signal)
            : await abandonMatch(value.id, current.signal)
      if (!valid(ticket, current.signal)) return false
      merge(gameData(response))
      // 托管开关是版本中性的；清空请求去重键，确保接管或开启后能立即发起下一个回合。
      if (kind === 'autopilot') {
        attempted = new Set()
        unchangedSince = Date.now()
      }
      pendingCommand = undefined
      return true
    } catch (e) {
      // 托管开关等业务校验失败不改变对局状态：拦截器已弹 Toast，保留轮询链。
      if (valid(ticket, current.signal) && kind !== 'autopilot') {
        // 多人局版本冲突自动同步后继续；单人局保持“停链并要求手动同步”。
        if (isMulti.value && errorStatus(e) === 409) {
          needSync = true
          notice.value = '局面已更新，已同步到最新。'
        } else if (errorStatus(e) === 429 || errorStatus(e) === 423) {
          // 限流与临时封禁不是业务失败：走连接条口径，文案不提额度，并自动重新同步。
          needSync = true
          connection.value = connectionFor(e, POLL_INTERVAL_MS)
          if (isMulti.value && kind === 'action') pendingConfirm = { version: value.version }
        } else if (isMulti.value && isTransientPollingError(e)) {
          // 断网/超时/5xx：不停链、不判离线；保持心跳，恢复后自动同步并告知该步是否生效。
          needSync = true
          connection.value = connectionFor(e, POLL_INTERVAL_MS)
          if (kind === 'action') pendingConfirm = { version: value.version }
        } else error.value = gameErrorText(e)
      }
      return false
    } finally { if (ticket === epoch) { submitting.value = false; inflight.value = false; controller = undefined; resumePolling() } }
  }
  const stop = () => {
    active.value = false
    // 离开、隐藏或失活后撤销本次观战同意，恢复不会静默继续收费。
    spectating.value = false
    cancelChain()
    clearInterval(clock)
    clock = undefined
    turnRemainingBase = null
    pendingConfirm = undefined
    submitting.value = false
    loading.value = false
  }
  const startClock = () => {
    clearInterval(clock)
    clock = setInterval(() => {
      clockTick.value = Date.now()
      if (jobPending.value) elapsed.value = measuredElapsed()
    }, 1000)
  }
  const resume = () => {
    if (!mounted || !enabled.value || document.hidden || active.value) return
    active.value = true
    // 在服务端已耗时基础上使用本地增量，不相减不同机器的时钟。
    startClock()
    void refresh()
  }
  const visibility = () => {
    if (document.hidden) {
      // 多人局隐藏不等于离线：保留低频只读心跳；单人局保持既有停链语义。
      if (isMulti.value && playing.value) { clearInterval(clock); clock = undefined }
      else stop()
    } else if (active.value) {
      // 多人局恢复可见：usePolling 会立即同步一次；这里只补回计时器并强制忽略 10 秒心跳节流。
      forceSync = true
      startClock()
    } else resume()
  }
  onMounted(() => { mounted = true; document.addEventListener('visibilitychange', visibility); resume() })
  onActivated(() => { mounted = true; resume() })
  onDeactivated(() => { mounted = false; stop() })
  onBeforeUnmount(() => { mounted = false; stop(); document.removeEventListener('visibilitychange', visibility) })
  watch(id, () => {
    stop()
    match.value = undefined
    elapsed.value = 0
    attempted = new Set()
    pendingCommand = undefined
    pendingConfirm = undefined
    needSync = false
    turnKey = ''
    turnRemainingBase = null
    resume()
  }, { flush: 'sync' })
  watch(enabled, (value) => { if (value) resume(); else stop() }, { flush: 'sync' })
  watch(aiPaused, (value) => { if (!value) resumePolling() }, { flush: 'sync' })
  /** 只有可见且正在等待同意的对局可恢复观战，不发起额外并行请求。 */
  const continueSpectating = () => { if (available() && spectatorPaused.value) spectating.value = true }
  // 服务端已给出剩余毫秒时只做本地递减；旧后端缺字段时才用本机回合锚点兜底。
  const remainingFromServer = () => turnRemainingBase === null
    ? null : Math.max(0, Math.floor((turnRemainingBase - Math.max(0, clockTick.value - turnRemainingAt)) / 1000))
  const turnElapsed = computed(() => {
    const value = match.value
    const limit = value?.turnSeconds ?? 0
    const remaining = remainingFromServer()
    if (remaining !== null && value && limit > 0) return Math.max(0, limit - remaining)
    return Math.max(0, Math.floor((clockTick.value - turnAnchor) / 1000))
  })
  const turnRemaining = computed(() => {
    const value = match.value
    const limit = value?.turnSeconds ?? 0
    if (!playing.value || !value || limit <= 0) return null
    const remaining = remainingFromServer()
    if (remaining !== null) return remaining
    return value.turnDeadline ? Math.max(0, limit - Math.max(0, Math.floor((clockTick.value - turnAnchor) / 1000))) : null
  })
  const turnUrgent = computed(() => turnRemaining.value !== null && turnRemaining.value <= 30)
  const dismissNotice = () => { notice.value = '' }
  return { match, loading, submitting, error, notice, connection, active, elapsed, clockTick, myTurn, turnAutomated, isMulti, arena,
    canAct, canConfigure, jobPending, autopilot, refresh, turnElapsed, turnRemaining, turnUrgent, dismissNotice,
    humanEliminated, spectatorPaused, continueSpectating,
    act: (action: GameAction) => mutate('action', action),
    settings: (draft: SettingsDraft) => mutate('settings', undefined, draft), abandon: () => mutate('abandon'),
    autopilotToggle: (enabled: boolean, autopilotAgentId?: number) => mutate('autopilot', undefined, undefined, { enabled, agentId: autopilotAgentId }) }
}
