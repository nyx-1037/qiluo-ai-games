// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, reactive } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { NRadioGroup, NSelect } from 'naive-ui'
import { createPinia, setActivePinia } from 'pinia'
import HistoryPage from '../history/index.vue'
import { eventNames } from '../support'
import type { GameCatalog } from '@/types/game'
import type { HistoryPage as HistoryPageData, HistoryRow, HistoryStats, StatsBucket } from '@/types/lobby'

const api = vi.hoisted(() => ({ listCatalog: vi.fn(), getHistory: vi.fn(), getHistoryStats: vi.fn(), getReplay: vi.fn(), abandonMatch: vi.fn() }))
vi.mock('@/api/game', async (original) => ({ ...await original<object>(), ...api }))
vi.mock('@/api/lobby', async (original) => ({ ...await original<object>(), getHistory: api.getHistory, getHistoryStats: api.getHistoryStats }))
vi.mock('@/stores/user', () => {
  const state = reactive({ token: 'test-token' })
  return { useUserStore: () => state }
})

const response = <T,>(data: T) => ({ code: 200, msg: '成功', data })
const catalog = (): GameCatalog[] => [
  { type: 'GOMOKU', ruleVersion: 'v1', name: '五子棋', subtitle: '', description: '', players: '2', duration: '10', rules: [], minAi: 1, maxAi: 1 },
  { type: 'ADVENTURE', ruleVersion: 'v1', name: '文字冒险', subtitle: '', description: '', players: '单人', duration: '30', rules: [], minAi: 0, maxAi: 0 },
]
const row = (extra: Partial<HistoryRow> = {}): HistoryRow => ({
  id: 'match-1', gameType: 'GOMOKU', gameName: '五子棋', variant: '', variantLabel: '', arena: 'MULTI', source: 'ROOM',
  status: 'FINISHED', outcome: 'WIN', endReason: 'OPPONENT_LEFT', mySeat: 0, seatCount: 2, opponents: ['小七'],
  opponentCount: 1, moveCount: 42, durationMs: 18 * 60000, rated: true, ratingDelta: 18, ratingAfter: 1222,
  unratedReason: null, replayable: true, title: null, chapter: null,
  createdAt: '2026-12-13T09:00:00', updatedAt: '2026-12-13T09:18:00', ...extra,
})
const adventureRow = (extra: Partial<HistoryRow> = {}): HistoryRow => row({
  id: 'adventure-1', gameType: 'ADVENTURE', gameName: '文字冒险', arena: 'SOLO', source: null, outcome: null,
  status: 'FINISHED', endReason: null, mySeat: null, seatCount: null, opponents: [], opponentCount: 0,
  moveCount: null, durationMs: 5 * 60000, rated: null, ratingDelta: null, ratingAfter: null, replayable: true,
  title: '雾港来信', chapter: 2, ...extra,
})
const bucket = (extra: Partial<StatsBucket> = {}): StatsBucket => ({ played: 10, wins: 6, losses: 3, draws: 1, unfinished: 4, winRate: 0.65, ...extra })
const stats = (): HistoryStats => ({
  total: bucket(), solo: bucket({ played: 6, wins: 4 }), multi: bucket({ played: 4, wins: 2 }),
  games: [{ gameType: 'GOMOKU', gameName: '五子棋', solo: bucket({ played: 6 }), multi: bucket({ played: 4 }) }],
})
const page = (rows: HistoryRow[], total = rows.length): HistoryPageData => ({ total, page: 1, pageSize: 20, rows })

const wrappers: VueWrapper[] = []
beforeEach(() => {
  setActivePinia(createPinia())
  vi.clearAllMocks()
  api.listCatalog.mockResolvedValue(response(catalog()))
  api.getHistory.mockResolvedValue(response(page([row()])))
  api.getHistoryStats.mockResolvedValue(response(stats()))
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.replaceChildren()
})

async function screen(path = '/game/history') {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/game/history', component: HistoryPage },
      { path: '/game/play/:id', component: defineComponent(() => () => h('div', '对局')) },
      { path: '/game/adventure/play/:id', component: defineComponent(() => () => h('div', '冒险')) },
      { path: '/game/plaza', component: defineComponent(() => () => h('div', '广场')) },
      { path: '/game/lobby', component: defineComponent(() => () => h('div', '大厅')) },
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

describe('对局记录：筛选映射', () => {
  it('“结果”下拉 6 项：进行中走 status，胜走 outcome', async () => {
    const { wrapper } = await screen()
    const selects = wrapper.findAllComponents(NSelect)
    expect(selects).toHaveLength(2)
    selects[1]!.vm.$emit('update:value', 'PLAYING')
    await flushPromises()
    expect(api.getHistory).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'PLAYING', outcome: undefined }))
    selects[1]!.vm.$emit('update:value', 'LOSS')
    await flushPromises()
    expect(api.getHistory).toHaveBeenLastCalledWith(expect.objectContaining({ outcome: 'LOSS', status: undefined }))
  })

  it('游戏、模式与关键词随查询下发，并写入地址栏', async () => {
    const { wrapper, router } = await screen()
    const selects = wrapper.findAllComponents(NSelect)
    selects[0]!.vm.$emit('update:value', 'GOMOKU')
    await flushPromises()
    expect(api.getHistory).toHaveBeenLastCalledWith(expect.objectContaining({ gameType: 'GOMOKU' }))
    const arena = wrapper.findAllComponents(NRadioGroup).find((group) => group.attributes('aria-label') === '按模式筛选')
    arena!.vm.$emit('update:value', 'MULTI')
    await flushPromises()
    expect(api.getHistory).toHaveBeenLastCalledWith(expect.objectContaining({ arena: 'MULTI' }))
    expect(router.currentRoute.value.query).toMatchObject({ game: 'GOMOKU', arena: 'MULTI' })
  })
})

