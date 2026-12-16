import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { gameQuotaBounds, type CreateMatch, type GameAction, type GameAgent, type GameCall, type GameCatalog, type GameMatch, type GameModel, type GameQuota, type GameReplay, type GameType, type MatchSettings } from '../src/types/game'
import type { MenuItem } from '../src/types/api'
import type { HistoryPage as HistoryPageData, SessionSummary } from '../src/types/lobby'
import type { AdventureContentPage, AdventureMatch } from '../src/types/adventure'
import { seedAgents, seedModels, seedQuota, type Scenario } from '../src/mocks/fixtures'
import { createGameMockService } from '../src/mocks/service'
import { modelInput } from '../src/mocks/validation'
import type { MockResponse } from '../src/mocks/protocol'

let service: ReturnType<typeof createGameMockService>
let admin: string
let player: string
let sequence = 0
const data = <T>(response: MockResponse): T => {
  expect(response.status, response.body.msg).toBe(200)
  expect(response.body).toMatchObject({ code: 200, simulated: true })
  return response.body.data as T
}
const request = (method: string, path: string, body?: unknown, token = player) => service.handle({ method, path: `/dev-api${path}`, body, authorization: `Bearer ${token}` })
const login = (username: string) => String(service.handle({ method: 'POST', path: '/dev-api/login', body: { username, password: 'mock123' } }).body.token)
const config = (gameType: GameType = 'GOMOKU', firstPlayer: CreateMatch['firstPlayer'] = 'HUMAN'): CreateMatch => ({
  commandId: `create-${sequence++}`, gameType, agents: seedAgents().slice(0, gameType === 'DOUDIZHU' ? 2 : 1), firstPlayer,
  mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false,
})
const create = (gameType: GameType = 'GOMOKU', firstPlayer: CreateMatch['firstPlayer'] = 'HUMAN', token = player) => data<GameMatch>(request('POST', '/game/matches', config(gameType, firstPlayer), token))
const get = (match: GameMatch, token = player) => data<GameMatch>(request('GET', `/game/matches/${match.id}`, undefined, token))
const ai = (match: GameMatch, token = player) => data<GameMatch>(request('POST', `/game/matches/${match.id}/ai-turns`, { expectedVersion: match.version }, token))
const act = (match: GameMatch, action: GameAction, token = player) => data<GameMatch>(request('POST', `/game/matches/${match.id}/actions`, { commandId: `action-${match.version}`, expectedVersion: match.version, action }, token))
const scenario = (scene: Scenario | 'reset', token = player) => data(request('POST', '/__mock/scenario', { scenario: scene }, token))
const preferences = (match: GameMatch): MatchSettings => ({ commandId: `settings-${match.version}`, expectedVersion: match.version, mode: 'TEXT_ONLY', reasoningEffort: '', thinkingEnabled: false })
const settings = (match: GameMatch, input: unknown = preferences(match)) => request('POST', `/game/matches/${match.id}/settings`, input)
const calls = () => data<GameCall[]>(request('GET', '/monitor/gameAi/calls', undefined, admin))
const finish = (match: GameMatch) => data<GameMatch>(request('POST', `/game/matches/${match.id}/abandon`))
const replay = (match: GameMatch) => data<GameReplay>(request('GET', `/game/matches/${match.id}/replay`))
const modelPayload = (model: GameModel) => Object.fromEntries(Object.entries(model).filter(([key]) => key !== 'simulated'))

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2026-01-01T12:00:00Z'))
  service = createGameMockService({ random: () => 0.5 })
  admin = login('mock-admin')
  player = login('mock-player')
})
afterEach(() => { service.dispose(); expect(vi.getTimerCount()).toBe(0); vi.useRealTimers(); vi.restoreAllMocks() })

