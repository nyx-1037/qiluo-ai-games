// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, reactive } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import LobbyPage from '../lobby/index.vue'
import { BUILTIN_AI_AGENT, lobbyChannelOf, lobbyErrorText } from '@/composables/useLobby'
import { leaderboardTabs } from '@/composables/useLeaderboard'
import { formatDuration, formatSeconds, noteLeftMatchedRoom, rememberMatchedRoom, roomCodeLabel, signedNumber } from '../support'
import type { GameCatalog } from '@/types/game'
import type { LobbyMe, QueueView, RoomPage, RoomSummary, RoomView } from '@/types/lobby'

const messages = vi.hoisted(() => ({ error: vi.fn(), info: vi.fn(), success: vi.fn(), warning: vi.fn() }))

const api = vi.hoisted(() => ({
  listCatalog: vi.fn(), listRooms: vi.fn(), getLobbyMe: vi.fn(), createRoom: vi.fn(), joinRoom: vi.fn(),
  leaveRoom: vi.fn(), enqueueMatch: vi.fn(), pollMatchmaking: vi.fn(), cancelMatchmaking: vi.fn(),
  listAgents: vi.fn(),
}))
vi.mock('@/api/game', async (original) => ({ ...await original<object>(), listCatalog: api.listCatalog, listAgents: api.listAgents }))
vi.mock('@/api/lobby', async (original) => ({ ...await original<object>(), ...api }))
vi.mock('@/stores/user', () => {
  const state = reactive({ token: 'test-token' })
  return { useUserStore: () => state }
})

const response = <T,>(data: T) => ({ code: 200, msg: '成功', data })
const multiplayer = (extra: Partial<NonNullable<GameCatalog['multiplayer']>> = {}) => ({
  available: true, reason: '', players: [2], variants: [] as string[], defaultVariant: '',
  variantPlayers: {} as Record<string, number>, turnSeconds: null, rated: true, ranked: true, ...extra,
})
const game = (type: GameCatalog['type'], name: string, extra: Partial<GameCatalog> = {}): GameCatalog => ({
  type, ruleVersion: 'test-v1', name, subtitle: '', description: '', players: '1–4 人', duration: '10 分钟',
  rules: ['规则一'], minAi: 1, maxAi: 1, variants: [], multiplayer: multiplayer(), ...extra,
})
/** 目录顺序即频道顺序；狼人杀开放与否完全由元数据决定，前端不写死原因。 */
const catalog = (): GameCatalog[] => [
  game('GOMOKU', '五子棋'),
  game('WEREWOLF', '狼人杀', { multiplayer: multiplayer({ available: false, reason: '联机修复中', players: [6, 8], variants: ['6'], defaultVariant: '6', variantPlayers: { '6': 6 } }) }),
  game('GO', '围棋', { variants: [{ value: '9', label: '9 路', description: '' }, { value: '13', label: '13 路', description: '' }], multiplayer: multiplayer({ players: [2], variants: ['9', '13'], defaultVariant: '9' }) }),
  game('ADVENTURE', '文字冒险', { multiplayer: multiplayer({ available: false, players: [], ranked: false, rated: false }) }),
]
const emptyRooms = (): RoomPage => ({ total: 0, page: 1, pageSize: 20, rows: [] })
const emptyMe = (): LobbyMe => ({ room: null, queue: null, liveMatch: null, lastRoom: null })
const queueView = (extra: Partial<QueueView> = {}): QueueView => ({
  status: 'QUEUED', gameType: 'GOMOKU', gameName: '五子棋', variant: '', variantLabel: '', players: 2,
  waitedMs: 5000, poolSize: 1, hidden: false, enqueuedAt: '2026-12-13T09:00:00', ...extra,
})
const roomView = (extra: Partial<RoomView> = {}): RoomView => ({
  id: 'room-1', code: '012345', gameType: 'GOMOKU', gameName: '五子棋', variant: '', variantLabel: '',
  players: 2, visibility: 'PUBLIC', status: 'WAITING', aiFill: false, amHost: true, amMember: true, mySeat: 1,
  myReady: true, canStart: false, startBlockedCode: null, startBlockedNames: [], autoStartAt: null,
  autoStartSeconds: null, matchId: null, members: [null, null], seatsFilled: 1, seatsEmpty: 1,
  createdAt: '2026-12-13T09:00:00', updatedAt: '2026-12-13T09:00:00', ...extra,
})
const roomSummary = (extra: Partial<RoomSummary> = {}): RoomSummary => ({
  id: 'room-9', code: '654321', gameType: 'GOMOKU', gameName: '五子棋', variant: '', variantLabel: '',
  players: 2, joined: 1, status: 'WAITING', aiFill: false, hostName: '房主甲', hostAvatar: null,
  joinable: true, joinBlockedCode: null, createdAt: '2026-12-13T09:00:00', ...extra,
})

