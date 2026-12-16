import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createGameMockService } from '../src/mocks/service'
import type { MockResponse } from '../src/mocks/protocol'
import type { GameCall, GameMatch, GameState, GameType } from '../src/types/game'
import type {
  EnqueueResult, HistoryPage, HistoryStats, Leaderboard, LobbyMe, QueueHeartbeat, RoomPage, RoomView, SessionSummary,
} from '../src/types/lobby'

let service: ReturnType<typeof createGameMockService>
let admin: string
let player: string
const data = <T>(response: MockResponse): T => {
  expect(response.status, response.body.msg).toBe(200)
  expect(response.body).toMatchObject({ code: 200, simulated: true })
  return response.body.data as T
}
const request = (method: string, path: string, body?: unknown, token = player) => service.handle({ method, path: `/dev-api${path}`, body, authorization: `Bearer ${token}` })
const login = (username: string) => String(service.handle({ method: 'POST', path: '/dev-api/login', body: { username, password: 'mock123' } }).body.token)
const createRoom = (body: Record<string, unknown> = {}, token = player) => data<RoomView>(request('POST', '/game/lobby/rooms', { gameType: 'GOMOKU', visibility: 'PRIVATE', players: 2, aiFill: false, ...body }, token))
const room = (id: string, token = player) => data<RoomView>(request('GET', `/game/rooms/${id}`, undefined, token))
const join = (code: string, token = player) => request('POST', '/game/lobby/rooms/join', { code }, token)
const lobbyMe = (token = player) => data<LobbyMe>(request('GET', '/game/lobby/me', undefined, token))
const scenario = (scene: string, token = player) => data(request('POST', '/__mock/scenario', { scenario: scene }, token))

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2026-12-13T12:00:00Z'))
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

describe('大厅房间列表与目录元数据', () => {
  it('两个种子公开房不同游戏与人数，保留前导 0，支持筛选与分页', () => {
    const page = data<RoomPage>(request('GET', '/game/lobby/rooms'))
    expect(page.total).toBe(2)
    expect(page.rows.map((row) => row.code)).toEqual(['482916', '012345'])
    expect(page.rows[0]).toMatchObject({ gameType: 'AEROPLANE', players: 4, joined: 2, status: 'WAITING', joinable: true })
    expect(page.rows[1]).toMatchObject({ code: '012345', gameType: 'XIANGQI', players: 2, joined: 1, variantLabel: '' })
    expect(data<RoomPage>(request('GET', '/game/lobby/rooms?gameType=XIANGQI')).rows.map((row) => row.code)).toEqual(['012345'])
    const paged = data<RoomPage>(request('GET', '/game/lobby/rooms?page=2&pageSize=1'))
    expect(paged).toMatchObject({ total: 2, page: 2, pageSize: 1 })
    expect(paged.rows).toHaveLength(1)
    for (const path of ['/game/lobby/rooms?gameType=WEREWOLF', '/game/lobby/rooms?gameType=ADVENTURE', '/game/lobby/rooms?pageSize=0', '/game/lobby/rooms?page=abc']) {
      expect(request('GET', path).status).toBe(400)
    }
  })

  it('目录补全八款引擎游戏与文字冒险，狼人杀不可联机、冒险不设榜', () => {
    const catalog = data<{ type: string; multiplayer: { available: boolean; reason: string; players: number[]; ranked: boolean } }[]>(request('GET', '/game/catalog'))
    expect(catalog.map((game) => game.type)).toEqual(['GOMOKU', 'DOUDIZHU', 'AEROPLANE', 'MONOPOLY', 'XIANGQI', 'GO', 'CHECKERS', 'WEREWOLF', 'ADVENTURE'])
    expect(catalog.find((game) => game.type === 'WEREWOLF')?.multiplayer).toMatchObject({ available: false, reason: '联机修复中', players: [6, 8], ranked: true })
    expect(catalog.find((game) => game.type === 'ADVENTURE')?.multiplayer).toMatchObject({ available: false, ranked: false })
    expect(catalog.find((game) => game.type === 'GO')?.multiplayer).toMatchObject({ available: true, players: [2], ranked: true })
  })
})