describe('模拟认证、路由与隔离', () => {
  it('匿名站点可读、错误口令和伪造身份拒绝、登出失效', () => {
    expect(service.handle({ method: 'GET', path: '/dev-api/site/config' }).body).toMatchObject({ captchaEnabled: false, registerEnabled: false })
    expect(service.handle({ method: 'POST', path: '/dev-api/login', body: { username: 'mock-admin', password: '错误' } }).status).toBe(401)
    expect(request('GET', '/getInfo', undefined, 'mock-admin').status).toBe(401)
    expect(request('GET', '/getInfo').body).toMatchObject({ roles: ['game_player'], user: { userName: 'mock-player' } })
    expect(request('GET', '/getInfo', undefined, admin).body).toMatchObject({ roles: ['admin'], permissions: ['*:*:*'] })
    request('POST', '/logout')
    expect(request('GET', '/getInfo').status).toBe(401)
  })
  it('详情与对局为隐藏授权菜单，管理菜单和接口仅管理员可见', () => {
    const routes = data<MenuItem[]>(request('GET', '/getRouters'))
    expect(routes.map((item) => item.path)).toEqual(['/game'])
    expect(routes[0]!.children!.map((item) => [item.path, item.hidden])).toEqual([['plaza', false], ['detail/:gameType', true], ['play/:id', true], ['adventure/create', true], ['adventure/play/:id', true], ['agents', false], ['history', false], ['lobby', false], ['leaderboard', false], ['room/:id', true], ['friends', false]])
    expect(routes[0]!.children!.find((item) => item.path === 'friends')).toMatchObject({ name: 'GameFriends', component: 'game/friends/index', meta: { title: '好友', icon: 'peoples' } })
    expect(data<MenuItem[]>(request('GET', '/getRouters', undefined, admin)).map((item) => item.path)).toEqual(['/game', '/system', '/monitor'])
    for (const path of ['/system/gameModel', '/monitor/gameAi/calls', '/monitor/gameAi/quota', '/dashboard/screen']) expect(request('GET', path).status).toBe(403)
  })
  it('未知路径和错误方法明确失败，绝不透传', () => {
    for (const [method, path] of [['GET', '/not-real'], ['POST', '/game/catalog'], ['GET', '/game/matches/x/unknown'], ['GET', '/system/user/list']]) expect(request(method!, path!, undefined, '').status).toBe(404)
  })
  it('公告已读与统计按用户隔离', () => {
    expect(data(request('GET', '/dashboard/home'))).toMatchObject({ fileStats: [], unreadNoticeCount: 1 })
    expect(data(request('GET', '/dashboard/notices'))).toMatchObject({ unread: 1, list: [{ readFlag: false }] })
    data(request('POST', '/dashboard/notices/read/1'))
    expect(data(request('GET', '/dashboard/home'))).toMatchObject({ unreadNoticeCount: 0 })
    expect(data(request('GET', '/dashboard/home', undefined, admin))).toMatchObject({ unreadNoticeCount: 1 })
    expect(request('POST', '/dashboard/notices/read/404').status).toBe(404)
    data(request('POST', '/dashboard/notices/read-all', undefined, admin))
    expect(data(request('GET', '/dashboard/screen', undefined, admin))).toMatchObject({ tableCount: 0, tableTotalSize: 0, userCount: 2 })
  })
  it('跨用户对局全部入口拒绝；响应副本、插件实例隔离；重登录续局', () => {
    const match = create()
    for (const suffix of ['', '/updates', '/replay']) expect(request('GET', `/game/matches/${match.id}${suffix}`, undefined, admin).status).toBe(404)
    for (const suffix of ['settings', 'actions', 'ai-turns', 'abandon', 'autopilot']) expect(request('POST', `/game/matches/${match.id}/${suffix}`, {}, admin).status).toBe(404)
    expect(data<GameMatch[]>(request('GET', '/game/matches', undefined, admin))).toEqual([])
    match.state.board![0]![0] = 9
    expect(get(match).state.board![0]![0]).toBe(0)
    const second = createGameMockService()
    expect(second.handle({ method: 'GET', path: '/dev-api/getInfo', authorization: `Bearer ${player}` }).status).toBe(401)
    second.dispose()
    player = login('mock-player')
    expect(get(match).id).toBe(match.id)
  })
})

describe('文字冒险统一路由与混合列表', () => {
  const adventure = (commandId: string, token = player) => data<AdventureMatch>(request('POST', '/game/adventures', {
    commandId, scriptId: 'HARBOR', world: { name: '雾港来信', genre: 'MYSTERY', role: '调查员', lore: '在虚构的港口寻找失落的来信。', exclusions: '' },
    length: 'SHORT', textModelId: null, useModel: false,
  }, token))
  it('鉴权后分流并在列表合并，重复创建与跨类型命令碰撞安全', () => {
    const board = create('XIANGQI')
    const story = adventure('story-create')
    expect(adventure('story-create').id).toBe(story.id)
    const records = data<(GameMatch | AdventureMatch)[]>(request('GET', '/game/matches'))
    // mock-player 另有种子冒险存档 simulated-adventure（D5）。
    expect(records.map(record => record.id)).toEqual(expect.arrayContaining([board.id, story.id, 'simulated-adventure']))
    expect(records).toHaveLength(3)
    expect(request('POST', '/game/matches', { ...config(), commandId: 'story-create' }).status).toBe(409)
    expect(request('POST', '/game/matches', { ...config(), gameType: 'ADVENTURE', agents: [] }).status).toBe(400)
    expect(service.handle({ method: 'GET', path: `/game/adventures/${story.id}` }).status).toBe(401)
    expect(request('GET', `/game/adventures/${story.id}`, undefined, admin).status).toBe(404)
    expect(request('GET', `/game/matches/${story.id}`).status).toBe(404)
  })
  it('只重置当前用户的冒险，不删除其他用户存档', () => {
    const mine = adventure('my-story')
    const other = adventure('other-story', admin)
    scenario('reset')
    expect(request('GET', `/game/adventures/${mine.id}`).status).toBe(404)
    expect(data<AdventureMatch>(request('GET', `/game/adventures/${other.id}`, undefined, admin)).id).toBe(other.id)
  })
  it('种子冒险存档 simulated-adventure 仅 mock-player 可读，已完成不可继续行动，重置后保留', () => {
    const seeded = data<AdventureMatch>(request('GET', '/game/adventures/simulated-adventure'))
    expect(seeded).toMatchObject({
      id: 'simulated-adventure', status: 'FINISHED', scriptId: 'HARBOR', title: '雾港来信', chapter: 2, chapterCount: 3,
      useModel: false, textModelId: null, phase: 'FINISHED', job: null, choices: [], simulated: true,
    })
    expect(seeded.latestContent).toMatchObject({ seq: 1, chapter: 2, source: 'BUILTIN' })
    const content = data<AdventureContentPage>(request('GET', '/game/adventures/simulated-adventure/content?afterSeq=-1&limit=20'))
    expect(content.items.map((item) => [item.seq, item.chapter, item.source])).toEqual([[0, 1, 'BUILTIN'], [1, 2, 'BUILTIN']])
    expect(content.hasMore).toBe(false)
    expect(data<AdventureMatch>(request('GET', '/game/adventures/simulated-adventure/updates'))).toEqual(seeded)
    for (const [suffix, body] of [['actions', { commandId: 'seed-act', expectedVersion: seeded.version, choiceId: 'observe', text: null }], ['abandon', { commandId: 'seed-abandon', expectedVersion: seeded.version }]] as const) {
      expect(request('POST', `/game/adventures/simulated-adventure/${suffix}`, body).status).toBe(409)
    }
    expect(request('GET', '/game/adventures/simulated-adventure', undefined, admin).status).toBe(404)
    const created = adventure('new-story-beside-seed')
    scenario('reset')
    expect(request('GET', `/game/adventures/${created.id}`).status).toBe(404)
    expect(data<AdventureMatch>(request('GET', '/game/adventures/simulated-adventure')).title).toBe('雾港来信')
    expect(data<AdventureMatch[]>(request('GET', '/game/matches', undefined, admin))).toEqual([])
  })
  it('保留正文游标参数，阅读和刷新不会产生模型费用', () => {
    const story = adventure('read-story')
    const before = calls().length
    const first = data<{ items: { seq: number }[]; nextSeq: number; hasMore: boolean }>(request('GET', `/game/adventures/${story.id}/content?afterSeq=-1&limit=1`))
    expect(first.items.length).toBeLessThanOrEqual(1)
    const next = data<{ items: { seq: number }[] }>(request('GET', `/game/adventures/${story.id}/content?afterSeq=${first.nextSeq}&limit=1`))
    expect(next.items.every(item => item.seq > first.nextSeq)).toBe(true)
    data(request('GET', `/game/adventures/${story.id}/updates`))
    expect(calls()).toHaveLength(before)
  })
})

