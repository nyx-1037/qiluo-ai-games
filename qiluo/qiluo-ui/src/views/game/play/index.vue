<script setup lang="ts">
import { computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { NAlert, NButton, NForm, NFormItem, NModal, NSelect, NSwitch, NTag } from 'naive-ui'
import { gameData, gameErrorText, getCatalog, listAgents, listGameModels } from '@/api/game'
import type { GameAgent, GameCatalog, GameModel, GameSeat, GameType, MatchPreferences } from '@/types/game'
import type { SeatControl } from '@/types/lobby'
import { useGameMatch } from '@/composables/useGameMatch'
import { useLeaveGuard } from '@/composables/useLeaveGuard'
import { useSettingsStore } from '@/stores/settings'
import AgentAvatar from '@/components/game/AgentAvatar.vue'
import AgentFields from '@/components/game/AgentFields.vue'
import GameFeedback from '@/components/game/GameFeedback.vue'
import MatchActivity from '@/components/game/MatchActivity.vue'
import WerewolfSidebar from '@/components/game/WerewolfSidebar.vue'
import DesktopHint from '@/components/game/DesktopHint.vue'
import GameRulesCard from '@/components/game/GameRulesCard.vue'
import GameResultOverlay from '@/components/game/GameResultOverlay.vue'
import ModelActivity from '@/components/game/ModelActivity.vue'
import BoardThemePicker from '@/components/game/BoardThemePicker.vue'
import GeoScape, { type GeoScapeVariant } from '@/components/game/GeoScape.vue'
import { resultOutcome, resultTexts, shouldCelebrate, type ResultOutcome, type ResultSnapshot } from '@/components/game/gameResult'
import BoardStage from '../BoardStage.vue'
import { effortOptions, gameNames, isMock, modeNames, textCapabilities, useGameRoute } from '../support'
import '@/styles/game.scss'

const route = useRoute()
const router = useRouter()
const { path: pagePath, value: id, eligible: routeEligible } = useGameRoute('id')
const leaving = ref(false)
const editor = ref(false)
const eligible = computed(() => routeEligible.value && !leaving.value)
const {
  match, loading, submitting, error, notice, connection, active, elapsed, clockTick, myTurn, turnAutomated, isMulti,
  canAct, canConfigure, jobPending, autopilot, refresh, act, abandon, settings, spectatorPaused, continueSpectating, humanEliminated,
  autopilotToggle, turnElapsed, turnRemaining, turnUrgent, dismissNotice,
} = useGameMatch(id, eligible, editor)
const root = ref<HTMLElement>()
const full = ref(false)
const immersive = ref(false)
const fullBusy = ref(false)
const fullscreenNote = ref('')
const confirmation = ref<'leave' | 'abandon'>()
const settingsStore = useSettingsStore()
const boardTheme = computed({
  get: () => settingsStore.boardTheme,
  set: (value) => settingsStore.changeSetting('boardTheme', value),
})
const backdropOpacity = computed({
  get: () => settingsStore.backdropOpacity,
  set: (value: number) => settingsStore.changeSetting('backdropOpacity', value),
})
const reducedMotion = computed({
  get: () => settingsStore.reducedMotion,
  set: (value: boolean) => settingsStore.changeSetting('reducedMotion', value),
})
const debugMode = computed({
  get: () => settingsStore.debugMode,
  set: (value: boolean) => settingsStore.changeSetting('debugMode', value),
})
/** 棋盘背景按对局类型切换几何构图；跳棋按变体区分星盘与国际跳棋。 */
const BACKDROP_VARIANTS: Record<GameType, GeoScapeVariant> = {
  GOMOKU: 'gomoku', DOUDIZHU: 'doudizhu', AEROPLANE: 'aeroplane', MONOPOLY: 'monopoly',
  XIANGQI: 'xiangqi', GO: 'go', CHECKERS: 'checkers', WEREWOLF: 'werewolf',
}
const backdropVariant = computed<GeoScapeVariant>(() => {
  const current = match.value
  if (!current) return 'gomoku'
  if (current.gameType === 'CHECKERS') return current.state.checkers?.variant === 'INTL' ? 'draughts' : 'checkers'
  return BACKDROP_VARIANTS[current.gameType] ?? 'gomoku'
})
const models = ref<GameModel[]>([])
const presets = ref<GameAgent[]>([])
const replaceAgents = ref(false)
const agents = ref<{ seat: number; agent: GameAgent }[]>([])
const draft = ref<MatchPreferences>({ mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false })
// 规则卡只是展示目录，不参与任何对局裁决。
const rules = ref<GameCatalog>()
let rulesController: AbortController | undefined
const celebration = ref<{ key: string; outcome: ResultOutcome; subtitle: string }>()
let resultSnapshot: ResultSnapshot | undefined
const eliminatedAcknowledged = ref(false)
const resultCopy = computed(() => match.value && isMulti.value ? resultTexts(match.value) : { title: '', detail: '' })
const resultLabel = computed(() => {
  const value = match.value
  if (!value) return ''
  if (value.status === 'ABANDONED') return '本局已放弃'
  return value.result || (value.state.winner < 0 ? '平局，同样精彩' : `${value.seats.find((seat) => seat.seat === value.state.winner)?.name ?? '获胜席位'} 获胜`)
})
function observeResult(value = match.value) {
  const next = value ? { id: value.id, status: value.status, finished: value.status !== 'PLAYING' || value.state.finished } : undefined
  if (value && next && shouldCelebrate(resultSnapshot, next)) {
    let outcome: ResultOutcome | null = null
    if (value.arena === 'MULTI') {
      if (value.endReason !== 'OPPONENT_LEFT' && value.endReason !== 'ALL_OFFLINE' && value.endReason !== 'MUTUAL_OFFLINE' && value.myOutcome && value.myOutcome !== 'UNFINISHED') {
        outcome = value.myOutcome === 'WIN' ? 'victory' : value.myOutcome === 'LOSS' ? 'defeat' : 'draw'
      }
    } else {
      outcome = resultOutcome(value.state, value.humanSeat, value.status === 'FINISHED' || value.state.finished)
    }
    if (outcome) {
      const texts = value.arena === 'MULTI' ? resultTexts(value) : undefined
      celebration.value = { key: `${value.id}:${value.version}`, outcome, subtitle: texts?.detail || value.result || resultLabel.value }
    }
  }
  resultSnapshot = next
}
watch(match, observeResult, { flush: 'post' })
watch(() => match.value?.id, () => { eliminatedAcknowledged.value = false })
async function loadRules(type: GameType) {
  rulesController?.abort()
  const controller = new AbortController()
  rulesController = controller
  rules.value = undefined
  try {
    const catalog = gameData(await getCatalog(type, controller.signal))
    if (!controller.signal.aborted && rulesController === controller) rules.value = catalog
  } catch { /* 规则卡只是辅助信息，读取失败不阻断对局。 */ }
}
const settingsLoading = ref(false)
const settingsError = ref('')
let settingsVersion = 0
let settingsController: AbortController | undefined
let returnFocus: HTMLElement | null = null
/** 弹窗触发元素：关闭后把焦点还给来源；打开后由 @after-enter 把焦点移入弹窗。 */
let dialogFocus: HTMLElement | null = null
let screenGeneration = 0
let listening = false
const phases: Record<string, string> = { QUEUED: '等待执行', ANALYZING: '文本模型分析', DECIDING: '决策模型选择', COMPLETED: '回合完成', FALLBACK: '本地策略接管', CANCELLED: '任务已取消' }
const currentSeat = computed(() => match.value?.seats.find((seat) => seat.seat === match.value?.state.turn))
const finished = computed(() => !!match.value && (match.value.status !== 'PLAYING' || match.value.state.finished))
const estatePhases: Record<string, string> = { MANAGEMENT: '资产管理', BUILD_REQUESTS: '建造意向', ROLL: '掷骰', JAIL: '出狱选择', PURCHASE: '购买地契', AUCTION: '公开竞拍', TRADE: '交易响应', DEBT: '债务救援', TRANSFER: '抵押继承' }
const werewolfPhases: Record<string, string> = { NIGHT: '夜晚行动', DISCUSSION: '白天发言', VOTE: '投票放逐', FINISHED: '本局结束' }
const werewolfSteps: Record<string, string> = { WOLF: '狼人袭击', SEER: '预言家查验', WITCH: '女巫用药' }
const decisionLabel = computed(() => {
  const value = match.value
  if (!value) return '回合'
  if (value.gameType === 'MONOPOLY') return estatePhases[value.state.phase] ?? '当前决策'
  if (value.gameType === 'WEREWOLF') {
    const phase = value.state.werewolf?.phase ?? value.state.phase
    const step = value.state.werewolf?.step
    return phase === 'NIGHT' && step ? `夜晚 · ${werewolfSteps[step] ?? step}` : werewolfPhases[phase] ?? '当前决策'
  }
  return '回合'
})
/* ---------- 多人席位、回合计时与连接状态 ---------- */
const controlOf = (seat: { control?: SeatControl; human: boolean; seat: number }): SeatControl =>
  seat.control ?? (seat.human ? (seat.seat === match.value?.humanSeat ? 'SELF' : 'HUMAN') : 'AI')
const humanSeats = computed(() => (match.value?.seats ?? []).filter((seat) => seat.human))
const humanCount = computed(() => humanSeats.value.length)
const twoHumans = computed(() => isMulti.value && humanCount.value === 2)
const waitSeat = computed(() => currentSeat.value && currentSeat.value.seat !== match.value?.humanSeat ? currentSeat.value : undefined)
// 离线剩余秒数以服务端 offlineSince 为锚点：刷新后不回退，也不在 computed 里写 Map。
const offlineRemaining = (seat: GameSeat): number | null => {
  const limit = match.value?.offlineSeconds ?? 0
  if (seat.online !== false || seat.offlineSince == null || limit <= 0) return null
  const elapsedOffline = Math.max(0, Math.floor((clockTick.value - seat.offlineSince) / 1000))
  return Math.max(0, limit - elapsedOffline)
}
const opponentOfflineSeconds = computed(() => {
  const value = match.value
  const other = twoHumans.value ? humanSeats.value.find((seat) => seat.seat !== value?.humanSeat) : undefined
  return other ? offlineRemaining(other) : null
})
// 3+ 人局当前回合席位离线：横幅说明超过阈值后由系统代管。
const offlineTurnSeat = computed(() => {
  const value = match.value
  if (!value || !isMulti.value || humanCount.value < 3) return undefined
  const seat = currentSeat.value
  return seat && seat.human && seat.online === false ? seat : undefined
})
const clockText = (seconds: number) => `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`
const subtitle = computed(() => {
  if (!match.value) return '正在同步服务端存档'
  if (!isMulti.value) return modeNames[match.value.mode]
  const rated = rules.value?.multiplayer?.rated
  if (rated === true) return '联机对局 · 天梯计分'
  if (rated === false) return '联机对局 · 不计分'
  return '联机对局'
})
const turnLabel = computed(() => {
  const value = match.value
  if (!value) return ''
  if (finished.value) return '本局已结束'
  if (!active.value) return '对局已暂停'
  if (loading.value) return '正在同步对局'
  if (error.value) return '等待重新同步'
  if (submitting.value) return '正在确认你的操作'
  if (spectatorPaused.value) return '你已破产 · 等待观战确认'
  if (editor.value) return '回合边界 · 调整设置中'
  if (isMulti.value) {
    if (humanEliminated.value) return '你已出局 · 对局继续'
    const offline = opponentOfflineSeconds.value
    if (offline !== null) return `对手已离线，${offline} 秒后未回来你将获胜`
    const offlineSeat = offlineTurnSeat.value
    if (offlineSeat) return `${offlineSeat.seat === value.humanSeat ? '你' : offlineSeat.name} 已离线`
    const seat = waitSeat.value
    if (turnAutomated.value) {
      if (seat && seat.seat === value.humanSeat) return '系统代管 · 你的席位'
      if (seat && controlOf(seat) === 'SYSTEM') return `系统代管 · ${seat.name}`
      return `${seat?.name ?? 'AI'} 行动中 · 本地策略`
    }
    if (myTurn.value) return `轮到你了 · ${decisionLabel.value}`
    if (seat) return humanCount.value === 2 ? `等待对手行动 · ${decisionLabel.value}` : `等待 ${seat.name} 行动 · ${decisionLabel.value}`
    return `等待对手行动 · ${decisionLabel.value}`
  }
  if (autopilot.value && myTurn.value) return `托管中 · ${match.value?.autopilot?.name ?? '本地策略'} 正在操作`
  return myTurn.value ? `轮到你了 · ${decisionLabel.value}` : `${currentSeat.value?.name ?? 'AI'} · ${decisionLabel.value}`
})
// 计时数字放进 role="timer"（不自动播报）；只有 30 秒预警进入 polite live region 且每次只播报一次。
const turnMeta = computed(() => {
  const value = match.value
  if (!value || finished.value || error.value || !isMulti.value) return ''
  if (opponentOfflineSeconds.value !== null) return myTurn.value ? '轮到你时仍可行动。' : ''
  if (offlineTurnSeat.value) return `超过 ${value.offlineSeconds ?? 0} 秒由系统代管`
  if (turnAutomated.value && waitSeat.value?.seat === value.humanSeat) return '本地策略，不消耗额度。'
  const count = typeof value.timeoutCount === 'number' ? value.timeoutCount : 0
  const limit = typeof value.timeoutLimit === 'number' ? value.timeoutLimit : 0
  const timeoutNote = count > 0 ? `本局已被代走 ${count} 次${limit > 0 ? `，累计 ${limit} 次按离开处理` : ''}` : ''
  if (myTurn.value && turnRemaining.value !== null) {
    const main = turnUrgent.value ? `即将由系统代走（${turnRemaining.value} 秒）` : `本回合剩余 ${clockText(turnRemaining.value)}`
    return timeoutNote ? `${main} · ${timeoutNote}` : main
  }
  if (!myTurn.value && turnElapsed.value > 0) {
    return humanCount.value === 2 ? `对手已思考 ${turnElapsed.value} 秒` : `${waitSeat.value?.name ?? '对手'} 已思考 ${turnElapsed.value} 秒`
  }
  return ''
})
// 累计超时接近上限时的预警：2 人局判负，3+ 人局转为系统代管到终局。
const timeoutWarning = computed(() => {
  const value = match.value
  if (!value || finished.value || !isMulti.value) return ''
  const count = value.timeoutCount
  const limit = value.timeoutLimit
  if (typeof count !== 'number' || typeof limit !== 'number' || limit <= 0 || count < limit - 1) return ''
  if (count >= limit) return `累计 ${limit} 次回合超时，本局你的席位由系统代管到终局，不消耗额度。`
  return twoHumans.value
    ? `本局你已累计 ${count} 次回合超时，再超时一次将被判负。`
    : `本局你已累计 ${count} 次回合超时，再超时一次将转为系统代管到终局。`
})
// 代走回顾：只按服务端统计的步数展示，可关闭；步数增长后重新出现。
const hostedNoticeKey = computed(() => {
  const value = match.value
  return value && typeof value.hostedSteps === 'number' && value.hostedSteps > 0 ? `${value.id}:${value.hostedSteps}` : ''
})
const hostedStepsDismissed = ref('')
const showHostedSteps = computed(() => !!hostedNoticeKey.value && hostedStepsDismissed.value !== hostedNoticeKey.value)
const hostedStepsText = computed(() => `系统已代走 ${match.value?.hostedSteps ?? 0} 步。离开期间由本地策略代你操作，回到对局后自动恢复手动控制。`)
// 30 秒预警每次回合只播报一次；计时数字本身不进入 live region，避免逐秒轰炸。
const turnAnnouncement = ref('')
let urgentAnnounced = ''
watch([turnUrgent, myTurn, () => match.value?.id, () => match.value?.version, () => match.value?.state.turn], () => {
  const value = match.value
  if (!value || !turnUrgent.value || !myTurn.value) return
  const key = `${value.id}:${value.state.turn}:${value.version}`
  if (urgentAnnounced === key) return
  urgentAnnounced = key
  turnAnnouncement.value = `本回合剩余 ${turnRemaining.value ?? 0} 秒，即将由系统代走。`
})
const connectionText = computed(() => {
  const value = connection.value
  if (!value) return ''
  if (value.kind === 'busy') return `请求过于频繁，正在自动重试（约 ${value.retryInSeconds} 秒后，通常 1 分钟内恢复）`
  if (value.kind === 'blocked') return value.blockedMinutes !== null ? `访问受限，约 ${value.blockedMinutes} 分钟后恢复` : '访问受限，正在等待限制解除'
  return `连接中断，正在重试（约 ${value.retryInSeconds} 秒后）`
})
const lobbyChannel = computed(() => ({ path: '/game/lobby', query: match.value ? { game: match.value.gameType } : {} }))
const resultRating = computed(() => {
  const value = match.value
  if (!value || !isMulti.value) return ''
  if (value.rated === true && value.ratingDelta !== null && value.ratingDelta !== undefined && value.ratingAfter !== null && value.ratingAfter !== undefined) {
    const before = value.ratingAfter - value.ratingDelta
    return `天梯计分：${value.ratingDelta > 0 ? '+' : ''}${value.ratingDelta}（${before} → ${value.ratingAfter}）`
  }
  if (value.rated === false) {
    switch (value.unratedReason) {
      case 'NO_HUMAN_OPPONENT': return '本局不计天梯积分：这局没有与你对阵的真人对手，联机胜负照常记入战绩。'
      case 'SAME_OPPONENT_CAP': return '本局不计天梯积分：你和这位对手今天的计分局已满。'
      case 'ALL_OFFLINE_VOID': return '本局作废，不计分。'
      case 'TIMEOUT_UNFINISHED': return '本局超时未完成，不计分。'
      case 'SINGLE_HUMAN': return '本局不计天梯积分：人机练习。'
      default: return '本局不计天梯积分。'
    }
  }
  if (value.myOutcome === 'UNFINISHED') return '本局不计分，可以回放。'
  return ''
})
const leaveConsequence = computed(() => {
  if (!isMulti.value) return '已完成动作会保留。离开后不再请求下一 AI 回合，当前在途回合可能完成；可从游戏广场继续。'
  const seconds = match.value?.offlineSeconds ?? 0
  return twoHumans.value
    ? `离开后这个页面会停止同步，超过 ${seconds} 秒未回来，本局将按离线判负。`
    : `离开后这个页面会停止同步，超过 ${seconds} 秒，你的席位将由系统代管，直到你回来。`
})
const abandonText = computed(() => {
  if (!isMulti.value) return '放弃后无法继续，当前对局将作为已放弃记录保存。此操作不可撤销。'
  return twoHumans.value
    ? '退出后本局立即结束，你将判负。此操作不可撤销。'
    : '退出后你的席位由系统代管到终局，胜负按对局最终结果记录，不追加扣分。你可以回到对局页恢复手动操作。'
})
const guardActive = computed(() => isMulti.value && !finished.value && !leaving.value)
const leaveGuard = useLeaveGuard(guardActive)
/* ---------- 弹窗焦点闭环（D11）：记录触发元素 → 打开后入内 → 关闭后还焦 ---------- */
function rememberDialogFocus() {
  const current = document.activeElement
  if (current instanceof HTMLElement && current !== document.body) dialogFocus = current
}
function restoreDialogFocus() {
  const target = dialogFocus
  dialogFocus = null
  void nextTick(() => {
    if (eligible.value && target?.isConnected) target.focus({ preventScroll: true })
  })
}
/** @after-enter：弹窗已可见且焦点陷阱已激活，优先聚焦首个可聚焦控件，否则聚焦对话框容器。 */
function focusOpenedDialog() {
  const dialogs = Array.from(root.value?.querySelectorAll<HTMLElement>('.ql-game-dialog') ?? [])
  const dialog = dialogs[dialogs.length - 1]
  if (!dialog) return
  const focusable = dialog.querySelector<HTMLElement>('button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])')
  const target = focusable ?? dialog
  if (target === dialog && !dialog.hasAttribute('tabindex')) dialog.setAttribute('tabindex', '-1')
  target.focus({ preventScroll: true })
}
watch(confirmation, (value, previous) => {
  if (value && !previous) rememberDialogFocus()
  else if (!value && previous) restoreDialogFocus()
}, { flush: 'sync' })
watch(editor, (value) => { if (value) rememberDialogFocus(); else restoreDialogFocus() }, { flush: 'sync' })
watch(() => leaveGuard.waiting.value, (value) => { if (value) rememberDialogFocus(); else restoreDialogFocus() }, { flush: 'sync' })
const settingsHint = computed(() => jobPending.value ? '在途任务结束后可修改' : match.value?.canConfigure === false ? match.value.gameType === 'AEROPLANE' ? '请先完成本次飞机移动' : '请先完成当前移动、拍卖、交易或债务结算' : '回合边界可改模式和搭档，设置期间不创建新 AI 任务')
const capabilities = computed(() => replaceAgents.value
  ? textCapabilities(models.value, agents.value.map((seat) => seat.agent))
  : { efforts: [...new Set(models.value.flatMap((model) => model.thinkingType === 'REASONING_EFFORT' ? model.reasoningEfforts ?? [] : []))], thinking: models.value.some((model) => model.thinkingType === 'ENABLE_THINKING') })
const reasoningOptions = computed(() => {
  const options = effortOptions(capabilities.value.efforts)
  return options.some((option) => option.value === draft.value.reasoningEffort) ? options : [...options, { value: draft.value.reasoningEffort, label: `${draft.value.reasoningEffort} · 保留原设置（当前未声明）`, disabled: true }]
})
const settingsValid = computed(() => !replaceAgents.value || agents.value.every(({ agent }) => agent.name.trim().length > 0 && agent.name.trim().length <= 40 && (agent.description ?? '').length <= 500 && Number.isInteger(agent.difficulty) && agent.difficulty >= 1 && agent.difficulty <= 5 && [ ['TEXT', agent.textModelId], ['DECISION', agent.decisionModelId] ].every(([kind, modelId]) => modelId == null || models.value.some((model) => model.id === modelId && model.kind === kind && model.enabled))))
async function loadSettings() {
  settingsController?.abort()
  const controller = new AbortController()
  settingsController = controller
  settingsLoading.value = true
  settingsError.value = ''
  try {
    const [modelList, agentList] = await Promise.all([listGameModels(controller.signal), listAgents(controller.signal)])
    if (!controller.signal.aborted && editor.value && eligible.value) { models.value = gameData(modelList); presets.value = gameData(agentList) }
  } catch (e) { if (!controller.signal.aborted) settingsError.value = gameErrorText(e) }
  finally { if (settingsController === controller) { settingsLoading.value = false; settingsController = undefined } }
}
function openSettings() {
  if (isMulti.value || !canConfigure.value || !match.value) return
  settingsVersion = match.value.version
  draft.value = { mode: match.value.mode, reasoningEffort: match.value.reasoningEffort ?? '', thinkingEnabled: match.value.thinkingEnabled }
  replaceAgents.value = false
  agents.value = match.value.seats.filter((seat) => !seat.human).map((seat) => ({ seat: seat.seat, agent: { name: seat.name, avatar: seat.avatar, personality: seat.personality || '均衡稳健', description: '', difficulty: 3, textModelId: null, decisionModelId: null } }))
  editor.value = true
  void loadSettings()
}
function closeSettings() { editor.value = false; settingsController?.abort(); settingsController = undefined; settingsLoading.value = false }
function usePreset(seat: number, agentId: number) {
  const preset = presets.value.find((agent) => agent.id === agentId)
  const target = agents.value.find((item) => item.seat === seat)
  if (preset && target) target.agent = { ...preset }
}
async function saveSettings() {
  if (!canConfigure.value || !settingsValid.value || settingsLoading.value || settingsError.value) return
  if (match.value?.version !== settingsVersion) { settingsError.value = '对局版本已改变，请关闭设置并重新打开后确认。'; return }
  const saved = await settings({ ...draft.value, agents: replaceAgents.value ? agents.value.map(({ agent }) => ({ ...agent, name: agent.name.trim() })) : undefined })
  if (saved) { closeSettings(); fullscreenNote.value = '设置已保存，将用于后续 AI 回合；历史事件保持不变。' }
}
const hostEditor = ref(false)
const hostAgents = ref<GameAgent[]>([])
const hostAgentId = ref<number | null>(null)
const hostLoading = ref(false)
const hostError = ref('')
// AI 托管弹窗同样遵循「记录触发元素 → 关闭还焦」的焦点契约。
watch(hostEditor, (value) => { if (value) rememberDialogFocus(); else restoreDialogFocus() }, { flush: 'sync' })
const hostSelection = computed(() => hostAgents.value.find((agent) => agent.id === hostAgentId.value))
const hostSwitchBlocked = computed(() => autopilot.value && jobPending.value && match.value?.job?.autopilot === true)
// 服务端每回合每席位只保留一条任务：被接管取消的托管回合必须手动完成后才能重新开启。
const hostCancelled = computed(() => !autopilot.value && !!match.value?.job && match.value.job.phase === 'CANCELLED'
  && match.value.job.autopilot === true && match.value.job.version === match.value.version)
let hostController: AbortController | undefined
async function loadHostAgents() {
  hostController?.abort()
  const controller = new AbortController()
  hostController = controller
  hostLoading.value = true
  hostError.value = ''
  try {
    const list = await listAgents(controller.signal)
    if (!controller.signal.aborted) hostAgents.value = gameData(list)
  } catch (e) {
    if (!controller.signal.aborted) hostError.value = gameErrorText(e)
  } finally {
    if (hostController === controller) { hostLoading.value = false; hostController = undefined }
  }
}
function openAutopilot() {
  if (isMulti.value || !match.value || finished.value) return
  hostAgentId.value = match.value.autopilot?.id ?? hostAgents.value[0]?.id ?? null
  hostEditor.value = true
  void loadHostAgents()
}
function closeAutopilot() {
  hostEditor.value = false
  hostController?.abort()
  hostController = undefined
  hostLoading.value = false
}
async function confirmAutopilot() {
  if (!match.value || hostLoading.value || hostSwitchBlocked.value || hostCancelled.value) return
  const saved = await autopilotToggle(true, hostAgentId.value ?? undefined)
  if (saved) closeAutopilot()
}
async function takeOver() {
  const saved = await autopilotToggle(false)
  if (saved) closeAutopilot()
}
function restoreFocus() { if (eligible.value && returnFocus?.isConnected) returnFocus.focus({ preventScroll: true }) }
function fullChange() {
  const wasFull = full.value
  full.value = document.fullscreenElement === root.value
  if (wasFull && !full.value) restoreFocus()
}
async function toggleFullscreen() {
  const element = root.value
  if (!element || fullBusy.value || !eligible.value) return
  const ticket = screenGeneration
  fullBusy.value = true
  try {
    if (document.fullscreenElement === element) await document.exitFullscreen()
    else if (immersive.value) { immersive.value = false; await nextTick(); restoreFocus() }
    else {
      returnFocus = document.activeElement as HTMLElement | null
      try {
        if (!element.requestFullscreen) throw new Error('不支持原生全屏')
        await element.requestFullscreen()
        if (ticket !== screenGeneration && document.fullscreenElement === element) await document.exitFullscreen()
      } catch {
        if (ticket !== screenGeneration || !eligible.value) return
        immersive.value = true
        fullscreenNote.value = '浏览器不支持原生全屏，已切换页面内沉浸模式。'
        await nextTick()
        if (eligible.value) root.value?.focus()
      }
    }
  } catch { if (eligible.value) fullscreenNote.value = '无法切换全屏，可使用浏览器退出全屏功能。' }
  finally { fullBusy.value = false }
}
const escape = (event: KeyboardEvent) => {
  if (event.key === 'Escape' && immersive.value && !confirmation.value && !editor.value && !leaveGuard.waiting.value) { immersive.value = false; restoreFocus() }
}
function cleanupScreen() {
  screenGeneration += 1
  confirmation.value = undefined
  closeSettings()
  closeAutopilot()
  if (document.fullscreenElement === root.value) void document.exitFullscreen().catch(() => undefined)
  immersive.value = false
  full.value = false
}
async function leaveTo(path: string) {
  leaving.value = true
  cleanupScreen()
  try { await router.push(path) }
  catch { fullscreenNote.value = '暂时无法离开，请重试。已完成的操作已保留。' }
  finally { if (route.path === pagePath.value) leaving.value = false }
}
async function confirm() {
  if (confirmation.value === 'abandon') { if (await abandon()) confirmation.value = undefined; return }
  const target = isMulti.value ? '/game/lobby' : '/game/plaza'
  confirmation.value = undefined
  await leaveTo(target)
}
function activateScreen() {
  leaving.value = false
  if (listening) return
  listening = true
  document.addEventListener('fullscreenchange', fullChange)
  document.addEventListener('keydown', escape)
  document.addEventListener('visibilitychange', settingsVisibility)
}
function settingsVisibility() { if (document.hidden) { closeSettings(); closeAutopilot() } }
function deactivateScreen() {
  cleanupScreen()
  document.removeEventListener('fullscreenchange', fullChange)
  document.removeEventListener('keydown', escape)
  document.removeEventListener('visibilitychange', settingsVisibility)
  returnFocus = null
  listening = false
}
watch(id, () => { cleanupScreen(); fullscreenNote.value = ''; leaving.value = false; celebration.value = undefined; resultSnapshot = undefined }, { flush: 'sync' })
watch(routeEligible, (value) => { if (!value) cleanupScreen() }, { flush: 'sync' })
watch(() => match.value?.gameType, (type) => { if (type) void loadRules(type) }, { immediate: true })
onMounted(() => { activateScreen() })
onActivated(activateScreen)
onDeactivated(deactivateScreen)
onBeforeUnmount(() => { deactivateScreen(); rulesController?.abort() })
</script>

<template>
  <Teleport to="body" :disabled="!immersive">
    <main ref="root" class="ql-game-page ql-match-page" :class="{ 'ql-immersive': immersive, 'ql-reduced-motion': reducedMotion || !active }" tabindex="-1">
      <header class="ql-match-toolbar">
        <div class="ql-match-title"><n-button :disabled="submitting" @click="confirmation = 'leave'">← 离开</n-button><div><h1>{{ match ? gameNames[match.gameType] : '恢复对局' }}</h1><span class="ql-muted">{{ subtitle }}</span></div><n-tag v-if="isMock || match?.simulated" size="small" type="warning">模拟 AI</n-tag></div>
        <div class="ql-actions"><div class="ql-motion-toggle"><n-switch v-model:value="reducedMotion" size="small" aria-label="减少动画" /><button type="button" class="ql-motion-text" @click="reducedMotion = !reducedMotion">减少动画</button></div><div class="ql-motion-toggle"><n-switch v-model:value="debugMode" size="small" aria-label="调试模式" /><button type="button" class="ql-motion-text" @click="debugMode = !debugMode">调试模式</button></div><n-button v-if="match && !isMulti" class="ql-host-button" :type="autopilot ? 'primary' : 'default'" :disabled="finished || humanEliminated || submitting" @click="openAutopilot">{{ autopilot ? `托管中 · ${match.autopilot?.name ?? '本地策略'}` : 'AI 托管' }}</n-button><n-button v-if="match && !isMulti" :disabled="!canConfigure" @click="openSettings">回合设置</n-button><n-button v-if="(match?.gameType === 'MONOPOLY' || match?.gameType === 'WEREWOLF') && !finished" type="error" quaternary :disabled="submitting" @click="confirmation = 'abandon'">放弃本局</n-button><n-button :loading="fullBusy" @click="toggleFullscreen">{{ full || immersive ? '退出全屏' : '全屏对局' }}</n-button></div>
      </header>
      <n-alert v-if="fullscreenNote" type="info" closable class="ql-feedback" @close="fullscreenNote = ''">{{ fullscreenNote }}</n-alert>
      <n-alert v-if="connectionText" type="warning" :show-icon="false" class="ql-feedback" role="status">{{ connectionText }}</n-alert>
      <n-alert v-if="notice" type="info" closable class="ql-feedback" @close="dismissNotice">{{ notice }}</n-alert>
      <game-feedback :loading="loading && !match" :error="error" @retry="refresh" />
      <template v-if="match">
        <div class="ql-turn-banner" :class="{ 'my-turn': canAct && !finished }" role="status"><span class="ql-status-dot" /><strong>{{ turnLabel }}</strong><span v-if="jobPending" class="ql-muted">{{ phases[match.job?.phase ?? ''] || 'AI 正在思考' }} · {{ Math.max(0, Math.floor(elapsed / 1000)) }}s</span><span v-else class="ql-muted">{{ finished ? match.result || '结果已保存' : '自动保存已开启' }}</span><span v-if="autopilot && !isMulti" class="ql-chip">托管 · {{ match.autopilot?.name ?? '本地策略' }}</span><span class="ql-version mono">v{{ match.version }} · {{ match.ruleVersion }}</span></div>
        <p v-if="turnMeta || turnAnnouncement" class="ql-muted ql-turn-meta"><span role="timer">{{ turnMeta }}</span><span class="ql-sr-only" role="status" aria-live="polite">{{ turnAnnouncement }}</span></p>
        <n-alert v-if="showHostedSteps" type="info" closable class="ql-feedback" @close="hostedStepsDismissed = hostedNoticeKey">{{ hostedStepsText }}</n-alert>
        <n-alert v-if="timeoutWarning" type="warning" :show-icon="false" class="ql-feedback" role="status">{{ timeoutWarning }}</n-alert>
        <n-alert v-if="spectatorPaused" type="info" class="ql-feedback" title="你已完成本局，其他席位仍在对局中">
          新 AI 任务已暂停；当前在途任务可能完成。继续观战将沿用本局模型配置与个人额度，离开则保留当前存档。
          <div class="ql-actions"><n-button type="primary" :disabled="submitting || !active" @click="continueSpectating">继续观战（可能调用付费模型）</n-button><n-button :disabled="submitting" @click="confirmation = 'leave'">保存并离开</n-button></div>
        </n-alert>
        <n-alert v-else-if="isMulti && humanEliminated && !finished && !eliminatedAcknowledged" type="info" class="ql-feedback" title="你已出局，其他席位仍在的对局">
          本局由本地策略继续推进，不消耗你的模型额度；离开不影响其他席位的对局结果。
          <div class="ql-actions"><n-button type="primary" :disabled="submitting" @click="eliminatedAcknowledged = true">继续观战</n-button><n-button :disabled="submitting" @click="leaveTo('/game/plaza')">离开对局</n-button></div>
        </n-alert>
        <n-alert v-if="autopilot && !isMulti && !finished" type="info" :show-icon="false" class="ql-feedback" title="AI 托管中">
          {{ match.autopilot?.name ?? '本地策略' }} 只会操作你的席位，权限与手动操作一致；离开对局或隐藏页面后暂停。
          <div class="ql-actions"><n-button type="primary" :disabled="submitting" @click="takeOver">立即接管</n-button></div>
        </n-alert>
        <n-alert v-if="!isMulti && match.job?.phase === 'FALLBACK'" type="warning" :show-icon="false" class="ql-feedback">本地策略接管 · {{ match.job.message || '当前模型不可用，规则策略会继续对局。' }}<p v-if="match.job.source">实际来源：{{ match.job.source }}</p></n-alert>
        <section v-if="finished" class="ql-result ql-panel" aria-live="polite"><div><span class="ql-eyebrow">{{ isMulti && match.myOutcome === 'UNFINISHED' ? '结算 · 未完成' : '对局结束' }}</span><h2>{{ isMulti ? resultCopy.title : resultLabel }}</h2><p v-if="isMulti">{{ resultCopy.detail }}</p><p v-if="isMulti && resultRating">{{ resultRating }}</p><p v-if="!isMulti">每一步都已记录。回放可查看公开策略摘要、候选分布与置信度（不是胜率）。</p></div><div class="ql-actions"><template v-if="isMulti"><router-link class="ql-link-button" :to="lobbyChannel">回大厅再匹配</router-link><router-link class="ql-link-button" :to="lobbyChannel">回大厅</router-link><router-link class="ql-link-button" :to="{ path: '/game/history', query: { replay: match.id } }">查看回放</router-link></template><template v-else><router-link class="ql-link-button" :to="{ path: '/game/history', query: { replay: match.id } }">回放与策略摘要</router-link><router-link class="ql-card-start" :to="`/game/detail/${match.gameType}`">再来一局 →</router-link></template></div></section>
        <div class="ql-match-layout" :class="{ 'ql-match-layout--monopoly': match.gameType === 'MONOPOLY', 'ql-match-layout--werewolf': match.gameType === 'WEREWOLF' }">
          <aside v-if="rules" class="ql-rules-desktop ql-panel"><game-rules-card :catalog="rules" /></aside>
          <details v-if="rules" class="ql-rules-fold ql-panel"><summary>游戏规则 · {{ rules.name }} <span>展开 ↓</span></summary><game-rules-card :catalog="rules" /></details>
          <div class="ql-board-panel ql-panel ql-board-skin" :data-board-theme="boardTheme" :data-game="match.gameType">
            <geo-scape :variant="backdropVariant" />
            <board-stage :key="match.id" :state="match.state" :seats="match.seats" :human-seat="match.humanSeat" :disabled="!canAct" :busy="submitting" :readonly="finished" :reduced-motion="reducedMotion || !active" :theme="boardTheme" @action="act">
              <template #activity>
                <model-activity v-if="!isMulti" :job="match.job" :elapsed="elapsed" :reduced-motion="reducedMotion || !active" :debug="debugMode" :debug-target="root" :can-configure="canConfigure" :match-mode="match.mode" :match-reasoning-effort="match.reasoningEffort" :match-thinking-enabled="match.thinkingEnabled" @configure="openSettings" />
              </template>
            </board-stage>
            <div class="ql-board-footer"><div class="ql-board-theme"><span class="ql-muted">棋盘材质</span><board-theme-picker v-model="boardTheme" size="sm" show-opacity v-model:opacity="backdropOpacity" /></div><span class="ql-muted">局面、随机结果与胜负均由服务端确认</span><n-button text :loading="loading" :disabled="submitting" @click="refresh">同步状态</n-button></div>
          </div>
          <aside v-if="match.gameType === 'WEREWOLF'" class="ql-sidebar-panel ql-panel"><details class="ql-mobile-activity"><summary>狼人杀身份与席位 <span>{{ match.seats.length }} 人 ↓</span></summary><werewolf-sidebar :state="match.state" :human-seat="match.humanSeat" :seats="match.seats" :reduced-motion="reducedMotion || !active" /></details><div class="ql-desktop-activity"><werewolf-sidebar :state="match.state" :human-seat="match.humanSeat" :seats="match.seats" :reduced-motion="reducedMotion || !active" /></div></aside>
          <aside v-else-if="match.gameType !== 'MONOPOLY'" class="ql-sidebar-panel ql-panel"><details class="ql-mobile-activity"><summary>对局席位与最近记录 <span>{{ match.moves.length }} 条 ↓</span></summary><match-activity :match="match" :elapsed="elapsed" :now="clockTick" :reduced-motion="reducedMotion || !active" :debug="debugMode" :debug-target="root" :can-configure="canConfigure" @configure="openSettings" /></details><div class="ql-desktop-activity"><match-activity :match="match" :elapsed="elapsed" :now="clockTick" :reduced-motion="reducedMotion || !active" :debug="debugMode" :debug-target="root" :can-configure="canConfigure" @configure="openSettings" /></div><div v-if="!finished" class="ql-sidebar-footer"><template v-if="!isMulti"><n-button :disabled="!canConfigure" @click="openSettings">回合设置</n-button><p class="ql-muted" role="status">{{ settingsHint }}</p></template><n-button type="error" quaternary :disabled="submitting" @click="confirmation = 'abandon'">{{ isMulti ? '退出对局' : '放弃本局' }}</n-button><p v-if="!isMulti" class="ql-muted">只想暂停？请使用「离开」。</p><p v-else class="ql-muted">站内离开需要确认；直接关闭标签页不会拦截。</p></div></aside>
        </div>
      </template>
      <n-modal :show="editor" :to="root" :auto-focus="false" preset="card" title="回合边界设置" class="ql-game-dialog" :closable="!submitting" :mask-closable="!submitting" :close-on-esc="!submitting" @after-enter="focusOpenedDialog" @update:show="value => { if (!value) closeSettings() }">
        <game-feedback :loading="settingsLoading" :error="settingsError" @retry="loadSettings" />
        <p>此面板暂停新 AI 任务；保存后使用新配置。不能修改在途任务，当前移动、拍卖、交易或债务结算必须先完成。</p>
        <n-form label-placement="top" :disabled="submitting || settingsLoading" @submit.prevent="saveSettings">
          <n-form-item label="模型协作模式"><n-select v-model:value="draft.mode" :to="false" :options="Object.entries(modeNames).map(([value, label]) => ({ value, label }))" /></n-form-item>
          <n-form-item label="重新配置本局所有 AI 席位"><n-switch v-model:value="replaceAgents" /></n-form-item>
          <p v-if="!replaceAgents" class="ql-muted">保留现有席位快照，不提交 agents。原模型编号不在公开对局中；下列等级来自已开放模型声明，不支持所选等级的模型沿用管理员默认。</p>
          <template v-else><n-alert type="warning" class="ql-feedback">这是重新配置，不是原快照回显：描述为空、难度为 3、模型使用管理员默认。请逐席位确认或载入个人智能体；人数不会改变。</n-alert><article v-for="seat in agents" :key="seat.seat" class="ql-seat-config"><h3>席位 {{ seat.seat + 1 }}</h3><n-select v-if="presets.length" :to="false" placeholder="载入个人智能体" :options="presets.filter(agent => agent.id != null).map(agent => ({ label: agent.name, value: agent.id! }))" @update:value="usePreset(seat.seat, $event)" /><agent-fields v-model="seat.agent" :models="models" :mode="draft.mode" :disabled="submitting" compact /></article></template>
          <n-form-item v-if="draft.mode !== 'DECISION_ONLY'" label="推理强度（仅对声明支持的模型生效）"><n-select v-model:value="draft.reasoningEffort" :to="false" :options="reasoningOptions" /></n-form-item>
          <n-form-item v-if="draft.mode !== 'DECISION_ONLY' && (capabilities.thinking || draft.thinkingEnabled)" label="启用思考（仅 ENABLE_THINKING 模型）"><n-switch v-model:value="draft.thinkingEnabled" /></n-form-item>
          <p v-if="error" class="ql-error-text" role="alert">{{ error }} <n-button text :disabled="submitting" @click="refresh">同步状态</n-button></p><p v-if="!settingsValid" class="ql-error-text">请检查名称、难度与已下线模型。</p>
          <div class="ql-actions ql-end"><n-button :disabled="submitting" @click="closeSettings">取消</n-button><n-button type="primary" attr-type="submit" :loading="submitting" :disabled="!canConfigure || settingsLoading || !!settingsError || !settingsValid">保存回合设置</n-button></div>
        </n-form>
      </n-modal>
      <n-modal :show="hostEditor" :to="root" :auto-focus="false" preset="card" title="AI 托管" class="ql-game-dialog ql-dialog-small" :closable="!submitting" :mask-closable="!submitting" :close-on-esc="!submitting" @after-enter="focusOpenedDialog" @update:show="value => { if (!value) closeAutopilot() }">
        <p>托管只操作你的人类席位，权限与手动操作一致；代打智能体只使用该席位可见的信息与合法候选，对手席位的配置不受影响。</p>
        <p v-if="autopilot" class="ql-muted">当前由「{{ match?.autopilot?.name ?? '本地策略' }}」代打。你可以更换代打智能体，或立即接管。</p>
        <game-feedback :loading="hostLoading" :error="hostError" @retry="loadHostAgents" />
        <n-form label-placement="top" :disabled="submitting || hostLoading">
          <n-form-item label="代打智能体">
            <n-select v-model:value="hostAgentId" :to="false" :options="hostAgents.filter(agent => agent.id != null).map(agent => ({ label: `${agent.name} · ${agent.personality}`, value: agent.id! }))" clearable :placeholder="autopilot ? '保留当前代打智能体' : '默认代打：第一个个人智能体，没有则使用内置「七洛托管」'" />
          </n-form-item>
        </n-form>
        <div v-if="hostSelection" class="ql-actions"><agent-avatar :variant="hostSelection.avatar" :size="40" /><div><strong>{{ hostSelection.name }}</strong><p class="ql-muted">{{ hostSelection.personality }} · 难度 {{ hostSelection.difficulty }}/5</p></div></div>
        <p class="ql-muted">托管期间模型调用仍计入你的每日额度；未配置模型或调用失败时由本地策略继续。离开或隐藏页面后不会发起新的托管回合。</p>
        <p v-if="hostSwitchBlocked" class="ql-muted" role="status">当前托管任务还在执行，完成后再更换代打智能体。</p>
        <p v-else-if="hostCancelled" class="ql-muted" role="status">本回合的托管任务已被接管取消，请手动完成本回合；之后的回合可以重新开启托管。</p>
        <div class="ql-actions ql-end">
          <n-button v-if="autopilot" :disabled="submitting" @click="takeOver">立即接管</n-button>
          <n-button type="primary" :loading="submitting" :disabled="hostLoading || hostSwitchBlocked || hostCancelled" @click="confirmAutopilot">{{ autopilot ? '更换代打智能体' : '开启托管' }}</n-button>
        </div>
      </n-modal>
      <n-modal :show="!!confirmation" :to="root" :auto-focus="false" preset="card" class="ql-game-dialog ql-dialog-small" :title="confirmation === 'abandon' ? (isMulti ? '确认退出对局？' : '确认放弃本局？') : (isMulti ? '离开对局？' : '暂时离开对局？')" :mask-closable="!submitting" :closable="!submitting" :close-on-esc="!submitting" @after-enter="focusOpenedDialog" @update:show="value => { if (!value) confirmation = undefined }"><p>{{ confirmation === 'abandon' ? abandonText : leaveConsequence }}</p><p v-if="error" class="ql-error-text" role="alert">{{ error }}</p><div class="ql-actions ql-end"><n-button :disabled="submitting" @click="confirmation = undefined">留在对局</n-button><n-button :type="confirmation === 'abandon' ? 'error' : 'primary'" :loading="submitting" @click="confirm">{{ confirmation === 'abandon' ? (isMulti ? '确认退出' : '确认放弃') : (isMulti ? '确认离开' : '保存并离开') }}</n-button></div></n-modal>
      <n-modal :show="leaveGuard.waiting.value" :to="root" :auto-focus="false" preset="card" class="ql-game-dialog ql-dialog-small" title="离开对局？" :closable="false" :mask-closable="false" :close-on-esc="false" @after-enter="focusOpenedDialog"><p>{{ leaveConsequence }}</p><div class="ql-actions ql-end"><n-button @click="leaveGuard.confirmLeave(false)">留在对局</n-button><n-button type="primary" @click="leaveGuard.confirmLeave(true)">仍要离开</n-button></div></n-modal>
      <Teleport :to="(full || immersive) && root ? root : 'body'">
        <game-result-overlay v-if="celebration" :key="celebration.key" :outcome="celebration.outcome" :subtitle="celebration.subtitle" :reduced-motion="reducedMotion || !active" @done="celebration = undefined" />
      </Teleport>
      <desktop-hint />
    </main>
  </Teleport>
</template>

<style scoped>
/* 仅对读屏可见的播报区：视觉上不占位，不给计时数字增加逐秒播报。 */
.ql-sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  margin: -1px;
  padding: 0;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
  border: 0;
}
</style>
