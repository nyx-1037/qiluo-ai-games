// @vitest-environment happy-dom
// 挂载真实页面、路由、弹层和组合函数；接口替身不访问网络。
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick, reactive } from 'vue'
import { DOMWrapper, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import { NFormItem, NInputNumber, NSelect, NSwitch } from 'naive-ui'
import HistoryPage from '../src/views/game/history/index.vue'
import LobbyPage from '../src/views/game/lobby/index.vue'
import LeaderboardPage from '../src/views/game/leaderboard/index.vue'
import RoomPage from '../src/views/game/room/index.vue'
import MonitorPage from '../src/views/monitor/gameAi/index.vue'
import PlayPage from '../src/views/game/play/index.vue'
import ModelPage from '../src/views/system/gameModel/index.vue'
import { useUserStore } from '../src/stores/user'
import { catalog, seedModels } from '../src/mocks/fixtures'
import { gameQuotaBounds, type GameCall, type GameMatch, type GameQuota, type GameReplay } from '../src/types/game'
import type { HistoryPage as HistoryPageData, HistoryRow, HistoryStats, Leaderboard, LobbyMe, RoomMember, RoomView } from '../src/types/lobby'

const api = vi.hoisted(() => ({
  listMatches: vi.fn(), getReplay: vi.fn(), abandonMatch: vi.fn(), getMatch: vi.fn(),
  getMatchUpdates: vi.fn(), requestAiTurn: vi.fn(), submitAction: vi.fn(), changeMatchSettings: vi.fn(),
  listGameModels: vi.fn(), listAgents: vi.fn(), listGameCalls: vi.fn(), getGameQuota: vi.fn(), saveGameQuota: vi.fn(),
  listModels: vi.fn(), saveModel: vi.fn(), testModel: vi.fn(), deleteModel: vi.fn(),
  listCatalog: vi.fn(), getCatalog: vi.fn(), getHistory: vi.fn(), getHistoryStats: vi.fn(), listRooms: vi.fn(), getLobbyMe: vi.fn(),
  getLeaderboard: vi.fn(), getRoom: vi.fn(), readyRoom: vi.fn(), setRoomAiFill: vi.fn(), leaveRoom: vi.fn(),
  startRoom: vi.fn(), cancelRoomStart: vi.fn(), createRoom: vi.fn(), joinRoom: vi.fn(), enqueueMatch: vi.fn(),
  pollMatchmaking: vi.fn(), cancelMatchmaking: vi.fn(),
}))
vi.mock('@/api/game', async (original) => ({ ...await original<object>(), ...api }))
vi.mock('@/api/lobby', async (original) => ({ ...await original<object>(), ...api }))
vi.mock('@/api/gameModel', async (original) => ({ ...await original<object>(), ...api }))
vi.mock('@/stores/user', () => {
  const state = reactive({ token: '' })
  return { useUserStore: () => state }
})
const wrappers: VueWrapper[] = []
const cleanup: (() => void)[] = []
const response = <T,>(data: T) => ({ code: 200, msg: '成功', data })
const quota = (): GameQuota => ({ dailyCalls: 1000, dailyTokens: 1000000, rpm: 30, concurrency: 1, usedCalls: 3, usedTokens: 100 })
const match = (extra: Partial<GameMatch> = {}): GameMatch => ({
  id: 'page-match', gameType: 'GOMOKU', ruleVersion: 'gomoku-free-15-v1', status: 'PLAYING', version: 0,
  humanSeat: 0, seats: [
    { seat: 0, name: '玩家', avatar: 'human', human: true, personality: '' },
    { seat: 1, name: '搭档', avatar: 'orbit', human: false, personality: '均衡稳健' },
  ],
  state: { type: 'GOMOKU', turn: 0, phase: 'PLAY', winner: -1, finished: false, board: Array.from({ length: 15 }, () => Array<number>(15).fill(0)) },
  createdAt: '2026-10-28T12:00:00', updatedAt: '2026-10-28T12:00:00', moves: [],
  // 测试工厂模拟服务端的必需字段；结束状态及飞行棋待移动状态不可设置。
  canConfigure: (extra.status ?? 'PLAYING') === 'PLAYING' && !extra.state?.finished && extra.state?.phase !== 'MOVE',
  mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false, ...extra,
})
const call = (id: number, extra: Partial<GameCall> = {}): GameCall => ({
  id, userName: `记录${id}`, model: 'actual-model', requestedModel: 'requested-alias', provider: 'OPENAI',
  status: 'SUCCESS', inputTokens: 100, outputTokens: 50, latencyMs: 200, message: '',
  createdAt: '2026-10-28T12:00:00', actualRequest: true, actualModelKnown: true, estimated: false,
  requestId: `request-${id}`, jobId: `job-${id}`, configVersion: id, ...extra,
})
const historyRow = (extra: Partial<HistoryRow> = {}): HistoryRow => ({
  id: 'page-match', gameType: 'GOMOKU', gameName: '五子棋', variant: '', variantLabel: '', arena: 'SOLO', source: null,
  status: 'ABANDONED', outcome: 'UNFINISHED', endReason: 'ABANDONED', mySeat: 0, seatCount: 2, opponents: [], opponentCount: 0,
  moveCount: 0, durationMs: 60000, rated: false, ratingDelta: null, ratingAfter: null, unratedReason: 'SINGLE_HUMAN',
  replayable: true, title: null, chapter: null, createdAt: '2026-10-28T12:00:00', updatedAt: '2026-10-28T12:00:00', ...extra,
})
const historyPage = (rows: HistoryRow[]): HistoryPageData => ({ total: rows.length, page: 1, pageSize: 20, rows })
const statsBucket = (played = 0) => ({ played, wins: 0, losses: 0, draws: 0, unfinished: 0, winRate: played ? 0 : null })
const historyStats = (): HistoryStats => ({ total: statsBucket(), solo: statsBucket(), multi: statsBucket(), games: [] })
const roomMember = (seat: number, name: string, extra: Partial<RoomMember> = {}): RoomMember => ({
  seat, name, avatar: null, host: false, me: false, ready: true, online: true, offlineSince: null, ...extra,
})
const roomView = (extra: Partial<RoomView> = {}): RoomView => ({
  id: 'room-1', code: '012345', gameType: 'GOMOKU', gameName: '五子棋', variant: '', variantLabel: '', players: 2,
  visibility: 'PUBLIC', status: 'WAITING', aiFill: false, amHost: true, amMember: true, mySeat: 1, myReady: true,
  canStart: false, startBlockedCode: 'NOT_ENOUGH_PLAYERS', startBlockedNames: [], autoStartAt: null, autoStartSeconds: null,
  matchId: null, members: [roomMember(1, '模拟玩家（simulated）', { host: true, me: true }), null], seatsFilled: 1,
  seatsEmpty: 1, createdAt: '2026-12-13T09:00:00', updatedAt: '2026-12-13T09:00:00', ...extra,
})
const emptyLobbyMe = (): LobbyMe => ({ room: null, queue: null, liveMatch: null, lastRoom: null })
const leaderboard = (): Leaderboard => ({
  gameType: 'GOMOKU', board: 'RATED', total: 6, page: 1, pageSize: 20, minRatedGames: 5,
  rows: [{ rank: 1, name: '棋友青岚', avatar: null, me: false, rating: 1382, played: 24, wins: 18, losses: 4, draws: 2, winRate: 0.7917, aiWins: null }],
  me: { rank: null, name: '模拟玩家（simulated）', avatar: null, me: true, rating: 1236, played: 3, wins: 2, losses: 1, draws: 0,
    winRate: 0.6667, aiWins: null, ratedGames: 3, minRatedGames: 5, remaining: 2, provisional: true },
})
function replay(): GameReplay {
  const completed = match({ status: 'ABANDONED', version: 120, result: '玩家已放弃' })
  const frames = Array.from({ length: 121 }, () => structuredClone(completed.state))
  frames[101]!.board![6]![6] = 2
  frames[101]!.lastMove = { row: 6, col: 6 }
  return {
    match: completed, frames,
    events: frames.map((_, seq) => ({ seq, eventType: seq === 0 ? 'INITIAL' : seq === 60 ? 'SETTINGS' : seq === 120 ? 'ABANDON' : 'ACTION', configVersion: seq >= 60 ? 1 : 0, ruleVersion: completed.ruleVersion })),
    decisions: [{ seq: 101, detail: {
      text: { actionId: 'A0', summary: '优先处理公开威胁' },
      decision: { actionId: 'A0', summary: '选择已校验候选', confidence: 0.82, probabilities: { A0: 0.7, A1: 0.3 } },
      candidates: [{ id: 'A0', action: { type: 'PLACE', row: 6, col: 6 } }, { id: 'A1', action: { type: 'PLACE', row: 7, col: 7 } }],
    } }],
  }
}
function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => { resolve = done })
  return { resolve, promise }
}
function property(target: object, key: string, descriptor: PropertyDescriptor) {
  const previous = Object.getOwnPropertyDescriptor(target, key)
  Object.defineProperty(target, key, { configurable: true, ...descriptor })
  cleanup.push(() => { if (previous) Object.defineProperty(target, key, previous); else Reflect.deleteProperty(target, key) })
}
const pageDom = () => new DOMWrapper(document.body)
async function click(label: string, scope: ParentNode = document.body) {
  const target = [...scope.querySelectorAll('button')].find((element) => element.textContent?.trim() === label)
  if (!target) throw new Error(`找不到按钮：${label}`)
  target.click()
  await flushPromises()
}
async function screen(path: string) {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/game/history', component: HistoryPage },
    { path: '/game/lobby', component: LobbyPage },
    { path: '/game/leaderboard', component: LeaderboardPage },
    { path: '/game/room/:id', component: RoomPage },
    { path: '/monitor/gameAi', component: MonitorPage },
    { path: '/game/play/:id', component: PlayPage },
    { path: '/system/gameModel', component: ModelPage },
    { path: '/:pathMatch(.*)*', component: defineComponent(() => () => h('div', '其他页面')) },
  ] })
  await router.push(path)
  await router.isReady()
  const wrapper = mount(defineComponent(() => () => h(RouterView)), { global: { plugins: [router] }, attachTo: document.body })
  wrappers.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}