describe('能力、默认模型与输入契约', () => {
  it('catalog、match具有同一规则版本；模型按开放状态过滤并隐藏端点凭证', () => {
    const catalog = data<GameCatalog[]>(request('GET', '/game/catalog'))
    expect(catalog.map((game) => game.type)).toEqual(['GOMOKU', 'DOUDIZHU', 'AEROPLANE', 'MONOPOLY', 'XIANGQI', 'GO', 'CHECKERS', 'WEREWOLF', 'ADVENTURE'])
    for (const game of catalog) {
      if (game.type === 'ADVENTURE' || !['GOMOKU', 'DOUDIZHU', 'AEROPLANE', 'MONOPOLY', 'XIANGQI'].includes(game.type)) continue
      expect(create(game.type).ruleVersion).toBe(game.ruleVersion)
    }
    expect(request('GET', '/game/catalog/UNKNOWN').status).toBe(404)
    const available = data<GameModel[]>(request('GET', '/game/models'))
    expect(available).toHaveLength(4)
    expect(new Set(available.map((model) => model.thinkingType))).toEqual(new Set(['NONE', 'REASONING_EFFORT', 'ENABLE_THINKING']))
    for (const model of available) { expect(model.credential).toBe(''); expect(model.baseUrl).toBe(''); expect(model.reasoningEfforts).toBeInstanceOf(Array) }
  })
  it('智能体CRUD、描述缺省归一化及40/500字边界', () => {
    const input = { ...seedAgents()[0], id: undefined, description: undefined }
    const agent = data<GameAgent>(request('POST', '/game/agents', input))
    expect(agent).toMatchObject({ id: 11, description: '' })
    expect(data<GameAgent[]>(request('GET', '/game/agents', undefined, admin))).toHaveLength(10)
    expect(data<GameAgent>(request('PUT', '/game/agents', { ...agent, name: '新'.repeat(40), description: '述'.repeat(500) })).name).toHaveLength(40)
    for (const patch of [{ name: '新'.repeat(41) }, { description: '述'.repeat(501) }, { avatar: '<svg>' }, { difficulty: 0 }, { textModelId: 5 }]) expect(request('PUT', '/game/agents', { ...agent, ...patch }).status).toBe(400)
    data(request('DELETE', `/game/agents/${agent.id}`))
    expect(request('PUT', '/game/agents', agent).status).toBe(404)
  })
  it('模型CRUD保留能力、掩码和版本，固定测试拒绝自定义输入', () => {
    const input = { ...seedModels()[0]!, defaultModel: false, credential: '公开模拟标记' }
    const model = data<GameModel>(request('POST', '/system/gameModel', input, admin))
    expect(model.id).toBe(6)
    expect(model.credential).toBe('******')
    expect(JSON.stringify(request('GET', '/system/gameModel', undefined, admin))).not.toContain(input.credential)
    expect(request('POST', `/system/gameModel/${model.id}/test`, { prompt: '不允许' }, admin).status).toBe(400)
    expect(request('POST', `/system/gameModel/${model.id}/test`, {}, admin).body.msg).toContain('未联网')
    const updated = data<GameModel>(request('PUT', '/system/gameModel', { ...modelPayload(model), enabled: false }, admin))
    expect(updated.version).toBe(model.version! + 1)
    expect(request('PUT', '/system/gameModel', modelPayload(model), admin).status).toBe(409)
    expect(data<GameModel[]>(request('GET', '/game/models')).some((item) => item.id === model.id)).toBe(false)
    expect(calls()[0]).toMatchObject({ simulated: true, provider: 'OPENAI', status: 'SUCCESS', estimated: false, actualRequest: true, actualModelKnown: true })
    data(request('DELETE', `/system/gameModel/${model.id}`, undefined, admin))
    expect(request('POST', `/system/gameModel/${model.id}/test`, {}, admin).status).toBe(404)
  })
  it('模型能力兼容缺省，拒绝重复等级、未声明默认、超额预算和非法协议', () => {
    const original = seedModels()[0]!
    expect(modelInput({ ...original, temperature: null, reasoningEfforts: null, defaultModel: null }, original)).toMatchObject({ temperature: 0.7, reasoningEfforts: ['minimal', 'low', 'high'], defaultModel: true })
    expect(modelInput({ ...original, reasoningEffort: undefined }).reasoningEffort).toBe('')
    for (const patch of [{ reasoningEfforts: ['low', 'low'] }, { reasoningEffort: 'medium' }, { temperature: 2.1 }, { thinkingBudget: 1 }, { maxTokens: 15 }, { contextTokens: 255 }, { timeoutSeconds: 41 }, { defaultModel: true, enabled: false }, { provider: 'TYPESAFE' }, { extra: 1 }]) expect(() => modelInput({ ...original, ...patch })).toThrow()
    expect(() => modelInput({ ...seedModels()[2], thinkingBudget: 2049 })).toThrow()
    expect(() => modelInput({ ...seedModels()[1], temperature: 1 })).toThrow()
    expect(() => modelInput({ ...seedModels()[1], thinkingType: 'ENABLE_THINKING' })).toThrow()
  })
  it('同类默认唯一、空编号只选默认；显式失效编号不切换到别的模型', () => {
    const alternative = seedModels()[2]!
    data(request('PUT', '/system/gameModel', { ...alternative, defaultModel: true }, admin))
    const available = data<GameModel[]>(request('GET', '/game/models'))
    expect(available.filter((model) => model.kind === 'TEXT' && model.defaultModel).map((model) => model.id)).toEqual([3])
    const input = { ...config('GOMOKU', 'AI'), mode: 'TEXT_ONLY', agents: [{ ...seedAgents()[2], textModelId: null, decisionModelId: null }] }
    const match = data<GameMatch>(request('POST', '/game/matches', input))
    ai(match); vi.runAllTimers()
    expect(calls()[0]!.requestedModel).toBe('simulated-thinking')
    scenario('no-default')
    const none = data<GameMatch>(request('POST', '/game/matches', { ...input, commandId: `new-${sequence++}` }))
    ai(none); vi.runAllTimers()
    expect(get(none).job?.source).toBe('LOCAL')
    expect(calls()).toHaveLength(1)
    const explicit = data<GameMatch>(request('POST', '/game/matches', { ...input, commandId: `new-${sequence++}`, agents: [{ ...input.agents[0], textModelId: 1 }] }))
    data(request('DELETE', '/system/gameModel/1', undefined, admin))
    ai(explicit); vi.runAllTimers()
    expect(get(explicit).job?.source).toBe('LOCAL')
    expect(calls()).toHaveLength(1)
  })
})

