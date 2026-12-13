// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, reactive } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { NRadioGroup } from 'naive-ui'
import LeaderboardPage from '../leaderboard/index.vue'
import type { Board, Leaderboard, RankMe, RankRow } from '@/types/lobby'
import type { GameCatalog } from '@/types/game'

const api = vi.hoisted(() => ({ listCatalog: vi.fn(), getLeaderboard: vi.fn() }))
vi.mock('@/api/game', async (original) => ({ ...await original<object>(), listCatalog: api.listCatalog }))
vi.mock('@/api/lobby', async (original) => ({ ...await original<object>(), getLeaderboard: api.getLeaderboard }))
vi.mock('@/stores/user', () => {
  const state = reactive({ token: 'test-token' })
  return { useUserStore: () => state }
})

const response = <T,>(data: T) => ({ code: 200, msg: '成功', data })
const multiplayer = (extra: Partial<NonNullable<GameCatalog['multiplayer']>> = {}) => ({
  available: true, reason: '', players: [2], variants: [], defaultVariant: '',
  variantPlayers: {}, turnSeconds: null, rated: true, ranked: true, ...extra,
})
const catalog = (): GameCatalog[] => [
  { type: 'GOMOKU', ruleVersion: 'v1', name: '五子棋', subtitle: '', description: '', players: '2', duration: '10', rules: [], minAi: 1, maxAi: 1, multiplayer: multiplayer() },
  { type: 'WEREWOLF', ruleVersion: 'v1', name: '狼人杀', subtitle: '', description: '', players: '6–8', duration: '20', rules: [], minAi: 1, maxAi: 1, multiplayer: multiplayer({ available: false, reason: '联机修复中', players: [6, 8] }) },
  { type: 'ADVENTURE', ruleVersion: 'v1', name: '文字冒险', subtitle: '', description: '', players: '单人', duration: '30', rules: [], minAi: 0, maxAi: 0, multiplayer: multiplayer({ available: false, players: [], ranked: false, rated: false, reason: '私人故事' }) },
]
const row = (rank: number, name: string, extra: Partial<RankRow> = {}): RankRow => ({
  rank, name, avatar: null, me: false, rating: 1200 + rank, played: 10, wins: 6, losses: 3, draws: 1, winRate: 0.65, aiWins: null, ...extra,
})
const me = (extra: Partial<RankMe> = {}): RankMe => ({
  rank: null, name: '我的昵称', avatar: null, me: true, rating: 1236, played: 3, wins: 2, losses: 1, draws: 0,
  winRate: 0.6667, aiWins: null, ratedGames: 3, minRatedGames: 5, remaining: 2, provisional: true, ...extra,
})
const board = (extra: Partial<Leaderboard> = {}): Leaderboard => ({
  gameType: 'GOMOKU', board: 'RATED', total: 86, page: 1, pageSize: 20, minRatedGames: 5,
  rows: [row(1, '榜首'), row(2, '次席')], me: me(), ...extra,
})

const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.clearAllMocks()
  api.listCatalog.mockResolvedValue(response(catalog()))
  api.getLeaderboard.mockImplementation(async (query: { board?: Board }) => response(board({ board: query.board ?? 'RATED', rows: query.board === 'AI' ? [] : board().rows, me: me(query.board === 'AI' ? { rank: null, provisional: false } : {}) })))
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.replaceChildren()
})

async function screen(path = '/game/leaderboard') {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/game/leaderboard', component: LeaderboardPage },
      { path: '/game/lobby', component: defineComponent(() => () => h('div', '大厅')) },
      { path: '/game/detail/:gameType', component: defineComponent(() => () => h('div', '开局')) },
      { path: '/game/plaza', component: defineComponent(() => () => h('div', '广场')) },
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

describe('排行榜页签与口径', () => {
  it('页签来自目录 ranked=true（含未开放多人），文字冒险不出页签只在页脚说明', async () => {
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('五子棋')
    expect(text).toContain('狼人杀')
    expect(text).not.toContain('第 null 名')
    expect(wrapper.findAll('.n-tabs-tab').map((tab) => tab.text())).toEqual(['五子棋', '狼人杀'])
    expect(text).toContain('文字冒险不设排行榜。私人故事')
  })

  it('定级中显示 a/5 与剩余场次，不渲染名次', async () => {
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('定级中 · 已完成 3/5 场 · 当前积分 1236')
    expect(text).toContain('再完成 2 场计分联机对局即可进入公开榜')
    expect(wrapper.findAll('button').some((button) => button.text() === '跳到我的名次')).toBe(false)
  })

  it('已上榜时显示名次与总人数', async () => {
    api.getLeaderboard.mockResolvedValue(response(board({ me: me({ rank: 12, provisional: false, rating: 1246 }) })))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('第 12 名 · 共 86 人')
    const jump = wrapper.findAll('button').find((button) => button.text() === '跳到我的名次')
    expect(jump).toBeTruthy()
  })

  it('切换口径请求 board=AI，空态给人机入口', async () => {
    const { wrapper } = await screen()
    const group = wrapper.findComponent(NRadioGroup)
    expect(group.exists()).toBe(true)
    group.vm.$emit('update:value', 'AI')
    await flushPromises()
    expect(api.getLeaderboard).toHaveBeenLastCalledWith(expect.objectContaining({ board: 'AI' }))
    expect(wrapper.text()).toContain('还没有人和 AI 对战过。')
  })

  it('多人未开放的游戏在天梯口径给出原因与人机榜入口', async () => {
    api.getLeaderboard.mockResolvedValue(response(board({ gameType: 'WEREWOLF', rows: [], me: me({ provisional: false }) })))
    const { wrapper } = await screen('/game/leaderboard?game=WEREWOLF')
    expect(wrapper.text()).toContain('多人对战暂未开放：联机修复中')
    expect(wrapper.text()).toContain('联机暂未开放')
    const view = wrapper.findAll('button').find((button) => button.text() === '查看人机榜')
    expect(view).toBeTruthy()
    // 频道不可用时不得给出会落到禁用频道的 [去联机]。
    expect(wrapper.findAll('a').some((link) => link.text() === '去联机')).toBe(false)
    await view!.trigger('click')
    await flushPromises()
    expect(api.getLeaderboard).toHaveBeenLastCalledWith(expect.objectContaining({ board: 'AI' }))
  })
})