const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.clearAllMocks()
  vi.stubGlobal('$message', messages)
  api.listCatalog.mockResolvedValue(response(catalog()))
  api.listRooms.mockResolvedValue(response(emptyRooms()))
  api.getLobbyMe.mockResolvedValue(response(emptyMe()))
  // 恢复排队面板后匹配心跳会立即跑一次：默认保持 QUEUED，避免测试走进“离开太久”分支。
  api.pollMatchmaking.mockResolvedValue(response(queueView()))
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  vi.unstubAllGlobals()
  document.body.replaceChildren()
})

async function screen(path = '/game/lobby') {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/game/lobby', component: LobbyPage },
      { path: '/game/room/:id', component: defineComponent(() => () => h('div', '房间')) },
      { path: '/game/play/:id', component: defineComponent(() => () => h('div', '对局')) },
      { path: '/:pathMatch(.*)*', component: defineComponent(() => () => h('div', '其他')) },
    ],
  })
  await router.push(path)
  await router.isReady()
  const wrapper = mount(defineComponent(() => () => h(RouterView)), { global: { plugins: [router] }, attachTo: document.body })
  wrappers.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

/** Naive UI 的弹窗会传送到 body，不能通过组件 wrapper 查找按钮。 */
function clickModalButton(text: string) {
  const matches = [...document.querySelectorAll('button')].filter((item) => item.textContent?.includes(text))
  const button = matches.at(-1)
  expect(button).toBeTruthy()
  ;(button as HTMLButtonElement).click()
}
const enabledButton = (wrapper: VueWrapper, text: string) => wrapper.findAll('button').find((button) => button.text() === text && button.attributes('disabled') === undefined)

describe('联机大厅：目录元数据驱动的频道与选项', () => {
  it('频道来自 multiplayer 元数据：未开放者置灰并给出目录原因，文字冒险不出现', async () => {
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('五子棋')
    expect(text).toContain('围棋')
    expect(text).toContain('狼人杀')
    expect(text).toContain('联机修复中')
    expect(wrapper.findAll('button.ql-channel').map((button) => button.text()).join('')).not.toContain('文字冒险')
    const disabled = wrapper.findAll('button.ql-channel').filter((button) => button.attributes('disabled') !== undefined)
    expect(disabled.map((button) => button.text())).toEqual([expect.stringContaining('狼人杀')])
  })

  it('追加一个带 multiplayer 元数据的新游戏后，频道与排行榜页签自动出现；无元数据则不出现', () => {
    const games = [...catalog(), game('CHECKERS', '跳棋')]
    expect(lobbyChannelOf(games.at(-1)!)?.type).toBe('CHECKERS')
    expect(leaderboardTabs(games).map((tab) => tab.name)).toContain('跳棋')
    const unlisted = { ...games[0]!, type: 'XIANGQI' as const, name: '无元数据游戏', multiplayer: undefined }
    expect(lobbyChannelOf(unlisted)).toBeNull()
    expect(leaderboardTabs([unlisted])).toEqual([])
  })

  it('频道派生：变体标签取自目录，人数与计分照抄元数据', () => {
    const channel = lobbyChannelOf(catalog()[2]!)
    expect(channel).toMatchObject({ type: 'GO', name: '围棋', available: true, players: [2], defaultVariant: '9', rated: true, ranked: true })
    expect(channel?.variants).toEqual([{ value: '9', label: '9 路' }, { value: '13', label: '13 路' }])
    const blocked = lobbyChannelOf(catalog()[1]!)
    expect(blocked).toMatchObject({ available: false, reason: '联机修复中', players: [6, 8], variantPlayers: { '6': 6 } })
  })

  it('建房弹窗默认取最大合法人数并写明计分', async () => {
    const { wrapper } = await screen()
    const create = wrapper.findAll('button').find((button) => button.text() === '创建房间')
    expect(create).toBeTruthy()
    await create!.trigger('click')
    await flushPromises()
    expect(document.body.textContent).toContain('开局阵容最多 2 人 · 天梯计分')
    expect(document.body.textContent).toContain('允许 AI 补位')
  })

  it('未开放的游戏不能被选入频道：即使地址栏指定也回落到全部', async () => {
    const { wrapper, router } = await screen('/game/lobby?game=WEREWOLF')
    expect(wrapper.find('button.ql-channel.selected').text()).toBe('全部')
    expect(router.currentRoute.value.query.game).toBeUndefined()
  })
})