describe('设置、幂等、版本与回合边界', () => {
  it('设置返回完整对局，命令幂等，缺字段/旧版本/MOVE/在途拒绝', () => {
    let match = create('GOMOKU', 'AI')
    const input = preferences(match)
    expect(settings(match, { ...input, commandId: undefined }).status).toBe(400)
    expect(settings(match, { ...input, expectedVersion: undefined }).status).toBe(400)
    match = data<GameMatch>(settings(match, { ...input, reasoningEffort: undefined }))
    expect(match).toMatchObject({ version: 1, mode: 'TEXT_ONLY', reasoningEffort: '' })
    expect(data<GameMatch>(settings(match, input)).version).toBe(1)
    expect(settings(match, { ...input, commandId: 'stale' }).status).toBe(409)
    ai(match)
    expect(settings(match).status).toBe(409)
    scenario('near-win')
    const plane = create('AEROPLANE')
    expect(settings(plane).status).toBe(409)
  })
  it('设置可替换所有席位但不能改变人数、越权引用或使用停用模型', () => {
    let match = create('DOUDIZHU')
    for (const agents of [[], [seedAgents()[0]], [{ ...seedAgents()[0], id: 99 }, seedAgents()[1]], [{ ...seedAgents()[0], textModelId: 5 }, seedAgents()[1]]]) expect(settings(match, { ...preferences(match), agents }).status).not.toBe(200)
    const agents = seedAgents().slice(0, 2).map((agent) => ({ ...agent, name: `更新${agent.name}`, description: undefined }))
    match = data<GameMatch>(settings(match, { ...preferences(match), agents }))
    expect(match.seats.filter((seat) => !seat.human).map((seat) => seat.name)).toEqual(agents.map((agent) => agent.name))
    const before = match.seats
    match = data<GameMatch>(settings(match))
    expect(match.seats).toEqual(before)
    const records = replay(finish(match))
    expect(records.events.map((event) => [event.eventType, event.configVersion])).toEqual([['INITIAL', 0], ['SETTINGS', 1], ['SETTINGS', 2], ['ABANDON', 2]])
    expect(records.frames[1]).toEqual(records.frames[0])
  })
  it('开局/动作重复编号不重执行，新编号陈旧版本409且非法命令编号400', () => {
    const input = config()
    let match = data<GameMatch>(request('POST', '/game/matches', input))
    expect(data<GameMatch>(request('POST', '/game/matches', { ...input, firstPlayer: 'AI' })).id).toBe(match.id)
    const action = { commandId: 'once', expectedVersion: 0, action: { type: 'PLACE', row: 7, col: 7 } }
    match = data<GameMatch>(request('POST', `/game/matches/${match.id}/actions`, action))
    expect(data<GameMatch>(request('POST', `/game/matches/${match.id}/actions`, { ...action, action: { type: 'PLACE', row: 7, col: 8 } }))).toEqual(match)
    expect(request('POST', `/game/matches/${match.id}/actions`, { ...action, commandId: 'stale' }).status).toBe(409)
    for (const commandId of ['', '中文', 'has.dot', 'a'.repeat(65)]) expect(request('POST', '/game/matches', { ...config(), commandId }).status).toBe(400)
    expect(match.moves).toHaveLength(1)
  })
})

