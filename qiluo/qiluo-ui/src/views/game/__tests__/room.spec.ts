// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, reactive, ref } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import RoomPage from '../room/index.vue'
import RoomCodeInput from '@/components/game/RoomCodeInput.vue'
import type { GameCatalog } from '@/types/game'
import { consumeLeftMatchedRoom, rememberMatchedRoom } from '../support'
import type { LobbyMe, RoomMember, RoomView } from '@/types/lobby'

const api = vi.hoisted(() => ({
  listCatalog: vi.fn(), getRoom: vi.fn(), getLobbyMe: vi.fn(), readyRoom: vi.fn(), setRoomAiFill: vi.fn(),
  leaveRoom: vi.fn(), startRoom: vi.fn(), cancelRoomStart: vi.fn(), joinRoom: vi.fn(),
}))
vi.mock('@/api/game', async (original) => ({ ...await original<object>(), listCatalog: api.listCatalog }))
vi.mock('@/api/lobby', async (original) => ({ ...await original<object>(), ...api }))
vi.mock('@/stores/user', () => {
  const state = reactive({ token: 'test-token' })
  return { useUserStore: () => state }
})

const response = <T,>(data: T) => ({ code: 200, msg: '成功', data })
const catalog = (): GameCatalog[] => [{
  type: 'GOMOKU', ruleVersion: 'gomoku-v1', name: '五子棋', subtitle: '', description: '', players: '2 人', duration: '5–15 分钟',
  rules: ['黑棋先行'], minAi: 1, maxAi: 1,
  multiplayer: { available: true, reason: '', players: [2], variants: [], defaultVariant: '', variantPlayers: {}, turnSeconds: null, rated: true, ranked: true },
}]
const member = (seat: number, name: string, extra: Partial<RoomMember> = {}): RoomMember => ({
  seat, name, avatar: null, host: false, me: false, ready: true, online: true, offlineSince: null, ...extra,
})
const room = (extra: Partial<RoomView> = {}): RoomView => ({
  id: 'room-1', code: '012345', gameType: 'GOMOKU', gameName: '五子棋', variant: '', variantLabel: '',
  players: 2, visibility: 'PUBLIC', status: 'WAITING', aiFill: false, amHost: true, amMember: true, mySeat: 1,
  myReady: true, canStart: true, startBlockedCode: null, startBlockedNames: [], autoStartAt: null,
  autoStartSeconds: null, matchId: null,
  members: [member(1, '房主', { host: true, me: true }), null],
  seatsFilled: 1, seatsEmpty: 1, createdAt: '2026-12-13T09:00:00', updatedAt: '2026-12-13T09:00:00', ...extra,
})
const lobbyMe = (extra: Partial<LobbyMe> = {}): LobbyMe => ({ room: null, queue: null, liveMatch: null, lastRoom: null, ...extra })

const wrappers: VueWrapper[] = []
const cleanups: (() => void)[] = []
function property(target: object, key: string, descriptor: PropertyDescriptor) {
  const previous = Object.getOwnPropertyDescriptor(target, key)
  Object.defineProperty(target, key, { configurable: true, ...descriptor })
  cleanups.push(() => { if (previous) Object.defineProperty(target, key, previous); else Reflect.deleteProperty(target, key) })
}
beforeEach(() => {
  vi.clearAllMocks()
  api.listCatalog.mockResolvedValue(response(catalog()))
  api.getRoom.mockResolvedValue(response(room()))
  api.getLobbyMe.mockResolvedValue(response(lobbyMe()))
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  cleanups.splice(0).reverse().forEach((cleanup) => cleanup())
  document.body.replaceChildren()
  vi.useRealTimers()
})

async function screen() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/game/room/:id', component: RoomPage },
      { path: '/game/lobby', component: defineComponent(() => () => h('div', '大厅')) },
      { path: '/game/play/:id', component: defineComponent(() => () => h('div', '对局')) },
      { path: '/:pathMatch(.*)*', component: defineComponent(() => () => h('div', '其他')) },
    ],
  })
  await router.push('/game/room/room-1')
  await router.isReady()
  const wrapper = mount(defineComponent(() => () => h(RouterView)), { global: { plugins: [router] }, attachTo: document.body })
  wrappers.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

