// 好友系统（12 端点）与房间邀请的内存模拟回归：使用真实 dispatcher 与虚拟时钟，不监听端口、不联网。
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createGameMockService } from '../src/mocks/service'
import { FRIEND_LIMITS, type FriendOverview, type FriendSearchResult, type FriendSummary } from '../src/mocks/lobby'
import type { MockResponse } from '../src/mocks/protocol'
import type { GameMatch } from '../src/types/game'
import type { LobbyMe, RoomView, SessionSummary } from '../src/types/lobby'

/** 两个模拟账号：mock-admin=userId 1，mock-player=userId 2。 */
const ADMIN_ID = 1
const PLAYER_ID = 2

let service: ReturnType<typeof createGameMockService>
let admin: string
let player: string

const data = <T>(response: MockResponse): T => {
  expect(response.status, response.body.msg).toBe(200)
  expect(response.body).toMatchObject({ code: 200, simulated: true })
  return response.body.data as T
}
const request = (method: string, path: string, body?: unknown, token = player) =>
  service.handle({ method, path: `/dev-api${path}`, body, authorization: `Bearer ${token}` })
const login = (username: string) => String(service.handle({ method: 'POST', path: '/dev-api/login', body: { username, password: 'mock123' } }).body.token)
const scenario = (scene: string, token = player) => data(request('POST', '/__mock/scenario', { scenario: scene }, token))
const overview = (token = player) => data<FriendOverview>(request('GET', '/game/friends', undefined, token))
const summary = (token = player) => data<FriendSummary>(request('GET', '/game/friends/summary', undefined, token))
const search = (keyword: string, token = player) => request('GET', `/game/friends/search?keyword=${encodeURIComponent(keyword)}`, undefined, token)
const searchData = (keyword: string, token = player) => data<FriendSearchResult>(search(keyword, token))
const requestFriend = (userId: number, token = player) => request('POST', '/game/friends/requests', { userId }, token)
const createRoom = (body: Record<string, unknown> = {}, token = player) =>
  data<RoomView>(request('POST', '/game/lobby/rooms', { gameType: 'GOMOKU', visibility: 'PRIVATE', players: 2, aiFill: false, ...body }, token))
const invite = (roomId: string, userId: number, token = player) => request('POST', `/game/rooms/${roomId}/invites`, { userId }, token)
const acceptInvite = (roomId: string, token = player) => request('POST', `/game/friends/invites/${roomId}/accept`, undefined, token)
const rejectInvite = (roomId: string, token = player) => request('POST', `/game/friends/invites/${roomId}/reject`, undefined, token)

/** player 向 admin 发申请并由 admin 同意：建立双向好友关系。 */
function befriend() {
  data(requestFriend(ADMIN_ID, player))
  data(request('POST', `/game/friends/requests/${PLAYER_ID}/accept`, undefined, admin))
  expect(overview(player).friends.map((row) => row.userId)).toEqual([ADMIN_ID])
  expect(overview(admin).friends.map((row) => row.userId)).toEqual([PLAYER_ID])
}

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2026-12-15T12:00:00Z'))
  service = createGameMockService({ random: () => 0.5 })
  admin = login('mock-admin')
  player = login('mock-player')
})
afterEach(() => {
  service.dispose()
  expect(vi.getTimerCount()).toBe(0)
  vi.useRealTimers()
  vi.restoreAllMocks()
})