describe('创建、加入与一房一上下文', () => {
  it('创建私有房后进入房间；私有房不进列表，可凭 6 位号码加入', () => {
    const created = createRoom({ variant: '', aiFill: false })
    expect(created).toMatchObject({ status: 'WAITING', visibility: 'PRIVATE', amHost: true, amMember: true, mySeat: 1, myReady: true, seatsFilled: 1, seatsEmpty: 1 })
    expect(created.members).toHaveLength(2)
    expect(created.members[0]).toMatchObject({ seat: 1, host: true, me: true, ready: true, online: true })
    expect(created.members[1]).toBeNull()
    expect(data<RoomPage>(request('GET', '/game/lobby/rooms')).rows.some((row) => row.id === created.id)).toBe(false)
    expect(lobbyMe().room?.id).toBe(created.id)

    const joined = data<RoomView>(join(created.code, admin))
    expect(joined).toMatchObject({ amHost: false, mySeat: 2, myReady: false, seatsFilled: 2, canStart: false })
    expect(joined.members[1]).toMatchObject({ seat: 2, me: true, ready: false })
    expect(request('POST', '/game/lobby/rooms', { gameType: 'XIANGQI', visibility: 'PUBLIC', players: 2, aiFill: false }, admin).status).toBe(409)
    expect(request('POST', '/game/lobby/rooms/join', { code: created.code }, admin).status).toBe(200)
  })

  it('前导 0 房间号原样加入；不存在、已满、已开局的错误分开', () => {
    expect(request('POST', '/game/lobby/rooms/join', { code: 48291 }).status).toBe(400)
    expect(request('POST', '/game/lobby/rooms/join', { code: ' 48291' }).status).toBe(400)
    expect(request('POST', '/game/lobby/rooms/join', { code: '999999' }).status).toBe(404)
    const leading = data<RoomView>(join('012345'))
    expect(leading).toMatchObject({ code: '012345', gameType: 'XIANGQI', mySeat: 2 })
    expect(lobbyMe().room?.code).toBe('012345')
    expect(request('POST', '/game/lobby/rooms/join', { code: '012345' }, admin).status).toBe(409)

    scenario('reset')
    const full = createRoom({ gameType: 'AEROPLANE', players: 2 })
    vi.advanceTimersByTime(6000)
    scenario('reset', admin)
    expect(request('POST', '/game/lobby/rooms/join', { code: full.code }, admin).status).toBe(409)

    scenario('reset')
    const open = createRoom({ gameType: 'AEROPLANE', players: 2, aiFill: false })
    vi.advanceTimersByTime(6000)
    expect(room(open.id).members.filter((member) => member).length).toBe(2)
    expect(data<{ matchId: string }>(request('POST', `/game/rooms/${open.id}/start`)).matchId).toMatch(/^simulated-lobby-match-/)
    scenario('reset', admin)
    expect(request('POST', '/game/lobby/rooms/join', { code: open.code }, admin).status).toBe(409)
  })
})

describe('房间准备、AI 补位、开局与离开', () => {
  it('准备状态可切换，房主恒准备；6 秒后模拟玩家加入并准备，开局生成多人视图', () => {
    const created = createRoom({ gameType: 'GOMOKU', players: 2, aiFill: false })
    expect(request('POST', `/game/rooms/${created.id}/start`).status).toBe(409)
    expect(room(created.id).startBlockedCode).toBe('NOT_ENOUGH_PLAYERS')
    vi.advanceTimersByTime(5999)
    expect(room(created.id).members.filter((member) => member).length).toBe(1)
    vi.advanceTimersByTime(1)
    const filled = room(created.id)
    expect(filled.startBlockedCode).toBeNull()
    expect(filled.canStart).toBe(true)
    expect(filled.members[1]).toMatchObject({ name: '玩家二号', ready: true, online: true, host: false })

    const started = data<{ matchId: string }>(request('POST', `/game/rooms/${created.id}/start`))
    expect(room(created.id)).toMatchObject({ status: 'PLAYING', matchId: started.matchId })
    const match = data<GameMatch>(request('GET', `/game/matches/${started.matchId}`))
    expect(match).toMatchObject({ arena: 'MULTI', mySeat: expect.any(Number), offlineSeconds: 120, turnSeconds: 180, job: null, autopilot: null, simulated: true })
    expect(match.turnDeadline).toEqual(expect.any(String))
    expect(match.seats).toHaveLength(2)
    expect(match.seats.every((seat) => ['SELF', 'HUMAN', 'SYSTEM', 'AI'].includes(seat.control ?? ''))).toBe(true)
    expect(match.seats.every((seat) => seat.offlineSince === null)).toBe(true)
    expect(request('GET', `/game/matches/${started.matchId}`, undefined, admin).status).toBe(404)
  })

  it('仅房主可切换 AI 补位与取消倒计时；成员被拒绝', () => {
    const created = createRoom({ gameType: 'XIANGQI', players: 2, aiFill: false })
    data<RoomView>(join(created.code, admin))
    expect(request('POST', `/game/rooms/${created.id}/ai-fill`, { enabled: true }, admin).status).toBe(403)
    expect(request('POST', `/game/rooms/${created.id}/start`, undefined, admin).status).toBe(403)
    expect(data<RoomView>(request('POST', `/game/rooms/${created.id}/ai-fill`, { enabled: true })).aiFill).toBe(true)
    expect(data<RoomView>(request('POST', `/game/rooms/${created.id}/ready`, { ready: true }, admin)).myReady).toBe(true)
  })

  it('房主离开转移给最早成员；最后一人离开解散房间', () => {
    const created = createRoom({ gameType: 'GOMOKU', players: 2, aiFill: false })
    data<RoomView>(join(created.code, admin))
    const first = data<{ status: string; roomDeleted: boolean; hostTransferred: boolean }>(request('POST', `/game/rooms/${created.id}/leave`))
    expect(first).toMatchObject({ status: 'LEFT', roomDeleted: false, hostTransferred: true })
    const transferred = room(created.id, admin)
    expect(transferred.amHost).toBe(true)
    expect(transferred.members[1]).toMatchObject({ name: '模拟管理员（simulated）', host: true, me: true })
    const last = data<{ status: string; roomDeleted: boolean; hostTransferred: boolean }>(request('POST', `/game/rooms/${created.id}/leave`, undefined, admin))
    expect(last).toMatchObject({ status: 'LEFT', roomDeleted: true, hostTransferred: false })
    expect(lobbyMe(admin).room).toBeNull()
  })

  it('离线超时场景把本人移出并留下墓碑，房主转移给模拟成员', () => {
    const created = createRoom({ gameType: 'GOMOKU', players: 2, aiFill: false })
    vi.advanceTimersByTime(6000)
    expect(room(created.id).members.filter((member) => member).length).toBe(2)
    scenario('lobby-offline')
    expect(request('GET', `/game/rooms/${created.id}`).status).toBe(404)
    expect(lobbyMe().lastRoom).toMatchObject({ code: created.code, reason: 'REMOVED' })
    expect(lobbyMe().room).toBeNull()
  })

  it('单人练习房：1 真人 + AI 补位开局恒为 MULTI，放弃按单人放弃记未完成且不计分', () => {
    scenario('lobby-no-join')
    const created = createRoom({ gameType: 'GOMOKU', players: 2, aiFill: true })
    vi.advanceTimersByTime(6000)
    expect(room(created.id).members.filter((member) => member).length).toBe(1)
    const started = data<{ matchId: string }>(request('POST', `/game/rooms/${created.id}/start`))
    const match = data<GameMatch>(request('GET', `/game/matches/${started.matchId}`))
    // 对齐真实后端：1 真人 + AI 补位的房间局 arena 恒 MULTI，但真实参与者仅 1 人 → 不计分、不能配置。
    expect(match).toMatchObject({ arena: 'MULTI', offlineSeconds: 120, turnSeconds: 180, rated: null, canConfigure: false, myOutcome: null })
    expect(match.seats).toHaveLength(2)
    expect(match.seats[0]).toMatchObject({ control: 'SELF', avatar: null, human: true })
    expect(match.seats[1]).toMatchObject({ control: 'AI', avatar: 'orbit', human: false })
    for (const [path, msg] of [['settings', '多人对局不支持回合设置'], ['autopilot', '多人对局不支持 AI 托管']] as const) {
      const response = request('POST', `/game/matches/${started.matchId}/${path}`, { expectedVersion: match.version })
      expect(response.status).toBe(409)
      expect(response.body.msg).toContain(msg)
    }
    const abandoned = data<GameMatch>(request('POST', `/game/matches/${started.matchId}/abandon`))
    expect(abandoned).toMatchObject({ status: 'ABANDONED', myOutcome: 'UNFINISHED', endReason: 'ABANDONED', rated: false, unratedReason: 'SINGLE_HUMAN' })
    const history = data<HistoryPage>(request('GET', '/game/history?gameType=GOMOKU'))
    expect(history.rows.find((row) => row.id === started.matchId)).toMatchObject({
      arena: 'MULTI', status: 'ABANDONED', outcome: 'UNFINISHED', endReason: 'ABANDONED', rated: false, unratedReason: 'SINGLE_HUMAN', opponents: [],
    })
  })
})

