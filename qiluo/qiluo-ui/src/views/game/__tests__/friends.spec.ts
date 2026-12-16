// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, reactive } from 'vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import FriendsPage from '../friends/index.vue'
import RoomInviteDialog from '@/components/game/RoomInviteDialog.vue'
import { isInviteGoneError } from '@/composables/useFriends'
import { useFriendBadgeStore } from '@/stores/friendBadge'
import type { FriendInviteRow, FriendOverview, FriendRow, FriendSummary, FriendUserRow, RoomMember, RoomView } from '@/types/lobby'

const api = vi.hoisted(() => ({
  getFriends: vi.fn(),
  getFriendSummary: vi.fn(),
  searchFriends: vi.fn(),
  requestFriend: vi.fn(),
  acceptFriendRequest: vi.fn(),
  rejectFriendRequest: vi.fn(),
  cancelFriendRequest: vi.fn(),
  deleteFriend: vi.fn(),
  inviteToRoom: vi.fn(),
  cancelRoomInvite: vi.fn(),
  acceptRoomInvite: vi.fn(),
  rejectRoomInvite: vi.fn(),
}))
vi.mock('@/api/friend', () => api)
vi.mock('@/stores/user', () => {
  const state = reactive({ token: 'test-token' })
  return { useUserStore: () => state }
})

const ok = <T,>(data: T) => ({ code: 200, msg: '成功', data })
const summary = (extra: Partial<FriendSummary> = {}): FriendSummary => ({ incomingRequests: 1, invites: 1, pending: 1, ...extra })
const userRow = (userId: number, nickName: string): FriendUserRow => ({ userId, nickName, avatar: null, createdAt: '2026-12-15T12:00:00' })
const friendRow = (userId: number, nickName: string, presence: FriendRow['presence']): FriendRow => ({ ...userRow(userId, nickName), presence })
const inviteRow = (extra: Partial<FriendInviteRow> = {}): FriendInviteRow => ({
  roomId: 'room-1', roomCode: '012345', gameType: 'GOMOKU', gameName: '五子棋',
  fromUserId: 1024, fromNickName: '阿七', fromAvatar: null, createdAt: '2026-12-15T12:00:00', ...extra,
})
const overview = (extra: Partial<FriendOverview> = {}): FriendOverview => ({
  friends: [friendRow(1024, '阿七', 'IDLE'), friendRow(4096, '大雷', 'IN_MATCH')],
  incoming: [userRow(2048, '小满')],
  outgoing: [userRow(3072, '老周')],
  invites: [inviteRow()],
  sentInvites: [],
  summary: summary(),
  ...extra,
})
const member = (seat: number, name: string): RoomMember => ({
  seat, name, avatar: null, host: seat === 1, me: seat === 1, ready: true, online: true, offlineSince: null,
})
const roomView = (extra: Partial<RoomView> = {}): RoomView => ({
  id: 'room-1', code: '012345', gameType: 'GOMOKU', gameName: '五子棋', variant: '', variantLabel: '',
  players: 2, visibility: 'PUBLIC', status: 'WAITING', aiFill: false, amHost: true, amMember: true, mySeat: 1,
  myReady: true, canStart: false, startBlockedCode: null, startBlockedNames: [], autoStartAt: null,
  autoStartSeconds: null, matchId: null, members: [member(1, '我'), null], seatsFilled: 1, seatsEmpty: 1,
  createdAt: '2026-12-15T12:00:00', updatedAt: '2026-12-15T12:00:00', ...extra,
})

const wrappers: VueWrapper[] = []
beforeEach(() => {
  vi.clearAllMocks()
  setActivePinia(createPinia())
  api.getFriends.mockResolvedValue(ok(overview()))
  api.searchFriends.mockResolvedValue(ok({ items: [], truncated: false }))
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.replaceChildren()
  vi.useRealTimers()
})

async function screen(path = '/game/friends') {
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/game/friends', component: FriendsPage },
      { path: '/game/room/:id', component: defineComponent(() => () => h('div', '房间页')) },
      { path: '/game/lobby', component: defineComponent(() => () => h('div', '大厅页')) },
      { path: '/:pathMatch(.*)*', component: defineComponent(() => () => h('div', '其他')) },
    ],
  })
  await router.push(path)
  await router.isReady()
  const wrapper = mount(defineComponent(() => () => h(RouterView)), { global: { plugins: [router, pinia], stubs: { transition: false } }, attachTo: document.body })
  wrappers.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, router, pinia }
}