describe('好友搜索（昵称、纯数字 userId、转义、关系四态）', () => {
  it('昵称模糊排除自己、纯数字精确 userId 排最前、只返回四个字段', () => {
    const byNick = searchData('管理员')
    expect(byNick).toEqual({ items: [{ userId: ADMIN_ID, nickName: '模拟管理员（simulated）', avatar: null, relation: 'NONE' }], truncated: false })
    expect(Object.keys(byNick.items[0]!).sort()).toEqual(['avatar', 'nickName', 'relation', 'userId'])
    // 纯数字：user_id 精确命中；昵称含数字的账号也参与（此处无）；排除自己。
    expect(searchData(String(ADMIN_ID)).items.map((item) => item.userId)).toEqual([ADMIN_ID])
    expect(searchData(String(PLAYER_ID)).items).toEqual([])
    // 含数字但非纯数字：只按昵称模糊。
    expect(searchData('管理员1').items).toEqual([])
    // 大小写不敏感（模拟 SQL LIKE 语义）。
    expect(searchData('SIMULATED').items.map((item) => item.userId)).toEqual([ADMIN_ID])
    // 搜索结果不泄露登录账号、邮箱等字段。
    expect(JSON.stringify(byNick)).not.toContain('mock-admin')
    expect(JSON.stringify(byNick)).not.toMatch(/userName|email|phonenumber/i)
  })

  it('通配符按字面匹配、超长数字串按昵称不 500、空词/超长 400、未知查询参数与真实后端一致被忽略', () => {
    for (const keyword of ['%', '_', '\\', '%simulated%', 'simulated_']) expect(searchData(keyword).items).toEqual([])
    expect(searchData('__')).toEqual({ items: [], truncated: false })
    // 超长数字串（19 位溢出安全整数 / 20 位超出纯数字长度）只走昵称匹配，不 500。
    expect(search('9'.repeat(19)).status).toBe(200)
    expect(searchData('9'.repeat(19)).items).toEqual([])
    expect(search('9'.repeat(20)).status).toBe(200)
    expect(searchData('9'.repeat(20)).items).toEqual([])
    for (const keyword of ['', '   ']) {
      const response = search(keyword)
      expect(response.status).toBe(400)
      expect(response.body.msg).toContain('请输入昵称或用户ID')
    }
    const tooLong = search('x'.repeat(FRIEND_LIMITS.maxKeyword + 1))
    expect(tooLong.status).toBe(400)
    expect(tooLong.body.msg).toContain('搜索关键词过长')
    expect(search('x'.repeat(FRIEND_LIMITS.maxKeyword)).status).toBe(200)
    // 真实后端忽略未知查询参数、重复 keyword 取第一个值；mock 对齐而非更严格。
    expect(request('GET', '/game/friends/search?keyword=simulated&extra=1').status).toBe(200)
    expect(request('GET', '/game/friends/search?keyword=simulated&keyword=other').status).toBe(200)
  })

  it('关系四态：NONE → OUTGOING/INCOMING → FRIEND，好友优先于申请', () => {
    expect(searchData('管理员').items[0]?.relation).toBe('NONE')
    data(requestFriend(ADMIN_ID))
    expect(searchData('管理员').items[0]?.relation).toBe('OUTGOING')
    expect(searchData('模拟玩家', admin).items[0]?.relation).toBe('INCOMING')
    data(request('POST', `/game/friends/requests/${PLAYER_ID}/accept`, undefined, admin))
    expect(searchData('管理员').items[0]?.relation).toBe('FRIEND')
    expect(searchData('模拟玩家', admin).items[0]?.relation).toBe('FRIEND')
  })
})

