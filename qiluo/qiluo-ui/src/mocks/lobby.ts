import { randomUUID } from 'node:crypto'
import type { GameAction, GameMatch, GameMove, GameState, GameType } from '../types/game'
import type {
  Arena, Board, EndReason, HistoryPage, HistoryRow, HistoryStats, JoinRoomRequest, LastRoom, Leaderboard, LobbyMe,
  MatchStatus, Outcome, QueueHeartbeat, QueueView, RankMe, RankRow, RoomMember, RoomPage, RoomSummary, RoomView,
  SessionSummary, StatsBucket, UnratedReason, Visibility,
} from '../types/lobby'
import { applyAction, canConfigure, chooseAiAction, initialPosition, publicState, type Position, type Random } from './engine'
import {
  catalog, historySeeds, leaderboardSeeds, lobbyRoomSeeds, ratingSeeds, type MockUser, type RankSeed, type Scenario,
} from './fixtures'
import { command, ensure, integer, MockError, object, success, type MockResponse } from './protocol'
import { aiFillInput, createRoomInput, joinRoomInput, queueInput, readyInput } from './validation'

/**
 * 联机大厅、匹配、排行、历史与会话的内存模拟。
 * 所有时间都由可注入时钟派生，不使用 setTimeout：轮询读取时惰性推进，
 * 因此 fake timers 与 dev:mock 都得到一致结果，也不会残留定时器。
 */
export interface LobbyProfile { name: string; avatar: string | null }
export interface LobbyMockOptions {
  profiles: Record<MockUser, LobbyProfile>
  now?: () => number
  random?: Random
  /** 服务层补充本人单人局/冒险的会话摘要，避免大厅重复维护对局存储。 */
  extraSessions?: (user: MockUser) => SessionSummary[]
}

interface LobbyMember {
  seat: number
  user: MockUser | null
  name: string
  avatar: string | null
  host: boolean
  ready: boolean
  joinedAt: number
  lastSeen: number
  hidden: boolean
}

interface LobbyRoom {
  id: string
  code: string
  gameType: GameType
  variant: string
  players: number
  visibility: Visibility
  status: RoomView['status']
  aiFill: boolean
  members: LobbyMember[]
  createdAt: number
  updatedAt: number
  autoStartAt: number | null
  matchId: string | null
  scenario: Scenario
  autoGuestAt: number | null
  guestAdded: boolean
  source: 'ROOM' | 'MATCH'
}

interface QueueEntry {
  user: MockUser
  gameType: GameType
  variant: string
  players: number
  enqueuedAt: number
  lastSeen: number
  hidden: boolean
}

interface MatchSeat {
  seat: number
  user: MockUser | null
  name: string
  avatar: string | null
  human: boolean
  system: boolean
  offlineSince: number | null
}

interface LobbyMatch {
  id: string
  gameType: GameType
  variant: string
  arena: Arena
  source: 'ROOM' | 'MATCH'
  status: MatchStatus
  version: number
  position: Position
  seats: MatchSeat[]
  owner: MockUser
  participants: Map<number, MockUser>
  humanCount: number
  rated: boolean
  createdAt: number
  updatedAt: number
  endReason: EndReason | null
  outcomes: Map<MockUser, Outcome>
  ratings: Map<MockUser, { delta: number; after: number }>
  moves: GameMove[]
  frames: GameState[]
  commands: Set<string>
  seed: boolean
}

const ROOM_OFFLINE_MS = 90000
const QUEUE_OFFLINE_MS = 90000
const GUEST_JOIN_MS = 6000
const MATCH_DELAY_MS = 3000
const COUNTDOWN_MS = 10000
const MIN_RATED_GAMES = 5
const supportedGames = ['GOMOKU', 'DOUDIZHU', 'AEROPLANE', 'MONOPOLY', 'XIANGQI'] as const
const simulated = <T extends object>(value: T): T & { simulated: true } => ({ ...structuredClone(value), simulated: true })
const clone = <T>(value: T): T => structuredClone(value)
const iso = (milliseconds: number) => new Date(milliseconds).toISOString()
const apiPath = (path: string) => path.split('?')[0]!.replace(/^\/dev-api(?=\/|$)/, '') || '/'
const queryOf = (path: string) => new URLSearchParams(path.includes('?') ? path.slice(path.indexOf('?') + 1) : '')

function gameOf(type: GameType) {
  const game = catalog.find((item) => item.type === type)
  ensure(game && game.type !== 'ADVENTURE', '不支持的游戏类型')
  return game
}

function metaOf(type: GameType) {
  const meta = gameOf(type).multiplayer
  ensure(meta, '该游戏暂不开放联机')
  return meta
}

function variantLabelOf(type: GameType, variant: string) {
  return catalog.find((item) => item.type === type)?.variants?.find((item) => item.value === variant)?.label ?? ''
}

function winRate(wins: number, draws: number, played: number): number | null {
  return played > 0 ? (wins + 0.5 * draws) / played : null
}

function bucketOf(rows: HistoryRow[]): StatsBucket {
  const played = rows.filter((row) => row.outcome === 'WIN' || row.outcome === 'LOSS' || row.outcome === 'DRAW')
  const wins = played.filter((row) => row.outcome === 'WIN').length
  const losses = played.filter((row) => row.outcome === 'LOSS').length
  const draws = played.filter((row) => row.outcome === 'DRAW').length
  const unfinished = rows.filter((row) => row.status === 'ABANDONED' || row.outcome === 'UNFINISHED').length
  return { played: played.length, wins, losses, draws, unfinished, winRate: winRate(wins, draws, played.length) }
}

function rankRowOf(seed: RankSeed, board: Board, rank: number): RankRow {
  return { rank, name: seed.name, avatar: seed.avatar, me: false, rating: board === 'RATED' ? seed.rating : null,
    played: seed.played, wins: seed.wins, losses: seed.losses, draws: seed.draws,
    winRate: winRate(seed.wins, seed.draws, seed.played), aiWins: board === 'AI' ? seed.aiWins : null }
}