describe('好友页：总览与搜索', () => {
  it('渲染好友总览、待处理摘要、状态标签与房间号前导 0', async () => {
    const { wrapper } = await screen()
    const text = wrapper.text()
    expect(text).toContain('好友')
    expect(text).toContain('待处理 2 项')
    expect(text).toContain('1 条好友申请')
    expect(text).toContain('1 个房间邀请')
    expect(text).toContain('邀请你加入「五子棋」')
    expect(text).toContain('012 345')
    expect(text).toContain('大雷')
    expect(text).toContain('对局中')
    expect(text).toContain('空闲')
    expect(text).toContain('2/200')
    expect(text).toContain('收到的好友申请')
  })

  it('搜索关系四态与空关键词校验（不发请求）', async () => {
    const { wrapper } = await screen()
    const input = wrapper.find('input')
    await input.setValue('   ')
    await input.trigger('keyup.enter')
    await flushPromises()
    expect(api.searchFriends).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('请输入昵称或用户ID')

    api.searchFriends.mockResolvedValue(ok({
      items: [
        { userId: 1024, nickName: '棋王阿七', avatar: null, relation: 'NONE' },
        { userId: 2048, nickName: '小满', avatar: null, relation: 'OUTGOING' },
        { userId: 3072, nickName: '老周', avatar: null, relation: 'INCOMING' },
        { userId: 4096, nickName: '大雷', avatar: null, relation: 'FRIEND' },
      ],
      truncated: false,
    }))
    await input.setValue('棋')
    await input.trigger('keyup.enter')
    await flushPromises()
    expect(api.searchFriends).toHaveBeenCalledWith('棋')
    const rows = wrapper.findAll('.ql-friends-list')[0]!.findAll('li')
    expect(rows).toHaveLength(4)
    expect(rows[0]!.text()).toContain('申请')
    expect(rows[1]!.text()).toContain('已申请')
    expect(rows[1]!.text()).toContain('撤回')
    expect(rows[2]!.text()).toContain('待我处理')
    expect(rows[3]!.text()).toContain('已是好友')
    expect(rows[3]!.findAll('button').some((button) => button.text() === '已是好友' && button.attributes('disabled') !== undefined)).toBe(true)
  })

  it('搜索输入 300ms 防抖后请求并提示截断', async () => {
    const { wrapper } = await screen()
    const input = wrapper.find('input')
    api.searchFriends.mockResolvedValue(ok({
      items: [{ userId: 1024, nickName: '棋王阿七', avatar: null, relation: 'NONE' }],
      truncated: true,
    }))
    await input.setValue('棋')
    await vi.waitFor(() => expect(api.searchFriends).toHaveBeenCalledTimes(1), { timeout: 1500 })
    await flushPromises()
    expect(api.searchFriends).toHaveBeenCalledWith('棋')
    expect(wrapper.text()).toContain('结果较多，只显示前 20 位')
    expect(wrapper.text()).toContain('棋王阿七')
  })
})