function visibility(hidden: boolean) {
  vi.spyOn(document, 'hidden', 'get').mockReturnValue(hidden)
  document.dispatchEvent(new Event('visibilitychange'))
}
beforeEach(() => {
  setActivePinia(createPinia())
  vi.resetAllMocks()
  useUserStore().token = crypto.randomUUID()
  vi.spyOn(document, 'hidden', 'get').mockReturnValue(false)
  api.listMatches.mockResolvedValue(response([match({ status: 'ABANDONED' })]))
  api.getReplay.mockResolvedValue(response(replay()))
  api.getMatch.mockResolvedValue(response(match()))
  api.listGameModels.mockResolvedValue(response(seedModels().filter((model) => model.enabled)))
  api.listAgents.mockResolvedValue(response([]))
  api.listGameCalls.mockResolvedValue(response([]))
  api.getGameQuota.mockResolvedValue(response(quota()))
  api.saveGameQuota.mockImplementation(async (value: GameQuota) => response(value))
  api.listModels.mockResolvedValue(response(seedModels().map((model) => ({ ...model, configured: true }))))
  api.saveModel.mockResolvedValue(response(seedModels()[0]))
  api.listCatalog.mockResolvedValue(response(catalog))
  api.getCatalog.mockImplementation(async (type: string) => response(catalog.find((game) => game.type === type) ?? catalog[0]))
  api.getHistory.mockResolvedValue(response(historyPage([historyRow()])))
  api.getHistoryStats.mockResolvedValue(response(historyStats()))
  api.listRooms.mockResolvedValue(response({ total: 0, page: 1, pageSize: 20, rows: [] }))
  api.getLobbyMe.mockResolvedValue(response(emptyLobbyMe()))
  api.getRoom.mockResolvedValue(response(roomView()))
  api.getLeaderboard.mockResolvedValue(response(leaderboard()))
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  cleanup.splice(0).reverse().forEach((restore) => restore())
  document.body.replaceChildren()
  vi.useRealTimers()
  vi.restoreAllMocks()
})