describe('好友申请、同意、拒绝、撤回与删除', () => {
  it('申请自己 400、不存在或 ≤0 的账号 404、严格 JSON 400', () => {
    const self = requestFriend(PLAYER_ID)
    expect(self.status).toBe(400)
    expect(self.body.msg).toContain('不能添加自己为好友')
    for (const userId of [0, -1, 99, 999999]) {
      const response = requestFriend(userId)
      expect(response.status).toBe(404)
      expect(response.body.msg).toContain('玩家不存在或不可用')
    }
    for (const body of [{ userId: String(ADMIN_ID) }, { userId: 1.5 }, { userId: null }, {}, { userId: ADMIN_ID, extra: 1 }, [], null, 'x']) {
      const response = request('POST', '/game/friends/requests', body)
      expect(response.status).toBe(400)
      expect(response.body.msg).toContain('请求参数或动作格式不符合契约')
    }
    expect(overview().outgoing).toEqual([])
  })

  it('申请成功写入双方列表与 summary；同向重复幂等、反向 409、已是好友 409', () => {
    const created = data(requestFriend(ADMIN_ID))
    expect(created.outgoing).toEqual([{ userId: ADMIN_ID, nickName: '模拟管理员（simulated）', avatar: null, createdAt: expect.any(String) }])
    expect(created.incoming).toEqual([])
    expect(created.summary).toEqual({ incomingRequests: 0, invites: 0, pending: 1 })
    expect(summary()).toEqual({ incomingRequests: 0, invites: 0, pending: 1 })
    const target = overview(admin)
    expect(target.incoming).toEqual([{ userId: PLAYER_ID, nickName: '模拟玩家（simulated）', avatar: null, createdAt: expect.any(String) }])
    expect(target.outgoing).toEqual([])
    expect(target.summary).toEqual({ incomingRequests: 1, invites: 0, pending: 0 })
    expect(summary(admin)).toEqual({ incomingRequests: 1, invites: 0, pending: 0 })
    // 同向重复：幂等成功且只保留一条 PENDING。
    const again = data(requestFriend(ADMIN_ID))
    expect(again.summary.pending).toBe(1)
    expect(overview(admin).incoming).toHaveLength(1)
    // 反向申请：409 提示到申请列表处理。
    const reverse = requestFriend(PLAYER_ID, admin)
    expect(reverse.status).toBe(409)
    expect(reverse.body.msg).toContain('对方已向你发出申请，请在申请列表处理')
    expect(overview(admin).outgoing).toEqual([])
    data(request('POST', `/game/friends/requests/${PLAYER_ID}/accept`, undefined, admin))
    const friendAgain = requestFriend(ADMIN_ID)
    expect(friendAgain.status).toBe(409)
    expect(friendAgain.body.msg).toContain('你们已经是好友')
  })

  it('同意后双向成为好友；重复同意/非申请 404；拒绝与撤回后可重新申请', () => {
    data(requestFriend(ADMIN_ID))
    const accepted = data(request('POST', `/game/friends/requests/${PLAYER_ID}/accept`, undefined, admin))
    expect(accepted.incoming).toEqual([])
    expect(accepted.friends).toEqual([{ userId: PLAYER_ID, nickName: '模拟玩家（simulated）', avatar: null, createdAt: expect.any(String), presence: 'IDLE' }])
    expect(accepted.summary).toEqual({ incomingRequests: 0, invites: 0, pending: 0 })
    const mine = overview()
    expect(mine.friends.map((row) => row.userId)).toEqual([ADMIN_ID])
    expect(mine.outgoing).toEqual([])
    // 双击同意：第二次 404 且仍只有一份好友关系。
    const second = request('POST', `/game/friends/requests/${PLAYER_ID}/accept`, undefined, admin)
    expect(second.status).toBe(404)
    expect(second.body.msg).toContain('申请不存在或已处理')
    expect(overview(admin).friends).toHaveLength(1)
    // 不存在/已处理：跨方向同意、拒绝、撤回都 404。
    expect(request('POST', '/game/friends/requests/99/accept', undefined, admin).status).toBe(404)
    expect(request('POST', '/game/friends/requests/abc/accept', undefined, admin).status).toBe(400)
    // 删除好友后重新走拒绝与撤回路径。
    data(request('DELETE', `/game/friends/${ADMIN_ID}`))
    data(requestFriend(ADMIN_ID))
    const rejected = data(request('POST', `/game/friends/requests/${PLAYER_ID}/reject`, undefined, admin))
    expect(rejected.incoming).toEqual([])
    expect(overview().outgoing).toEqual([])
    expect(request('POST', `/game/friends/requests/${PLAYER_ID}/accept`, undefined, admin).status).toBe(404)
    data(requestFriend(ADMIN_ID))
    const cancelled = data(request('DELETE', `/game/friends/requests/${ADMIN_ID}`))
    expect(cancelled.outgoing).toEqual([])
    expect(overview(admin).incoming).toEqual([])
    expect(request('DELETE', `/game/friends/requests/${ADMIN_ID}`).status).toBe(404)
    expect(request('POST', `/game/friends/requests/${PLAYER_ID}/accept`, undefined, admin).status).toBe(404)
    // 拒绝/撤回后允许重新发起（无冷却）。
    expect(data(requestFriend(ADMIN_ID)).summary.pending).toBe(1)
  })

  it('删除好友双向移除且幂等；删除非好友或不存在的编号同样 200 不泄露', () => {
    befriend()
    const removed = data(request('DELETE', `/game/friends/${ADMIN_ID}`))
    expect(removed.friends).toEqual([])
    expect(overview(admin).friends).toEqual([])
    // 幂等：再次删除仍 200。
    expect(data(request('DELETE', `/game/friends/${ADMIN_ID}`)).friends).toEqual([])
    expect(data(request('DELETE', '/game/friends/99')).friends).toEqual([])
    expect(request('DELETE', '/game/friends/abc').status).toBe(400)
    // 删除后可重新成为好友。
    befriend()
  })
})