describe('匹配队列', () => {
  it('入队先排队，3 秒后配对进房，10 秒倒计时后自动开局', () => {
    const queued = data<EnqueueResult>(request('POST', '/game/matchmaking', { gameType: 'GOMOKU', players: 2 }))
    expect(queued).toMatchObject({ status: 'QUEUED', room: null })
    if (queued.status !== 'QUEUED') throw new Error('未入队')
    expect(queued.queue).toMatchObject({ status: 'QUEUED', gameType: 'GOMOKU', players: 2, poolSize: 1, hidden: false })
    vi.advanceTimersByTime(2000)
    expect(data<QueueHeartbeat>(request('GET', '/game/matchmaking'))).toMatchObject({ status: 'QUEUED' })
    vi.advanceTimersByTime(1000)
    const matched = data<QueueHeartbeat>(request('GET', '/game/matchmaking'))
    expect(matched.status).toBe('MATCHED')
    if (matched.status !== 'MATCHED') throw new Error('未配对')
    expect(matched.room).toMatchObject({ status: 'COUNTDOWN', aiFill: true, seatsFilled: 2 })
    expect(matched.room.autoStartSeconds).toBe(10)
    expect(lobbyMe().room?.id).toBe(matched.room.id)
    vi.advanceTimersByTime(10000)
    const playing = room(matched.room.id)
    expect(playing.status).toBe('PLAYING')
    expect(playing.matchId).toMatch(/^simulated-lobby-match-/)
  })

  it('倒计时期间离开页面会取消自动开局，回到等待房', () => {
    data<EnqueueResult>(request('POST', '/game/matchmaking', { gameType: 'XIANGQI', players: 2 }))
    vi.advanceTimersByTime(3000)
    const matched = data<QueueHeartbeat>(request('GET', '/game/matchmaking'))
    if (matched.status !== 'MATCHED') throw new Error('未配对')
    expect(room(matched.room.id).status).toBe('COUNTDOWN')
    expect(data<RoomView>(request('GET', `/game/rooms/${matched.room.id}?hidden=1`)).status).toBe('COUNTDOWN')
    vi.advanceTimersByTime(10000)
    const waiting = room(matched.room.id)
    expect(waiting.status).toBe('WAITING')
    expect(waiting.autoStartSeconds).toBeNull()
  })

  it('取消与配对并发：先配对则返回 MATCHED；未配对则 CANCELLED；离线超时出队', () => {
    data<EnqueueResult>(request('POST', '/game/matchmaking', { gameType: 'GOMOKU', players: 2 }))
    vi.advanceTimersByTime(3000)
    const matched = data<{ status: string; room?: RoomView }>(request('DELETE', '/game/matchmaking'))
    expect(matched.status).toBe('MATCHED')
    expect(matched.room?.status).toBe('COUNTDOWN')

    scenario('reset')
    data<EnqueueResult>(request('POST', '/game/matchmaking', { gameType: 'AEROPLANE', players: 2 }))
    expect(data<{ status: string }>(request('DELETE', '/game/matchmaking'))).toMatchObject({ status: 'CANCELLED' })
    data<EnqueueResult>(request('POST', '/game/matchmaking', { gameType: 'AEROPLANE', players: 2 }))
    vi.advanceTimersByTime(90001)
    expect(request('GET', '/game/matchmaking').status).toBe(404)
  })
})