describe('监控实际页面', () => {
  it('实际用量、估算、模拟和未确认状态分别展示，不把未知请求标为已确认', async () => {
    api.listGameCalls.mockResolvedValue(response([
      call(1), call(2, { estimated: true, inputTokens: 500, outputTokens: 0, actualModelKnown: false }),
      call(3, { actualRequest: undefined, actualModelKnown: false }),
      call(4, { actualRequest: false, inputTokens: 0, outputTokens: 0 }),
      call(5, { simulated: true }), call(6, { inputTokens: -1, outputTokens: -1 }),
    ]))
    const { wrapper } = await screen('/monitor/gameAi')
    const metrics = wrapper.findAll('.ql-metric strong').map((element) => element.text())
    expect(metrics).toEqual(['6', '150', '500', '200 ms'])
    const records = wrapper.findAll('.ql-call-record')
    expect(records[0]!.text()).toContain('已确认 usage')
    expect(records[1]!.text()).toContain('估算 / 预留 Token（非实际 usage）')
    expect(records[1]!.text()).toContain('未知，供应商未确认')
    expect(records[2]!.text()).toContain('是否发起尚未确认')
    expect(records[2]!.text()).not.toContain('已确认 usage')
    expect(records[3]!.text()).toContain('未发请求，无供应商用量')
    expect(records[4]!.text()).toContain('模拟记录 / 模拟耗时')
    expect(records[5]!.text()).not.toContain('已确认 usage')
    for (const value of ['requested-alias', 'actual-model', 'request-1', 'job-1', '配置版本']) expect(records[0]!.text()).toContain(value)
  })

  it('搜索防抖，空结果与清除搜索有可见反馈', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    api.listGameCalls.mockResolvedValue(response([call(1), call(2)]))
    const { wrapper } = await screen('/monitor/gameAi')
    const input = wrapper.get('input[placeholder="搜索用户、模型、请求 / 任务编号"]')
    await input.setValue('job-2')
    await vi.advanceTimersByTimeAsync(249)
    expect(wrapper.findAll('.ql-call-record')).toHaveLength(2)
    await vi.advanceTimersByTimeAsync(1)
    expect(wrapper.findAll('.ql-call-record')).toHaveLength(1)
    await input.setValue('不存在')
    await vi.advanceTimersByTimeAsync(250)
    expect(wrapper.text()).toContain('暂无符合条件的调用记录')
    await input.setValue('')
    await vi.advanceTimersByTimeAsync(250)
    expect(wrapper.findAll('.ql-call-record')).toHaveLength(2)
  })

  it('额度四项精确使用契约范围，非法值禁止保存，刷新先确认丢弃草稿', async () => {
    const { wrapper } = await screen('/monitor/gameAi')
    const fields = wrapper.findAllComponents(NInputNumber)
    expect(fields).toHaveLength(4)
    Object.values(gameQuotaBounds).forEach((bounds, index) => {
      expect(fields[index]!.props()).toMatchObject({ min: bounds.min, max: bounds.max, precision: 0 })
    })
    fields[0]!.vm.$emit('update:value', 100001)
    await nextTick()
    expect(wrapper.text()).toContain('请填写各项标注范围内的整数')
    await click('保存额度配置')
    expect(api.saveGameQuota).not.toHaveBeenCalled()
    fields[0]!.vm.$emit('update:value', 100000)
    await nextTick()
    await click('刷新监控')
    expect(pageDom().text()).toContain('放弃未保存的额度修改？')
    expect(api.listGameCalls).toHaveBeenCalledTimes(1)
    await click('继续编辑')
    expect(fields[0]!.props('value')).toBe(100000)
    await click('保存额度配置')
    expect(api.saveGameQuota).toHaveBeenCalledWith(expect.objectContaining({ dailyCalls: 100000 }), expect.any(AbortSignal))
  })

  it('离开中止加载，迟到响应不能填回旧监控页面', async () => {
    const pending = deferred<ReturnType<typeof response<GameCall[]>>>()
    api.listGameCalls.mockReturnValue(pending.promise)
    const { wrapper, router } = await screen('/monitor/gameAi')
    const signal = api.listGameCalls.mock.calls[0]![0] as AbortSignal
    expect(wrapper.find('[role="status"][aria-label="正在加载"]').exists()).toBe(true)
    await router.push('/game/plaza')
    expect(signal.aborted).toBe(true)
    pending.resolve(response([call(1)]))
    await flushPromises()
    expect(wrapper.text()).toBe('其他页面')
  })
})