describe('房间号输入与展示', () => {
  it('3+3 两段输入拼成 6 位，保留前导 0 并容忍带空格的粘贴', async () => {
    const Harness = defineComponent({
      components: { RoomCodeInput },
      setup() { const code = ref(''); return { code } },
      template: '<room-code-input v-model="code" />',
    })
    const wrapper = mount(Harness)
    wrappers.push(wrapper)
    const inputs = wrapper.findAll('input')
    expect(inputs).toHaveLength(2)
    await inputs[0]!.setValue('012')
    await inputs[1]!.setValue('345')
    expect((wrapper.vm as unknown as { code: string }).code).toBe('012345')
    await inputs[0]!.setValue('012 345')
    expect((wrapper.vm as unknown as { code: string }).code).toBe('012345')
  })

  it('房间号按 3+3 展示，复制邀请只复制 6 位数字', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    property(navigator, 'clipboard', { value: { writeText } })
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('012 345')
    const copy = wrapper.findAll('button').find((button) => button.text() === '复制邀请')
    expect(copy).toBeTruthy()
    await copy!.trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledTimes(1)
    const text = String(writeText.mock.calls[0]![0])
    expect(text).toContain('房间号：012345')
    expect(text).not.toContain('012 345')
    expect(text).toContain('需先开通游戏空间才能加入')
  })
})

describe('房间页状态', () => {
  it('席位卡显示房主、在线与准备状态，空位在未开补位时等待玩家', async () => {
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('房主恒为已准备')
    expect(text).toContain('在线')
    expect(text).toContain('等待玩家')
  })

  it('自动开局倒计时以服务端 autoStartSeconds 为准本地走秒，下一次快照重新校准', async () => {
    vi.useFakeTimers()
    api.getRoom
      .mockResolvedValueOnce(response(room({ status: 'COUNTDOWN', autoStartSeconds: 8, autoStartAt: '2026-12-13T09:00:08' })))
      .mockResolvedValue(response(room({ status: 'COUNTDOWN', autoStartSeconds: 2, autoStartAt: '2026-12-13T09:00:02' })))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('8 秒后自动开始')
    await vi.advanceTimersByTimeAsync(2000)
    await flushPromises()
    expect(wrapper.text()).toContain('6 秒后自动开始')
    await vi.advanceTimersByTimeAsync(1000)
    await flushPromises()
    // 服务端快照把剩余时间校准为 2 秒；同一秒的本地走秒可能再减 1，因此这里只断言区间。
    expect(wrapper.text()).toMatch(/[12] 秒后自动开始/)
  })

  it('被移出房间时按 lastRoom 原因给出重新加入入口并带出房间号', async () => {
    api.getRoom.mockRejectedValue(Object.assign(new Error('房间不存在'), { response: { status: 404 } }))
    api.getLobbyMe.mockResolvedValue(response(lobbyMe({ lastRoom: { code: '012345', reason: 'REMOVED', at: '2026-12-13T09:00:00' } })))
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('你离线超时，已被移出房间。')
    expect(text).toContain('重新加入（012 345）')
    expect(text).toContain('返回大厅')
  })

  it('成员状态：未准备时显示准备开关与“不会被带入”说明', async () => {
    api.getRoom.mockResolvedValue(response(room({ amHost: false, mySeat: 2, myReady: false, canStart: false, seatsFilled: 2, members: [member(1, '房主', { host: true, ready: true }), member(2, '我', { me: true, ready: false })] })))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('打开“准备”表示参加下一局；未准备的成员不会被带入。')
    expect(wrapper.findAll('.n-switch').length).toBeGreaterThan(0)
  })
})