describe('好友页：申请、删除与邀请', () => {
  it('同意好友申请后移除卡片、播报并更新红点总数', async () => {
    const { wrapper, pinia } = await screen()
    const store = useFriendBadgeStore(pinia)
    expect(store.total).toBe(2)
    api.acceptFriendRequest.mockResolvedValue(ok(overview({
      incoming: [],
      summary: summary({ incomingRequests: 0, invites: 1, pending: 1 }),
    })))
    const accept = wrapper.findAll('button').find((button) => button.text() === '同意' && button.attributes('aria-label')?.includes('小满'))
    expect(accept).toBeTruthy()
    await accept!.trigger('click')
    await flushPromises()
    expect(api.acceptFriendRequest).toHaveBeenCalledWith(2048)
    expect(wrapper.text()).toContain('没有收到好友申请')
    expect(wrapper.text()).toContain('已同意 小满 的好友申请')
    expect(store.total).toBe(1)
  })

  it('拒绝申请与撤回发出的申请调用对应接口并更新列表', async () => {
    const { wrapper } = await screen()
    api.rejectFriendRequest.mockResolvedValue(ok(overview({
      incoming: [],
      summary: summary({ incomingRequests: 0, invites: 1, pending: 1 }),
    })))
    const reject = wrapper.findAll('button').find((button) => button.text() === '拒绝' && button.attributes('aria-label')?.includes('小满 的好友申请'))
    expect(reject).toBeTruthy()
    await reject!.trigger('click')
    await flushPromises()
    expect(api.rejectFriendRequest).toHaveBeenCalledWith(2048)
    expect(wrapper.text()).toContain('已拒绝 小满 的好友申请')

    api.cancelFriendRequest.mockResolvedValue(ok(overview({
      outgoing: [],
      summary: summary({ incomingRequests: 0, invites: 1, pending: 0 }),
    })))
    const withdraw = wrapper.findAll('button').find((button) => button.text() === '撤回' && button.attributes('aria-label')?.includes('老周'))
    expect(withdraw).toBeTruthy()
    await withdraw!.trigger('click')
    await flushPromises()
    expect(api.cancelFriendRequest).toHaveBeenCalledWith(3072)
    expect(wrapper.text()).toContain('没有等待对方处理的申请')
    expect(wrapper.text()).toContain('已撤回好友申请')
  })

  it('删除好友需二次确认：取消不发请求；确认后调用接口、移除并播报', async () => {
    const { wrapper } = await screen()
    const deleteBtn = wrapper.findAll('button').find((button) => button.text() === '删除好友' && button.attributes('aria-label')?.includes('大雷'))
    expect(deleteBtn).toBeTruthy()
    await deleteBtn!.trigger('click')
    await flushPromises()
    const dialogText = document.body.textContent ?? ''
    expect(dialogText).toContain('删除好友「大雷」？')
    expect(dialogText).toContain('删除后将同时从双方好友列表移除，未处理的房间邀请将失效')
    const cancel = [...document.querySelectorAll('button')].find((button) => button.textContent?.trim() === '取消')
    expect(cancel).toBeTruthy()
    expect(document.activeElement).toBe(cancel)
    ;(cancel as HTMLButtonElement).click()
    await flushPromises()
    expect(api.deleteFriend).not.toHaveBeenCalled()

    await deleteBtn!.trigger('click')
    await flushPromises()
    api.deleteFriend.mockResolvedValue(ok(overview({
      friends: [friendRow(1024, '阿七', 'IDLE')],
      summary: summary({ incomingRequests: 0, invites: 0, pending: 0 }),
    })))
    const confirm = [...document.querySelectorAll('button')].filter((button) => button.textContent?.trim() === '删除好友').at(-1)
    expect(confirm).toBeTruthy()
    ;(confirm as HTMLButtonElement).click()
    await flushPromises()
    expect(api.deleteFriend).toHaveBeenCalledWith(4096)
    expect(wrapper.text()).toContain('已删除好友 大雷')
  })

  it('接受房间邀请成功后进入房间页', async () => {
    const { wrapper, router } = await screen()
    api.acceptRoomInvite.mockResolvedValue(ok(roomView()))
    const accept = wrapper.findAll('button').find((button) => button.text() === '接受并加入')
    expect(accept).toBeTruthy()
    await accept!.trigger('click')
    await flushPromises()
    await flushPromises()
    expect(api.acceptRoomInvite).toHaveBeenCalledWith('room-1')
    expect(router.currentRoute.value.path).toBe('/game/room/room-1')
  })

  it('接受邀请失效（409 已开局）移除卡片并播报', async () => {
    const { wrapper } = await screen()
    api.getFriends.mockResolvedValue(ok(overview({
      invites: [],
      summary: summary({ incomingRequests: 1, invites: 0, pending: 1 }),
    })))
    api.acceptRoomInvite.mockRejectedValueOnce(Object.assign(new Error('这间房间已经开局'), { response: { status: 409 } }))
    const accept = wrapper.findAll('button').find((button) => button.text() === '接受并加入')
    await accept!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('邀请已失效')
    expect(wrapper.text()).toContain('没有收到房间邀请')
    expect(wrapper.text()).not.toContain('接受并加入')
  })

  it('占用类 409 保留邀请卡片并显示行内原因', async () => {
    const { wrapper } = await screen()
    api.acceptRoomInvite.mockRejectedValue(Object.assign(new Error('你正在匹配中'), { response: { status: 409 } }))
    const keep = wrapper.findAll('button').find((button) => button.text() === '接受并加入')
    expect(keep).toBeTruthy()
    await keep!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('接受并加入')
    const alerts = wrapper.findAll('[role="alert"]').map((item) => item.text())
    expect(alerts.some((text) => text.length > 0)).toBe(true)
  })

  it('刷新失败保留旧数据并显示带时间戳错误条，重试成功后清除', async () => {
    const { wrapper } = await screen()
    api.getFriends.mockRejectedValueOnce(Object.assign(new Error('服务器繁忙'), { response: { status: 500 } }))
    const refresh = wrapper.findAll('button').find((button) => button.text() === '刷新')
    expect(refresh).toBeTruthy()
    await refresh!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('刷新失败：')
    expect(wrapper.text()).toContain('当前显示')
    expect(wrapper.text()).toContain('阿七')
    api.getFriends.mockResolvedValue(ok(overview({ friends: [friendRow(1024, '阿七', 'IDLE')] })))
    const retry = wrapper.findAll('button').find((button) => button.text() === '重试')
    expect(retry).toBeTruthy()
    await retry!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).not.toContain('刷新失败：')
  })
})