describe('混合游戏记录', () => {
  const story = (status: 'PLAYING' | 'FINISHED' = 'PLAYING') => historyRow({
    id: 'adventure-history', gameType: 'ADVENTURE', gameName: '文字冒险', arena: 'SOLO', status, outcome: null, endReason: null,
    mySeat: null, seatCount: null, moveCount: null, replayable: status !== 'PLAYING', title: '雾港来信', chapter: 1,
  })
  it('冒险不读取棋类moves或seats，续玩分流到独立页面', async () => {
    api.getHistory.mockResolvedValue(response(historyPage([historyRow({ status: 'PLAYING', outcome: null, endReason: null, replayable: false }), story()])))
    const { wrapper, router } = await screen('/game/history')
    expect(wrapper.text()).toContain('雾港来信')
    expect(wrapper.text()).toContain('第 1 章')
    const link = wrapper.findAll('a').find(item => item.text() === '继续故事 →')!
    await link.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/game/adventure/play/adventure-history')
    expect(api.getReplay).not.toHaveBeenCalled()
    expect(api.requestAiTurn).not.toHaveBeenCalled()
  })
  it('冒险回顾查询等待列表识别后导航，不调用棋盘回放接口', async () => {
    api.getHistory.mockResolvedValue(response(historyPage([story('FINISHED')])))
    const { router } = await screen('/game/history?replay=adventure-history')
    expect(router.currentRoute.value.path).toBe('/game/adventure/play/adventure-history')
    expect(api.getReplay).not.toHaveBeenCalled()
  })
})

