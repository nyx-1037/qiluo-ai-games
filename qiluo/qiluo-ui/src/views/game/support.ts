import { computed, getCurrentInstance, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch, type Ref } from 'vue'
import { useRoute } from 'vue-router'
import { gameErrorText } from '@/api/game'
import { useUserStore } from '@/stores/user'
import type { Arena, EndReason, Outcome, UnratedReason } from '@/types/lobby'
import type { GameAgent, GameModel, GameQuota, GameReplay, GameType, ReasoningEffort } from '@/types/game'

export const gameNames: Record<GameType | 'ADVENTURE', string> = { GOMOKU: '五子棋', DOUDIZHU: '斗地主', AEROPLANE: '飞行棋', MONOPOLY: '海湾大富翁', XIANGQI: '中国象棋', GO: '围棋', CHECKERS: '跳棋', WEREWOLF: 'AI 狼人杀', ADVENTURE: '文字冒险' }
/** 记录列表与广场使用的单字标识；大富翁改用专属图标。 */
export const gameGlyphs: Record<GameType | 'ADVENTURE', string> = { GOMOKU: '五', DOUDIZHU: '牌', AEROPLANE: '飞', MONOPOLY: '富', XIANGQI: '象', GO: '围', CHECKERS: '跳', WEREWOLF: '狼', ADVENTURE: '书' }
export const matchPlayPath = (match: { gameType: string; id: string }) => match.gameType === 'ADVENTURE'
  ? `/game/adventure/play/${encodeURIComponent(match.id)}` : `/game/play/${encodeURIComponent(match.id)}`
export const statusNames = { PLAYING: '进行中', FINISHED: '已结束', ABANDONED: '已放弃' }
export const modeNames = { HYBRID: '混合决策', TEXT_ONLY: '文本模型', DECISION_ONLY: '决策模型' }
export const isMock = import.meta.env.DEV && import.meta.env.MODE === 'mock'
export const dateLabel = (value: string) => {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' })
}
export { gameErrorText as errorText }
export const outputNames = { JSON_SCHEMA: 'JSON Schema · 严格结构', JSON_OBJECT: 'JSON Object · JSON 对象', TEXT: '文本 JSON · 严格解析' }
export const effortNames: Record<ReasoningEffort, string> = { none: '不推理', minimal: '极简', low: '轻量', medium: '均衡', high: '深入' }
/** 空编号只匹配管理员默认模型，不私自改选其他收费模型。 */
export function resolveModel(models: GameModel[], kind: GameModel['kind'], id?: number | null) {
  return models.filter((model) => model.enabled && model.kind === kind)
    .sort((a, b) => (a.id ?? 0) - (b.id ?? 0))
    .find((model) => id == null ? model.defaultModel : model.id === id)
}
export function textCapabilities(models: GameModel[], agents: GameAgent[]) {
  const selected = agents.flatMap((agent) => {
    const model = resolveModel(models, 'TEXT', agent.textModelId)
    return model ? [model] : []
  })
  const efforts = [...new Set(selected.flatMap((model) => model.thinkingType === 'REASONING_EFFORT' ? model.reasoningEfforts ?? [] : []))]
  const defaults = [...new Set(selected.flatMap((model) => model.thinkingType === 'REASONING_EFFORT' && model.reasoningEffort ? [model.reasoningEffort] : []))]
  return { efforts, thinking: selected.some((model) => model.thinkingType === 'ENABLE_THINKING'), defaults }
}
export const effortOptions = (efforts: ReasoningEffort[], defaults: string[] = []) => [{ value: '', label: `沿用模型默认等级${defaults.length ? `（${defaults.join(' / ')}）` : ''}` }, ...efforts.map((value) => ({ value, label: `${effortNames[value]} · ${value}` }))]

/** 保存前清理不适用协议字段，绝不拼装额外供应商参数。 */
export function normalizeModel(model: GameModel): GameModel {
  const text = model.kind === 'TEXT'
  const thinkingType = text ? model.thinkingType : 'NONE'
  const reasoningEfforts = thinkingType === 'REASONING_EFFORT' ? [...(model.reasoningEfforts ?? [])] : []
  return {
    ...model, defaultModel: model.defaultModel ?? false,
    structuredOutput: text ? model.structuredOutput : 'TEXT', thinkingType, reasoningEfforts,
    reasoningEffort: thinkingType === 'REASONING_EFFORT' && reasoningEfforts.includes(model.reasoningEffort as ReasoningEffort) ? model.reasoningEffort : '',
    thinkingEnabled: thinkingType === 'ENABLE_THINKING' && model.thinkingEnabled,
    temperature: text ? model.temperature : undefined,
    thinkingBudget: thinkingType === 'ENABLE_THINKING' ? model.thinkingBudget ?? 0 : 0,
  }
}