describe('房间邀请：发送、幂等、忙碌、接受与失效', () => {
  it('发送校验：非成员/自己/非好友/不存在/已满/已开局/已在房，严格 JSON 400', () => {
    const room = createRoom({ players: 2 })
    // 非房间成员（admin）→ 404 且不泄露房间存在性。
    const stranger = invite(room.id, PLAYER_ID, admin)
    expect(stranger.status).toBe(404)
    expect(stranger.body.msg).toContain('房间不存在')
    // 自己 / 不存在 / 非好友。
    expect(invite(room.id, PLAYER_ID).status).toBe(400)
    expect(invite(room.id, 99).status).toBe(404)
    const notFriend = invite(room.id, ADMIN_ID)
    expect(notFriend.status).toBe(400)
    expect(notFriend.body.msg).toContain('只能邀请好友')
    for (const body of [{ userId: String(ADMIN_ID) }, { userId: 1.5 }, {}, { userId: ADMIN_ID, extra: 1 }, null]) {
      const response = request('POST', `/game/rooms/${room.id}/invites`, body)
      expect(response.status).toBe(400)
      expect(response.body.msg).toContain('请求参数或动作格式不符合契约')
    }
    // 离开首间房后再建新房：已是好友，对方已在同房（admin 加入后邀请）→ 409 对方已在房间中。
    data(request('POST', `/game/rooms/${room.id}/leave`))
    befriend()
    const shared = createRoom({ gameType: 'AEROPLANE', players: 3 })
    data(request('POST', '/game/lobby/rooms/join', { code: shared.code }, admin))
    const inRoom = invite(shared.id, ADMIN_ID)
    expect(inRoom.status).toBe(409)
    expect(inRoom.body.msg).toContain('对方已在房间中')
    // 离开共享房后建新房间：房间已开局 → 409 房间已开始，无法邀请。
    data(request('POST', `/game/rooms/${shared.id}/leave`))
    const playing = createRoom({ players: 2 })
    vi.advanceTimersByTime(6000)
    expect(data<RoomView>(request('GET', `/game/rooms/${playing.id}`)).seatsFilled).toBe(2)
    data(request('POST', `/game/rooms/${playing.id}/start`))
    const started = invite(playing.id, ADMIN_ID)
    expect(started.status).toBe(409)
    expect(started.body.msg).toContain('房间已开始，无法邀请')
    // 房间已满（1 真人 + 自动加入的模拟客人占满 2 席）→ 409 房间已满。
    scenario('reset')
    scenario('reset', admin)
    befriend()
    const full = createRoom({ players: 2 })
    vi.advanceTimersByTime(6000)
    expect(data<RoomView>(request('GET', `/game/rooms/${full.id}`)).seatsFilled).toBe(2)
    const fullResponse = invite(full.id, ADMIN_ID)
    expect(fullResponse.status).toBe(409)
    expect(fullResponse.body.msg).toContain('房间已满')
  })

  it('发送成功写双方 sentInvites/invites 与红点；重复发送幂等不覆盖原邀请人', () => {
    befriend()
    const room = createRoom({ players: 2 })
    const sent = data(invite(room.id, ADMIN_ID))
    expect(sent.sentInvites).toEqual([{
      roomId: room.id, roomCode: room.code, toUserId: ADMIN_ID, toNickName: '模拟管理员（simulated）', toAvatar: null, createdAt: expect.any(String),
    }])
    expect(sent.summary).toEqual({ incomingRequests: 0, invites: 0, pending: 0 })
    const target = overview(admin)
    expect(target.invites).toEqual([{
      roomId: room.id, roomCode: room.code, gameType: 'GOMOKU', gameName: '五子棋',
      fromUserId: PLAYER_ID, fromNickName: '模拟玩家（simulated）', fromAvatar: null, createdAt: expect.any(String),
    }])
    expect(target.summary).toEqual({ incomingRequests: 0, invites: 1, pending: 0 })
    expect(summary(admin)).toEqual({ incomingRequests: 0, invites: 1, pending: 0 })
    // 重复发送：200 幂等，双方列表仍只有一条。
    expect(data(invite(room.id, ADMIN_ID)).sentInvites).toHaveLength(1)
    expect(overview(admin).invites).toHaveLength(1)
    // 6 位房间号保留前导 0；响应不泄露房内成局细节与登录账号。
    expect(target.invites[0]?.roomCode).toMatch(/^\d{6}$/)
    expect(JSON.stringify(target)).not.toContain('mock-admin')
    expect(JSON.stringify(target)).not.toMatch(/userName|email/i)
  })

  it('接受邀请：分配空位、重置其他成员准备、删除邀请并返回房间视图；已在本房幂等', () => {
    befriend()
    const room = createRoom({ gameType: 'AEROPLANE', players: 3 })
    vi.advanceTimersByTime(6000)
    expect(data<RoomView>(request('GET', `/game/rooms/${room.id}`)).members.filter(Boolean)).toHaveLength(2)
    data(invite(room.id, ADMIN_ID))
    const joined = data<RoomView>(acceptInvite(room.id, admin))
    expect(joined).toMatchObject({ id: room.id, amHost: false, amMember: true, mySeat: 3, myReady: false, seatsFilled: 3, seatsEmpty: 0 })
    expect(joined.members[0]).toMatchObject({ seat: 1, host: true, ready: true })
    // 新成员加入：其他非房主成员（模拟客人）准备状态重置。
    expect(joined.members[1]).toMatchObject({ seat: 2, name: '玩家二号', host: false, ready: false })
    expect(joined.members[2]).toMatchObject({ seat: 3, me: true, ready: false })
    expect(joined.canStart).toBe(false)
    expect(overview(admin).invites).toEqual([])
    expect(summary(admin).invites).toBe(0)
    expect(overview().sentInvites).toEqual([])
    expect(data<LobbyMe>(request('GET', '/game/lobby/me', undefined, admin)).room?.id).toBe(room.id)
    // 邀请已删除：再次同意 404。
    expect(acceptInvite(room.id, admin).status).toBe(404)
    // 已在本房幂等：先邀请、再用房间号加入（邀请仍未删），再接受 → 200 且邀请删除。
    scenario('reset')
    scenario('reset', admin)
    befriend()
    const room2 = createRoom({ players: 2 })
    data(invite(room2.id, ADMIN_ID))
    expect(overview(admin).invites).toHaveLength(1)
    data<RoomView>(request('POST', '/game/lobby/rooms/join', { code: room2.code }, admin))
    // 入房后房间已满，邀请在列表中不再有效（ADR-04）；幂等接受仍返回房间视图并清理邀请行。
    expect(overview(admin).invites).toEqual([])
    const idempotent = data<RoomView>(acceptInvite(room2.id, admin))
    expect(idempotent).toMatchObject({ id: room2.id, mySeat: 2, seatsFilled: 2 })
    expect(acceptInvite(room2.id, admin).status).toBe(404)
  })

  it('忙碌占用 409 保留邀请，文案与直接加入一致；处理后可正常接受', () => {
    befriend()
    const hostRoom = createRoom({ players: 2 })
    const ownRoom = createRoom({ players: 2 }, admin)
    // 被邀请人正忙时仍允许发送（发送侧只提示，不阻断）。
    expect(data(invite(hostRoom.id, ADMIN_ID)).sentInvites).toHaveLength(1)
    const busy = acceptInvite(hostRoom.id, admin)
    expect(busy.status).toBe(409)
    expect(busy.body.msg).toContain(`你已在房间 ${ownRoom.code} 中`)
    expect(overview(admin).invites).toHaveLength(1)
    expect(overview().sentInvites).toHaveLength(1)
    // 离开自己的房间后即可接受。
    data(request('POST', `/game/rooms/${ownRoom.id}/leave`, undefined, admin))
    const joined = data<RoomView>(acceptInvite(hostRoom.id, admin))
    expect(joined).toMatchObject({ id: hostRoom.id, mySeat: 2, seatsFilled: 2 })
    expect(overview(admin).invites).toEqual([])
  })

  it('邀请失效：房间已开局/已满/已解散/非好友/拒绝后，接受或拒绝按契约 4xx 并关闭邀请', () => {
    befriend()
    // 房间已开局。
    const started = createRoom({ players: 2 })
    data(invite(started.id, ADMIN_ID))
    vi.advanceTimersByTime(6000)
    data(request('POST', `/game/rooms/${started.id}/start`))
    const startedAccept = acceptInvite(started.id, admin)
    expect(startedAccept.status).toBe(409)
    expect(startedAccept.body.msg).toContain('这间房间已经开局')
    expect(overview(admin).invites).toEqual([])
    // 房间已满（模拟客人后加入占满）。
    scenario('reset')
    befriend()
    const full = createRoom({ players: 2 })
    data(invite(full.id, ADMIN_ID))
    vi.advanceTimersByTime(6000)
    // 读取房间触发模拟客人加入（与页面轮询一致），占满 2 席。
    expect(data<RoomView>(request('GET', `/game/rooms/${full.id}`)).seatsFilled).toBe(2)
    const fullAccept = acceptInvite(full.id, admin)
    expect(fullAccept.status).toBe(409)
    expect(fullAccept.body.msg).toContain('房间已满')
    expect(overview(admin).invites).toEqual([])
    expect(acceptInvite(full.id, admin).status).toBe(404)
    // 房间已解散。
    scenario('reset')
    befriend()
    const dissolved = createRoom({ players: 2 })
    data(invite(dissolved.id, ADMIN_ID))
    data(request('POST', `/game/rooms/${dissolved.id}/leave`))
    const dissolvedAccept = acceptInvite(dissolved.id, admin)
    expect(dissolvedAccept.status).toBe(404)
    expect(dissolvedAccept.body.msg).toContain('房间不存在')
    expect(overview(admin).invites).toEqual([])
    // 删除好友：双方邀请与红点立即清除，再同意返回 404。
    scenario('reset')
    befriend()
    const removedFriend = createRoom({ players: 2 })
    data(invite(removedFriend.id, ADMIN_ID))
    expect(overview(admin).invites).toHaveLength(1)
    data(request('DELETE', `/game/friends/${PLAYER_ID}`, undefined, admin))
    expect(overview(admin).invites).toEqual([])
    expect(overview().sentInvites).toEqual([])
    expect(summary(admin)).toEqual({ incomingRequests: 0, invites: 0, pending: 0 })
    expect(acceptInvite(removedFriend.id, admin).status).toBe(404)
    // 拒绝邀请：关闭并减红点，再次拒绝/同意 404。
    scenario('reset')
    befriend()
    const rejectedRoom = createRoom({ players: 2 })
    data(invite(rejectedRoom.id, ADMIN_ID))
    const rejected = data(rejectInvite(rejectedRoom.id, admin))
    expect(rejected.invites).toEqual([])
    expect(rejected.summary.invites).toBe(0)
    expect(overview().sentInvites).toEqual([])
    expect(rejectInvite(rejectedRoom.id, admin).status).toBe(404)
    expect(acceptInvite(rejectedRoom.id, admin).status).toBe(404)
  })

  it('撤回邀请：邀请人（同时为房主）可撤回；非成员且非邀请人 404 不泄露；撤回后不可接受', () => {
    befriend()
    const room = createRoom({ players: 2 })
    data(invite(room.id, ADMIN_ID))
    // 被邀请人不是邀请人也不是房主 → 404，邀请保留。
    const unauthorized = request('DELETE', `/game/rooms/${room.id}/invites/${ADMIN_ID}`, undefined, admin)
    expect(unauthorized.status).toBe(404)
    expect(unauthorized.body.msg).toContain('邀请不存在或已失效')
    expect(overview(admin).invites).toHaveLength(1)
    // 邀请人撤回成功。
    const cancelled = data(request('DELETE', `/game/rooms/${room.id}/invites/${ADMIN_ID}`))
    expect(cancelled.sentInvites).toEqual([])
    expect(overview(admin).invites).toEqual([])
    expect(request('DELETE', `/game/rooms/${room.id}/invites/${ADMIN_ID}`).status).toBe(404)
    expect(acceptInvite(room.id, admin).status).toBe(404)
    expect(rejectInvite(room.id, admin).status).toBe(404)
    expect(request('DELETE', `/game/rooms/${room.id}/invites/abc`).status).toBe(400)
  })
})