describe('完整回放实际页面', () => {
  it('从 121 个 events 定位设置与策略事件，不使用 moves 近百条，展示概率不是胜率', async () => {
    await screen('/game/history')
    await click('逐步回放')
    const timeline = pageDom().findAll('.ql-replay-timeline').at(-1)!
    const steps = timeline.findAll('.ql-timeline-step')
    expect(steps).toHaveLength(121)
    await steps[60]!.trigger('click')
    expect(pageDom().get('.ql-replay-current').text()).toContain('事件 60')
    expect(pageDom().get('.ql-replay-current').text()).toContain('配置 v1')
    await steps[101]!.trigger('click')
    const panel = pageDom().get('.ql-decision-panel')
    expect(panel.text()).toContain('优先处理公开威胁')
    expect(panel.text()).toContain('模型置信度：82.0%')
    expect(panel.text()).toContain('它们不是胜率')
    expect(panel.findAll('progress').map((value) => value.attributes('value'))).toEqual(['0.7', '0.3'])
    expect(pageDom().get('[data-cell="6-6"]').find('.ql-last-move').exists()).toBe(true)
    await steps[120]!.trigger('click')
    expect(pageDom().get('.ql-replay-current').text()).toContain('服务端已保存快照')
    expect(pageDom().get('.ql-replay-controls').text()).toContain('事件 121 / 121')
    expect(api.requestAiTurn).not.toHaveBeenCalled()
  })

  it('自动播放在隐藏时停止，恢复后不补播隐藏期间事件', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    await screen('/game/history?replay=page-match')
    await click('自动播放')
    await vi.advanceTimersByTimeAsync(1200)
    expect(pageDom().get('.ql-replay-current').text()).toContain('事件 1')
    visibility(true)
    await vi.advanceTimersByTimeAsync(12000)
    visibility(false)
    await flushPromises()
    expect(pageDom().get('.ql-replay-current').text()).toContain('事件 1')
    expect(pageDom().get('.ql-replay-controls').text()).toContain('自动播放')
    expect(api.getReplay).toHaveBeenCalledTimes(1)
  })

  it('手动暂停按钮与空格键可随时暂停并继续回放', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    await screen('/game/history?replay=page-match')
    await click('自动播放')
    await vi.advanceTimersByTimeAsync(1200)
    await nextTick()
    await flushPromises()
    // 帧 0 的当前事件 seq 为 0；推进一帧后当前事件显示“事件 1”，顶部帧计数为“事件 2 / 121”。
    expect(pageDom().get('.ql-replay-controls .mono').text()).toContain('事件 2 / 121')
    expect(pageDom().get('.ql-replay-current').text()).toContain('事件 1')
    await click('暂停')
    await nextTick()
    expect(pageDom().get('.ql-replay-controls').text()).toContain('已暂停')
    expect(pageDom().get('.ql-replay-controls').text()).toContain('继续播放')
    await vi.advanceTimersByTimeAsync(3600)
    await nextTick()
    await flushPromises()
    expect(pageDom().get('.ql-replay-controls .mono').text()).toContain('事件 2 / 121')

    // 空格键继续播放；再次按空格手动暂停。
    window.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }))
    await nextTick()
    await flushPromises()
    await vi.advanceTimersByTimeAsync(1200)
    await nextTick()
    await flushPromises()
    expect(pageDom().get('.ql-replay-controls .mono').text()).toContain('事件 3 / 121')
    window.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }))
    await nextTick()
    await flushPromises()
    expect(pageDom().get('.ql-replay-controls').text()).toContain('已暂停')
    await vi.advanceTimersByTimeAsync(2400)
    await nextTick()
    await flushPromises()
    expect(pageDom().get('.ql-replay-controls .mono').text()).toContain('事件 3 / 121')
  })

  it('不展示进行中策略，并可重试服务端回放错误', async () => {
    api.getReplay.mockResolvedValueOnce(response({ ...replay(), match: match() }))
    await screen('/game/history')
    await click('逐步回放')
    expect(pageDom().text()).toContain('进行中的对局暂不可回放')
    expect(pageDom().find('.ql-decision-panel').exists()).toBe(false)
    await click('重新加载')
    expect(pageDom().find('.ql-decision-panel').exists()).toBe(true)
    expect(api.getReplay).toHaveBeenCalledTimes(2)
  })
})

