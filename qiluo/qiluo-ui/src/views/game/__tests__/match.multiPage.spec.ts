// @vitest-environment happy-dom
// 挂载真实对局页，验证多人局的控件分支、回合计时、结算入口与站内离开确认。
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick, reactive } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import PlayPage from '../play/index.vue'
import { useUserStore } from '@/stores/user'
import type { GameCatalog, GameMatch } from '@/types/game'

const api = vi.hoisted(() => ({
  getMatch: vi.fn(), getMatchUpdates: vi.fn(), requestAiTurn: vi.fn(), submitAction: vi.fn(), changeMatchSettings: vi.fn(),
  setAutopilot: vi.fn(), abandonMatch: vi.fn(), getCatalog: vi.fn(), listGameModels: vi.fn(), listAgents: vi.fn(),
}))
vi.mock('@/api/game', async (original) => ({ ...await original<object>(), ...api }))
vi.mock('@/stores/user', () => {
  const state = reactive({ token: '' })
  return { useUserStore: () => state }
})
const response = <T,>(data: T) => ({ code: 200, msg: '成功', data })
const catalog = (): GameCatalog => ({
  type: 'GOMOKU', ruleVersion: 'gomoku-free-15-v1', name: '五子棋', subtitle: '', description: '', players: '2 人', duration: '10 分钟',
  rules: [], minAi: 1, maxAi: 1,
  multiplayer: { available: true, reason: '', players: [2], variants: [], defaultVariant: '', variantPlayers: {}, turnSeconds: 180, rated: true, ranked: true },
})
const multiMatch = (extra: Partial<GameMatch> = {}): GameMatch => ({
  id: 'page-multi', gameType: 'GOMOKU', ruleVersion: 'gomoku-free-15-v1', status: 'PLAYING', version: 3,
  humanSeat: 0, mySeat: 0, arena: 'MULTI', turnAutomated: false, turnDeadline: '2026-01-01T00:03:00', offlineSeconds: 120, turnSeconds: 180,
  seats: [
    { seat: 0, name: '我', avatar: '', human: true, personality: '', control: 'SELF', hosted: false, online: true, offlineSince: null },
    { seat: 1, name: '对手', avatar: '', human: true, personality: '', control: 'HUMAN', hosted: false, online: true, offlineSince: null },
  ],
  state: { type: 'GOMOKU', turn: 0, phase: 'PLAY', winner: -1, finished: false },
  canConfigure: true, mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false,
  createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z', moves: [], ...extra,
})
const wrappers: VueWrapper[] = []
async function screen(path = '/game/play/page-multi') {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/game/play/:id', component: PlayPage },
    { path: '/game/plaza', component: defineComponent(() => () => h('div', '广场')) },
    { path: '/game/lobby', component: defineComponent(() => () => h('div', '大厅')) },
    { path: '/game/history', component: defineComponent(() => () => h('div', '记录')) },
    { path: '/:pathMatch(.*)*', component: defineComponent(() => () => h('div', '其他')) },
  ] })
  await router.push(path)
  await router.isReady()
  const wrapper = mount(defineComponent(() => () => h(RouterView)), { global: { plugins: [router] }, attachTo: document.body })
  wrappers.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}
beforeEach(() => {
  setActivePinia(createPinia())
  vi.resetAllMocks()
  useUserStore().token = crypto.randomUUID()
  vi.spyOn(document, 'hidden', 'get').mockReturnValue(false)
  api.getMatch.mockResolvedValue(response(multiMatch()))
  api.getMatchUpdates.mockResolvedValue(response(multiMatch()))
  api.getCatalog.mockResolvedValue(response(catalog()))
  api.listGameModels.mockResolvedValue(response([]))
  api.listAgents.mockResolvedValue(response([]))
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.replaceChildren()
  vi.useRealTimers()
  vi.restoreAllMocks()
})
const button = (wrapper: VueWrapper, label: string) => wrapper.findAll('button').find((item) => item.text() === label)