describe('排行榜', () => {
  it('天梯与定级中、分页、人机榜与空榜', () => {
    const rated = data<Leaderboard>(request('GET', '/game/leaderboard?gameType=GOMOKU'))
    expect(rated).toMatchObject({ gameType: 'GOMOKU', board: 'RATED', total: 6, page: 1, pageSize: 20, minRatedGames: 5 })
    expect(rated.me).toMatchObject({ provisional: true, rank: null, rating: 1236, ratedGames: 3, remaining: 2, minRatedGames: 5 })
    expect(rated.rows[0]).toMatchObject({ rank: 1, rating: 1382, aiWins: null, me: false })
    const paged = data<Leaderboard>(request('GET', '/game/leaderboard?gameType=GOMOKU&page=2&pageSize=2'))
    expect(paged.rows.map((row) => row.rank)).toEqual([3, 4])

    const adminBoard = data<Leaderboard>(request('GET', '/game/leaderboard?gameType=GOMOKU&pageSize=50', undefined, admin))
    expect(adminBoard.me).toMatchObject({ provisional: false, ratedGames: 6 })
    expect(adminBoard.me.rank).toBeGreaterThan(0)
    expect(adminBoard.rows.find((row) => row.me)?.rank).toBe(adminBoard.me.rank)

    const ai = data<Leaderboard>(request('GET', '/game/leaderboard?gameType=GOMOKU&board=AI'))
    expect(ai.rows.every((row) => row.rating === null && row.aiWins !== null)).toBe(true)
    expect(ai.me.aiWins).toBe(4)
    expect(ai.me.rating).toBeNull()

    const empty = data<Leaderboard>(request('GET', '/game/leaderboard?gameType=CHECKERS'))
    expect(empty).toMatchObject({ total: 0, rows: [] })
    for (const path of ['/game/leaderboard', '/game/leaderboard?gameType=ADVENTURE', '/game/leaderboard?gameType=UNKNOWN', '/game/leaderboard?gameType=GOMOKU&board=BAD', '/game/leaderboard?gameType=GOMOKU&pageSize=0']) {
      expect(request('GET', path).status).toBe(400)
    }
  })

  it('天梯、定级与人机榜按游戏隔离：XIANGQI 无记录按 1200 定级中且不注入 GOMOKU 数值', () => {
    const xiangqi = data<Leaderboard>(request('GET', '/game/leaderboard?gameType=XIANGQI'))
    expect(xiangqi.me).toMatchObject({ rating: 1200, ratedGames: 0, played: 0, wins: 0, aiWins: null, provisional: true, rank: null, remaining: 5, minRatedGames: 5 })
    expect(xiangqi.total).toBe(4)
    expect(xiangqi.rows.some((row) => row.me)).toBe(false)
    const xiangqiAi = data<Leaderboard>(request('GET', '/game/leaderboard?gameType=XIANGQI&board=AI'))
    expect(xiangqiAi.me).toMatchObject({ played: 0, wins: 0, aiWins: 0, provisional: true, rating: null, rank: null })
    expect(xiangqiAi.rows).toHaveLength(2)
    expect(xiangqiAi.rows.every((row) => row.aiWins !== null && row.rating === null)).toBe(true)
    const adminXiangqi = data<Leaderboard>(request('GET', '/game/leaderboard?gameType=XIANGQI&pageSize=50', undefined, admin))
    expect(adminXiangqi.me).toMatchObject({ rating: 1200, ratedGames: 0, provisional: true, rank: null })
    expect(adminXiangqi.rows.some((row) => row.me)).toBe(false)
    const checkersAi = data<Leaderboard>(request('GET', '/game/leaderboard?gameType=CHECKERS&board=AI'))
    expect(checkersAi).toMatchObject({ total: 0, rows: [] })
    expect(checkersAi.me).toMatchObject({ played: 0, aiWins: 0, provisional: true, rank: null })
  })
})