describe('对局设置与全屏实际页面', () => {
  it('设置弹层在游戏根内，提交当前版本及能力等级，默认不替换席位', async () => {
    api.changeMatchSettings.mockResolvedValue(response(match({ version: 1, mode: 'TEXT_ONLY' })))
    const { wrapper } = await screen('/game/play/page-match')
    await click('回合设置')
    const root = document.querySelector('.ql-match-page')!
    expect(root.querySelector('.ql-game-dialog')).not.toBeNull()
    expect(root.textContent).toContain('保留现有席位快照，不提交 agents')
    const selects = wrapper.findAllComponents(NSelect)
    expect(selects.every((select) => select.props('to') === false)).toBe(true)
    const mode = selects.find((select) => select.props('value') === 'HYBRID')!
    mode.vm.$emit('update:value', 'TEXT_ONLY')
    await nextTick()
    await click('保存回合设置', root)
    expect(api.changeMatchSettings).toHaveBeenCalledWith('page-match', expect.objectContaining({ expectedVersion: 0, commandId: expect.any(String), mode: 'TEXT_ONLY', reasoningEffort: '', thinkingEnabled: false, agents: undefined }), expect.any(AbortSignal))
    expect(wrapper.text()).toContain('设置已保存')
    expect(wrapper.text()).toContain('v1 · gomoku-free-15-v1')
  })

  it('原生全屏失败后沉浸降级，确认弹层留在游戏内，退出恢复焦点', async () => {
    await screen('/game/play/page-match')
    const root = document.querySelector<HTMLElement>('.ql-match-page')!
    Object.defineProperty(root, 'requestFullscreen', { configurable: true, value: vi.fn().mockRejectedValue(new Error('不支持')) })
    const trigger = [...root.querySelectorAll('button')].find((button) => button.textContent?.trim() === '全屏对局')!
    trigger.focus()
    await click('全屏对局')
    expect(root.classList.contains('ql-immersive')).toBe(true)
    expect(document.activeElement).toBe(root)
    await click('放弃本局')
    expect(root.querySelector('.ql-dialog-small')?.textContent).toContain('确认放弃本局？')
    expect(api.abandonMatch).not.toHaveBeenCalled()
    await click('留在对局')
    await click('退出全屏')
    expect(root.classList.contains('ql-immersive')).toBe(false)
    expect(document.activeElement).toBe(trigger)
  })

  it('原生全屏只请求游戏根，弹层和下拉不移出根元素，退出清理状态', async () => {
    await screen('/game/play/page-match')
    const root = document.querySelector<HTMLElement>('.ql-match-page')!
    let full: Element | null = null
    property(document, 'fullscreenElement', { get: () => full })
    const enter = vi.fn(async () => { full = root; document.dispatchEvent(new Event('fullscreenchange')) })
    const exit = vi.fn(async () => { full = null; document.dispatchEvent(new Event('fullscreenchange')) })
    property(root, 'requestFullscreen', { value: enter })
    property(document, 'exitFullscreen', { value: exit })
    await click('全屏对局')
    expect(enter).toHaveBeenCalledTimes(1)
    expect(document.fullscreenElement).toBe(root)
    expect(root.classList.contains('ql-immersive')).toBe(false)
    await click('回合设置')
    expect(root.querySelector('.ql-game-dialog')).not.toBeNull()
    const selection = root.querySelector<HTMLElement>('.n-base-selection')!
    selection.click()
    await flushPromises()
    expect(root.querySelector('.n-base-select-menu')).not.toBeNull()
    await click('取消', root)
    await click('退出全屏')
    expect(exit).toHaveBeenCalledTimes(1)
    expect(document.fullscreenElement).toBeNull()
  })

  it('保存并离开不放弃对局，路由离开后不启动下一 AI 请求', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const { router } = await screen('/game/play/page-match')
    await click('← 离开')
    expect(pageDom().text()).toContain('已完成动作会保留')
    await click('保存并离开')
    expect(router.currentRoute.value.path).toBe('/game/plaza')
    await vi.advanceTimersByTimeAsync(6000)
    expect(api.abandonMatch).not.toHaveBeenCalled()
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    expect(document.querySelector('.ql-match-page')).toBeNull()
  })

  it('飞行棋 MOVE 阶段禁止打开设置，但保持可走飞机入口', async () => {
    api.getMatch.mockResolvedValue(response(match({ gameType: 'AEROPLANE', ruleVersion: 'aeroplane-classic-v1', state: { type: 'AEROPLANE', turn: 0, phase: 'MOVE', winner: -1, finished: false, dice: 6, pieces: [[-1, -1, -1, -1], [-1, -1, -1, -1]], movablePieces: [0, 1, 2, 3] } })))
    const { wrapper } = await screen('/game/play/page-match')
    await click('回合设置')
    expect(api.listGameModels).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('请先完成本次飞机移动')
    expect(wrapper.findAll('.ql-plane-option').filter((button) => button.attributes('disabled') == null)).toHaveLength(4)
  })
})