describe('多人对局页', () => {
  it('隐藏单人语义控件，副标题由目录联机元数据生成', async () => {
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('联机对局 · 天梯计分')
    expect(button(wrapper, 'AI 托管')).toBeUndefined()
    expect(button(wrapper, '回合设置')).toBeUndefined()
    expect(wrapper.text()).not.toContain('模型活动与动作来源')
    expect(wrapper.text()).toContain('退出对局')
    expect(wrapper.text()).toContain('真人玩家')
  })

  it('多人结算按结束原因给出标题、积分与回大厅再匹配入口，对手离场不庆祝', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch({
      status: 'FINISHED', state: { type: 'GOMOKU', turn: 0, phase: 'END', winner: 0, finished: true },
      myOutcome: 'WIN', endReason: 'OPPONENT_LEFT', rated: true, ratingDelta: 18, ratingAfter: 1222,
    })))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('对手离场，你获胜')
    expect(wrapper.text()).toContain('天梯计分：+18（1204 → 1222）')
    expect(wrapper.text()).toContain('回大厅再匹配')
    expect(wrapper.text()).toContain('回大厅')
    expect(wrapper.text()).toContain('查看回放')
    // 回大厅与再匹配都带游戏频道，查看回放保留对局号。
    expect(wrapper.findAll('a').map((link) => link.attributes('href'))).toContain('/game/lobby?game=GOMOKU')
    expect(wrapper.findAll('a').map((link) => link.attributes('href'))).toContain('/game/history?replay=page-multi')
    const overlay = document.querySelector('.ql-result-fx')
    expect(overlay).toBeNull()
  })

  it('对手离线倒计时以服务端 offlineSince 为锚点，刷新后不回退', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    vi.setSystemTime(new Date('2026-01-01T00:00:00Z'))
    const offline = multiMatch({
      seats: [
        { seat: 0, name: '我', avatar: '', human: true, personality: '', control: 'SELF', hosted: false, online: true, offlineSince: null },
        { seat: 1, name: '对手', avatar: '', human: true, personality: '', control: 'SYSTEM', hosted: true, online: false, offlineSince: Date.parse('2026-01-01T00:00:00Z') },
      ],
    })
    api.getMatch.mockResolvedValue(response(offline))
    api.getMatchUpdates.mockResolvedValue(response(offline))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('对手已离线，120 秒后未回来你将获胜')
    await vi.advanceTimersByTimeAsync(100000)
    await nextTick()
    expect(wrapper.text()).toContain('对手已离线，20 秒后未回来你将获胜')
  })

  it('轮到我时显示回合计时，剩余 30 秒提示即将代走', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    vi.setSystemTime(new Date('2026-01-01T00:00:00Z'))
    api.getMatch.mockResolvedValue(response(multiMatch({ turnSeconds: 31 })))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('本回合剩余 0:31')
    await vi.advanceTimersByTimeAsync(1000)
    await nextTick()
    expect(wrapper.text()).toContain('即将由系统代走（30 秒）')
  })

  it('刷新后回合剩余时间取服务端 turnRemainingMs，不从满额重算', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    vi.setSystemTime(new Date('2026-01-01T00:00:00Z'))
    api.getMatch.mockResolvedValue(response(multiMatch({ turnSeconds: 180, turnRemainingMs: 42000 })))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('本回合剩余 0:42')
    await vi.advanceTimersByTimeAsync(3000)
    await nextTick()
    expect(wrapper.text()).toContain('本回合剩余 0:39')
  })

  it('对手已思考秒数同样由服务端剩余时间推算', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    vi.setSystemTime(new Date('2026-01-01T00:00:00Z'))
    api.getMatch.mockResolvedValue(response(multiMatch({
      turnSeconds: 180, turnRemainingMs: 42000,
      state: { type: 'GOMOKU', turn: 1, phase: 'PLAY', winner: -1, finished: false },
    })))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('对手已思考 138 秒')
  })

  it('倒计时元信息可被读屏读取，30 秒预警只播报一次', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    vi.setSystemTime(new Date('2026-01-01T00:00:00Z'))
    api.getMatch.mockResolvedValue(response(multiMatch({ turnSeconds: 180, turnRemainingMs: 31000 })))
    const { wrapper } = await screen()
    const meta = wrapper.find('.ql-turn-meta')
    expect(meta.exists()).toBe(true)
    expect(meta.attributes('aria-hidden')).toBeUndefined()
    expect(meta.find('[role="timer"]').exists()).toBe(true)
    const live = meta.find('[role="status"]')
    expect(live.attributes('aria-live')).toBe('polite')
    expect(live.text()).toBe('')
    await vi.advanceTimersByTimeAsync(1000)
    await nextTick()
    expect(live.text()).toContain('即将由系统代走')
    const announced = live.text()
    await vi.advanceTimersByTimeAsync(3000)
    await nextTick()
    expect(live.text()).toBe(announced)
  })

  it('累计超时接近上限时预警再超时一次将被判负', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch({ timeoutCount: 2, timeoutLimit: 3 })))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('再超时一次将被判负')
  })

  it('系统代走步数大于零时显示回顾横幅，为零时不显示', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch({ hostedSteps: 2 })))
    const first = await screen()
    expect(first.wrapper.text()).toContain('系统已代走 2 步')
    first.wrapper.unmount()
    api.getMatch.mockResolvedValue(response(multiMatch({ hostedSteps: 0 })))
    const second = await screen()
    expect(second.wrapper.text()).not.toContain('系统已代走')
  })

  it('3+ 人局当前席位离线时横幅提示系统代管，席位卡标注离线秒数', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    vi.setSystemTime(new Date('2026-01-01T00:00:00Z'))
    api.getMatch.mockResolvedValue(response(multiMatch({
      seats: [
        { seat: 0, name: '我', avatar: '', human: true, personality: '', control: 'SELF', hosted: false, online: true, offlineSince: null },
        { seat: 1, name: '玩家二', avatar: '', human: true, personality: '', control: 'HUMAN', hosted: false, online: true, offlineSince: null },
        { seat: 2, name: '玩家三', avatar: '', human: true, personality: '', control: 'SYSTEM', hosted: true, online: false, offlineSince: Date.parse('2026-01-01T00:00:00Z') - 30000 },
      ],
      state: { type: 'GOMOKU', turn: 2, phase: 'PLAY', winner: -1, finished: false },
    })))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('玩家三 已离线')
    expect(wrapper.text()).toContain('超过 120 秒由系统代管')
    expect(wrapper.text()).toContain('离线 30 秒')
  })

  it('多人局站内导航先二次确认，默认留在对局', async () => {
    const { wrapper, router } = await screen()
    const navigation = router.push('/game/plaza')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/game/play/page-multi')
    expect(wrapper.text()).toContain('离开后这个页面会停止同步')
    await button(wrapper, '留在对局')!.trigger('click')
    await navigation
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/game/play/page-multi')
    const again = router.push('/game/plaza')
    await flushPromises()
    await button(wrapper, '仍要离开')!.trigger('click')
    await again
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/game/plaza')
  })
})