/** 事件与快照顺序来自服务端，不能使用最近一百条 moves 猜测映射。 */
export function replayTimeline(replay: GameReplay) {
  if (!Array.isArray(replay.events) || !Array.isArray(replay.frames) || replay.events.length !== replay.frames.length) throw new Error('回放事件与快照数量不一致，请重新加载')
  const seen = new Set<number>()
  return replay.events.map((event, frameIndex) => {
    if (!Number.isSafeInteger(event.seq) || seen.has(event.seq) || (frameIndex > 0 && event.seq <= replay.events[frameIndex - 1]!.seq)) throw new Error('回放事件序列无效，请重新加载')
    seen.add(event.seq)
    return { ...event, frameIndex }
  })
}
export const eventNames = { INITIAL: '开局', ACTION: '动作', SETTINGS: '配置变更', ABANDON: '放弃对局', FINISH: '对局结束' }

/** 同时支持复用动态路由和按路径缓存的页面实例。 */
export function useGameRoute(parameter = '') {
  const route = useRoute()
  const user = useUserStore()
  const ownerRecord = route.matched.at(-1)
  const ownerKey = getCurrentInstance()?.vnode.key
  const pathKeyed = ownerKey === route.path || ownerKey === route.fullPath
  const path = ref(route.path)
  const value = ref(String(route.params[parameter] ?? ''))
  let activated = false
  const belongs = () => route.matched.at(-1) === ownerRecord && (!pathKeyed || ownerKey === route.path || ownerKey === route.fullPath)
  const sync = () => {
    // 过渡动画期间旧实例可能尚未卸载，必须校验所属路由。
    if (!activated || !belongs()) return
    value.value = String(route.params[parameter] ?? '')
    path.value = route.path
  }
  const activate = () => { activated = true; sync() }
  const deactivate = () => { activated = false }
  onMounted(activate)
  onActivated(activate)
  onDeactivated(deactivate)
  onBeforeUnmount(deactivate)
  watch(() => [route.path, route.fullPath, route.params[parameter]], sync, { flush: 'post' })
  const eligible = computed(() => belongs() && route.path === path.value && !!user.token)
  return { path, value, eligible }
}

export const quotaFields = ['dailyCalls', 'dailyTokens', 'rpm', 'concurrency'] as const
/** 用量由服务端维护，不计入表单修改标志。 */
export function quotaChanged(draft?: GameQuota, saved?: GameQuota) {
  if (!draft || !saved) return draft !== saved
  return quotaFields.some((field) => draft[field] !== saved[field])
}
/** 更换目标或协议后不能静默复用原凭证。 */
export function needsModelCredential(draft: GameModel, saved?: GameModel) {
  if (!saved || !saved.configured || draft.credentialType !== saved.credentialType || draft.provider !== saved.provider || draft.kind !== saved.kind) return true
  try {
    const endpoint = (value: string) => new URL(value.trim()).href.replace(/\/$/, '')
    return endpoint(draft.baseUrl) !== endpoint(saved.baseUrl)
  } catch { return true }
}

/** 请求归属可见且已授权页面，停用或卸载时取消。 */
export function useGamePage(load: (signal: AbortSignal) => Promise<void>, enabled?: Readonly<Ref<boolean>>) {
  const owned = useGameRoute()
  const allowed = computed(() => owned.eligible.value && (enabled?.value ?? true))
  const loading = ref(false)
  const busy = ref(false)
  const error = ref('')
  const success = ref('')
  let mounted = false
  let active = false
  let readController: AbortController | undefined
  let writeController: AbortController | undefined
  let generation = 0
  const reload = async () => {
    if (!active || !allowed.value || document.hidden || busy.value) return
    readController?.abort()
    const current = new AbortController()
    readController = current
    const ticket = ++generation
    loading.value = true
    error.value = ''
    try { await load(current.signal) } catch (e) {
      if (!current.signal.aborted && ticket === generation) error.value = gameErrorText(e)
    } finally {
      if (ticket === generation) { loading.value = false; readController = undefined }
    }
  }
  const run = async (work: (signal: AbortSignal) => Promise<void>, message = '') => {
    if (busy.value || !active || !allowed.value || document.hidden || loading.value) return false
    busy.value = true
    error.value = ''
    success.value = ''
    const current = new AbortController()
    writeController = current
    try {
      await work(current.signal)
      if (current.signal.aborted || !active || !allowed.value) return false
      success.value = message
      return true
    } catch (e) {
      if (!current.signal.aborted && active && allowed.value) error.value = gameErrorText(e)
      return false
    } finally { if (writeController === current) { busy.value = false; writeController = undefined } }
  }
  const start = () => { if (mounted && allowed.value && !document.hidden && !active) { active = true; void reload() } }
  const stop = () => {
    active = false
    ++generation
    readController?.abort()
    writeController?.abort()
    readController = undefined
    writeController = undefined
    loading.value = false
    busy.value = false
  }
  const activate = () => { mounted = true; start() }
  const deactivate = () => { mounted = false; stop() }
  const visibility = () => { if (document.hidden) stop(); else start() }
  onMounted(() => { document.addEventListener('visibilitychange', visibility); activate() })
  onActivated(activate)
  onDeactivated(deactivate)
  onBeforeUnmount(() => { deactivate(); document.removeEventListener('visibilitychange', visibility) })
  watch(allowed, (value) => { if (value) start(); else stop() }, { flush: 'sync' })
  return { loading, busy, error, success, reload, run }
}