describe('联机大厅、排行榜与房间实际页面', () => {
  it('大厅从目录元数据生成频道，未开放游戏给出原因并保留创建入口', async () => {
    const { wrapper } = await screen('/game/lobby')
    const text = wrapper.text()
    expect(text).toContain('联机大厅')
    expect(text).toContain('创建房间')
    expect(text).toContain('联机修复中')
    expect(wrapper.findAll('button.ql-channel').some((button) => button.attributes('disabled') !== undefined)).toBe(true)
  })

  it('排行榜显示定级中进度与公开榜首行', async () => {
    const { wrapper } = await screen('/game/leaderboard')
    const text = wrapper.text()
    expect(text).toContain('排行榜')
    expect(text).toContain('定级中 · 已完成 3/5 场 · 当前积分 1236')
    expect(text).toContain('棋友青岚')
    expect(api.getLeaderboard).toHaveBeenCalledWith(expect.objectContaining({ gameType: 'GOMOKU', board: 'RATED', page: 1, pageSize: 20 }))
  })

  it('房间页展示 3+3 房间号、席位与邀请入口', async () => {
    const { wrapper } = await screen('/game/room/room-1')
    const text = wrapper.text()
    expect(text).toContain('五子棋')
    expect(text).toContain('012 345')
    expect(text).toContain('复制邀请')
    expect(text).toContain('等待玩家')
  })
})