describe('对局记录：行内容与统计', () => {
  it('行同时给出主结果与原因、对手、席位、手数、时长与积分变化', async () => {
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('五子棋')
    expect(text).toContain('✓')
    expect(text).toContain('胜 · 对手离场')
    expect(text).toContain('对 小七')
    expect(text).toContain('第 1 席 / 共 2 席 · 42 手')
    expect(text).toContain('18 分钟')
    expect(text).toContain('天梯计分 +18（1222）')
    expect(text).toContain('只保留最近 90 天的对局记录，战绩统计不受影响。')
  })

  it('冒险行只显示章节与阅读存档，不套用棋子字段', async () => {
    api.getHistory.mockResolvedValue(response(page([adventureRow()])))
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('雾港来信')
    expect(text).toContain('第 2 章')
    expect(text).toContain('阅读存档')
    expect(text).not.toContain('第 1 席')
  })

  it('战绩条随统计口径切换到联机数字', async () => {
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('范围：全部游戏')
    const group = wrapper.findAllComponents(NRadioGroup).find((item) => item.attributes('aria-label') === '统计口径')
    group!.vm.$emit('update:value', 'multi')
    await flushPromises()
    expect(wrapper.text()).toContain('未完成 4')
  })
})

describe('对局记录：两种空态', () => {
  it('从未有对局时给出广场与大厅入口', async () => {
    api.getHistory.mockResolvedValue(response(page([], 0)))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('你还没有对局记录。去广场开一局，或到大厅找人对战。')
    expect(wrapper.text()).toContain('去游戏广场')
    expect(wrapper.text()).toContain('去联机大厅')
  })

  it('筛选无结果时提供清除筛选，并恢复无筛选请求', async () => {
    api.getHistory.mockResolvedValue(response(page([], 0)))
    const { wrapper } = await screen('/game/history?result=WIN')
    expect(wrapper.text()).toContain('没有符合筛选条件的对局。')
    const clear = wrapper.findAll('button').find((button) => button.text() === '清除筛选')
    expect(clear).toBeTruthy()
    await clear!.trigger('click')
    await flushPromises()
    expect(api.getHistory).toHaveBeenLastCalledWith(expect.objectContaining({ outcome: undefined, status: undefined }))
  })
})

describe('第 1 轮修正：冒险标签、中途离场与错误态去向', () => {
  it('冒险行不再显示“人机/联机”标签，只保留游戏与章节', async () => {
    api.getHistory.mockResolvedValue(response(page([adventureRow()])))
    const { wrapper } = await screen()
    const tags = wrapper.find('.ql-history-row').findAll('.n-tag').map((tag) => tag.text())
    expect(tags).not.toContain('人机')
    expect(tags).not.toContain('联机')
    expect(wrapper.text()).toContain('第 2 章')
  })

  it('leftEarly 为 true 时在行内显示“中途离场”', async () => {
    api.getHistory.mockResolvedValue(response(page([row({ leftEarly: true })])))
    const { wrapper } = await screen()
    expect(wrapper.find('.ql-history-row').text()).toContain('中途离场')
  })

  it('leftEarly 缺省（接口未返回）时不显示“中途离场”', async () => {
    const { wrapper } = await screen()
    expect(wrapper.find('.ql-history-row').text()).not.toContain('中途离场')
  })

  it('列表错误态提供返回游戏广场与联机大厅的去向按钮', async () => {
    api.getHistory.mockRejectedValue(Object.assign(new Error('没有权限'), { response: { status: 403 } }))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('没有执行此操作的权限')
    expect(wrapper.findAll('a').some((link) => link.text() === '返回游戏广场')).toBe(true)
    expect(wrapper.findAll('a').some((link) => link.text() === '去联机大厅')).toBe(true)
  })
})


describe('回放事件名', () => {
  it('FINISH 显示为“对局结束”，不再把终局帧说成配置变更', () => {
    expect(eventNames.FINISH).toBe('对局结束')
    expect(eventNames.SETTINGS).toBe('配置变更')
  })
})