export function useDebouncedQuery(input: Ref<string>) {
  const query = ref(input.value.trim().toLowerCase())
  let timer: ReturnType<typeof setTimeout> | undefined
  const clear = () => { clearTimeout(timer); timer = undefined }
  watch(input, (value) => { clear(); timer = setTimeout(() => { query.value = value.trim().toLowerCase() }, 250) })
  onDeactivated(clear)
  onActivated(() => { query.value = input.value.trim().toLowerCase() })
  onBeforeUnmount(clear)
  return query
}

/* ---------- 联机大厅 / 排行榜 / 对局记录（以下均为追加导出，不改动上方既有签名） ---------- */

export const outcomeNames: Record<Outcome, string> = { WIN: '胜', LOSS: '负', DRAW: '和', UNFINISHED: '未完成' }
/** 图标与文字同时出现：不靠文案推导结果，也不只用颜色表达。 */
export const outcomeGlyphs: Record<Outcome, string> = { WIN: '✓', LOSS: '✕', DRAW: '＝', UNFINISHED: '–' }
export const endReasonNames: Record<EndReason, string> = {
  NORMAL: '正常结束',
  OPPONENT_LEFT: '对手离场',
  OFFLINE_LOSS: '离线判负',
  SELF_LEFT: '主动退出',
  TIMEOUT_LEFT: '累计超时视同离开',
  MUTUAL_OFFLINE: '双方掉线中止',
  ALL_OFFLINE: '全员离线作废',
  IDLE_TIMEOUT: '超时未完成',
  ABANDONED: '放弃',
}
export const arenaNames: Record<Arena, string> = { SOLO: '人机', MULTI: '联机' }
export const matchSourceNames = { ROOM: '房间局', MATCH: '匹配局' } as const
export const unratedReasonNames: Record<UnratedReason, string> = {
  SINGLE_HUMAN: '人机练习',
  NO_HUMAN_OPPONENT: '没有真人对手',
  ALL_OFFLINE_VOID: '全员离线作废',
  TIMEOUT_UNFINISHED: '超时未完成',
  SAME_OPPONENT_CAP: '同一对手今日计分局已满',
}
export const lobbyPath = (gameType?: string) => gameType ? `/game/lobby?game=${encodeURIComponent(gameType)}` : '/game/lobby'
export const roomPath = (id: string) => `/game/room/${encodeURIComponent(id)}`
export const leaderboardPath = (gameType?: string) => gameType ? `/game/leaderboard?game=${encodeURIComponent(gameType)}` : '/game/leaderboard'

/** 匹配成功时记住房间对应的队列参数；退出匹配房后据此提供“重新入队”。 */
export interface MatchQueueParams { gameType: GameType; variant: string; players: number }
let matchedRoomHint: { roomId: string; queue: MatchQueueParams } | null = null
let leftMatchedRoomHint: MatchQueueParams | null = null

/** 大厅收到 MATCHED 时调用；房间页据此判断“这间房来自匹配”。 */
export function rememberMatchedRoom(roomId: string, queue: MatchQueueParams) {
  matchedRoomHint = { roomId, queue }
}

/** 房间页离开成功、且确认这间房来自匹配时调用，生成一次“重新入队”提示。 */
export function noteLeftMatchedRoom(roomId: string): MatchQueueParams | null {
  if (!matchedRoomHint || matchedRoomHint.roomId !== roomId) return null
  leftMatchedRoomHint = matchedRoomHint.queue
  matchedRoomHint = null
  return leftMatchedRoomHint
}

/** 大厅读取并清除待展示的“已退出匹配房间”提示；只消费一次。 */
export function consumeLeftMatchedRoom(): MatchQueueParams | null {
  const hint = leftMatchedRoomHint
  leftMatchedRoomHint = null
  return hint
}

/** 房间号按 3+3 展示；只接受 6 位数字，前导 0 原样保留。 */
export const roomCodeLabel = (code: string) => /^\d{6}$/.test(code) ? `${code.slice(0, 3)} ${code.slice(3)}` : code
/** 剩余时长一律来自服务端秒值，这里只做 m:ss 排版。 */
export const formatSeconds = (seconds: number) => {
  const safe = Number.isFinite(seconds) && seconds > 0 ? Math.ceil(seconds) : 0
  return `${Math.floor(safe / 60)}:${String(safe % 60).padStart(2, '0')}`
}
export const formatDuration = (milliseconds: number) => {
  if (!Number.isFinite(milliseconds) || milliseconds <= 0) return '不到 1 分钟'
  const minutes = Math.floor(milliseconds / 60000)
  if (minutes < 1) return '不到 1 分钟'
  if (minutes < 60) return `${minutes} 分钟`
  const hours = Math.floor(minutes / 60)
  const rest = minutes % 60
  return rest ? `${hours} 小时 ${rest} 分钟` : `${hours} 小时`
}
export const formatWinRate = (value: number | null | undefined) => value == null ? '—' : `${(value * 100).toFixed(1)}%`
export const signedNumber = (value: number) => value > 0 ? `+${value}` : value < 0 ? `−${Math.abs(value)}` : '0'