describe('模型管理实际页面', () => {
  it('能力切换清理旧等级，关闭开放同时取消默认，保存使用新声明', async () => {
    const { wrapper } = await screen('/system/gameModel')
    await click('编辑')
    const field = (label: string) => wrapper.findAllComponents(NFormItem).find((item) => item.props('label') === label)!
    const levels = field('声明支持的推理等级').getComponent(NSelect)
    levels.vm.$emit('update:value', ['minimal', 'high'])
    await nextTick()
    expect(field('默认推理等级').getComponent(NSelect).props('value')).toBe('')
    field('思考能力').getComponent(NSelect).vm.$emit('update:value', 'ENABLE_THINKING')
    await nextTick()
    expect(pageDom().text()).not.toContain('声明支持的推理等级')
    const budget = field('思考预算（0 表示不发送）').getComponent(NInputNumber)
    expect(budget.props()).toMatchObject({ min: 0, max: 2048, precision: 0 })
    budget.vm.$emit('update:value', 512)
    field('对玩家开放').getComponent(NSwitch).vm.$emit('update:value', false)
    await nextTick()
    expect(field('设为同类管理员默认').getComponent(NSwitch).props()).toMatchObject({ disabled: true, value: false })
    await click('保存配置')
    expect(api.saveModel).toHaveBeenCalledWith(expect.objectContaining({ thinkingType: 'ENABLE_THINKING', thinkingBudget: 512, reasoningEfforts: [], reasoningEffort: '', enabled: false, defaultModel: false }), expect.any(AbortSignal))
  })

  it('端点更改要求新引用，取消后丢弃未保存输入，不回显已有凭证', async () => {
    await screen('/system/gameModel')
    await click('编辑')
    const input = pageDom().get<HTMLInputElement>('input[placeholder="留空保留原凭证"]')
    expect(input.element.value).toBe('')
    await pageDom().get('input[placeholder="https://…（需在部署出站白名单内）"]').setValue('https://another.invalid/v1')
    expect(pageDom().text()).toContain('新增模型或更换目标、凭证方式时，请重新填写')
    await click('保存配置')
    expect(api.saveModel).not.toHaveBeenCalled()
    await input.setValue('GAME_TEST_ENV_REFERENCE')
    await click('取消')
    await click('编辑')
    expect(pageDom().get<HTMLInputElement>('input[placeholder="留空保留原凭证"]').element.value).toBe('')
  })

  it('固定样例测试需确认，只展示消息而非内部载荷', async () => {
    api.testModel.mockResolvedValue({ code: 200, msg: '模拟固定样例通过，不代表真实连通', data: { privateReasoning: '不应显示的内部字段' } })
    const { wrapper } = await screen('/system/gameModel')
    await click('测试')
    expect(api.testModel).not.toHaveBeenCalled()
    await click('确认测试')
    expect(api.testModel).toHaveBeenCalledWith(1, expect.any(AbortSignal))
    expect(wrapper.text()).toContain('模拟固定样例通过，不代表真实连通')
    expect(pageDom().text()).not.toContain('不应显示的内部字段')
  })
})