describe('历史与统计', () => {
  it('服务端分页与筛选（结果/模式/游戏/关键词），进行中与冒险行字段自洽', () => {
    const all = data<HistoryPage>(request('GET', '/game/history'))
    expect(all.total).toBe(6)
    expect(all.rows.every((row) => ['WIN', 'LOSS', 'DRAW', 'UNFINISHED', null].includes(row.outcome))).toBe(true)
    const paged = data<HistoryPage>(request('GET', '/game/history?page=2&pageSize=2'))
    expect(paged).toMatchObject({ total: 6, page: 2, pageSize: 2 })
    expect(paged.rows).toHaveLength(2)
    expect(data<HistoryPage>(request('GET', '/game/history?outcome=WIN')).rows.map((row) => row.gameType)).toEqual(['XIANGQI'])
    expect(data<HistoryPage>(request('GET', '/game/history?arena=MULTI')).rows).toHaveLength(2)
    expect(data<HistoryPage>(request('GET', '/game/history?gameType=ADVENTURE')).rows[0]).toMatchObject({ title: '雾港来信', chapter: 2, mySeat: null, seatCount: null, moveCount: null })
    expect(data<HistoryPage>(request('GET', '/game/history?status=PLAYING')).rows).toHaveLength(1)
    expect(data<HistoryPage>(request('GET', '/game/history?keyword=雾港')).rows[0].id).toBe('simulated-adventure')
    expect(data<HistoryPage>(request('GET', '/game/history?keyword=玩家二号')).rows.length).toBeGreaterThan(0)
    for (const path of ['/game/history?pageSize=0', '/game/history?page=0', `/game/history?keyword=${'x'.repeat(65)}`, '/game/history?status=UNKNOWN', '/game/history?outcome=UNKNOWN', '/game/history?arena=UNKNOWN', '/game/history?gameType=UNKNOWN']) {
      expect(request('GET', path).status).toBe(400)
    }
  })

  it('统计区分人机与联机、恒为八项且不含文字冒险', () => {
    const stats = data<HistoryStats>(request('GET', '/game/history/stats'))
    expect(stats.games).toHaveLength(8)
    expect(stats.games.map((game) => game.gameType)).toEqual(['GOMOKU', 'DOUDIZHU', 'AEROPLANE', 'MONOPOLY', 'XIANGQI', 'GO', 'CHECKERS', 'WEREWOLF'])
    expect(stats.total).toMatchObject({ played: 3, wins: 1, losses: 1, draws: 1, unfinished: 1 })
    expect(stats.solo).toMatchObject({ played: 1, losses: 1, unfinished: 1 })
    expect(stats.multi).toMatchObject({ played: 2, wins: 1, draws: 1 })
    expect(stats.games.find((game) => game.gameType === 'GOMOKU')?.solo.played).toBe(0)
  })

  it('种子回放：可回放行点开 200 且与历史一致，不可回放行不提供入口', () => {
    const all = data<HistoryPage>(request('GET', '/game/history?pageSize=100'))
    expect(all.rows.filter((row) => row.replayable).map((row) => row.id).sort()).toEqual(['simulated-history-aeroplane', 'simulated-history-xiangqi'])
    expect(all.rows.filter((row) => ['simulated-history-doudizhu', 'simulated-history-monopoly', 'simulated-session-solo'].includes(row.id)).every((row) => !row.replayable)).toBe(true)
    const xq = all.rows.find((row) => row.id === 'simulated-history-xiangqi')!
    const xqReplay = data<{ match: GameMatch; frames: GameState[]; events: { seq: number; eventType: string }[] }>(request('GET', '/game/matches/simulated-history-xiangqi/replay'))
    expect(xqReplay.events).toHaveLength(xqReplay.frames.length)
    expect(xqReplay.events.every((event, index) => index === 0 || event.seq > xqReplay.events[index - 1]!.seq)).toBe(true)
    expect(xqReplay.events[0]).toMatchObject({ seq: 0, eventType: 'INITIAL' })
    expect(xqReplay.frames.every((frame) => frame.type === 'XIANGQI')).toBe(true)
    const xqMatch = data<GameMatch>(request('GET', '/game/matches/simulated-history-xiangqi'))
    expect(xqMatch).toMatchObject({ status: 'FINISHED', arena: 'MULTI', myOutcome: 'WIN', endReason: 'NORMAL', rated: true, ratingDelta: 18, ratingAfter: 1254, mySeat: 0, unratedReason: null })
    expect(xqMatch.state.finished).toBe(true)
    expect(xqReplay.match).toEqual(xqMatch)
    expect(xq).toMatchObject({
      arena: 'MULTI', source: 'ROOM', outcome: xqMatch.myOutcome, endReason: xqMatch.endReason, moveCount: xqReplay.events.length - 1,
      rated: xqMatch.rated, ratingDelta: xqMatch.ratingDelta, ratingAfter: xqMatch.ratingAfter, mySeat: xqMatch.mySeat, replayable: true,
    })
    const plane = all.rows.find((row) => row.id === 'simulated-history-aeroplane')!
    const planeReplay = data<{ match: GameMatch; frames: GameState[]; events: { seq: number; randomEvent?: { dice?: number } }[] }>(request('GET', '/game/matches/simulated-history-aeroplane/replay'))
    expect(planeReplay.events).toHaveLength(planeReplay.frames.length)
    expect(planeReplay.events.every((event, index) => index === 0 || event.seq > planeReplay.events[index - 1]!.seq)).toBe(true)
    expect(planeReplay.frames.every((frame) => frame.type === 'AEROPLANE')).toBe(true)
    expect(planeReplay.events.filter((event) => event.randomEvent?.dice != null).length).toBeGreaterThan(0)
    const planeMatch = data<GameMatch>(request('GET', '/game/matches/simulated-history-aeroplane'))
    expect(planeMatch).toMatchObject({ status: 'FINISHED', arena: 'SOLO', myOutcome: 'LOSS', endReason: 'NORMAL', rated: false, ratingDelta: null, unratedReason: 'SINGLE_HUMAN', mySeat: 0 })
    expect(planeMatch.state.finished).toBe(true)
    expect(plane).toMatchObject({
      arena: 'SOLO', source: null, outcome: 'LOSS', endReason: 'NORMAL', moveCount: planeReplay.events.length - 1,
      rated: false, unratedReason: 'SINGLE_HUMAN', opponents: [], opponentCount: 0, replayable: true,
    })
    for (const id of ['simulated-history-doudizhu', 'simulated-history-monopoly']) expect(request('GET', `/game/matches/${id}/replay`).status).toBe(404)
    expect(request('GET', '/game/matches/simulated-history-xiangqi', undefined, admin).status).toBe(404)
    expect(data<HistoryPage>(request('GET', '/game/history', undefined, admin)).rows.some((row) => row.replayable)).toBe(false)
  })

  it('重置恢复种子历史与可回放种子对局，清理新建记录', () => {
    scenario('reset')
    const history = data<HistoryPage>(request('GET', '/game/history?pageSize=100'))
    expect(history.total).toBe(6)
    expect(history.rows.filter((row) => row.replayable).map((row) => row.id).sort()).toEqual(['simulated-history-aeroplane', 'simulated-history-xiangqi'])
    expect(data<GameMatch>(request('GET', '/game/matches/simulated-history-xiangqi')).myOutcome).toBe('WIN')
    expect(data<GameMatch>(request('GET', '/game/matches/simulated-session-solo'))).toMatchObject({ status: 'PLAYING', arena: 'SOLO' })
    const replay = data<{ frames: GameState[]; events: unknown[] }>(request('GET', '/game/matches/simulated-history-xiangqi/replay'))
    expect(replay.frames).toHaveLength(replay.events.length)
  })
})