describe('大厅与房间文案工具', () => {
  it('加入失败按状态给原因，服务端 400/409 的中文原因优先', () => {
    expect(lobbyErrorText({ response: { status: 404 } })).toContain('没有找到这个房间')
    expect(lobbyErrorText(Object.assign(new Error('你已在房间 482916 中'), { response: { status: 409 } }))).toBe('你已在房间 482916 中')
    expect(lobbyErrorText({ response: { status: 429 } })).toContain('尝试次数太多')
  })

  it('房间号 3+3 展示保留前导 0；倒计时与时长按服务端数值排版', () => {
    expect(roomCodeLabel('012345')).toBe('012 345')
    expect(roomCodeLabel('48291')).toBe('48291')
    expect(formatSeconds(65)).toBe('1:05')
    expect(formatSeconds(-1)).toBe('0:00')
    expect(formatDuration(18 * 60000)).toBe('18 分钟')
    expect(formatDuration(65 * 60000)).toBe('1 小时 5 分钟')
    expect(signedNumber(-16)).toBe('−16')
  })

  it('没有个人智能体时使用内置人设：无模型、稳健、难度 3', () => {
    expect(BUILTIN_AI_AGENT).toMatchObject({ name: 'AI 搭档', avatar: 'orbit', personality: '稳健', difficulty: 3, textModelId: null, decisionModelId: null })
  })
})

describe('第 1 轮修正：取消匹配、失败反馈与重新入队', () => {
  it('取消匹配成功给页面级提示与 [重新匹配]，并说明页头按钮为何禁用', async () => {
    api.getLobbyMe.mockResolvedValue(response({ ...emptyMe(), queue: queueView() }))
    api.cancelMatchmaking.mockResolvedValue(response({ status: 'CANCELLED' }))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('匹配中，请先取消匹配，再创建或加入房间。')
    expect(wrapper.text()).toContain('含你；后台中的人暂不参与配对')
    const cancel = wrapper.findAll('button').find((button) => button.text() === '取消匹配')
    expect(cancel).toBeTruthy()
    await cancel!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('已取消匹配。')
    const again = wrapper.findAll('button').find((button) => button.text() === '重新匹配')
    expect(again).toBeTruthy()
    await again!.trigger('click')
    await flushPromises()
    expect(document.body.textContent).toContain('目标人数')
  })

  it('取消时已配对成功：先提示原因再进入房间', async () => {
    api.getLobbyMe.mockResolvedValue(response({ ...emptyMe(), queue: queueView() }))
    api.cancelMatchmaking.mockResolvedValue(response({ status: 'MATCHED', room: roomView() }))
    const { router } = await screen()
    const cancel = [...document.querySelectorAll('button')].find((button) => button.textContent?.trim() === '取消匹配')
    expect(cancel).toBeTruthy()
    cancel!.click()
    await flushPromises()
    expect(messages.info).toHaveBeenCalledWith(expect.stringContaining('取消前已配对成功'))
    expect(messages.error).not.toHaveBeenCalled()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/game/room/room-1')
  })

  it('创建房间前取消失败：保留匹配面板、页面级报错，重试成功后才打开建房', async () => {
    api.getLobbyMe.mockResolvedValue(response({ ...emptyMe(), queue: queueView({ waitedMs: 61000 }) }))
    api.pollMatchmaking.mockResolvedValue(response(queueView({ waitedMs: 61000 })))
    api.cancelMatchmaking.mockRejectedValue(Object.assign(new Error('取消失败，请稍后再试'), { response: { status: 409 } }))
    const { wrapper } = await screen()
    const create = enabledButton(wrapper, '创建房间')
    expect(create).toBeTruthy()
    await create!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('取消失败，请稍后再试')
    expect(wrapper.text()).toContain('重试取消')
    expect(messages.error).toHaveBeenCalledWith('取消失败，请稍后再试')
    expect(document.body.textContent).not.toContain('允许 AI 补位')

    api.cancelMatchmaking.mockResolvedValue(response({ status: 'CANCELLED' }))
    const retry = wrapper.findAll('button').find((button) => button.text() === '重试取消')
    await retry!.trigger('click')
    await flushPromises()
    expect(document.body.textContent).toContain('允许 AI 补位')
  })

  it('开一局人机失败时页面级报错，不只写进建房弹窗', async () => {
    api.getLobbyMe.mockResolvedValue(response({ ...emptyMe(), queue: queueView({ waitedMs: 61000 }) }))
    api.pollMatchmaking.mockResolvedValue(response(queueView({ waitedMs: 61000 })))
    api.cancelMatchmaking.mockResolvedValue(response({ status: 'CANCELLED' }))
    api.listAgents.mockRejectedValue(new Error('智能体暂时不可用'))
    const { wrapper } = await screen()
    const quick = wrapper.findAll('button').find((button) => button.text() === '开一局人机')
    expect(quick).toBeTruthy()
    await quick!.trigger('click')
    await flushPromises()
    expect(messages.error).toHaveBeenCalledWith('智能体暂时不可用')
  })

  it('退出匹配房后大厅显示横幅，[重新入队] 复用原队列参数', async () => {
    rememberMatchedRoom('room-1', { gameType: 'GOMOKU', variant: '', players: 2 })
    noteLeftMatchedRoom('room-1')
    api.enqueueMatch.mockResolvedValue(response({ status: 'QUEUED', queue: queueView({ waitedMs: 0 }), room: null }))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('你已退出匹配房间。')
    const requeue = wrapper.findAll('button').find((button) => button.text() === '重新入队')
    expect(requeue).toBeTruthy()
    await requeue!.trigger('click')
    await flushPromises()
    expect(api.enqueueMatch).toHaveBeenCalledWith(expect.objectContaining({ gameType: 'GOMOKU', players: 2 }))
    expect(wrapper.text()).toContain('匹配中 · 五子棋')
  })
})

