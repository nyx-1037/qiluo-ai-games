import { randomUUID } from 'node:crypto'
import { gameQuotaBounds, type GameAction, type GameAgent, type GameCall, type GameDecisionDetail, type GameMatch, type GameModel, type GameQuota, type GameReplay, type GameReplayEvent, type GameState } from '../types/game'
import type { HistoryRow, Outcome } from '../types/lobby'
import { applyAction, canConfigure, chooseAiAction, initialPosition, publicState, type Position, type Random } from './engine'
import {
  catalog, gameRoutes, mockProfiles, mockUserIds, playerPermissions, scenarios, seatAvatar, seedAgents, seedModels, seedQuota, type MockUser, type Scenario,
} from './fixtures'
import { command, ensure, failure, integer, object, success, type MockResponse } from './protocol'
import { agentInput, createInput, modelInput, settingsInput } from './validation'
import { createAdventureMockService } from './adventure'
import { createLobbyMock } from './lobby'

interface MatchRecord {
  match: GameMatch
  position: Position
  agents: GameAgent[]
  /** 对局归属账号与请求的变体（历史摘要需要，GameMatch 不携带）。 */
  owner: MockUser
  variant: string
  /** 开启托管时快照的代打智能体；之后的编辑或删除不影响进行中的对局。 */
  host?: { enabled: boolean; agent: GameAgent }
  frames: GameState[]
  events: GameReplayEvent[]
  decisions: GameReplay['decisions']
  configVersion: number
  commands: Set<string>
  aiVersions: Set<number>
  timers: Set<ReturnType<typeof setTimeout>>
  release?: () => void
}
interface UserState {
  scenario: Scenario
  agents: Map<number, GameAgent>
  nextAgent: number
  matches: Map<string, MatchRecord>
  creates: Map<string, string>
  adventureCreates: Set<string>
  readNotice: boolean
  usage: { day: string; calls: number; tokens: number; recent: number[]; active: number }
}
export interface MockRequest { method: string; path: string; authorization?: string; body?: unknown }
const pending = (record: MatchRecord) => !!record.match.job && ['QUEUED', 'ANALYZING', 'DECIDING'].includes(record.match.job.phase)
/** 用户没有任何个人智能体时的托管兜底人设，不写入个人智能体列表。 */
const builtinHost: GameAgent = { name: '七洛托管', avatar: 'orbit', personality: '稳健', description: 'simulated · 内置托管，只使用该席位可见的信息与合法候选', difficulty: 3, textModelId: null, decisionModelId: null }
const simulated = <T extends object>(value: T): T & { simulated: true } => ({ ...structuredClone(value), simulated: true })
const today = () => new Date().toISOString().slice(0, 10)
const timestamp = () => new Date().toISOString()
// 不使用 URL 自动归一化，避免未知的点段路径被误认成合法接口。
const apiPath = (path: string) => path.split('?')[0]!.replace(/^\/dev-api(?=\/|$)/, '') || '/'
const routes: [string, RegExp][] = [
  ['POST', /^\/(login|logout|__mock\/scenario)$/],
  ['GET', /^\/(getInfo|getRouters|site\/config|dashboard\/(home|notices|screen))$/],
  ['POST', /^\/dashboard\/notices\/(read-all|read\/\d+)$/],
  ['GET', /^\/game\/(catalog(?:\/[^/]+)?|models|agents|matches)$/],
  ['POST', /^\/game\/(agents|matches)$/], ['PUT', /^\/game\/agents$/], ['DELETE', /^\/game\/agents\/\d+$/],
  ['GET', /^\/game\/(lobby\/rooms|lobby\/me|matchmaking|leaderboard|history(?:\/stats)?|sessions)$/],
  ['GET', /^\/game\/friends(?:\/(?:summary|search))?$/],
  ['POST', /^\/game\/friends\/requests(?:\/[^/]+\/(?:accept|reject))?$/],
  ['POST', /^\/game\/friends\/invites\/[^/]+\/(?:accept|reject)$/],
  ['DELETE', /^\/game\/friends\/requests\/[^/]+$/], ['DELETE', /^\/game\/friends\/[^/]+$/],
  ['GET', /^\/game\/rooms\/[^/]+$/],
  ['POST', /^\/game\/(lobby\/rooms(?:\/join)?|matchmaking)$/],
  ['POST', /^\/game\/rooms\/[^/]+\/(?:ready|ai-fill|leave|start|cancel-start|invites)$/],
  ['DELETE', /^\/game\/rooms\/[^/]+\/invites\/[^/]+$/],
  ['DELETE', /^\/game\/matchmaking$/],
  ['GET', /^\/game\/adventures\/(?:scripts|[^/]+(?:\/(?:updates|content))?)$/],
  ['POST', /^\/game\/adventures(?:\/[^/]+\/(?:actions|abandon))?$/],
  ['GET', /^\/game\/matches\/[^/]+(?:\/(updates|replay))?$/],
  ['POST', /^\/game\/matches\/[^/]+\/(actions|ai-turns|settings|abandon|autopilot)$/],
  ['GET', /^\/system\/gameModel$/], ['POST', /^\/system\/gameModel$/], ['PUT', /^\/system\/gameModel$/],
  ['DELETE', /^\/system\/gameModel\/\d+$/], ['POST', /^\/system\/gameModel\/\d+\/test$/],
  ['GET', /^\/monitor\/gameAi\/(calls|quota)$/], ['PUT', /^\/monitor\/gameAi\/quota$/],
]
const accepts = (method: string, rawPath: string) => routes.some(([verb, pattern]) => verb === method.toUpperCase() && pattern.test(apiPath(rawPath)))
function newUser(): UserState {
  return { scenario: 'normal', agents: new Map(seedAgents().map((agent) => [agent.id!, agent])), nextAgent: 11,
    matches: new Map(), creates: new Map(), adventureCreates: new Set(), readNotice: false, usage: { day: today(), calls: 0, tokens: 0, recent: [], active: 0 } }
}