describe('会话与多人对局视图', () => {
  it('会话按联机优先、轮到我优先排序；单人局也出现在会话中', () => {
    const sessions = data<SessionSummary[]>(request('GET', '/game/sessions', undefined, admin))
    expect(sessions.slice(0, 2).map((session) => [session.arena, session.myTurn])).toEqual([['MULTI', true], ['MULTI', false]])
    expect(sessions[2]).toMatchObject({ arena: 'SOLO', myTurn: true })
    expect(sessions.every((session) => session.status === 'PLAYING')).toBe(true)

    const solo = data<GameMatch>(request('POST', '/game/matches', { commandId: 'session-solo', gameType: 'GOMOKU', agents: [{ name: '搭档', avatar: 'orbit', personality: '稳健', description: '', difficulty: 2, textModelId: null, decisionModelId: null }], firstPlayer: 'HUMAN', mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false }))
    const mine = data<SessionSummary[]>(request('GET', '/game/sessions'))
    expect(mine.some((session) => session.matchId === solo.id)).toBe(true)
  })

  it('多人视图含席位控制、在线与截止时间；系统回合由本地策略推进且不产生模型调用', () => {
    // 固定随机接近 1：洗牌不交换，房主保持在 0 号席并先手，才能验证玩家动作。
    service.dispose()
    service = createGameMockService({ random: () => 0.999 })
    admin = login('mock-admin')
    player = login('mock-player')
    const created = createRoom({ gameType: 'GOMOKU', players: 2, aiFill: false })
    vi.advanceTimersByTime(6000)
    const started = data<{ matchId: string }>(request('POST', `/game/rooms/${created.id}/start`))
    let match = data<GameMatch>(request('GET', `/game/matches/${started.matchId}`))
    expect(match).toMatchObject({ arena: 'MULTI', offlineSeconds: 120, turnSeconds: 180, myOutcome: null, rated: null, job: null })
    expect(match.humanSeat).toBe(0)
    expect(match.state.turn).toBe(0)
    expect(match.seats.map((seat) => seat.control)).toContain('SELF')
    expect(match.seats.every((seat) => seat.online !== undefined && seat.offlineSince !== undefined && seat.hosted !== undefined)).toBe(true)
    const before = match.version
    if (match.turnAutomated) {
      match = data<GameMatch>(request('POST', `/game/matches/${match.id}/ai-turns`, { expectedVersion: match.version }))
      expect(match.version).toBe(before + 1)
      expect(match.moves[0]?.source).toMatch(/LOCAL|TIMEOUT|SYSTEM/)
    } else {
      const row = match.humanSeat === 0 ? 7 : 8
      match = data<GameMatch>(request('POST', `/game/matches/${match.id}/actions`, { commandId: 'multi-action', expectedVersion: match.version, action: { type: 'PLACE', row, col: 7 } }))
      expect(match.version).toBe(before + 1)
      expect(match.moves[0]?.source).toBe('HUMAN')
    }
    expect(data<GameCall[]>(request('GET', '/monitor/gameAi/calls', undefined, admin))).toEqual([])
    expect(request('POST', `/game/matches/${match.id}/settings`, { expectedVersion: match.version }).status).toBe(409)
    expect(request('POST', `/game/matches/${match.id}/autopilot`, { expectedVersion: match.version, enabled: true }).status).toBe(409)
  })

  it('1 真人 + 模拟客人：模拟真人席位按 AI 展示且自动推进到终局，写历史与回放', () => {
    service.dispose()
    service = createGameMockService({ random: () => 0.999 })
    admin = login('mock-admin')
    player = login('mock-player')
    const created = createRoom({ gameType: 'GOMOKU', players: 2, aiFill: false })
    vi.advanceTimersByTime(6000)
    const started = data<{ matchId: string }>(request('POST', `/game/rooms/${created.id}/start`))
    let match = data<GameMatch>(request('GET', `/game/matches/${started.matchId}`))
    expect(match).toMatchObject({ arena: 'MULTI', status: 'PLAYING', version: 0 })
    expect(match.seats[0]).toMatchObject({ seat: 0, control: 'SELF', human: true, avatar: null, online: true })
    expect(match.seats[1]).toMatchObject({ seat: 1, name: '玩家二号', control: 'AI', human: true, online: true })
    expect(match.turnAutomated).toBe(false)
    let guestMoves = 0
    let guard = 0
    while (match.status === 'PLAYING' && guard < 300) {
      guard += 1
      if (match.turnAutomated) {
        // 轮到模拟真人：由可见页面轮询 ai-turns 用本地策略推进，不产生模型调用。
        expect(match.seats[match.state.turn]?.control).toBe('AI')
        const before = match.version
        match = data<GameMatch>(request('POST', `/game/matches/${match.id}/ai-turns`, { expectedVersion: match.version }))
        expect(match.version).toBeGreaterThan(before)
        expect(match.moves.at(-1)?.source).toBe('LOCAL')
        expect(match.moves.at(-1)?.hosted).toBeUndefined()
        guestMoves += 1
      } else {
        const empty = (match.state.board ?? []).flatMap((line, row) => line.flatMap((cell, col) => cell === 0 ? [{ row, col }] : []))
        expect(empty.length).toBeGreaterThan(0)
        const cell = empty[0]!
        match = data<GameMatch>(request('POST', `/game/matches/${match.id}/actions`, {
          commandId: `auto-${match.version}`, expectedVersion: match.version, action: { type: 'PLACE', row: cell.row, col: cell.col },
        }))
      }
    }
    expect(match.status).toBe('FINISHED')
    expect(guestMoves).toBeGreaterThan(0)
    expect(['WIN', 'LOSS', 'DRAW']).toContain(match.myOutcome)
    expect(match.rated).toBe(false)
    expect(match.unratedReason).toBe('SINGLE_HUMAN')
    // 1 真人 + 模拟客人没有真实对手，天梯不计分也不产生模型调用。
    expect(data<GameCall[]>(request('GET', '/monitor/gameAi/calls', undefined, admin))).toEqual([])
    const history = data<HistoryPage>(request('GET', '/game/history?gameType=GOMOKU'))
    const row = history.rows.find((item) => item.id === started.matchId)!
    expect(row).toMatchObject({
      arena: 'MULTI', source: 'ROOM', status: 'FINISHED', outcome: match.myOutcome, endReason: 'NORMAL',
      rated: false, unratedReason: 'SINGLE_HUMAN', replayable: true, mySeat: match.humanSeat, seatCount: 2,
    })
    expect(row.ratingDelta).toBeNull()
    // 结束后按完整着法回放：events seq 严格递增且与 frames 等长。
    const replay = data<{ frames: unknown[]; events: { seq: number; eventType: string }[]; match: GameMatch }>(request('GET', `/game/matches/${started.matchId}/replay`))
    expect(replay.frames).toHaveLength(replay.events.length)
    expect(replay.events[0]).toMatchObject({ seq: 0, eventType: 'INITIAL' })
    expect(replay.events.every((event, index) => index === 0 || event.seq > replay.events[index - 1]!.seq)).toBe(true)
    expect(replay.match).toMatchObject({ status: 'FINISHED', myOutcome: match.myOutcome })
    expect(data<HistoryPage>(request('GET', '/game/history?gameType=GOMOKU')).rows.filter((item) => item.id === started.matchId)).toHaveLength(1)
  })

  it('2 名真实账号：退出即判负结束，离开方负、留守方胜并写天梯积分与历史', () => {
    const created = createRoom({ gameType: 'GOMOKU', players: 2, aiFill: false })
    data<RoomView>(join(created.code, admin))
    data<RoomView>(request('POST', `/game/rooms/${created.id}/ready`, { ready: true }, admin))
    const started = data<{ matchId: string }>(request('POST', `/game/rooms/${created.id}/start`))
    const ended = data<GameMatch>(request('POST', `/game/matches/${started.matchId}/abandon`))
    expect(ended).toMatchObject({ status: 'FINISHED', myOutcome: 'LOSS', endReason: 'SELF_LEFT', rated: true, ratingDelta: -16, ratingAfter: 1220 })
    expect(ended.result).toContain('本局落败')
    expect(lobbyMe().room).toBeNull()
    const rival = data<GameMatch>(request('GET', `/game/matches/${started.matchId}`, undefined, admin))
    expect(rival).toMatchObject({ status: 'FINISHED', myOutcome: 'WIN', endReason: 'OPPONENT_LEFT', rated: true, ratingDelta: 18, ratingAfter: 1262 })
    const history = data<HistoryPage>(request('GET', '/game/history?gameType=GOMOKU'))
    expect(history.rows.find((row) => row.id === started.matchId)).toMatchObject({
      outcome: 'LOSS', endReason: 'SELF_LEFT', rated: true, ratingDelta: -16, ratingAfter: 1220, arena: 'MULTI', source: 'ROOM', replayable: true,
    })
    const rivalHistory = data<HistoryPage>(request('GET', '/game/history?gameType=GOMOKU', undefined, admin))
    expect(rivalHistory.rows.find((row) => row.id === started.matchId)).toMatchObject({ outcome: 'WIN', endReason: 'OPPONENT_LEFT', rated: true, ratingDelta: 18 })
  })
})