describe('第 1 轮修正：深链、请求拆分与错误态去向', () => {
  it('?game= 深链在目录加载后仍保留，切换频道会回写地址栏', async () => {
    const { wrapper, router } = await screen('/game/lobby?game=GO')
    expect(wrapper.find('button.ql-channel.selected').text()).toContain('围棋')
    expect(router.currentRoute.value.query.game).toBe('GO')
    const gomoku = wrapper.findAll('button.ql-channel').find((button) => button.text().includes('五子棋'))
    await gomoku!.trigger('click')
    await flushPromises()
    expect(wrapper.find('button.ql-channel.selected').text()).toContain('五子棋')
    expect(router.currentRoute.value.query.game).toBe('GOMOKU')
  })

  it('?create=1 在目录加载后按频道直接打开建房弹窗', async () => {
    const { router } = await screen('/game/lobby?game=GO&create=1')
    await flushPromises()
    expect(document.body.textContent).toContain('开局阵容最多 2 人 · 天梯计分')
    expect(router.currentRoute.value.query.create).toBeUndefined()
    expect(router.currentRoute.value.query.game).toBe('GO')
  })

  it('/lobby/me 失败只影响我的上下文，房间列表继续展示并可原位重试', async () => {
    api.listRooms.mockResolvedValue(response({ total: 1, page: 1, pageSize: 20, rows: [roomSummary()] }))
    api.getLobbyMe.mockRejectedValue(Object.assign(new Error('没有权限'), { response: { status: 403 } }))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('房主甲')
    expect(wrapper.text()).toContain('联机状态暂时无法读取')
    api.getLobbyMe.mockResolvedValue(response(emptyMe()))
    const retry = wrapper.findAll('button').find((button) => button.text() === '重试')
    await retry!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).not.toContain('联机状态暂时无法读取')
  })

  it('房间列表失败不影响我的上下文，并给出去向按钮', async () => {
    api.listRooms.mockRejectedValue(Object.assign(new Error('没有权限'), { response: { status: 403 } }))
    api.getLobbyMe.mockResolvedValue(response({ ...emptyMe(), room: roomView() }))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('你正在房间')
    expect(wrapper.text()).toContain('没有执行此操作的权限')
    expect(wrapper.findAll('a').some((link) => link.text() === '返回游戏广场')).toBe(true)
  })

  it('状态条 [离开房间] 使用二次确认，说明解散/转移后果且默认留下', async () => {
    api.getLobbyMe.mockResolvedValue(response({ ...emptyMe(), room: roomView({ seatsFilled: 1 }) }))
    const { wrapper } = await screen()
    const leave = wrapper.findAll('button').find((button) => button.text() === '离开房间')
    await leave!.trigger('click')
    await flushPromises()
    expect(document.body.textContent).toContain('离开房间？')
    expect(document.body.textContent).toContain('离开后房间将解散')
    expect(document.body.textContent).toContain('留下')
    clickModalButton('留下')
    await flushPromises()
    expect(api.leaveRoom).not.toHaveBeenCalled()
  })

  it('状态条离开失败在页面级可见，并保留房间状态', async () => {
    api.getLobbyMe.mockResolvedValue(response({ ...emptyMe(), room: roomView({ seatsFilled: 1 }) }))
    api.leaveRoom.mockRejectedValue(Object.assign(new Error('离开房间未完成，请重试'), { response: { status: 500 } }))
    const { wrapper } = await screen()
    const leave = wrapper.findAll('button').find((button) => button.text() === '离开房间')
    await leave!.trigger('click')
    await flushPromises()
    clickModalButton('离开房间')
    await flushPromises()
    expect(messages.error).toHaveBeenCalledWith(expect.stringContaining('离开房间未完成'))
    expect(wrapper.text()).toContain('你正在房间')
    expect(document.body.textContent).toContain('离开房间未完成，请重试')
  })
})