describe('主动任务、计量与清理', () => {
  it('GET纯查询，同版本任务不重复；混合链路两阶段独立计量', () => {
    const match = create('GOMOKU', 'AI')
    for (let i = 0; i < 4; i += 1) expect(data<GameMatch>(request('GET', `/game/matches/${match.id}/updates?afterSeq=0`))).toEqual(match)
    vi.advanceTimersByTime(60000)
    expect(get(match).version).toBe(0); expect(calls()).toEqual([])
    const queued = ai(match)
    for (let i = 0; i < 8; i += 1) expect(ai(match)).toEqual(queued)
    vi.advanceTimersByTime(250)
    expect(get(match).job?.phase).toBe('ANALYZING')
    expect(calls()[0]).toMatchObject({ status: 'PENDING', estimated: true, actualModelKnown: false, configVersion: 0, jobId: queued.job!.id })
    expect(calls()[0]!.actualRequest).toBeUndefined()
    vi.advanceTimersByTime(500)
    expect(get(match).job?.phase).toBe('DECIDING'); expect(calls()).toHaveLength(2)
    vi.advanceTimersByTime(750)
    expect(get(match)).toMatchObject({ version: 1, job: { phase: 'COMPLETED', source: 'HYBRID' } })
    expect(ai(match)).toEqual(get(match))
    expect(calls().map((call) => call.requestedModel)).toEqual(['simulated-text', 'simulated-decision'])
    expect(calls().every((call) => call.actualRequest === true && call.estimated === false && !!call.requestId)).toBe(true)
    vi.advanceTimersByTime(60000)
    expect(get(match).version).toBe(1)
    const detail = replay(finish(get(match))).decisions[0]!
    expect(detail.seq).toBe(1)
    expect(detail.detail.text?.summary).toContain('模拟策略摘要')
    expect(Object.values(detail.detail.decision!.probabilities!).reduce((sum, value) => sum + value, 0)).toBeCloseTo(1)
  })
  it.each<Scenario>(['normal', 'slow', 'timeout', 'invalid', 'quota', 'offline', 'estimated', 'model-alias'])('场景 %s 无网络、合法落子、计量真实语义明确', (scene) => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValue(new Error('测试禁止联网'))
    scenario(scene)
    const match = create('GOMOKU', 'AI')
    ai(match); vi.runAllTimers()
    expect(get(match).job?.phase).toBe(['timeout', 'invalid', 'quota', 'offline'].includes(scene) ? 'FALLBACK' : 'COMPLETED')
    expect(get(match).state.board!.flat().filter(Boolean)).toHaveLength(1)
    if (scene === 'quota') expect(calls()).toEqual([])
    if (scene === 'estimated') expect(calls()[0]).toMatchObject({ actualRequest: true, estimated: true, actualModelKnown: false })
    if (scene === 'model-alias') expect(calls()[0]).toMatchObject({ requestedModel: 'simulated-text', model: 'simulated-text-resolved', actualModelKnown: true })
    expect(fetch).not.toHaveBeenCalled()
  })
  it('唯一掷骰和飞机动作规则直达不消费模型额度', () => {
    const match = create('AEROPLANE', 'AI')
    ai(match); vi.runAllTimers()
    expect(get(match).job?.source).toBe('RULE_DIRECT'); expect(calls()).toEqual([])
    scenario('near-loss')
    const next = create('AEROPLANE')
    ai(next); vi.runAllTimers()
    expect(get(next).status).toBe('FINISHED'); expect(calls()).toEqual([])
  })
  it('重登录恢复任务，放弃保留已发调用计量并取消定时器；重置只清理自己', () => {
    const other = create('GOMOKU', 'AI', admin)
    const match = create('GOMOKU', 'AI')
    const job = ai(match).job!
    ai(other, admin); vi.advanceTimersByTime(250)
    player = login('mock-player')
    expect(get(match).job?.id).toBe(job.id)
    expect(finish(match).job?.phase).toBe('CANCELLED')
    expect(calls().find((call) => call.userName === 'mock-player')).toMatchObject({ actualRequest: true, estimated: true, status: 'CANCELLED' })
    scenario('reset'); vi.runAllTimers()
    expect(get(other, admin).version).toBe(1)
    // 重置后只剩种子冒险存档；新建对局被清除且不再出现在历史中。
    expect(data<{ id: string }[]>(request('GET', '/game/matches')).map((item) => item.id)).toEqual(['simulated-adventure'])
  })
})