/** 每次工厂调用独立持有状态；同实例刷新、重登录可续局，重启或显式重置才清空。 */
export function createGameMockService(options: { random?: Random } = {}) {
  const random = options.random ?? Math.random
  const sessions = new Map<string, MockUser>()
  const users = new Map<MockUser, UserState>([['mock-admin', newUser()], ['mock-player', newUser()]])
  /** 仅 mock-player 播种 `simulated-adventure` 已完成存档；重置时保留同一份种子。 */
  const adventureFor = (name: MockUser) => createAdventureMockService(name === 'mock-player' ? { seedOwners: ['mock-player'] } : {})
  const adventures = new Map<MockUser, ReturnType<typeof createAdventureMockService>>([
    ['mock-admin', adventureFor('mock-admin')], ['mock-player', adventureFor('mock-player')],
  ])
  /** 单人局与房间/匹配共用 GET /game/sessions；大厅只负责排序与联机会话。 */
  const lobby = createLobbyMock({
    profiles: mockProfiles,
    random,
    extraSessions: (name) => [...users.get(name)!.matches.values()]
      .filter((record) => record.match.status === 'PLAYING')
      .map((record) => ({
        matchId: record.match.id, gameType: record.match.gameType,
        gameName: catalog.find((game) => game.type === record.match.gameType)?.name ?? record.match.gameType,
        arena: record.match.arena ?? 'SOLO', status: 'PLAYING' as const,
        mySeat: record.match.mySeat ?? record.match.humanSeat,
        myTurn: record.position.state.turn === (record.match.mySeat ?? record.match.humanSeat),
        hosted: record.host?.enabled === true, version: record.match.version, opponentCount: 0,
        title: null, chapter: null, updatedAt: record.match.updatedAt,
      })),
  })
  let models = new Map(seedModels().map((model) => [model.id!, model]))
  let nextModel = Math.max(...models.keys()) + 1
  let quota = seedQuota()
  let calls: GameCall[] = []
  let nextCall = 1
  let disposed = false

  function view(record: MatchRecord): GameMatch {
    const host = record.host?.agent
    return { ...structuredClone(record.match), state: publicState(record.position.state, record.match.humanSeat),
      // 与服务端一致：视图只公开人设，不包含代打智能体的模型编号与描述。
      autopilot: record.host && host ? { enabled: record.host.enabled, ...(host.id != null ? { id: host.id } : {}),
        name: host.name, avatar: host.avatar, personality: host.personality } : null,
      canConfigure: record.match.status === 'PLAYING' && !pending(record) && canConfigure(record.position.state), moves: structuredClone(record.match.moves.slice(-100)) }
  }
  function owned(user: UserState, id: string): MatchRecord {
    const record = user.matches.get(id)
    ensure(record, '对局不存在或不属于当前用户', 404)
    return record
  }
  function version(record: MatchRecord, expected: unknown) {
    ensure(integer(expected, 0, Number.MAX_SAFE_INTEGER), 'expectedVersion 必须为非负整数')
    ensure(record.match.version === expected, '局面版本已更新，请先同步', 409)
  }
  function playable(record: MatchRecord) { ensure(record.match.status === 'PLAYING' && !record.position.state.finished, '对局已结束', 409) }
  /** 单人/人机对局摘要：与历史、`/game/history/stats` 的 SOLO 桶口径一致（恒 SINGLE_HUMAN，不计分）。 */
  function soloOutcome(record: MatchRecord): Outcome {
    const state = record.position.state
    if (record.match.status === 'ABANDONED' || !state.finished) return 'UNFINISHED'
    if (state.winner < 0) return 'DRAW'
    if (record.match.gameType === 'DOUDIZHU') return (state.winner === state.landlord) === (record.match.humanSeat === state.landlord) ? 'WIN' : 'LOSS'
    return state.winner === record.match.humanSeat ? 'WIN' : 'LOSS'
  }
  function syncSoloHistory(record: MatchRecord) {
    const match = record.match
    const game = catalog.find((item) => item.type === match.gameType)
    const finished = match.status !== 'PLAYING'
    const row: HistoryRow = {
      id: match.id, gameType: match.gameType, gameName: game?.name ?? match.gameType, variant: record.variant,
      variantLabel: game?.variants?.find((item) => item.value === record.variant)?.label ?? '',
      arena: 'SOLO', source: null, status: match.status, outcome: finished ? soloOutcome(record) : null,
      endReason: finished ? (match.status === 'ABANDONED' ? 'ABANDONED' : 'NORMAL') : null,
      mySeat: match.humanSeat, seatCount: match.seats.length, opponents: [], opponentCount: 0,
      moveCount: record.events.filter((event) => Boolean(event.move)).length,
      durationMs: Math.max(0, Date.parse(match.updatedAt) - Date.parse(match.createdAt)),
      rated: finished ? false : null, ratingDelta: null, ratingAfter: null,
      unratedReason: finished ? 'SINGLE_HUMAN' : null, replayable: finished,
      title: null, chapter: null, createdAt: match.createdAt, updatedAt: match.updatedAt,
    }
    lobby.recordSoloHistory(record.owner, row)
  }
  function snapshot(record: MatchRecord, eventType: GameReplayEvent['eventType']) {
    const move = eventType === 'ACTION' ? record.match.moves.at(-1) : undefined
    const frame = publicState(record.position.state, record.match.humanSeat)
    // 配置/放弃不是游戏动作，不能重复播放上一动作的动画事件。
    if (frame.monopoly && eventType !== 'ACTION') frame.monopoly.effects = []
    record.events.push({ seq: record.match.version, eventType, ruleVersion: record.match.ruleVersion, configVersion: record.configVersion,
      ...(move ? { move: structuredClone(move) } : {}), ...(move?.action.type === 'ROLL' ? { randomEvent: { dice: record.position.state.dice! } } : {}),
      ...(move?.action.type === 'ESTATE_ROLL' ? { randomEvent: { diceValues: [...frame.monopoly!.dice] } } : {}),
      ...(frame.monopoly ? { effects: structuredClone(frame.monopoly.effects) } : {}) })
    record.frames.push(frame)
    // 每次状态落盘同步单人历史（PLAYING → FINISHED/ABANDONED），保证续局与历史一致。
    syncSoloHistory(record)
  }
  function cancel(record: MatchRecord) {
    for (const timer of record.timers) clearTimeout(timer)
    record.timers.clear()
    if (pending(record)) Object.assign(record.match.job!, { phase: 'CANCELLED', message: 'simulated · 模拟任务已取消' })
    record.release?.()
    record.release = undefined
  }
  function commit(record: MatchRecord, action: GameAction, source: string, hosted = false) {
    const seat = record.position.state.turn
    const result = applyAction(record.position, action, random)
    record.position = result.position
    const match = record.match
    match.state = result.position.state
    match.version += 1
    match.updatedAt = timestamp()
    match.moves.push({ seq: match.version, seat, text: result.text, action: result.action, source, createdAt: match.updatedAt, ...(hosted ? { hosted: true } : {}) })
    match.moves = match.moves.slice(-100)
    if (match.state.finished) {
      match.status = 'FINISHED'
      const { winner, landlord } = match.state
      const won = match.gameType === 'DOUDIZHU' ? (winner === landlord) === (match.humanSeat === landlord) : winner === match.humanSeat
      match.result = `simulated · ${winner < 0 ? '和棋' : won ? '你获胜了' : '本局落败'}（本地模拟结算）`
    }
    snapshot(record, 'ACTION')
  }
  function validateAgents(user: UserState, agents: GameAgent[], ownership: boolean) {
    for (const agent of agents) {
      if (ownership && agent.id != null) ensure(user.agents.has(agent.id), '智能体不存在或无权访问', 404)
      for (const [kind, id] of [['TEXT', agent.textModelId], ['DECISION', agent.decisionModelId]] as const) {
        if (id != null) ensure(models.get(id)?.enabled && models.get(id)?.kind === kind, '指定模型不可用或种类不符')
      }
    }
  }
  function selectedModel(user: UserState, record: MatchRecord, kind: GameModel['kind'], hosted = false): GameModel | undefined {
    const index = record.match.seats.filter((seat) => !seat.human).findIndex((seat) => seat.seat === record.position.state.turn)
    // 托管回合沿用快照的代打智能体，不读取对手席位的模型配置。
    const agent = hosted ? record.host?.agent : record.agents[index]
    const id = kind === 'TEXT' ? agent?.textModelId : agent?.decisionModelId
    const model = id == null ? [...models.values()].find((item) => item.kind === kind && item.enabled && item.defaultModel && user.scenario !== 'no-default') : models.get(id)
    if (!model?.enabled || model.kind !== kind) return undefined
    const copy = structuredClone(model)
    if (copy.thinkingType === 'REASONING_EFFORT' && copy.reasoningEfforts?.some((value) => value === record.match.reasoningEffort)) copy.reasoningEffort = record.match.reasoningEffort
    if (copy.thinkingType === 'ENABLE_THINKING') copy.thinkingEnabled = record.match.thinkingEnabled
    return copy
  }
  function quotaView(user: UserState): GameQuota {
    return { ...quota, usedCalls: user.usage.day === today() ? user.usage.calls : 0, usedTokens: user.usage.day === today() ? user.usage.tokens : 0 }
  }
  function reserve(user: UserState): string | undefined {
    const usage = user.usage
    if (usage.day !== today()) { usage.day = today(); usage.calls = 0; usage.tokens = 0 }
    usage.recent = usage.recent.filter((time) => time > Date.now() - 60000)
    if (user.scenario === 'quota' || usage.calls >= quota.dailyCalls || usage.tokens + 96 > quota.dailyTokens) return '模拟每日额度不足'
    if (usage.recent.length >= quota.rpm) return '模拟每分钟额度不足'
    usage.calls += 1
    usage.tokens += 96
    usage.recent.push(Date.now())
    return undefined
  }
  function startCall(name: MockUser, model: GameModel, jobId?: string): GameCall {
    const call: GameCall = { id: nextCall++, userName: name, model: model.model, requestedModel: model.model, actualModelKnown: false,
      estimated: true, configVersion: model.version ?? 0, ...(jobId ? { jobId } : {}), provider: model.provider, status: 'PENDING',
      inputTokens: 96, outputTokens: 0, latencyMs: 0, message: 'simulated · 模拟预留，尚未确认请求结果；未联网', createdAt: timestamp(), simulated: true }
    calls.push(call)
    return call
  }
  function settle(call: GameCall, scene: Scenario, elapsed: number, failed = false) {
    const estimated = scene === 'estimated' || scene === 'timeout' || scene === 'offline' || failed
    Object.assign(call, { status: failed ? 'CANCELLED' : ['timeout', 'offline', 'invalid'].includes(scene) ? 'FAILED' : 'SUCCESS',
      actualRequest: true, actualModelKnown: !estimated, estimated, latencyMs: elapsed,
      inputTokens: estimated ? 96 : 64, outputTokens: estimated ? 0 : 32,
      message: `simulated · ${estimated ? '用量未知，保留估算' : '模拟供应商确认用量'}；没有访问外部模型` })
    if (!estimated) { call.requestId = `simulated-request-${call.id}`; if (scene === 'model-alias') call.model = `${call.requestedModel}-resolved` }
  }

  function requestAi(name: MockUser, user: UserState, record: MatchRecord, input: unknown) {
    const data = object(input)
    ensure(integer(data.expectedVersion, 0, Number.MAX_SAFE_INTEGER), 'expectedVersion 必须为非负整数')
    if (record.aiVersions.has(data.expectedVersion)) return success(view(record))
    version(record, data.expectedVersion)
    playable(record)
    // 人类回合只有在开启托管后才允许创建任务，且只能由代打智能体执行。
    const hosted = record.position.state.turn === record.match.humanSeat
    ensure((!hosted || record.host?.enabled === true) && !pending(record), '当前不是可创建任务的 AI 回合', 409)
    const scene = user.scenario
    const action = chooseAiAction(record.position)
    const state = record.position.state
    // 大富翁只展示 LOCAL 策略，不伪造模型决策或调用计量；保留旧三游戏场景行为。
    const localMonopoly = state.type === 'MONOPOLY'
    // 唯一合法动作直接执行，不为骰子或唯一飞机制造模拟费用。
    const direct = action.type === 'ROLL' || (action.type === 'MOVE' && state.movablePieces?.length === 1)
    const candidates = [action]
    if (action.type === 'PLACE') {
      const other = state.board!.flatMap((line, row) => line.flatMap((cell, col) => cell === 0 && (row !== action.row || col !== action.col) ? [{ type: 'PLACE' as const, row, col }] : [])).slice(0, 2)
      candidates.push(...other)
    } else if (action.type === 'MOVE') candidates.push(...(state.movablePieces ?? []).filter((piece) => piece !== action.piece).map((piece) => ({ type: 'MOVE' as const, piece })))
    const detail: GameDecisionDetail = { candidates: candidates.map((value, index) => ({ id: `A${index}`, action: value })) }
    const jobId = `simulated-job-${randomUUID()}`
    const started = Date.now()
    const blocked = user.usage.active >= quota.concurrency
    const jobCalls: GameCall[] = []
    const selected = { TEXT: selectedModel(user, record, 'TEXT', hosted), DECISION: selectedModel(user, record, 'DECISION', hosted) }
    const mode = record.match.mode
    let reason = blocked ? '模拟并发额度不足' : ''
    let released = false
    user.usage.active += 1
    record.release = () => {
      if (released) return
      released = true
      user.usage.active -= 1
      jobCalls.filter((call) => call.status === 'PENDING').forEach((call) => settle(call, scene, Date.now() - started, true))
    }
    record.match.job = { id: jobId, phase: 'QUEUED', source: localMonopoly ? 'LOCAL' : 'simulated', message: 'simulated · 已排队，等待本地模拟', startedAt: timestamp(), elapsedMs: 0,
      seat: record.position.state.turn, version: record.match.version, ...(hosted ? { autopilot: true } : {}) }
    record.aiVersions.add(data.expectedVersion)
    const invoke = (kind: GameModel['kind']) => {
      if (localMonopoly || direct || (kind === 'TEXT' && mode === 'DECISION_ONLY') || (kind === 'DECISION' && mode === 'TEXT_ONLY')) return
      const key = kind === 'TEXT' ? 'text' : 'decision'
      const model = selected[kind]
      const rejected = blocked ? reason : !model ? '模拟模型不可用' : reserve(user)
      if (rejected || !model) { reason = rejected ?? '模拟模型不可用'; detail[`${key}Failure`] = reason; return }
      const call = startCall(name, model, jobId)
      jobCalls.push(call)
      if (['timeout', 'invalid', 'offline'].includes(scene)) { reason = `模拟模型${scene === 'timeout' ? '超时' : scene === 'invalid' ? '非法输出已拒绝' : '离线'}`; detail[`${key}Failure`] = reason; return }
      const probabilities = Object.fromEntries(candidates.map((_, index) => [`A${index}`, candidates.length === 1 ? 1 : index === 0 ? 0.7 : 0.3 / (candidates.length - 1)]))
      detail[key] = { actionId: 'A0', ...(kind === 'TEXT' ? { summary: '模拟策略摘要：优先完成目标并选择已验证的合法动作。' } : { probabilities, confidence: 0.76 }) }
    }
    const delays = scene === 'slow' ? [2000, 5000, 9000] : scene === 'timeout' ? [500, 1500, 12000] : [250, 750, 1500]
    const schedule = (delay: number, task: () => void) => {
      const timer = setTimeout(() => { record.timers.delete(timer); if (!disposed && pending(record) && record.match.job?.id === jobId) task() }, delay)
      record.timers.add(timer)
    }
    schedule(delays[0]!, () => { Object.assign(record.match.job!, { phase: 'ANALYZING', elapsedMs: Date.now() - started, message: 'simulated · 正在模拟局面分析' }); invoke('TEXT') })
    schedule(delays[1]!, () => { Object.assign(record.match.job!, { phase: 'DECIDING', elapsedMs: Date.now() - started, message: 'simulated · 正在校验本地候选动作' }); invoke('DECISION') })
    schedule(delays[2]!, () => {
      const source = localMonopoly ? 'LOCAL' : direct ? 'RULE_DIRECT' : detail.decision ? detail.text ? 'HYBRID' : 'DECISION_ONLY' : detail.text ? 'TEXT_ONLY' : 'LOCAL'
      let phase = source === 'LOCAL' ? 'FALLBACK' : 'COMPLETED'
      let message = localMonopoly ? '大富翁本地规则模拟已完成；未调用模型' : direct ? '唯一合法动作，规则直达' : source === 'LOCAL' ? `${reason}，已使用本地规则接管` : `${source} 模拟动作已完成${reason ? `；${reason}` : ''}`
      try {
        // 任务仅完成绑定版本的一步，绝不自动递归创建下一回合。
        ensure(record.match.version === data.expectedVersion, '任务局面已失效', 409)
        commit(record, action, source, hosted)
        if (!direct) record.decisions.push({ seq: record.match.version, detail })
        jobCalls.forEach((call) => settle(call, scene, Date.now() - started))
      } catch { phase = 'CANCELLED'; message = '模拟任务已取消，请同步局面' }
      finally {
        Object.assign(record.match.job!, { phase, elapsedMs: Date.now() - started, message: `simulated · ${message}`, source })
        record.release?.(); record.release = undefined
      }
    })
    return success(view(record))
  }

  function createMatch(name: MockUser, user: UserState, input: unknown) {
    const data = createInput(input)
    ensure(['GOMOKU', 'DOUDIZHU', 'AEROPLANE', 'MONOPOLY', 'XIANGQI', 'GO', 'CHECKERS'].includes(data.gameType), '本地模拟暂未支持该游戏的规则')
    ensure(!user.adventureCreates.has(data.commandId), '该命令已用于创建文字冒险', 409)
    const existing = user.creates.get(data.commandId)
    if (existing) return success(view(owned(user, existing)))
    validateAgents(user, data.agents, true)
    const profile = mockProfiles[name]
    const humanSeat = data.firstPlayer === 'AI' ? 1 : data.firstPlayer === 'RANDOM' ? Math.floor(random() * (data.agents.length + 1)) : 0
    const seats = Array.from({ length: data.agents.length + 1 }, (_, seat) => {
      const agent = data.agents[seat < humanSeat ? seat : seat - 1]
      // 真人席位显示资料昵称（不显示登录账号）；无头像输出 null，AI 席位保留智能体头像键。
      return {
        seat, name: seat === humanSeat ? profile.name : agent!.name,
        avatar: seat === humanSeat ? seatAvatar(profile.avatar) : agent!.avatar,
        human: seat === humanSeat, personality: seat === humanSeat ? '玩家' : agent!.personality,
      }
    })
    const variant = data.variant ?? ''
    const position = initialPosition(data.gameType, seats.length, humanSeat, 0, user.scenario, random, variant)
    const ruleVersion = catalog.find((game) => game.type === data.gameType)!.ruleVersion
    position.state.ruleVersion = ruleVersion
    const match: GameMatch = { id: `simulated-match-${randomUUID()}`, gameType: data.gameType, ruleVersion, status: 'PLAYING', version: 0, humanSeat, seats,
      state: position.state, canConfigure: canConfigure(position.state), ...settingsInput(data), createdAt: timestamp(), updatedAt: timestamp(), moves: [], job: null, simulated: true }
    const record: MatchRecord = { match, position, agents: structuredClone(data.agents), owner: name, variant, configVersion: 0, frames: [], events: [], decisions: [], commands: new Set(), aiVersions: new Set(), timers: new Set() }
    snapshot(record, 'INITIAL')
    user.matches.set(match.id, record)
    user.creates.set(data.commandId, match.id)
    return success(view(record))
  }
  function matchRoute(name: MockUser, user: UserState, method: string, path: string, input: unknown) {
    const parts = path.split('/')
    const record = owned(user, parts[3]!)
    const action = parts[4]
    if (method === 'GET') {
      if (action === 'replay') {
        ensure(record.match.status !== 'PLAYING', '对局结束后才可查看回放', 409)
        const replay: GameReplay = { match: view(record), frames: record.frames, events: record.events, decisions: record.decisions }
        return success(simulated(replay))
      }
      return success(view(record))
    }
    if (action === 'ai-turns') return requestAi(name, user, record, input)
    if (action === 'autopilot') return autopilot(user, record, input)
    if (action === 'abandon') {
      if (record.match.status !== 'PLAYING') return success(view(record))
      cancel(record)
      record.match.status = 'ABANDONED'
      record.match.version += 1
      record.match.updatedAt = timestamp()
      record.match.result = 'simulated · 本局已放弃'
      snapshot(record, 'ABANDON')
      return success(view(record))
    }
    const data = object(input)
    const id = command(data.commandId)
    ensure(integer(data.expectedVersion, 0, Number.MAX_SAFE_INTEGER), 'expectedVersion 必须为非负整数')
    const preferences = action === 'settings' ? settingsInput(data) : undefined
    const agents = action === 'settings' && data.agents != null ? (() => {
      ensure(Array.isArray(data.agents) && data.agents.length === record.agents.length, '不能改变对局人数')
      const parsed = data.agents.map(agentInput)
      validateAgents(user, parsed, true)
      return parsed
    })() : undefined
    // 与服务端一致：已接受的命令编号返回当前对局，不再执行相同编号的意图。
    if (record.commands.has(id)) return success(view(record))
    version(record, data.expectedVersion)
    playable(record)
    if (preferences) {
      ensure(!pending(record), '请等待当前 AI 任务完成后再修改设置', 409)
      ensure(canConfigure(record.position.state), '请先完成当前移动、拍卖、交易或债务结算', 409)
      Object.assign(record.match, preferences)
      if (agents) {
        record.agents = structuredClone(agents)
        let index = 0
        record.match.seats = record.match.seats.map((seat) => seat.human ? seat : { ...seat, name: agents[index]!.name, avatar: agents[index]!.avatar, personality: agents[index++]!.personality })
      }
      record.configVersion += 1
      record.match.version += 1
      record.match.updatedAt = timestamp()
      snapshot(record, 'SETTINGS')
    } else {
      ensure(record.position.state.turn === record.match.humanSeat && !pending(record), '请等待你的回合', 409)
      commit(record, data.action as GameAction, 'HUMAN')
    }
    record.commands.add(id)
    return success(view(record))
  }

  /** 与服务端一致：版本中性开关、开启时快照代打智能体、接管即取消在途托管任务。 */
  function autopilot(user: UserState, record: MatchRecord, input: unknown) {
    const data = object(input)
    ensure(integer(data.expectedVersion, 0, Number.MAX_SAFE_INTEGER), 'expectedVersion 必须为非负整数')
    ensure(typeof data.enabled === 'boolean', '托管开关不合法')
    const agentId = data.agentId == null ? undefined : data.agentId as number
    ensure(agentId === undefined || integer(agentId, 1, Number.MAX_SAFE_INTEGER), '智能体编号不合法')
    version(record, data.expectedVersion)
    playable(record)
    const job = record.match.job
    const running = pending(record) && job?.autopilot === true
    const previous = record.host?.agent
    if (data.enabled) {
      // 每回合每席位只有一条任务：被接管取消的托管回合必须由玩家手动完成。
      const cancelledHere = job?.phase === 'CANCELLED' && job.autopilot === true && job.version === record.match.version
      ensure(record.host?.enabled === true || !cancelledHere, '本回合托管任务已取消，请手动完成本回合后再开启托管', 409)
      let agent = previous
      if (agentId !== undefined) {
        ensure(user.agents.has(agentId), '智能体不存在或无权访问', 404)
        agent = user.agents.get(agentId)
      }
      agent ??= [...user.agents.values()][0] ?? builtinHost
      const unchanged = record.host?.enabled === true && agent.id === previous?.id
      if (!unchanged) {
        ensure(!running, '请等待当前托管操作完成后再更换代打智能体', 409)
        record.host = { enabled: true, agent: structuredClone(agent) }
        record.configVersion += 1
      }
    } else if (record.host?.enabled) {
      if (running && job) {
        cancel(record)
        Object.assign(job, { message: 'simulated · 已关闭 AI 托管，当前托管任务取消' })
      }
      record.host.enabled = false
    }
    return success(view(record))
  }

  function adminRoute(name: MockUser, user: UserState, method: string, path: string, input: unknown): MockResponse {
    ensure(name === 'mock-admin', '仅模拟管理员可访问', 403)
    if (path === '/monitor/gameAi/calls') return success(calls.map(simulated))
    if (path === '/monitor/gameAi/quota') {
      if (method === 'PUT') {
        const data = object(input)
        for (const key of Object.keys(gameQuotaBounds) as (keyof typeof gameQuotaBounds)[]) ensure(integer(data[key], gameQuotaBounds[key].min, gameQuotaBounds[key].max), `${key} 必须在契约范围内`)
        quota = { dailyCalls: data.dailyCalls as number, dailyTokens: data.dailyTokens as number, rpm: data.rpm as number, concurrency: data.concurrency as number, usedCalls: 0, usedTokens: 0 }
      }
      return success(simulated(quotaView(user)))
    }
    if (path === '/system/gameModel') {
      if (method === 'GET') return success([...models.values()].map(simulated))
      const data = object(input)
      const previous = method === 'PUT' ? models.get(Number(data.id)) : undefined
      if (method === 'PUT') { ensure(previous, '模拟模型不存在', 404); ensure(data.version === previous.version, '模型版本已更新', 409) }
      const model = modelInput(data, previous)
      model.id = previous?.id ?? nextModel++
      if (model.defaultModel) for (const other of models.values()) if (other.id !== model.id && other.kind === model.kind && other.defaultModel) { other.defaultModel = false; other.version = (other.version ?? 0) + 1 }
      models.set(model.id, model)
      return success(simulated(model))
    }
    const model = models.get(Number(path.split('/')[3]))
    ensure(model, '模拟模型不存在', 404)
    if (method === 'DELETE') { models.delete(model.id!); return success() }
    ensure(input == null || Object.keys(object(input)).length === 0, '固定测试不允许自定义字段')
    const reason = !model.enabled ? '模拟模型已停用' : user.usage.active >= quota.concurrency ? '模拟并发额度不足' : reserve(user)
    if (!reason) settle(startCall(name, model), user.scenario, 0)
    const fallback = reason ?? (['timeout', 'invalid', 'offline'].includes(user.scenario) ? `模拟测试场景：${user.scenario}` : undefined)
    return success(null, { msg: `simulated · ${fallback ?? '固定小样例测试成功，未联网'}` })
  }

  function dispatch(request: MockRequest): MockResponse {
    ensure(!disposed, '模拟服务已关闭', 503)
    const path = apiPath(request.path)
    const method = request.method.toUpperCase()
    ensure(accepts(method, request.path), '未知模拟 API，不会透传后端', 404)
    if (path === '/site/config') return success(null, { siteName: '七洛AI游戏（本地模拟）', siteTitle: '七洛AI游戏 · simulated', registerEnabled: false, captchaEnabled: false })
    if (path === '/login') {
      const data = object(request.body)
      ensure((data.username === 'mock-admin' || data.username === 'mock-player') && data.password === 'mock123', '模拟账号或口令错误', 401)
      // 公开演示口令不具有生产权限；会话标识每次随机生成。
      const token = `simulated-${randomUUID()}`
      sessions.set(token, data.username)
      return success(null, { token })
    }
    const token = /^Bearer ([^\s]+)$/.exec(request.authorization ?? '')?.[1]
    const name = token ? sessions.get(token) : undefined
    ensure(name, '请使用模拟账号重新登录', 401)
    const user = users.get(name)!
    if (path === '/logout') { sessions.delete(token!); return success() }
    if (path === '/getInfo') return success(null, { user: { userId: mockUserIds[name], userName: name, nickName: mockProfiles[name].name, avatar: mockProfiles[name].avatar ?? '', simulated: true }, roles: [name === 'mock-admin' ? 'admin' : 'game_player'], permissions: name === 'mock-admin' ? ['*:*:*'] : playerPermissions })
    if (path === '/getRouters') return success(gameRoutes(name === 'mock-admin'))
    if (path === '/__mock/scenario') {
      const data = object(request.body)
      const reset = data.reset === true || data.scenario === 'reset'
      const scene = data.scenario === 'reset' ? 'normal' : data.scenario ?? (reset ? 'normal' : undefined)
      ensure(scenarios.includes(scene as Scenario), '未知模拟场景')
      if (reset) {
        user.matches.forEach(cancel)
        adventures.get(name)!.dispose()
        adventures.set(name, adventureFor(name))
        lobby.resetUser(name)
        users.set(name, newUser())
        calls = calls.filter((call) => call.userName !== name)
        // 管理员显式重置全局配置，不删除其他用户的对局。
        if (name === 'mock-admin') { models = new Map(seedModels().map((model) => [model.id!, model])); nextModel = Math.max(...models.keys()) + 1; quota = seedQuota() }
      }
      users.get(name)!.scenario = scene as Scenario
      return success({ scenario: scene, reset, scope: name, simulated: true })
    }
    if (path.startsWith('/game/')) {
      const response = path.startsWith('/game/matches/')
        ? lobby.handleMatch(name, method, request.path, request.body)
        : lobby.accepts(method, request.path) ? lobby.handle(name, user.scenario, method, request.path, request.body) : undefined
      if (response) return response
    }
    if (path.startsWith('/dashboard/')) {
      if (path === '/dashboard/home') return success({ fileStats: [], unreadNoticeCount: user.readNotice ? 0 : 1, simulated: true })
      if (path === '/dashboard/notices') return success({ list: [{ noticeId: 1, noticeTitle: '本地模拟环境', noticeType: '2', noticeContent: 'simulated：所有游戏与 AI 均为本地模拟，刷新可续局，重启开发服务器会清空。', createTime: '2026-01-01 00:00:00', readFlag: user.readNotice }], unread: user.readNotice ? 0 : 1, simulated: true })
      if (path === '/dashboard/screen') { ensure(name === 'mock-admin', '无模拟大屏权限', 403); return success({ loginTrend: [], operTypeDist: [], onlineCount: new Set(sessions.values()).size, fileStats: [], userCount: 2, roleCount: 2, noticeCount: 1, tableCount: 0, tableTotalSize: 0, simulated: true }) }
      ensure(path.endsWith('/read-all') || path.endsWith('/read/1'), '模拟公告不存在', 404)
      user.readNotice = true
      return success()
    }
    if (path === '/game/adventures' || path.startsWith('/game/adventures/')) {
      const creation = method === 'POST' && path === '/game/adventures'
      const commandId = creation ? command(object(request.body).commandId) : undefined
      ensure(commandId == null || !user.creates.has(commandId), '该命令已用于创建棋类对局', 409)
      const response = adventures.get(name)!.handle(method, request.path.replace(/^\/dev-api(?=\/|$)/, ''), name, request.body, user.scenario)
      ensure(response, '未知冒险接口', 404)
      if (commandId && response.body.code === 200) user.adventureCreates.add(commandId)
      return response
    }
    if (path.startsWith('/system/') || path.startsWith('/monitor/')) return adminRoute(name, user, method, path, request.body)
    if (path === '/game/catalog') return success(catalog.map(simulated))
    if (path.startsWith('/game/catalog/')) { const game = catalog.find((item) => item.type === path.split('/')[3]); ensure(game, '游戏不存在', 404); return success(simulated(game)) }
    if (path === '/game/models') return success([...models.values()].filter((model) => model.enabled).map((model) => simulated({ ...model, defaultModel: user.scenario === 'no-default' ? false : model.defaultModel, credential: '', baseUrl: '' })))
    if (path === '/game/agents') {
      if (method === 'GET') return success([...user.agents.values()].map(simulated))
      const agent = agentInput(request.body)
      ensure((method === 'PUT') === (agent.id != null), '智能体主键与操作不匹配')
      if (method === 'PUT') ensure(user.agents.has(agent.id!), '智能体不存在', 404)
      else ensure(user.agents.size < 100, '个人智能体数量已达上限')
      validateAgents(user, [agent], false)
      agent.id = method === 'PUT' ? agent.id : user.nextAgent++
      user.agents.set(agent.id!, agent)
      return success(simulated(agent))
    }
    if (path.startsWith('/game/agents/')) { ensure(user.agents.delete(Number(path.split('/')[3])), '智能体不存在', 404); return success() }
    if (path === '/game/matches') {
      if (method === 'POST') return createMatch(name, user, request.body)
      return success([...Array.from(user.matches.values(), view), ...adventures.get(name)!.list(name)]
        .sort((a, b) => b.updatedAt.localeCompare(a.updatedAt)))
    }
    return matchRoute(name, user, method, path, request.body)
  }
  return {
    accepts,
    handle(request: MockRequest): MockResponse { try { return dispatch(request) } catch (error) { return failure(error) } },
    dispose() { if (disposed) return; disposed = true; lobby.dispose(); users.forEach((user) => user.matches.forEach(cancel)); adventures.forEach((service) => service.dispose()); adventures.clear(); sessions.clear(); users.clear(); models.clear(); calls = [] },
  }
}