export function createLobbyMock(options: LobbyMockOptions) {
  const now = options.now ?? (() => Date.now())
  const random = options.random ?? Math.random
  const rooms = new Map<string, LobbyRoom>()
  const queues = new Map<MockUser, QueueEntry>()
  const matchedRooms = new Map<MockUser, string>()
  const lastRooms = new Map<MockUser, LastRoom>()
  const matches = new Map<string, LobbyMatch>()
  const history = new Map<MockUser, HistoryRow[]>()
  let nextRoom = 1
  let disposed = false

  const profileOf = (user: MockUser): LobbyProfile => options.profiles[user] ?? { name: user, avatar: null }
  const userName = (user: MockUser) => profileOf(user).name
  const visibleRoom = (room: LobbyRoom) => room.status !== 'PLAYING'
  const onlineOf = (member: LobbyMember) => member.user === null || now() - member.lastSeen <= ROOM_OFFLINE_MS
  const offlineSinceOf = (member: LobbyMember) => onlineOf(member) ? null : member.lastSeen
  const matchById = (id: string) => matches.get(id)
  const isSupported = (type: GameType) => (supportedGames as readonly string[]).includes(type)
  const seatOf = (match: LobbyMatch, user: MockUser) => [...match.participants.entries()].find(([, value]) => value === user)?.[0]

  function codeOf(): string {
    for (let index = 0; index < 1000; index += 1) {
      const candidate = String((nextRoom * 7919 + index * 104729 + 100000) % 1000000).padStart(6, '0')
      if (![...rooms.values()].some((room) => room.code === candidate)) { nextRoom += 1; return candidate }
    }
    throw new Error('模拟房间号已耗尽')
  }

  function seedRooms() {
    for (const seed of lobbyRoomSeeds) {
      const createdAt = now() - seed.ageSeconds * 1000
      const members: LobbyMember[] = seed.members.map((member, index) => ({
        seat: index + 1, user: null, name: member.name, avatar: member.avatar, host: index === 0, ready: member.ready,
        joinedAt: createdAt + index * 1000, lastSeen: now(), hidden: false,
      }))
      rooms.set(`simulated-room-${seed.code}`, {
        id: `simulated-room-${seed.code}`, code: seed.code, gameType: seed.gameType, variant: seed.variant, players: seed.players,
        visibility: seed.visibility, status: 'WAITING', aiFill: seed.aiFill, members, createdAt, updatedAt: createdAt,
        autoStartAt: null, matchId: null, scenario: 'normal', autoGuestAt: null, guestAdded: true, source: 'ROOM',
      })
    }
  }

  function historyRow(seed: (typeof historySeeds)[MockUser][number]): HistoryRow {
    const updatedAt = now() - seed.ageMinutes * 60000
    const game = catalog.find((item) => item.type === seed.gameType)
    return {
      id: seed.id, gameType: seed.gameType, gameName: game?.name ?? seed.gameType, variant: seed.variant ?? '',
      variantLabel: seed.variantLabel ?? '', arena: seed.arena, source: seed.source, status: seed.status,
      outcome: seed.outcome, endReason: seed.endReason, mySeat: seed.mySeat, seatCount: seed.seatCount,
      opponents: [...seed.opponents], opponentCount: seed.opponentCount ?? seed.opponents.length,
      moveCount: seed.moveCount, durationMs: seed.durationMs, rated: seed.rated, ratingDelta: seed.ratingDelta,
      ratingAfter: seed.ratingAfter, unratedReason: seed.unratedReason, replayable: seed.status !== 'PLAYING',
      title: seed.title ?? null, chapter: seed.chapter ?? null, createdAt: iso(updatedAt - seed.durationMs), updatedAt: iso(updatedAt),
    }
  }

  function seedHistory() {
    for (const user of ['mock-admin', 'mock-player'] as MockUser[]) history.set(user, historySeeds[user]!.map(historyRow))
  }

  function seedMatch(id: string, gameType: GameType, seats: MatchSeat[], turn: number, updatedAt: number) {
    const position = initialPosition(gameType, seats.length, 0, 0, 'normal', random)
    position.state.turn = turn
    const participants = new Map<number, MockUser>()
    for (const seat of seats) if (seat.user) participants.set(seat.seat, seat.user)
    const humanCount = seats.filter((seat) => seat.human).length
    matches.set(id, {
      id, gameType, variant: '', arena: humanCount >= 2 ? 'MULTI' : 'SOLO', source: 'ROOM', status: 'PLAYING', version: 1,
      position, seats, owner: seats.find((seat) => seat.user)!.user!, participants, humanCount,
      rated: humanCount >= 2 && metaOf(gameType).rated, createdAt: updatedAt - 300000, updatedAt,
      endReason: null, outcomes: new Map(), ratings: new Map(), moves: [], frames: [clone(position.state)], commands: new Set(), seed: true,
    })
  }

  function seedMatches() {
    const admin = profileOf('mock-admin')
    const player = profileOf('mock-player')
    seedMatch('simulated-session-multi-1', 'GOMOKU', [
      { seat: 0, user: 'mock-admin', name: admin.name, avatar: admin.avatar, human: true, system: false, offlineSince: null },
      { seat: 1, user: null, name: '玩家二号', avatar: null, human: true, system: false, offlineSince: null },
    ], 0, now() - 60000)
    seedMatch('simulated-session-multi-2', 'XIANGQI', [
      { seat: 0, user: 'mock-admin', name: admin.name, avatar: admin.avatar, human: true, system: false, offlineSince: null },
      { seat: 1, user: null, name: '玩家三号', avatar: null, human: true, system: false, offlineSince: now() - 30000 },
    ], 1, now() - 120000)
    seedMatch('simulated-session-solo-admin', 'GOMOKU', [
      { seat: 0, user: 'mock-admin', name: admin.name, avatar: admin.avatar, human: true, system: false, offlineSince: null },
    ], 0, now() - 360000)
    seedMatch('simulated-session-solo', 'GOMOKU', [
      { seat: 0, user: 'mock-player', name: player.name, avatar: player.avatar, human: true, system: false, offlineSince: null },
    ], 0, now() - 240000)
  }

  function startState() {
    seedRooms()
    seedMatches()
    seedHistory()
  }
  startState()

  /* ---------- 房间与成员 ---------- */

  function memberOf(room: LobbyRoom, user: MockUser) {
    return room.members.find((member) => member.user === user)
  }

  function roomView(room: LobbyRoom, user: MockUser): RoomView {
    const member = memberOf(room, user)
    ensure(member, '房间不存在', 404)
    const game = gameOf(room.gameType)
    const ready = room.members.filter((item) => onlineOf(item) && (item.host || item.ready))
    const blocked: 'NOT_ENOUGH_PLAYERS' | null = ready.length >= 2 || (ready.length === 1 && room.aiFill) ? null : 'NOT_ENOUGH_PLAYERS'
    const slots: (RoomMember | null)[] = []
    for (let seat = 1; seat <= room.players; seat += 1) {
      const current = room.members.find((item) => item.seat === seat)
      slots.push(current ? {
        seat, name: current.name, avatar: current.avatar, host: current.host, me: current.user === user,
        ready: current.host || current.ready, online: onlineOf(current), offlineSince: offlineSinceOf(current),
      } : null)
    }
    return {
      id: room.id, code: room.code, gameType: room.gameType, gameName: game.name, variant: room.variant,
      variantLabel: variantLabelOf(room.gameType, room.variant), players: room.players, visibility: room.visibility,
      status: room.status, aiFill: room.aiFill, amHost: member.host, amMember: true, mySeat: member.seat,
      myReady: member.host || member.ready, canStart: member.host && room.status === 'WAITING' && blocked === null,
      startBlockedCode: blocked, startBlockedNames: room.members.filter((item) => onlineOf(item) && !item.host && !item.ready).map((item) => item.name),
      autoStartAt: room.status === 'COUNTDOWN' && room.autoStartAt ? iso(room.autoStartAt) : null,
      autoStartSeconds: room.status === 'COUNTDOWN' && room.autoStartAt ? Math.max(0, Math.ceil((room.autoStartAt - now()) / 1000)) : null,
      matchId: room.matchId, members: slots, seatsFilled: room.members.length, seatsEmpty: room.players - room.members.length,
      createdAt: iso(room.createdAt), updatedAt: iso(room.updatedAt),
    }
  }

  function roomSummary(room: LobbyRoom): RoomSummary {
    const host = room.members.find((member) => member.host)
    const full = room.members.length >= room.players
    const joinable = room.status === 'WAITING' && !full
    return {
      id: room.id, code: room.code, gameType: room.gameType, gameName: gameOf(room.gameType).name, variant: room.variant,
      variantLabel: variantLabelOf(room.gameType, room.variant), players: room.players, joined: room.members.length,
      status: room.status, aiFill: room.aiFill, hostName: host?.name ?? '', hostAvatar: host?.avatar ?? null,
      joinable, joinBlockedCode: !joinable ? (room.status === 'COUNTDOWN' ? 'COUNTDOWN' : full ? 'FULL' : null) : null,
      createdAt: iso(room.createdAt),
    }
  }

  function removeRoom(room: LobbyRoom) {
    rooms.delete(room.id)
    for (const user of ['mock-admin', 'mock-player'] as MockUser[]) {
      if (matchedRooms.get(user) === room.id) matchedRooms.delete(user)
    }
  }

  function removeMember(room: LobbyRoom, member: LobbyMember, reason: LastRoom['reason']) {
    room.members = room.members.filter((item) => item !== member)
    if (member.user) lastRooms.set(member.user, { code: room.code, reason, at: iso(now()) })
    if (member.host) {
      const next = [...room.members].sort((left, right) => left.joinedAt - right.joinedAt)[0]
      if (next) next.host = true
    }
    if (!room.members.length) {
      if (member.user) lastRooms.set(member.user, { code: room.code, reason: 'DISSOLVED', at: iso(now()) })
      removeRoom(room)
    } else {
      room.updatedAt = now()
    }
  }

  function addGuest(room: LobbyRoom) {
    if (room.guestAdded || room.members.length >= room.players) return
    room.guestAdded = true
    const seat = Array.from({ length: room.players }, (_, index) => index + 1).find((value) => !room.members.some((member) => member.seat === value))
    if (!seat) return
    const name = room.members.some((member) => member.name === '玩家二号') ? '玩家三号' : '玩家二号'
    room.members.push({ seat, user: null, name, avatar: null, host: false, ready: true, joinedAt: now(), lastSeen: now(), hidden: false })
    // 新成员加入只重置其他人的准备；房主恒准备。
    const added = room.members.at(-1)!
    for (const member of room.members) if (!member.host && member !== added) member.ready = false
    room.updatedAt = now()
  }

  function tickRoom(room: LobbyRoom) {
    if (room.status === 'WAITING' && room.autoGuestAt !== null && !room.guestAdded && now() >= room.autoGuestAt
      && room.scenario !== 'lobby-no-join' && room.members.length < room.players) addGuest(room)
    if (room.status === 'COUNTDOWN' && room.autoStartAt !== null && now() >= room.autoStartAt) {
      const absent = room.members.some((member) => member.user !== null && (member.hidden || now() - member.lastSeen > ROOM_OFFLINE_MS))
      if (absent) {
        room.status = 'WAITING'
        room.autoStartAt = null
        room.updatedAt = now()
        return
      }
      try { startRoom(room) } catch {
        room.status = 'WAITING'
        room.autoStartAt = null
        room.updatedAt = now()
      }
    }
  }

  function startRoom(room: LobbyRoom) {
    if (room.matchId) return room.matchId
    ensure(room.status === 'WAITING' || room.status === 'COUNTDOWN', '这间房间已经开局', 409)
    const eligible = room.members.filter((member) => onlineOf(member) && (member.host || member.ready))
    ensure(eligible.length >= 2 || (eligible.length === 1 && room.aiFill), '至少需要 2 名真人，或开启 AI 补位', 409)
    ensure(isSupported(room.gameType), '本地模拟暂未支持该游戏的联机对局')
    const match = createMatchFromRoom(room, eligible)
    for (const member of room.members.filter((item) => !eligible.includes(item))) removeMember(room, member, member.ready ? 'STARTED' : 'EXCLUDED')
    room.status = 'PLAYING'
    room.matchId = match.id
    room.updatedAt = now()
    return match.id
  }

  function createMatchFromRoom(room: LobbyRoom, eligible: LobbyMember[]): LobbyMatch {
    const humans = [...eligible]
    for (let index = humans.length - 1; index > 0; index -= 1) {
      const pick = Math.floor(random() * (index + 1))
      ;[humans[index], humans[pick]] = [humans[pick]!, humans[index]!]
    }
    const seatCount = room.aiFill ? room.players : humans.length
    const seats: MatchSeat[] = humans.map((member, seat) => ({
      seat, user: member.user, name: member.name, avatar: member.avatar, human: true, system: false, offlineSince: null,
    }))
    for (let seat = humans.length; seat < seatCount; seat += 1) {
      seats.push({ seat, user: null, name: `AI 搭档 ${seat - humans.length + 1}`, avatar: 'orbit', human: false, system: false, offlineSince: null })
    }
    const participants = new Map<number, MockUser>()
    for (const seat of seats) if (seat.user) participants.set(seat.seat, seat.user)
    const humanCount = humans.length
    const position = initialPosition(room.gameType, seatCount, 0, 0, 'normal', random)
    const match: LobbyMatch = {
      id: `simulated-lobby-match-${randomUUID()}`, gameType: room.gameType, variant: room.variant,
      arena: humanCount >= 2 ? 'MULTI' : 'SOLO', source: room.source, status: 'PLAYING', version: 0, position, seats,
      owner: humans[0]?.user ?? participants.values().next().value!, participants, humanCount,
      rated: humanCount >= 2 && metaOf(room.gameType).rated, createdAt: now(), updatedAt: now(), endReason: null,
      outcomes: new Map(), ratings: new Map(), moves: [], frames: [clone(position.state)], commands: new Set(), seed: false,
    }
    matches.set(match.id, match)
    return match
  }

  function deleteRoomByMatch(matchId: string) {
    for (const room of [...rooms.values()]) if (room.matchId === matchId) removeRoom(room)
  }

  function pushHistory(user: MockUser, row: HistoryRow) {
    const rows = history.get(user) ?? []
    history.set(user, [...rows.filter((item) => item.id !== row.id), row])
  }

  function historyRowOfMatch(match: LobbyMatch, user: MockUser, seat: number): HistoryRow {
    const game = gameOf(match.gameType)
    const opponents = match.seats.filter((item) => item.human && item.user !== user).map((item) => item.name)
    const outcome = match.outcomes.get(user) ?? 'UNFINISHED'
    return {
      id: match.id, gameType: match.gameType, gameName: game.name, variant: match.variant,
      variantLabel: variantLabelOf(match.gameType, match.variant), arena: match.arena, source: match.arena === 'MULTI' ? match.source : null,
      status: match.status, outcome, endReason: match.endReason, mySeat: seat, seatCount: match.seats.length,
      opponents: opponents.slice(0, 3), opponentCount: opponents.length, moveCount: match.moves.length,
      durationMs: Math.max(0, match.updatedAt - match.createdAt), rated: match.status === 'PLAYING' ? null : match.rated,
      ratingDelta: match.ratings.get(user)?.delta ?? null, ratingAfter: match.ratings.get(user)?.after ?? null,
      unratedReason: match.status !== 'PLAYING' && !match.rated ? (match.arena === 'SOLO' ? 'SINGLE_HUMAN' : 'NO_HUMAN_OPPONENT') : null,
      replayable: match.status !== 'PLAYING', title: null, chapter: null, createdAt: iso(match.createdAt), updatedAt: iso(match.updatedAt),
    }
  }

  function settleMatch(match: LobbyMatch, reason: EndReason) {
    if (match.status !== 'PLAYING') return
    match.status = reason === 'ABANDONED' ? 'ABANDONED' : 'FINISHED'
    match.endReason = reason
    const state = match.position.state
    for (const [seat, user] of match.participants) {
      let outcome: Outcome
      if (reason === 'ABANDONED' || reason === 'ALL_OFFLINE' || reason === 'MUTUAL_OFFLINE' || reason === 'IDLE_TIMEOUT') outcome = 'UNFINISHED'
      else if (!state.finished || state.winner < 0) outcome = state.finished ? 'DRAW' : 'UNFINISHED'
      else if (match.gameType === 'DOUDIZHU' && (state.landlord ?? -1) >= 0) {
        const sameSide = (seat === state.landlord) === (state.winner === state.landlord)
        outcome = sameSide ? 'WIN' : 'LOSS'
      } else outcome = seat === state.winner ? 'WIN' : 'LOSS'
      match.outcomes.set(user, outcome)
      if (match.rated && match.humanCount >= 2) {
        const base = ratingSeeds[user].rating
        const delta = outcome === 'WIN' ? 18 : outcome === 'LOSS' ? -16 : 0
        match.ratings.set(user, { delta, after: base + delta })
      }
      pushHistory(user, historyRowOfMatch(match, user, seat))
    }
    match.updatedAt = now()
    deleteRoomByMatch(match.id)
  }

  function turnAutomated(match: LobbyMatch): boolean {
    if (match.status !== 'PLAYING') return false
    const seat = match.seats[match.position.state.turn]
    if (!seat) return true
    return !seat.human || seat.system || seat.offlineSince !== null
  }

  function matchView(match: LobbyMatch, user: MockUser): GameMatch {
    const seatEntry = [...match.participants.entries()].find(([, value]) => value === user)
    ensure(seatEntry, '对局不存在或无权访问', 404)
    const mySeat = seatEntry[0]
    const meta = metaOf(match.gameType)
    const turnSeconds = match.arena === 'MULTI' ? (meta.turnSeconds ?? 180) : 0
    const finished = match.status !== 'PLAYING'
    const state = publicState(match.position.state, mySeat)
    const outcome = match.outcomes.get(user) ?? null
    const rating = match.ratings.get(user)
    return {
      id: match.id, gameType: match.gameType, ruleVersion: gameOf(match.gameType).ruleVersion, status: match.status,
      version: match.version, humanSeat: mySeat,
      seats: match.seats.map((seat) => ({
        seat: seat.seat, name: seat.name, avatar: seat.avatar ?? 'orbit', human: seat.human, personality: seat.human ? '玩家' : '稳健',
        control: seat.system ? 'SYSTEM' : seat.seat === mySeat ? 'SELF' : seat.human ? 'HUMAN' : 'AI',
        hosted: seat.system, online: seat.human ? seat.offlineSince === null : null, offlineSince: seat.offlineSince,
      })),
      state, canConfigure: match.arena === 'SOLO' && match.status === 'PLAYING' && canConfigure(state),
      createdAt: iso(match.createdAt), updatedAt: iso(match.updatedAt), moves: clone(match.moves.slice(-100)),
      job: null, autopilot: null, arena: match.arena, mySeat, turnAutomated: turnAutomated(match),
      turnDeadline: match.status === 'PLAYING' && turnSeconds > 0 ? iso(match.updatedAt + turnSeconds * 1000) : null,
      offlineSeconds: match.arena === 'MULTI' ? 120 : 0, turnSeconds, myOutcome: outcome as Outcome | null,
      endReason: finished ? match.endReason : null, rated: finished ? match.rated : null,
      ratingDelta: rating?.delta ?? null, ratingAfter: rating?.after ?? null,
      unratedReason: finished && !match.rated ? (match.arena === 'SOLO' ? 'SINGLE_HUMAN' : 'NO_HUMAN_OPPONENT') : null,
      mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false, simulated: true,
      ...(finished ? { result: `simulated · ${outcome === 'WIN' ? '你获胜' : outcome === 'LOSS' ? '本局落败' : outcome === 'DRAW' ? '和棋' : '未完成'}` } : {}),
    }
  }

  function advance(match: LobbyMatch, action: GameAction, source: string, hosted: boolean) {
    const seat = match.position.state.turn
    const result = applyAction(match.position, action, random)
    match.position = result.position
    match.version += 1
    match.updatedAt = now()
    match.moves.push({ seq: match.version, seat, text: result.text, action: result.action, source, createdAt: iso(match.updatedAt), ...(hosted ? { hosted: true } : {}) })
    match.moves = match.moves.slice(-100)
    match.frames.push(clone(match.position.state))
    if (match.position.state.finished) settleMatch(match, 'NORMAL')
  }

  function contextOf(user: MockUser) {
    const room = [...rooms.values()].find((item) => memberOf(item, user) && item.status !== 'PLAYING')
    if (room) return { room, message: `你已在房间 ${room.code} 中` }
    if (queues.has(user)) return { room: null, message: '你正在匹配中' }
    const live = [...matches.values()].find((item) => item.status === 'PLAYING' && item.arena === 'MULTI' && !item.seed && seatOf(item, user) !== undefined)
    if (live) return { room: null, message: '你有一场联机对局正在进行' }
    return null
  }

  function lastRoomView(user: MockUser) {
    return lastRooms.get(user) ?? null
  }

  function liveMatchOf(user: MockUser) {
    return [...matches.values()].filter((item) => item.status === 'PLAYING' && item.arena === 'MULTI' && !item.seed && seatOf(item, user) !== undefined)
      .sort((left, right) => right.updatedAt - left.updatedAt)[0]
  }

  function sessionOf(match: LobbyMatch, user: MockUser): SessionSummary {
    const seatEntry = [...match.participants.entries()].find(([, value]) => value === user)!
    const seat = match.seats[seatEntry[0]]
    return {
      matchId: match.id, gameType: match.gameType, gameName: gameOf(match.gameType).name, arena: match.arena,
      status: 'PLAYING', mySeat: seatEntry[0],
      myTurn: match.status === 'PLAYING' && match.position.state.turn === seatEntry[0] && !turnAutomated(match),
      hosted: seat?.system ?? false, version: match.version, opponentCount: Math.max(0, match.humanCount - 1),
      title: null, chapter: null, updatedAt: iso(match.updatedAt),
    }
  }

  function sessionGroup(session: SessionSummary) {
    if (session.arena !== 'MULTI') return 2
    return session.myTurn ? 0 : 1
  }

  function sortSessions(sessions: SessionSummary[]) {
    return [...sessions].sort((left, right) => sessionGroup(left) - sessionGroup(right)
      || right.updatedAt.localeCompare(left.updatedAt) || left.matchId.localeCompare(right.matchId))
  }

  /* ---------- 匹配 ---------- */

  function queueView(entry: QueueEntry): QueueView {
    const meta = metaOf(entry.gameType)
    const pool = [...queues.values()].filter((item) => item.gameType === entry.gameType && item.variant === entry.variant && item.players === entry.players)
    return {
      status: 'QUEUED', gameType: entry.gameType, gameName: gameOf(entry.gameType).name, variant: entry.variant,
      variantLabel: variantLabelOf(entry.gameType, entry.variant), players: entry.players,
      waitedMs: Math.max(0, now() - entry.enqueuedAt), poolSize: pool.length, hidden: entry.hidden,
      enqueuedAt: iso(entry.enqueuedAt),
    }
  }

  function tryPair(user: MockUser): LobbyRoom | null {
    const entry = queues.get(user)
    if (!entry) return null
    if (entry.hidden) return null
    const pool = [...queues.values()].filter((item) => item.gameType === entry.gameType && item.variant === entry.variant
      && item.players === entry.players && !item.hidden && now() - item.lastSeen <= QUEUE_OFFLINE_MS)
      .sort((left, right) => left.enqueuedAt - right.enqueuedAt)
    if (pool.length < 2 && now() - entry.enqueuedAt < MATCH_DELAY_MS) return null
    const paired = pool.length >= 2 ? pool.slice(0, entry.players) : [entry]
    const host = paired[0]!
    const roomId = `simulated-match-room-${randomUUID()}`
    const createdAt = now()
    const members: LobbyMember[] = paired.map((item, index) => ({
      seat: index + 1, user: item.user, name: userName(item.user), avatar: profileOf(item.user).avatar, host: index === 0,
      ready: true, joinedAt: createdAt + index, lastSeen: createdAt, hidden: false,
    }))
    if (members.length < 2) {
      members.push({ seat: 2, user: null, name: '玩家二号', avatar: null, host: false, ready: true, joinedAt: createdAt + 1, lastSeen: createdAt, hidden: false })
    }
    const room: LobbyRoom = {
      id: roomId, code: codeOf(), gameType: host.gameType, variant: host.variant, players: host.players, visibility: 'PUBLIC',
      status: 'COUNTDOWN', aiFill: true, members, createdAt, updatedAt: createdAt, autoStartAt: createdAt + COUNTDOWN_MS,
      matchId: null, scenario: 'normal', autoGuestAt: null, guestAdded: true, source: 'MATCH',
    }
    rooms.set(room.id, room)
    for (const item of paired) { queues.delete(item.user); matchedRooms.set(item.user, room.id) }
    return room
  }

  function matchedRoomOf(user: MockUser) {
    const roomId = matchedRooms.get(user)
    if (!roomId) return null
    return rooms.get(roomId) ?? null
  }

  /* ---------- 排行榜 ---------- */

  function leaderboard(user: MockUser, params: URLSearchParams): Leaderboard {
    const type = params.get('gameType') ?? ''
    const game = catalog.find((item) => item.type === type)
    ensure(game, '不支持的游戏类型')
    ensure(game.type !== 'ADVENTURE', '该游戏不设排行榜')
    ensure(game.multiplayer?.ranked, '该游戏不设排行榜')
    const board = (params.get('board') ?? 'RATED') as Board
    ensure(board === 'RATED' || board === 'AI', '榜单口径不合法')
    const page = pageParam(params, 'page', 1)
    const pageSize = pageParam(params, 'pageSize', 20, 100)
    const seed = leaderboardSeeds[game.type as GameType] ?? { rated: [], ai: [] }
    let rows: RankRow[]
    const self = ratingSeeds[user]
    if (board === 'RATED') {
      rows = seed.rated.map((item, index) => rankRowOf(item, board, index + 1))
      if (self.ratedGames >= MIN_RATED_GAMES) {
        rows.push({
          rank: 0, name: userName(user), avatar: profileOf(user).avatar, me: true, rating: self.rating,
          played: self.ratedPlayed, wins: self.ratedWins, losses: self.ratedLosses, draws: self.ratedDraws,
          winRate: winRate(self.ratedWins, self.ratedDraws, self.ratedPlayed), aiWins: null,
        })
      }
      rows.sort((left, right) => (right.rating ?? 0) - (left.rating ?? 0) || right.wins - left.wins || left.played - right.played || left.name.localeCompare(right.name))
    } else {
      rows = seed.ai.map((item, index) => rankRowOf(item, board, index + 1))
      for (const current of ['mock-admin', 'mock-player'] as MockUser[]) {
        const seedRow = ratingSeeds[current]
        if (seedRow.aiPlayed > 0) rows.push({
          rank: 0, name: userName(current), avatar: profileOf(current).avatar, me: current === user, rating: null,
          played: seedRow.aiPlayed, wins: seedRow.aiWins, losses: seedRow.aiLosses, draws: seedRow.aiDraws,
          winRate: winRate(seedRow.aiWins, seedRow.aiDraws, seedRow.aiPlayed), aiWins: seedRow.aiWins,
        })
      }
      rows.sort((left, right) => (right.aiWins ?? 0) - (left.aiWins ?? 0) || (right.winRate ?? 0) - (left.winRate ?? 0)
        || left.played - right.played || left.name.localeCompare(right.name))
    }
    rows = rows.map((row, index) => ({ ...row, rank: index + 1, me: row.name === userName(user) }))
    const meRow = rows.find((row) => row.me)
    const provisional = board === 'RATED' ? self.ratedGames < MIN_RATED_GAMES : self.aiPlayed === 0
    const me: RankMe = {
      rank: (provisional ? null : (meRow?.rank ?? null)) as number,
      name: userName(user), avatar: profileOf(user).avatar, me: true,
      rating: board === 'RATED' ? self.rating : null,
      played: board === 'RATED' ? self.ratedPlayed : self.aiPlayed,
      wins: board === 'RATED' ? self.ratedWins : self.aiWins,
      losses: board === 'RATED' ? self.ratedLosses : self.aiLosses,
      draws: board === 'RATED' ? self.ratedDraws : self.aiDraws,
      winRate: board === 'RATED' ? winRate(self.ratedWins, self.ratedDraws, self.ratedPlayed) : winRate(self.aiWins, self.aiDraws, self.aiPlayed),
      aiWins: board === 'AI' ? self.aiWins : null,
      ratedGames: self.ratedGames, minRatedGames: MIN_RATED_GAMES, remaining: Math.max(0, MIN_RATED_GAMES - self.ratedGames), provisional,
    }
    const total = rows.length
    return {
      gameType: game.type as GameType, board, total, page, pageSize, minRatedGames: MIN_RATED_GAMES,
      rows: rows.slice((page - 1) * pageSize, page * pageSize).map(simulated), me: simulated(me),
    }
  }

  /* ---------- 历史与统计 ---------- */

  function historyPage(user: MockUser, params: URLSearchParams): HistoryPage {
    const gameType = params.get('gameType') ?? ''
    if (gameType) {
      const game = catalog.find((item) => item.type === gameType)
      ensure(game, '不支持的游戏类型')
    }
    const status = params.get('status') ?? ''
    if (status) ensure(['PLAYING', 'FINISHED', 'ABANDONED'].includes(status), '筛选条件不合法')
    const outcome = params.get('outcome') ?? ''
    if (outcome) ensure(['WIN', 'LOSS', 'DRAW', 'UNFINISHED'].includes(outcome), '筛选条件不合法')
    const arena = params.get('arena') ?? ''
    if (arena) ensure(['SOLO', 'MULTI'].includes(arena), '筛选条件不合法')
    const keyword = params.get('keyword') ?? ''
    ensure(keyword.length <= 64, '搜索关键词过长')
    const page = pageParam(params, 'page', 1)
    const pageSize = pageParam(params, 'pageSize', 20, 100)
    const lowered = keyword.trim().toLowerCase()
    const rows = (history.get(user) ?? []).filter((row) => (!gameType || row.gameType === gameType)
      && (!status || row.status === status) && (!outcome || row.outcome === outcome) && (!arena || row.arena === arena)
      && (!lowered || [row.gameName, row.id, row.title ?? '', ...row.opponents].some((value) => value.toLowerCase().includes(lowered))))
      .sort((left, right) => right.updatedAt.localeCompare(left.updatedAt) || left.id.localeCompare(right.id))
    return { total: rows.length, page, pageSize, rows: rows.slice((page - 1) * pageSize, page * pageSize).map(simulated) }
  }

  function historyStats(user: MockUser): HistoryStats {
    const rows = (history.get(user) ?? []).filter((row) => row.gameType !== 'ADVENTURE')
    const games = catalog.filter((item) => item.type !== 'ADVENTURE').map((item) => {
      const current = rows.filter((row) => row.gameType === item.type)
      return {
        gameType: item.type as GameType, gameName: item.name,
        solo: bucketOf(current.filter((row) => row.arena === 'SOLO')),
        multi: bucketOf(current.filter((row) => row.arena === 'MULTI')),
      }
    })
    return { total: bucketOf(rows), solo: bucketOf(rows.filter((row) => row.arena === 'SOLO')), multi: bucketOf(rows.filter((row) => row.arena === 'MULTI')), games }
  }

  function sessions(user: MockUser): SessionSummary[] {
    const own = [...matches.values()].filter((match) => match.status === 'PLAYING' && seatOf(match, user) !== undefined).map((match) => sessionOf(match, user))
    return sortSessions([...own, ...(options.extraSessions?.(user) ?? [])])
  }

  /* ---------- 查询参数 ---------- */

  function pageParam(params: URLSearchParams, name: string, fallback: number, max = 100000) {
    const value = params.get(name)
    if (value === null || value === '') return fallback
    const number = Number(value)
    ensure(Number.isSafeInteger(number) && number >= 1 && number <= max, '分页参数越界')
    return number
  }

  function hiddenParam(params: URLSearchParams) {
    const value = params.get('hidden')
    ensure(value === null || value === '0' || value === '1', 'hidden 参数不合法')
    return value === '1'
  }

  function roomFilter(params: URLSearchParams) {
    const gameType = params.get('gameType') ?? ''
    if (gameType) {
      const game = catalog.find((item) => item.type === gameType)
      ensure(game, '不支持的游戏类型')
      ensure(game.multiplayer?.available, `该游戏暂不开放联机：${game.multiplayer?.reason ?? '未开放'}`)
    }
    return { gameType, page: pageParam(params, 'page', 1), pageSize: pageParam(params, 'pageSize', 20, 100) }
  }

  /* ---------- 路由 ---------- */

  const roomPath = /^\/game\/rooms\/([^/]+)$/
  const roomAction = /^\/game\/rooms\/([^/]+)\/(ready|ai-fill|leave|start|cancel-start)$/

  function handle(user: MockUser, scenario: Scenario, method: string, rawPath: string, body: unknown): MockResponse | undefined {
    ensure(!disposed, '模拟服务已关闭', 503)
    const path = apiPath(rawPath)
    const params = queryOf(rawPath)
    if (path === '/game/lobby/rooms' && method === 'GET') {
      for (const room of rooms.values()) tickRoom(room)
      const filter = roomFilter(params)
      const rows = [...rooms.values()].filter((room) => visibleRoom(room) && room.visibility === 'PUBLIC'
        && (!filter.gameType || room.gameType === filter.gameType))
        .sort((left, right) => left.createdAt - right.createdAt || left.code.localeCompare(right.code))
        .map(roomSummary)
      return success(simulated({ total: rows.length, page: filter.page, pageSize: filter.pageSize,
        rows: rows.slice((filter.page - 1) * filter.pageSize, filter.page * filter.pageSize).map(simulated) } satisfies RoomPage))
    }
    if (path === '/game/lobby/me' && method === 'GET') {
      if (scenario === 'lobby-offline') {
        for (const room of rooms.values()) {
          const member = memberOf(room, user)
          if (member) removeMember(room, member, room.members.length > 1 ? 'REMOVED' : 'DISSOLVED')
        }
      }
      tryPair(user)
      const active = [...rooms.values()].find((room) => memberOf(room, user) && room.status !== 'PLAYING')
      const live = liveMatchOf(user)
      const queue = queues.get(user)
      const response: LobbyMe = {
        room: active ? simulatedRoomView(active, user) : null,
        queue: queue ? simulated(queueView(queue)) : null,
        liveMatch: live ? simulated(sessionOf(live, user)) : null,
        lastRoom: lastRoomView(user),
      }
      return success(simulated(response))
    }
    if (path === '/game/lobby/rooms' && method === 'POST') {
      const input = createRoomInput(body)
      const selection = selectRoom(input.gameType, input.players, input.variant)
      const situation = contextOf(user)
      ensure(!situation, situation?.message ?? '你已在其他联机上下文中', 409)
      const createdAt = now()
      const room: LobbyRoom = {
        id: `simulated-room-${randomUUID()}`, code: codeOf(), gameType: selection.gameType, variant: selection.variant,
        players: selection.players, visibility: input.visibility, status: 'WAITING', aiFill: input.aiFill,
        members: [{ seat: 1, user, name: userName(user), avatar: profileOf(user).avatar, host: true, ready: true, joinedAt: createdAt, lastSeen: createdAt, hidden: false }],
        createdAt, updatedAt: createdAt, autoStartAt: null, matchId: null, scenario, autoGuestAt: createdAt + GUEST_JOIN_MS,
        guestAdded: false, source: 'ROOM',
      }
      rooms.set(room.id, room)
      return success(simulatedRoomView(room, user))
    }
    if (path === '/game/lobby/rooms/join' && method === 'POST') {
      const input: JoinRoomRequest = joinRoomInput(body)
      const room = [...rooms.values()].find((item) => item.code === input.code)
      ensure(room, '房间不存在', 404)
      tickRoom(room)
      if (memberOf(room, user)) return success(simulatedRoomView(room, user))
      ensure(room.status !== 'PLAYING', '这间房间已经开局', 409)
      ensure(room.status !== 'COUNTDOWN', '这间房间正在自动开局，暂时不能加入', 409)
      ensure(room.members.length < room.players, '房间已满', 409)
      const situation = contextOf(user)
      ensure(!situation, situation?.message ?? '你已在其他联机上下文中', 409)
      const seat = Array.from({ length: room.players }, (_, index) => index + 1).find((value) => !room.members.some((member) => member.seat === value))
      ensure(seat, '房间已满', 409)
      for (const member of room.members) if (!member.host) member.ready = false
      room.members.push({ seat, user, name: userName(user), avatar: profileOf(user).avatar, host: false, ready: false,
        joinedAt: now(), lastSeen: now(), hidden: false })
      room.updatedAt = now()
      return success(simulatedRoomView(room, user))
    }
    if (path === '/game/matchmaking' && method === 'POST') {
      const input = queueInput(body)
      const selection = selectRoom(input.gameType, input.players, input.variant)
      const situation = contextOf(user)
      ensure(!situation, situation?.message ?? '你已在其他联机上下文中', 409)
      const entry: QueueEntry = { user, gameType: selection.gameType, variant: selection.variant, players: selection.players,
        enqueuedAt: now(), lastSeen: now(), hidden: false }
      queues.set(user, entry)
      const room = tryPair(user)
      if (room) {
        const result: QueueHeartbeat = { status: 'MATCHED', room: simulatedRoomView(room, user) }
        return success(simulated(result))
      }
      return success(simulated({ status: 'QUEUED', queue: simulated(queueView(entry)), room: null }))
    }
    if (path === '/game/matchmaking' && method === 'GET') {
      const hidden = hiddenParam(params)
      const entry = queues.get(user)
      if (entry) {
        if (now() - entry.lastSeen > QUEUE_OFFLINE_MS) {
          queues.delete(user)
          throw new MockError(404, '你已离开太久，已自动退出匹配队列')
        }
        entry.hidden = hidden
        entry.lastSeen = now()
        const room = tryPair(user)
        if (room) return success(simulated({ status: 'MATCHED', room: simulatedRoomView(room, user) } satisfies QueueHeartbeat))
        return success(simulated(queueView(entry)))
      }
      const room = matchedRoomOf(user)
      ensure(room, '你不在匹配队列中', 404)
      return success(simulated({ status: 'MATCHED', room: simulatedRoomView(room, user) } satisfies QueueHeartbeat))
    }
    if (path === '/game/matchmaking' && method === 'DELETE') {
      const entry = queues.get(user)
      if (entry) {
        const room = tryPair(user)
        if (room) return success(simulated({ status: 'MATCHED', room: simulatedRoomView(room, user) }))
        queues.delete(user)
        return success(simulated({ status: 'CANCELLED' }))
      }
      const room = matchedRoomOf(user)
      ensure(room, '你不在匹配队列中', 404)
      matchedRooms.delete(user)
      return success(simulated({ status: 'MATCHED', room: simulatedRoomView(room, user) }))
    }
    const roomMatch = roomPath.exec(path)
    if (roomMatch && method === 'GET') {
      const room = rooms.get(roomMatch[1]!)
      ensure(room, '房间不存在', 404)
      tickRoom(room)
      const member = memberOf(room, user)
      ensure(member, '房间不存在', 404)
      member.lastSeen = now()
      member.hidden = hiddenParam(params)
      if (scenario === 'lobby-offline') {
        const remaining = room.members.length > 1
        removeMember(room, member, remaining ? 'REMOVED' : 'DISSOLVED')
        throw new MockError(404, '你已离线被移出房间')
      }
      return success(simulatedRoomView(room, user))
    }
    const actionMatch = roomAction.exec(path)
    if (actionMatch) {
      const room = rooms.get(actionMatch[1]!)
      ensure(room, '房间不存在', 404)
      tickRoom(room)
      const member = memberOf(room, user)
      ensure(member, '房间不存在', 404)
      const action = actionMatch[2]!
      if (action === 'ready') {
        const input = readyInput(body)
        if (!member.host) member.ready = input.ready
        room.updatedAt = now()
        return success(simulatedRoomView(room, user))
      }
      if (action === 'ai-fill') {
        ensure(member.host, '只有房主可以执行此操作', 403)
        const input = aiFillInput(body)
        room.aiFill = input.enabled
        room.updatedAt = now()
        return success(simulatedRoomView(room, user))
      }
      if (action === 'leave') {
        const deleted = room.members.length === 1
        const transferred = member.host && !deleted
        removeMember(room, member, 'DISSOLVED')
        return success(simulated({ status: 'LEFT', roomDeleted: deleted, hostTransferred: transferred }))
      }
      if (action === 'start') {
        ensure(member.host, '只有房主可以执行此操作', 403)
        const matchId = startRoom(room)
        return success(simulated({ matchId }))
      }
      if (action === 'cancel-start') {
        ensure(member.host, '只有房主可以执行此操作', 403)
        if (room.status === 'COUNTDOWN') {
          room.status = 'WAITING'
          room.autoStartAt = null
          room.updatedAt = now()
        }
        return success(simulatedRoomView(room, user))
      }
    }
    if (path === '/game/leaderboard' && method === 'GET') return success(simulated(leaderboard(user, params)))
    if (path === '/game/history/stats' && method === 'GET') return success(simulated(historyStats(user)))
    if (path === '/game/history' && method === 'GET') return success(simulated(historyPage(user, params)))
    if (path === '/game/sessions' && method === 'GET') return success(sessions(user).map(simulated))
    return undefined
  }

  function simulatedRoomView(room: LobbyRoom, user: MockUser) {
    return simulated(roomView(room, user))
  }

  function selectRoom(type: GameType, players: number | undefined, variant: string | undefined) {
    const game = gameOf(type)
    const meta = metaOf(type)
    ensure(meta.available, `该游戏暂不开放联机：${meta.reason}`)
    let count = players ?? Math.max(...meta.players)
    ensure(meta.players.includes(count), `该游戏不支持 ${count} 人联机`)
    let value = variant == null || variant === '' ? meta.defaultVariant : variant
    if (meta.variants.length) ensure(meta.variants.includes(value), '不支持的游戏变体')
    else ensure(value === '', '该游戏不支持变体')
    const bound = meta.variantPlayers[value]
    if (bound) {
      ensure(players == null || bound === count, '该游戏变体与人数不一致')
      count = bound
    }
    return { gameType: game.type as GameType, players: count, variant: value }
  }

  /* ---------- 对局视图与动作（由 service.ts 委托） ---------- */

  function handleMatch(user: MockUser, method: string, rawPath: string, body: unknown): MockResponse | undefined {
    const path = apiPath(rawPath)
    const parts = path.split('/')
    if (parts[1] !== 'game' || parts[2] !== 'matches' || !parts[3]) return undefined
    const match = matchById(parts[3])
    if (!match) return undefined
    ensure(seatOf(match, user) !== undefined, '对局不存在或无权访问', 404)
    const action = parts[4]
    if (method === 'GET') {
      if (action === 'replay') {
        ensure(match.status !== 'PLAYING', '对局结束后才可查看回放', 409)
        const seat = [...match.participants.entries()].find(([, value]) => value === user)![0]
        const frames = match.frames.map((frame) => publicState(frame, seat))
        const events = frames.map((_, seq) => ({
          seq, eventType: seq === 0 ? 'INITIAL' : 'ACTION', configVersion: 0, ruleVersion: gameOf(match.gameType).ruleVersion,
          ...(seq > 0 && match.moves[seq - 1] ? { move: clone(match.moves[seq - 1]!) } : {}),
        }))
        return success(simulated({ match: matchView(match, user), frames, events, decisions: [] }))
      }
      return success(matchView(match, user))
    }
    if (action === 'settings') ensure(false, match.arena === 'MULTI' ? '多人对局不支持回合设置' : '本地模拟暂不支持修改对局设置', 409)
    if (action === 'autopilot') ensure(false, match.arena === 'MULTI' ? '多人对局不支持 AI 托管' : '本地模拟暂不支持 AI 托管', 409)
    if (action === 'abandon') {
      if (match.status !== 'PLAYING') return success(matchView(match, user))
      const seat = [...match.participants.entries()].find(([, value]) => value === user)![0]
      if (match.arena === 'SOLO') settleMatch(match, 'ABANDONED')
      else if (match.humanCount === 2) {
        const other = match.seats.find((item) => item.seat !== seat)
        if (other) { match.position.state.finished = true; match.position.state.winner = other.seat }
        settleMatch(match, 'SELF_LEFT')
      } else {
        const current = match.seats[seat]
        if (current) current.system = true
        match.updatedAt = now()
      }
      return success(matchView(match, user))
    }
    if (action === 'ai-turns') {
      const data = object(body)
      ensure(Object.keys(data).every((key) => key === 'expectedVersion'), '请求包含不允许的字段')
      ensure(integer(data.expectedVersion, 0, Number.MAX_SAFE_INTEGER), 'expectedVersion 必须为非负整数')
      ensure(match.status === 'PLAYING', '对局已结束', 409)
      ensure(match.version === data.expectedVersion, '局面版本已更新，请先同步', 409)
      ensure(turnAutomated(match), '当前不是系统回合', 409)
      const seat = match.seats[match.position.state.turn]!
      const actionValue = chooseAiAction(match.position)
      advance(match, actionValue, seat.system || seat.offlineSince !== null ? 'TIMEOUT' : 'LOCAL', seat.system || seat.offlineSince !== null)
      return success(matchView(match, user))
    }
    if (action === 'actions') {
      const data = object(body)
      ensure(Object.keys(data).every((key) => key === 'commandId' || key === 'expectedVersion' || key === 'action'), '请求包含不允许的字段')
      const commandId = command(data.commandId)
      ensure(integer(data.expectedVersion, 0, Number.MAX_SAFE_INTEGER), 'expectedVersion 必须为非负整数')
      if (match.commands.has(commandId)) return success(matchView(match, user))
      ensure(match.status === 'PLAYING', '对局已结束', 409)
      ensure(match.version === data.expectedVersion, '局面版本已更新，请先同步', 409)
      const seat = [...match.participants.entries()].find(([, value]) => value === user)![0]
      ensure(match.position.state.turn === seat && !turnAutomated(match), '请等待你的回合', 409)
      advance(match, data.action as GameAction, 'HUMAN', false)
      match.commands.add(commandId)
      return success(matchView(match, user))
    }
    ensure(false, '未知模拟 API', 404)
  }


  return {
    accepts(method: string, rawPath: string) {
      const path = apiPath(rawPath)
      if (method === 'GET') return ['/game/lobby/rooms', '/game/lobby/me', '/game/matchmaking', '/game/leaderboard',
        '/game/history', '/game/history/stats', '/game/sessions'].includes(path) || roomPath.test(path)
      if (method === 'POST') return path === '/game/lobby/rooms' || path === '/game/lobby/rooms/join'
        || path === '/game/matchmaking' || roomAction.test(path)
      if (method === 'DELETE') return path === '/game/matchmaking'
      return false
    },
    handle,
    handleMatch,
    sessions,
    resetUser(user: MockUser) {
      queues.delete(user)
      matchedRooms.delete(user)
      lastRooms.delete(user)
      for (const room of [...rooms.values()]) {
        const member = memberOf(room, user)
        if (member) removeMember(room, member, 'DISSOLVED')
      }
      for (const [id, match] of [...matches.entries()]) {
        if (!match.seed && seatOf(match, user) !== undefined) matches.delete(id)
      }
      history.set(user, historySeeds[user]!.map(historyRow))
    },
    dispose() { disposed = true; rooms.clear(); queues.clear(); matchedRooms.clear(); lastRooms.clear(); matches.clear(); history.clear() },
  }
}