describe('局内 AI 托管', () => {
  const host = (match: GameMatch, body: unknown, token = player) => request('POST', `/game/matches/${match.id}/autopilot`, body, token)

  it('未开启托管时人类回合不能创建任务；开启后由代打智能体执行并标记托管', () => {
    let match = create('GOMOKU', 'HUMAN')
    expect(request('POST', `/game/matches/${match.id}/ai-turns`, { expectedVersion: 0 }).status).toBe(409)
    const view = data<GameMatch>(host(match, { expectedVersion: 0, enabled: true, agentId: 2 }))
    expect(view).toMatchObject({ version: 0, autopilot: { enabled: true, id: 2, name: '纸鸢' }, job: null, moves: [] })
    expect(JSON.stringify(view)).not.toContain('textModelId')
    expect(data<GameMatch>(request('POST', `/game/matches/${match.id}/autopilot`, { expectedVersion: 0, enabled: true, agentId: 2 })).autopilot).toEqual(view.autopilot)
    expect(data<GameMatch>(request('POST', `/game/matches/${match.id}/ai-turns`, { expectedVersion: 0 })).job).toMatchObject({ phase: 'QUEUED', seat: 0, version: 0, autopilot: true })
    vi.runAllTimers()
    match = get(match)
    expect(match.version).toBe(1)
    expect(match.moves[0]).toMatchObject({ seat: 0, hosted: true, source: 'HYBRID' })
    // 代打智能体自己的文本模型，而不是对手席位的配置。
    expect(calls().map((call) => call.requestedModel)).toEqual(['simulated-text', 'simulated-decision'])
  })

  it('关闭托管取消在途任务且不落子；同回合不能重新开启，手动完成后才能再开', () => {
    let match = create('GOMOKU', 'HUMAN')
    data(host(match, { expectedVersion: 0, enabled: true }))
    data(request('POST', `/game/matches/${match.id}/ai-turns`, { expectedVersion: 0 }))
    vi.advanceTimersByTime(250)
    expect(get(match).job?.phase).toBe('ANALYZING')
    expect(data(host(match, { expectedVersion: 0, enabled: false }))).toMatchObject({ version: 0, autopilot: { enabled: false }, job: { phase: 'CANCELLED', autopilot: true } })
    vi.runAllTimers()
    expect(get(match).moves).toHaveLength(0)
    expect(calls().find((call) => call.userName === 'mock-player')).toMatchObject({ status: 'CANCELLED' })
    expect(host(match, { expectedVersion: 0, enabled: true }).status).toBe(409)
    // 同版本的重复请求只返回已取消的原任务，不再次创建或计量。
    expect(data<GameMatch>(request('POST', `/game/matches/${match.id}/ai-turns`, { expectedVersion: 0 })).job?.phase).toBe('CANCELLED')
    match = act(match, { type: 'PLACE', row: 7, col: 7 })
    expect(match.moves[0]!.hosted).toBeUndefined()
    expect(data(host(match, { expectedVersion: 1, enabled: true })).autopilot?.enabled).toBe(true)
  })

  it('在途托管任务不能更换代打智能体，同代打者重复开启保持幂等', () => {
    const match = create('GOMOKU', 'HUMAN')
    data(host(match, { expectedVersion: 0, enabled: true, agentId: 2 }))
    data(request('POST', `/game/matches/${match.id}/ai-turns`, { expectedVersion: 0 }))
    expect(host(match, { expectedVersion: 0, enabled: true, agentId: 1 }).status).toBe(409)
    expect(data(host(match, { expectedVersion: 0, enabled: true, agentId: 2 })).autopilot).toMatchObject({ enabled: true, id: 2 })
    vi.runAllTimers()
    expect(data(host(match, { expectedVersion: 1, enabled: true, agentId: 1 })).autopilot).toMatchObject({ enabled: true, id: 1 })
  })

  it('非法开关、越权代打智能体、旧版本与跨用户均拒绝', () => {
    const match = create('GOMOKU', 'HUMAN')
    const path = `/game/matches/${match.id}/autopilot`
    for (const body of [{ expectedVersion: 0 }, { expectedVersion: 0, enabled: 'true' }, { expectedVersion: 0, enabled: true, agentId: 0 }, { enabled: true }]) expect(request('POST', path, body).status).toBe(400)
    expect(request('POST', path, { expectedVersion: 0, enabled: true, agentId: 99 }).status).toBe(404)
    expect(request('POST', path, { expectedVersion: 1, enabled: true }).status).toBe(409)
    expect(get(match).autopilot).toBeNull()
  })
})

