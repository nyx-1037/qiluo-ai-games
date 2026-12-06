import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch, type Ref } from 'vue'
import { abandonMatch, changeMatchSettings, gameData, gameErrorText, getMatch, getMatchUpdates, requestAiTurn, submitAction } from '@/api/game'
import type { GameAction, GameMatch, MatchSettings } from '@/types/game'

const pendingPhases = new Set(['QUEUED', 'ANALYZING', 'DECIDING'])
type SettingsDraft = Omit<MatchSettings, 'commandId' | 'expectedVersion'>

/** 可见且已授权页面仅运行一条串行请求链；设置面板只暂停新 AI 任务。 */
export function useGameMatch(id: Ref<string>, enabled: Readonly<Ref<boolean>> = ref(true), pauseAi: Readonly<Ref<boolean>> = ref(false)) {
  const match = ref<GameMatch>()
  const loading = ref(false)
  const submitting = ref(false)
  const error = ref('')
  const active = ref(false)
  const elapsed = ref(0)
  const inflight = ref(false)
  let mounted = false
  let epoch = 0
  let controller: AbortController | undefined
  let timer: ReturnType<typeof setTimeout> | undefined
  let clock: ReturnType<typeof setInterval> | undefined
  let attempted = new Set<string>()
  let unconfirmedPost: string | undefined
  let pendingCommand: { signature: string; commandId: string } | undefined
  let unchangedSince = 0
  let elapsedBase = 0
  let receivedAt = 0
  const playing = computed(() => match.value?.status === 'PLAYING' && !match.value.state.finished)
  // 人类破产或狼人杀出局不代表整局结束；默认暂停新收费任务，允许在途任务只读收尾。
  const spectating = ref(false)
  const humanEliminated = computed(() => playing.value && match.value !== undefined && (
    (match.value.gameType === 'MONOPOLY'
      && match.value.state.monopoly?.players.some((player) => player.seat === match.value?.humanSeat && player.bankrupt) === true)
    || (match.value.gameType === 'WEREWOLF'
      && match.value.state.werewolf?.alive[match.value.humanSeat] === false)))
  const spectatorPaused = computed(() => humanEliminated.value && !spectating.value)
  const aiPaused = computed(() => pauseAi.value || spectatorPaused.value)
  const jobPending = computed(() => playing.value && !!match.value?.job && pendingPhases.has(match.value.job.phase))
  const myTurn = computed(() => !!match.value && playing.value && match.value.state.turn === match.value.humanSeat && !jobPending.value)
  const idle = computed(() => active.value && enabled.value && match.value?.id === id.value && !loading.value && !submitting.value && !inflight.value && !error.value)
  const canAct = computed(() => idle.value && myTurn.value && !pauseAi.value && !humanEliminated.value)
  // 各游戏的安全窗口由规则引擎声明，不再以某一游戏的 MOVE 阶段猜测。
  const canConfigure = computed(() => idle.value && playing.value && !jobPending.value && match.value?.canConfigure === true)
  const available = () => active.value && enabled.value && !document.hidden
  const aiTurn = () => !!match.value && playing.value && match.value.state.turn !== match.value.humanSeat
  const key = (value: GameMatch) => `${value.id}:${value.version}:${value.state.turn}`
  const valid = (ticket: number, signal: AbortSignal) => available() && epoch === ticket && !signal.aborted
  const measuredElapsed = () => elapsedBase + Math.max(0, Date.now() - receivedAt)
  const merge = (next: GameMatch) => {
    if (next.id !== id.value) throw new Error('返回的对局编号不一致，请重新同步')
    if (!next.state || next.state.type !== next.gameType || !Number.isSafeInteger(next.version) || next.version < 0 || !Array.isArray(next.moves)) throw new Error('返回的对局状态不完整，请重新同步')
    const previous = match.value
    if (previous?.id === next.id && next.version < previous.version) return
    if (!previous || previous.version !== next.version) unchangedSince = Date.now()
    // 去重集合只保留当前版本，不随长对局无限增长。
    attempted = new Set([...attempted].filter((attempt) => attempt === key(next)))
    const observed = next.job && Number.isFinite(next.job.elapsedMs) ? Math.max(0, next.job.elapsedMs) : 0
    elapsed.value = next.job && previous?.job?.id === next.job.id && pendingPhases.has(next.job.phase)
      ? Math.max(elapsed.value, measuredElapsed(), observed) : observed
    elapsedBase = elapsed.value
    receivedAt = Date.now()
    // 最近动作仅用于当前活动面板；完整时间线由回放 events 提供。
    match.value = { ...next, reasoningEffort: next.reasoningEffort ?? '', moves: [...new Map(next.moves.map((move) => [move.seq, move])).values()].sort((a, b) => a.seq - b.seq).slice(-100) }
  }
  const schedule = () => {
    clearTimeout(timer)
    timer = undefined
    if (available() && (jobPending.value || (aiTurn() && !aiPaused.value)) && !error.value) timer = setTimeout(() => { void advance() }, 2000)
  }
  async function advance() {
    if (!available() || inflight.value || !match.value || error.value || (!jobPending.value && (!aiTurn() || aiPaused.value))) return
    const ticket = epoch
    const current = new AbortController()
    controller = current
    inflight.value = true
    try {
      const value = match.value
      // 恢复中的在途任务只轮询，不再次创建。
      if (jobPending.value) attempted.add(key(value))
      if (aiTurn() && !jobPending.value && !attempted.has(key(value))) {
        unconfirmedPost = key(value)
        attempted.add(unconfirmedPost)
        const response = await requestAiTurn(value.id, value.version, current.signal)
        if (!valid(ticket, current.signal)) return
        merge(gameData(response))
        unconfirmedPost = undefined
      } else {
        const response = await getMatchUpdates(value.id, value.version, current.signal)
        if (!valid(ticket, current.signal)) return
        merge(gameData(response))
      }
      if (Date.now() - unchangedSince > 120000 && (aiTurn() || jobPending.value)) error.value = '这一回合等待时间较长。已暂停自动请求，请同步状态后继续。'
    } catch (e) {
      if (valid(ticket, current.signal)) {
        if (unconfirmedPost) attempted.delete(unconfirmedPost)
        unconfirmedPost = undefined
        error.value = gameErrorText(e)
      }
    } finally { if (ticket === epoch) { inflight.value = false; controller = undefined; schedule() } }
  }
  function cancelChain() {
    ++epoch
    controller?.abort()
    controller = undefined
    clearTimeout(timer)
    timer = undefined
    // 未确认送达时，恢复先查询，再以原 expectedVersion 重试。
    if (unconfirmedPost) attempted.delete(unconfirmedPost)
    unconfirmedPost = undefined
    inflight.value = false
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
      const response = await getMatch(id.value, current.signal)
      if (!valid(ticket, current.signal)) return
      merge(gameData(response))
    } catch (e) {
      if (valid(ticket, current.signal)) error.value = gameErrorText(e)
    } finally { if (ticket === epoch) { loading.value = false; inflight.value = false; controller = undefined; schedule() } }
  }
  async function mutate(kind: 'action' | 'settings' | 'abandon', action?: GameAction, settings?: SettingsDraft) {
    if (!available() || !match.value || !playing.value || submitting.value) return false
    if (kind === 'action' && !canAct.value) return false
    if (kind === 'settings' && !canConfigure.value) return false
    // 放弃可中断读请求；迟到响应不能覆盖放弃结果。
    if (kind === 'abandon') cancelChain()
    clearTimeout(timer)
    const value = match.value
    const ticket = epoch
    const current = new AbortController()
    controller = current
    submitting.value = true
    loading.value = false
    inflight.value = true
    error.value = ''
    try {
      const signature = JSON.stringify([value.id, value.version, kind, action, settings])
      if (pendingCommand?.signature !== signature) pendingCommand = { signature, commandId: crypto.randomUUID() }
      const command = { commandId: pendingCommand.commandId, expectedVersion: value.version }
      const response = kind === 'action' && action
        ? await submitAction(value.id, { ...command, action }, current.signal)
        : kind === 'settings' && settings
          ? await changeMatchSettings(value.id, { ...settings, ...command }, current.signal)
          : await abandonMatch(value.id, current.signal)
      if (!valid(ticket, current.signal)) return false
      merge(gameData(response))
      pendingCommand = undefined
      return true
    } catch (e) {
      if (valid(ticket, current.signal)) error.value = gameErrorText(e)
      return false
    } finally { if (ticket === epoch) { submitting.value = false; inflight.value = false; controller = undefined; schedule() } }
  }
  const stop = () => {
    active.value = false
    // 离开、隐藏或失活后撤销本次观战同意，恢复不会静默继续收费。
    spectating.value = false
    cancelChain()
    clearInterval(clock)
    clock = undefined
    submitting.value = false
    loading.value = false
  }
  const resume = () => {
    if (!mounted || !enabled.value || document.hidden || active.value) return
    active.value = true
    // 在服务端已耗时基础上使用本地增量，不相减不同机器的时钟。
    clock = setInterval(() => { if (jobPending.value) elapsed.value = measuredElapsed() }, 1000)
    void refresh()
  }
  const visibility = () => { if (document.hidden) stop(); else resume() }
  onMounted(() => { mounted = true; document.addEventListener('visibilitychange', visibility); resume() })
  onActivated(() => { mounted = true; resume() })
  onDeactivated(() => { mounted = false; stop() })
  onBeforeUnmount(() => { mounted = false; stop(); document.removeEventListener('visibilitychange', visibility) })
  watch(id, () => { stop(); match.value = undefined; elapsed.value = 0; attempted = new Set(); pendingCommand = undefined; resume() }, { flush: 'sync' })
  watch(enabled, (value) => { if (value) resume(); else stop() }, { flush: 'sync' })
  watch(aiPaused, schedule, { flush: 'sync' })
  /** 只有可见且正在等待同意的对局可恢复观战，不发起额外并行请求。 */
  const continueSpectating = () => { if (available() && spectatorPaused.value) spectating.value = true }
  return { match, loading, submitting, error, active, elapsed, myTurn, canAct, canConfigure, jobPending, refresh,
    humanEliminated, spectatorPaused, continueSpectating,
    act: (action: GameAction) => mutate('action', action),
    settings: (draft: SettingsDraft) => mutate('settings', undefined, draft), abandon: () => mutate('abandon') }
}