describe('红点状态与邀请失效判定', () => {
  it('红点总数只计收到申请与邀请，不含 pending；requestRefresh 递增 nonce', () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    const store = useFriendBadgeStore(pinia)
    expect(store.total).toBe(0)
    store.setSummary({ incomingRequests: 2, invites: 1, pending: 99 })
    expect(store.total).toBe(3)
    store.setSummary({ incomingRequests: 0, invites: 0, pending: 5 })
    expect(store.total).toBe(0)
    const before = store.nonce
    store.requestRefresh()
    expect(store.nonce).toBe(before + 1)
  })

  it('isInviteGoneError 区分失效与占用类 409', () => {
    expect(isInviteGoneError(Object.assign(new Error('邀请已失效'), { response: { status: 409 } }))).toBe(true)
    expect(isInviteGoneError(Object.assign(new Error('你正在匹配中'), { response: { status: 409 } }))).toBe(false)
    expect(isInviteGoneError(Object.assign(new Error('房间不存在'), { response: { status: 404 } }))).toBe(true)
  })
})

describe('房间邀请弹窗', () => {
  it('状态优先级：已在房内/已邀请可撤回/忙碌提示；邀请成功后行变已邀请并播报', async () => {
    const pinia = createPinia()
    setActivePinia(pinia)
    const room = roomView({
      players: 3,
      members: [member(1, '我'), member(2, '老周'), null],
      seatsFilled: 2,
      seatsEmpty: 1,
    })
    const withInvite = overview({
      friends: [
        friendRow(1024, '阿七', 'IDLE'),
        friendRow(2048, '小满', 'IN_MATCH'),
        friendRow(3072, '老周', 'IDLE'),
        friendRow(4096, '大雷', 'IDLE'),
      ],
      sentInvites: [{ roomId: 'room-1', roomCode: '012345', toUserId: 4096, toNickName: '大雷', toAvatar: null, createdAt: '2026-12-15T12:00:00' }],
    })
    api.getFriends.mockResolvedValue(ok(withInvite))
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/game/friends', component: defineComponent(() => () => h('div', '好友页')) },
        { path: '/:pathMatch(.*)*', component: defineComponent(() => () => h('div', '其他')) },
      ],
    })
    await router.push('/game/room/room-1')
    await router.isReady()
    const wrapper = mount(RoomInviteDialog, { props: { show: true, room }, global: { plugins: [pinia, router] }, attachTo: document.body })
    wrappers.push(wrapper)
    await flushPromises()
    await flushPromises()
    const text = document.body.textContent ?? ''
    expect(text).toContain('邀请好友加入「五子棋」')
    expect(text).toContain('012 345')
    expect(text).toContain('对方正在对局中，可能无法立即加入')
    expect(text).toContain('已在房内')
    expect(text).toContain('已邀请，等待回应')
    const inviteButton = [...document.querySelectorAll('button')].find((button) => button.getAttribute('aria-label') === '邀请 阿七 加入房间')
    expect(inviteButton).toBeTruthy()
    api.inviteToRoom.mockResolvedValue(ok(overview({
      friends: withInvite.friends,
      sentInvites: [
        { roomId: 'room-1', roomCode: '012345', toUserId: 4096, toNickName: '大雷', toAvatar: null, createdAt: '2026-12-15T12:00:00' },
        { roomId: 'room-1', roomCode: '012345', toUserId: 1024, toNickName: '阿七', toAvatar: null, createdAt: '2026-12-15T12:00:00' },
      ],
    })))
    inviteButton!.click()
    await flushPromises()
    expect(api.inviteToRoom).toHaveBeenCalledWith('room-1', 1024)
    expect(document.body.textContent).toContain('已向 阿七 发出邀请')
    expect([...document.querySelectorAll('button')].some((button) => button.getAttribute('aria-label') === '撤回对 阿七 的邀请')).toBe(true)
  })
})