describe('额度与完整事件回放', () => {
  it.each(Object.keys(gameQuotaBounds) as (keyof typeof gameQuotaBounds)[])('%s 严格验证上下界与整数', (key) => {
    const bounds = gameQuotaBounds[key]
    for (const value of [bounds.min, bounds.max]) data(request('PUT', '/monitor/gameAi/quota', { ...seedQuota(), [key]: value }, admin))
    for (const value of [bounds.min - 1, bounds.max + 1, 1.5, null]) expect(request('PUT', '/monitor/gameAi/quota', { ...seedQuota(), [key]: value }, admin).status).toBe(400)
  })
  it('管理员不豁免、忽略伪造用量，单模型结果仍可接管混合链路', () => {
    data(request('PUT', '/monitor/gameAi/quota', { ...seedQuota(), dailyCalls: 1, dailyTokens: 1024, usedCalls: -999, usedTokens: -999 }, admin))
    const first = create('GOMOKU', 'AI', admin)
    ai(first, admin); ai(first, admin); vi.runAllTimers()
    expect(data<GameQuota>(request('GET', '/monitor/gameAi/quota', undefined, admin))).toMatchObject({ usedCalls: 1, usedTokens: 96 })
    expect(get(first, admin).job?.source).toBe('TEXT_ONLY')
    const second = create('GOMOKU', 'AI', admin)
    ai(second, admin); vi.runAllTimers()
    expect(get(second, admin).job?.phase).toBe('FALLBACK')
    const independent = create('GOMOKU', 'AI')
    ai(independent); vi.runAllTimers()
    expect(get(independent).job?.source).toBe('TEXT_ONLY')
    vi.advanceTimersByTime(86400000)
    expect(data<GameQuota>(request('GET', '/monitor/gameAi/quota', undefined, admin))).toMatchObject({ usedCalls: 0, usedTokens: 0 })
  })
  it.each(['concurrency', 'rpm'] as const)('%s 按用户生效，拒绝调用仍可规则接管', (limit) => {
    data(request('PUT', '/monitor/gameAi/quota', { ...seedQuota(), rpm: limit === 'rpm' ? 1 : 30 }, admin))
    const first = create('GOMOKU', 'AI')
    ai(first)
    if (limit === 'rpm') vi.runAllTimers()
    const second = create('GOMOKU', 'AI')
    ai(second); vi.runAllTimers()
    expect(get(second).job?.phase).toBe('FALLBACK')
    expect(get(second).job?.message).toContain(limit === 'rpm' ? '每分钟' : '并发')
  })
  it('超过100动作夹杂设置事件仍完整回放，骰子取已存事件且读取不再随机', () => {
    let match = create('AEROPLANE')
    for (let i = 0; i < 55; i += 1) {
      if (i === 5) match = data<GameMatch>(settings(match))
      match = act(match, { type: 'ROLL' })
      ai(match); vi.runAllTimers(); match = get(match)
    }
    expect(match.moves).toHaveLength(100)
    const done = finish(match)
    const record = replay(done)
    expect(record.events).toHaveLength(113)
    expect(record.frames).toHaveLength(record.events.length)
    expect(record.events.filter((event) => event.move)).toHaveLength(110)
    expect(record.events.filter((event) => event.randomEvent).every((event) => event.randomEvent!.dice === 4)).toBe(true)
    expect(record.events.map((event) => event.seq)).toEqual(Array.from({ length: 113 }, (_, seq) => seq))
    expect(record.events.at(-1)).toMatchObject({ eventType: 'ABANDON', configVersion: 1 })
    expect(replay(done)).toEqual(record)
    expect(calls()).toEqual([])
  })
  it.each<GameType>(['GOMOKU', 'DOUDIZHU', 'AEROPLANE'])('%s 近胜、近败均结算；回放隐藏其他手牌', (type) => {
    scenario('near-win')
    let match = create(type)
    expect(request('GET', `/game/matches/${match.id}/replay`).status).toBe(409)
    const action: GameAction = type === 'GOMOKU' ? { type: 'PLACE', row: 7, col: 7 } : type === 'DOUDIZHU' ? { type: 'PLAY', cards: match.state.hands![match.humanSeat]! } : { type: 'MOVE', piece: 3 }
    match = act(match, action)
    expect(match.status).toBe('FINISHED'); expect(match.result).toContain('你获胜')
    const record = replay(match)
    expect(record.events.map((event) => event.eventType)).toEqual(['INITIAL', 'ACTION'])
    expect(record.frames.at(-1)).toEqual(match.state)
    if (type === 'DOUDIZHU') expect(record.frames.every((frame) => frame.hands!.every((hand, seat) => seat === match.humanSeat || hand.length === 0))).toBe(true)
    scenario('near-loss')
    const loss = create(type)
    ai(loss); vi.runAllTimers()
    expect(get(loss).status).toBe('FINISHED'); expect(get(loss).result).toContain('落败')
  })
  it('斗地主叫分前隐藏底牌，地主确定后公开底牌且持牌不重复', () => {
    let match = create('DOUDIZHU')
    expect(match.state.hands!.map((hand) => hand.length)).toEqual([17, 0, 0])
    expect(match.state.handCounts).toEqual([17, 17, 17]); expect(match.state.bottom).toEqual([])
    match = act(match, { type: 'BID', score: 3 })
    expect(match.state.hands![0]).toHaveLength(20); expect(match.state.bottom).toHaveLength(3)
    expect(new Set(match.state.hands![0]).size).toBe(20)
  })
})