describe('第 1 轮修正：被移出/解散原因与出口', () => {
  it('被移出时标题就是“你已被移出房间”，不再叠加“房间已不存在”；仍有房间号可重新加入', async () => {
    api.getRoom.mockRejectedValue(Object.assign(new Error('房间不存在'), { response: { status: 404 } }))
    api.getLobbyMe.mockResolvedValue(response(lobbyMe({ lastRoom: { code: '012345', reason: 'REMOVED', at: '2026-12-13T09:00:00' } })))
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('你已被移出房间')
    expect(text).toContain('你离线超时，已被移出房间。')
    expect(text).not.toContain('房间已不存在')
    expect(text).toContain('重新加入（012 345）')
    expect(text).toContain('返回大厅')
  })

  it('房间解散时不再提供“重新加入”，改为返回大厅与重新创建', async () => {
    api.getRoom.mockRejectedValue(Object.assign(new Error('房间不存在'), { response: { status: 404 } }))
    api.getLobbyMe.mockResolvedValue(response(lobbyMe({ lastRoom: { code: '012345', reason: 'DISSOLVED', at: '2026-12-13T09:00:00' } })))
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('房间已解散')
    expect(text).toContain('重新创建')
    expect(text).toContain('返回大厅')
    expect(text).not.toContain('重新加入')
  })

  it('房间确实不存在（无墓碑）时给返回大厅与重新创建', async () => {
    api.getRoom.mockRejectedValue(Object.assign(new Error('房间不存在'), { response: { status: 404 } }))
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('房间已不存在')
    expect(text).toContain('重新创建')
    expect(text).toContain('返回大厅')
    expect(text).not.toContain('重新加入')
  })

  it('403 错误态给返回大厅与返回游戏广场', async () => {
    api.getRoom.mockRejectedValue(Object.assign(new Error('没有权限'), { response: { status: 403 } }))
    const { wrapper } = await screen()
    expect(wrapper.text()).toContain('没有查看这间房间的权限')
    expect(wrapper.text()).toContain('返回大厅')
    expect(wrapper.text()).toContain('返回游戏广场')
  })
})

describe('第 1 轮修正：同房成员消失的原因与退出匹配房', () => {
  it('上次已知离线后消失的成员提示“离线超时被移出房间”', async () => {
    vi.useFakeTimers()
    api.getRoom
      .mockResolvedValueOnce(response(room({ seatsFilled: 2, members: [member(1, '房主', { host: true, me: true }), member(2, '小七', { online: false })] })))
      .mockResolvedValue(response(room({ seatsFilled: 1, members: [member(1, '房主', { host: true, me: true }), null] })))
    const { wrapper } = await screen()
    await vi.advanceTimersByTimeAsync(3000)
    await flushPromises()
    expect(wrapper.text()).toContain('小七 离线超时被移出房间。')
    expect(wrapper.text()).not.toContain('小七 离开了房间。')
  })

  it('上次仍在线却消失的成员提示“离开了房间”', async () => {
    vi.useFakeTimers()
    api.getRoom
      .mockResolvedValueOnce(response(room({ seatsFilled: 2, members: [member(1, '房主', { host: true, me: true }), member(2, '小七', { online: true })] })))
      .mockResolvedValue(response(room({ seatsFilled: 1, members: [member(1, '房主', { host: true, me: true }), null] })))
    const { wrapper } = await screen()
    await vi.advanceTimersByTimeAsync(3000)
    await flushPromises()
    expect(wrapper.text()).toContain('小七 离开了房间。')
  })

  it('退出匹配房后记录重新入队参数并回到对应频道大厅', async () => {
    rememberMatchedRoom('room-1', { gameType: 'GOMOKU', variant: '', players: 2 })
    api.leaveRoom.mockResolvedValue(response({ status: 'LEFT', roomDeleted: false, hostTransferred: false }))
    const { wrapper, router } = await screen()
    const leave = wrapper.findAll('button').find((button) => button.text().includes('离开房间'))
    await leave!.trigger('click')
    await flushPromises()
    const confirm = [...document.querySelectorAll('button')].filter((button) => button.textContent?.includes('离开并解散')).at(-1)
    expect(confirm).toBeTruthy()
    ;(confirm as HTMLButtonElement).click()
    await flushPromises()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/game/lobby')
    expect(router.currentRoute.value.query.game).toBe('GOMOKU')
    expect(consumeLeftMatchedRoom()).toMatchObject({ gameType: 'GOMOKU', players: 2 })
  })
})