describe('Presence 推断与重置', () => {
  it('IN_ROOM / IN_QUEUE / IN_MATCH / IDLE 随上下文变化，阈值与真实后端一致', () => {
    befriend()
    const presenceOfPlayer = () => overview(admin).friends[0]!.presence
    expect(presenceOfPlayer()).toBe('IDLE')
    // 在房间中（WAITING）。
    const room = createRoom({ players: 2 })
    expect(presenceOfPlayer()).toBe('IN_ROOM')
    // 90 秒未轮询视为离线 → IDLE；重新读取房间后恢复 IN_ROOM。
    vi.advanceTimersByTime(90001)
    expect(presenceOfPlayer()).toBe('IDLE')
    data<RoomView>(request('GET', `/game/rooms/${room.id}`))
    expect(presenceOfPlayer()).toBe('IN_ROOM')
    data(request('POST', `/game/rooms/${room.id}/leave`))
    expect(presenceOfPlayer()).toBe('IDLE')
    // 匹配中。
    data(request('POST', '/game/matchmaking', { gameType: 'GOMOKU', players: 2 }))
    expect(presenceOfPlayer()).toBe('IN_QUEUE')
    vi.advanceTimersByTime(90001)
    expect(presenceOfPlayer()).toBe('IDLE')
    expect(request('GET', '/game/matchmaking').status).toBe(404)
    // 联机对局中（2 名真实账号进行中的 MULTI 对局）。
    const matchRoom = createRoom({ players: 2 })
    data(request('POST', '/game/lobby/rooms/join', { code: matchRoom.code }, admin))
    data(request('POST', `/game/rooms/${matchRoom.id}/ready`, { ready: true }, admin))
    const started = data<{ matchId: string }>(request('POST', `/game/rooms/${matchRoom.id}/start`))
    expect(presenceOfPlayer()).toBe('IN_MATCH')
    expect(data<GameMatch>(request('GET', `/game/matches/${started.matchId}`, undefined, admin)).status).toBe('PLAYING')
    expect(data<SessionSummary[]>(request('GET', '/game/sessions')).some((item) => item.matchId === started.matchId)).toBe(true)
    // 对局结束后玩家回到空闲。
    data(request('POST', `/game/matches/${started.matchId}/abandon`))
    expect(presenceOfPlayer()).toBe('IDLE')
  })

  it('重置清除该用户的好友、申请与邀请关系（双方），保留房间种子', () => {
    befriend()
    const room = createRoom({ players: 2 }, admin)
    data(invite(room.id, PLAYER_ID, admin))
    expect(overview(player).friends).toHaveLength(1)
    expect(overview(player).invites).toHaveLength(1)
    scenario('reset', admin)
    expect(overview(admin)).toMatchObject({ friends: [], incoming: [], outgoing: [], invites: [], sentInvites: [], summary: { incomingRequests: 0, invites: 0, pending: 0 } })
    expect(overview(player)).toMatchObject({ friends: [], incoming: [], outgoing: [], invites: [], sentInvites: [], summary: { incomingRequests: 0, invites: 0, pending: 0 } })
    // 房间种子仍在（两个公开种子房）。
    expect(data<{ total: number }>(request('GET', '/game/lobby/rooms')).total).toBe(2)
    // 重置后可以重新发起申请（关系已清空）。
    expect(data(requestFriend(ADMIN_ID)).summary.pending).toBe(1)
  })

  it('好友端点需要登录；上限常量与契约一致（两个模拟账号无法触达真实上限）', () => {
    expect(service.handle({ method: 'GET', path: '/dev-api/game/friends' }).status).toBe(401)
    expect(service.handle({ method: 'GET', path: '/dev-api/game/friends/summary' }).status).toBe(401)
    expect(service.handle({ method: 'POST', path: '/dev-api/game/friends/requests', body: { userId: 1 } }).status).toBe(401)
    expect(FRIEND_LIMITS).toEqual({ maxFriends: 200, maxPendingRequests: 100, maxPendingInvites: 100, maxSearchResults: 20, maxKeyword: 64 })
    for (const path of ['/game/friends/unknown', '/game/friends/invites/x/other']) expect(request('GET', path).status).toBe(404)
    expect(request('POST', '/game/friends/requests/1/other').status).toBe(404)
  })
})