describe('单人/人机对局写入历史与统计（D6）', () => {
  const historyOf = (token = player) => data<HistoryPageData>(request('GET', '/game/history?gameType=GOMOKU&pageSize=100', undefined, token))
  const statsOf = (token = player) => data<{ solo: { played: number; wins: number; losses: number; draws: number; unfinished: number } }>(request('GET', '/game/history/stats', undefined, token))

  it('新建单人局写 PLAYING 历史，动作后更新手数，放弃后转 ABANDONED 计入 solo 未完成桶，重置清除', () => {
    const before = statsOf()
    const match = create('GOMOKU', 'HUMAN')
    const playing = historyOf().rows.find((row) => row.id === match.id)
    expect(playing).toMatchObject({
      gameType: 'GOMOKU', gameName: '五子棋', variant: '', variantLabel: '', arena: 'SOLO', source: null, status: 'PLAYING',
      outcome: null, endReason: null, mySeat: 0, seatCount: 2, opponents: [], opponentCount: 0, moveCount: 0,
      rated: null, ratingDelta: null, ratingAfter: null, unratedReason: null, replayable: false, title: null, chapter: null,
    })
    expect(playing!.durationMs).toBeGreaterThanOrEqual(0)
    expect(statsOf().solo).toEqual(before.solo)
    const moved = act(match, { type: 'PLACE', row: 7, col: 7 })
    expect(historyOf().rows.find((row) => row.id === match.id)).toMatchObject({ status: 'PLAYING', moveCount: 1, replayable: false, outcome: null })
    const done = finish(moved)
    expect(done.status).toBe('ABANDONED')
    const row = historyOf().rows.find((item) => item.id === match.id)!
    expect(row).toMatchObject({
      status: 'ABANDONED', outcome: 'UNFINISHED', endReason: 'ABANDONED', arena: 'SOLO', source: null, mySeat: 0,
      moveCount: 1, rated: false, unratedReason: 'SINGLE_HUMAN', replayable: true, ratingDelta: null, ratingAfter: null, opponents: [],
    })
    expect(statsOf().solo).toMatchObject({ played: before.solo.played, unfinished: before.solo.unfinished + 1 })
    const record = replay(done)
    expect(record.frames).toHaveLength(record.events.length)
    expect(record.events.at(-1)?.eventType).toBe('ABANDON')
    // 其他账号历史互不影响。
    expect(data<HistoryPageData>(request('GET', '/game/history?pageSize=100', undefined, admin)).rows.some((item) => item.id === match.id)).toBe(false)
    // 会话与历史一致：放弃后从会话消失。
    expect(data<SessionSummary[]>(request('GET', '/game/sessions')).some((item) => item.matchId === match.id)).toBe(false)
    scenario('reset')
    expect(historyOf().rows.some((item) => item.id === match.id)).toBe(false)
    expect(statsOf().solo).toEqual(before.solo)
  })

  it('单人局正常终局写 FINISHED + WIN/NORMAL 并计入 solo 胜场；失败终局写 LOSS/DRAW 与对应结果', () => {
    const before = statsOf()
    scenario('near-win')
    let match = data<GameMatch>(request('POST', '/game/matches', config('GOMOKU', 'HUMAN')))
    expect(historyOf().rows.find((row) => row.id === match.id)?.status).toBe('PLAYING')
    expect(data<SessionSummary[]>(request('GET', '/game/sessions')).some((item) => item.matchId === match.id)).toBe(true)
    match = act(match, { type: 'PLACE', row: 7, col: 7 })
    expect(match.status).toBe('FINISHED')
    const row = historyOf().rows.find((item) => item.id === match.id)!
    expect(row).toMatchObject({
      status: 'FINISHED', outcome: 'WIN', endReason: 'NORMAL', arena: 'SOLO', rated: false, unratedReason: 'SINGLE_HUMAN',
      replayable: true, moveCount: 1, mySeat: 0, seatCount: 2, opponents: [], ratingDelta: null, ratingAfter: null,
    })
    expect(statsOf().solo).toMatchObject({ played: before.solo.played + 1, wins: before.solo.wins + 1, unfinished: before.solo.unfinished })
    expect(data<SessionSummary[]>(request('GET', '/game/sessions')).some((item) => item.matchId === match.id)).toBe(false)
    // 近败场景：AI 直接完成制胜着，历史记 LOSS/NORMAL。
    scenario('near-loss')
    const loss = create('GOMOKU', 'AI')
    ai(loss); vi.runAllTimers()
    expect(get(loss).status).toBe('FINISHED')
    expect(historyOf().rows.find((item) => item.id === loss.id)).toMatchObject({
      status: 'FINISHED', outcome: 'LOSS', endReason: 'NORMAL', rated: false, unratedReason: 'SINGLE_HUMAN', replayable: true,
    })
    // 斗地主三席单人局同样写 SOLO 历史与统计。
    scenario('near-win')
    const doudizhu = data<GameMatch>(request('POST', '/game/matches', config('DOUDIZHU', 'HUMAN')))
    const moved = act(doudizhu, { type: 'PLAY', cards: doudizhu.state.hands![doudizhu.humanSeat]! })
    expect(moved.status).toBe('FINISHED')
    const doudizhuRow = data<HistoryPageData>(request('GET', '/game/history?gameType=DOUDIZHU&pageSize=100')).rows.find((item) => item.id === doudizhu.id)
    expect(doudizhuRow).toMatchObject({ arena: 'SOLO', status: 'FINISHED', outcome: 'WIN', endReason: 'NORMAL', rated: false, unratedReason: 'SINGLE_HUMAN', seatCount: 3, moveCount: 1 })
  })

  it('单人真人席位显示资料昵称而非登录账号，头像为 null，AI 席位保留智能体头像', () => {
    const match = create('GOMOKU', 'HUMAN')
    expect(match.seats[0]).toMatchObject({ seat: 0, human: true, name: '模拟玩家（simulated）', avatar: null, personality: '玩家' })
    expect(match.seats[1]).toMatchObject({ seat: 1, human: false, name: '苔原', avatar: 'orbit' })
    expect(JSON.stringify(match.seats)).not.toContain('mock-player')
    const adminMatch = create('GOMOKU', 'HUMAN', admin)
    expect(adminMatch.seats[0]).toMatchObject({ human: true, name: '模拟管理员（simulated）', avatar: null })
    expect(match.seats.every((seat) => seat.avatar !== 'orbit' || !seat.human)).toBe(true)
  })

  it('GO/CHECKERS 允许单人创建并透传变体，非法变体仍 400', () => {
    const go = data<GameMatch>(request('POST', '/game/matches', { ...config('GO', 'HUMAN'), variant: '13' }))
    expect(go).toMatchObject({ gameType: 'GO', ruleVersion: 'go-qiluo-v1', status: 'PLAYING' })
    expect(go.state.type).toBe('GO')
    const checkers = data<GameMatch>(request('POST', '/game/matches', { ...config('CHECKERS', 'HUMAN'), variant: 'INTL' }))
    expect(checkers).toMatchObject({ gameType: 'CHECKERS', ruleVersion: 'checkers-qiluo-v1', status: 'PLAYING' })
    expect(checkers.state.type).toBe('CHECKERS')
    expect(request('POST', '/game/matches', { ...config('GOMOKU'), variant: 'bad.variant' }).status).toBe(400)
    expect(request('POST', '/game/matches', { ...config('GOMOKU'), variant: 19 }).status).toBe(400)
  })
})