describe('严格输入与未开放游戏', () => {
  it('建房/加入/准备/补位/入队拒绝未知字段与类型错误', () => {
    const base = { gameType: 'GOMOKU', visibility: 'PUBLIC', players: 2, aiFill: false }
    for (const body of [{ ...base, extra: 1 }, { ...base, visibility: 'FRIENDS' }, { ...base, players: 1 }, { ...base, players: 9 }, { ...base, aiFill: 'true' }, { ...base, variant: 'bad.variant' }]) {
      expect(request('POST', '/game/lobby/rooms', body).status).toBe(400)
    }
    expect(request('POST', '/game/lobby/rooms/join', { code: 48291 }).status).toBe(400)
    expect(request('POST', '/game/lobby/rooms/join', { code: '48291', extra: 1 }).status).toBe(400)
    const created = createRoom()
    for (const body of [{ ready: 'true' }, { ready: 1 }, { ready: true, extra: 1 }]) expect(request('POST', `/game/rooms/${created.id}/ready`, body).status).toBe(400)
    for (const body of [{ enabled: 'true' }, { enabled: 1 }, { enabled: true, extra: 1 }]) expect(request('POST', `/game/rooms/${created.id}/ai-fill`, body).status).toBe(400)
    scenario('reset')
    for (const body of [{ gameType: 'GOMOKU', extra: 1 }, { gameType: 'UNKNOWN' }, { gameType: 'GOMOKU', players: 1 }, { gameType: 'GOMOKU', variant: 'a.b' }]) {
      expect(request('POST', '/game/matchmaking', body).status).toBe(400)
    }
  })

  it('狼人杀不能建房或匹配，文字冒险不能建房；GO/CHECKERS 房间可建并可开局（联机元数据 available=true）', () => {
    for (const body of [{ gameType: 'WEREWOLF', visibility: 'PUBLIC', players: 6, aiFill: true }, { gameType: 'ADVENTURE', visibility: 'PUBLIC', aiFill: false }]) {
      expect(request('POST', '/game/lobby/rooms', body).status).toBe(400)
    }
    expect(request('POST', '/game/matchmaking', { gameType: 'WEREWOLF', players: 6 }).status).toBe(400)
    scenario('reset')
    const go = createRoom({ gameType: 'GO', players: 2, variant: '19' })
    expect(go).toMatchObject({ gameType: 'GO', variant: '19', variantLabel: '19 路 · 标准' })
    vi.advanceTimersByTime(6000)
    const started = data<{ matchId: string }>(request('POST', `/game/rooms/${go.id}/start`))
    expect(data<GameMatch>(request('GET', `/game/matches/${started.matchId}`))).toMatchObject({ gameType: 'GO', arena: 'MULTI', status: 'PLAYING' })
    scenario('reset')
    const checkers = createRoom({ gameType: 'CHECKERS', players: 2 })
    expect(checkers).toMatchObject({ gameType: 'CHECKERS', variant: 'CN' })
    vi.advanceTimersByTime(6000)
    const next = data<{ matchId: string }>(request('POST', `/game/rooms/${checkers.id}/start`))
    expect(data<GameMatch>(request('GET', `/game/matches/${next.matchId}`))).toMatchObject({ gameType: 'CHECKERS', arena: 'MULTI', status: 'PLAYING' })
  })
})

describe('模拟目录与规则版本', () => {
  it('GO/CHECKERS/WEREWOLF 的规则版本与目录一致，单人规则仍未模拟', () => {
    const catalog = data<{ type: GameType; ruleVersion: string }[]>(request('GET', '/game/catalog'))
    for (const type of ['GO', 'CHECKERS', 'WEREWOLF'] as GameType[]) {
      expect(catalog.find((game) => game.type === type)?.ruleVersion).toBe(
        type === 'GO' ? 'go-qiluo-v1' : type === 'CHECKERS' ? 'checkers-qiluo-v1' : 'werewolf-qiluo-v1')
      expect(request('POST', '/game/matches', { commandId: `solo-${type}`, gameType: type, agents: [], firstPlayer: 'HUMAN', mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false }).status).toBe(400)
    }
  })
})
