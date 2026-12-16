// 仅验证 simulated 开发模拟与冻结 TypeScript 契约，不证明生产 Java 或全部经典规则正确。
// 规则测试显式注入随机源；接口测试仅调用内存 dispatcher 和虚拟计时器，不监听端口。
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { CreateMatch, GameAction, GameCatalog, GameMatch, GameReplay, GameState } from '../src/types/game'
import { applyAction, canConfigure, chooseAiAction, initialPosition, publicState, type Position, type Random } from '../src/mocks/engine'
import { seedAgents, type Scenario } from '../src/mocks/fixtures'
import { monopolyActions } from '../src/mocks/monopoly'
import type { MockResponse } from '../src/mocks/protocol'
import { createGameMockService } from '../src/mocks/service'

/** 各测试独立局面，默认由席位零操作；不会改动共享地图。 */
const initial = (scene: Scenario = 'normal', seats = 2) => initialPosition('MONOPOLY', seats, 0, 0, scene, () => 0.5)
const estate = (position: Position) => position.state.monopoly!

/** 使用生产 mock 的统一分派入口，并检查日志始终标注 simulated。 */
function step(position: Position, action: unknown, random: Random = () => 0.5): Position {
  const result = applyAction(position, action, random)
  expect(result.text).toContain('simulated')
  return result.position
}

/** 确定双骰只影响本次掷骰，不让客户端动作携带点数。 */
function dice(first: number, second: number): Random {
  const values = [(first - 0.5) / 6, (second - 0.5) / 6]
  return () => {
    const value = values.shift()
    if (value == null) throw new Error('本动作不应额外消耗随机数')
    return value
  }
}

/** 完整交易意图工厂；金额单位为 cent，而非展示层游戏币。 */
const offer = (patch: Partial<GameAction> = {}): GameAction => ({
  type: 'PROPOSE_TRADE', targetSeat: 1, giveCash: 0, receiveCash: 0,
  giveProperties: [1], receiveProperties: [3, 5], giveCards: [], receiveCards: [], redeemProperties: [], ...patch,
})

/** 拒绝必须为可解释的 400，且原输入局面完全不变。 */
function rejected(position: Position, action: unknown) {
  const before = structuredClone(position)
  expect(() => step(position, action)).toThrow(expect.objectContaining({ status: 400 }))
  expect(position).toEqual(before)
}

/** 白名单按层验证，避免仅断言某一个私有字段不存在造成漏检。 */
function expectPublic(state: GameState) {
  expect(Object.keys(state).sort()).toEqual(['type', 'ruleVersion', 'turn', 'phase', 'winner', 'finished', 'monopoly'].sort())
  const view = state.monopoly!
  expect(Object.keys(view).sort()).toEqual(['turnOwner', 'round', 'dice', 'doubles', 'bankHouses', 'bankHotels', 'players', 'tiles', 'purchaseTile', 'auction', 'trade', 'debt', 'effects', 'actions'].sort())
  for (const player of view.players) expect(Object.keys(player).sort()).toEqual(['seat', 'position', 'cash', 'jailTurns', 'bankrupt', 'jailCards'].sort())
  for (const tile of view.tiles) expect(Object.keys(tile).sort()).toEqual(['id', 'kind', 'name', 'group', 'price', 'buildingCost', 'mortgage', 'rents', 'owner', 'level', 'mortgaged'].sort())
  expect(JSON.stringify(state)).not.toMatch(/private-sentinel|"(?:stack|chance|community|buildSeats|buildRequests|bankAuctions|transfers|seed)"/)
}

describe('simulated MONOPOLY 初始地图、moneycent 与回合', () => {
  it.each([2, 3, 4])('%i 席公平初始化四十格、二十八地契及独立银行库存', (seats) => {
    const position = initial('normal', seats)
    const view = estate(position)
    expect(position.state).toMatchObject({ type: 'MONOPOLY', ruleVersion: 'monopoly-qiluo-classic-v1', phase: 'MANAGEMENT', turn: 0, winner: -1, finished: false })
    expect(view.tiles.map((tile) => tile.id)).toEqual(Array.from({ length: 40 }, (_, id) => id))
    expect(view.tiles.filter((tile) => tile.mortgage > 0)).toHaveLength(28)
    expect(view.tiles.filter((tile) => tile.kind === 'STREET')).toHaveLength(22)
    expect(view.tiles.filter((tile) => tile.kind === 'STATION')).toHaveLength(4)
    expect(view.tiles.filter((tile) => tile.kind === 'UTILITY')).toHaveLength(2)
    expect(new Set(view.tiles.filter((tile) => tile.kind === 'STREET').map((tile) => tile.group)).size).toBe(8)
    expect(view.players).toEqual(Array.from({ length: seats }, (_, seat) => ({ seat, position: 0, cash: 150000, jailTurns: 0, bankrupt: false, jailCards: [] })))
    expect(view).toMatchObject({ turnOwner: 0, round: 1, bankHouses: 32, bankHotels: 12, purchaseTile: -1, auction: null, trade: null, debt: null })
    expect(view.tiles.every((tile) => tile.owner === -1 && tile.level === 0 && !tile.mortgaged)).toBe(true)
    expect(view.tiles[39]).toMatchObject({ price: 40000, mortgage: 20000, buildingCost: 20000, rents: [5000, 20000, 60000, 140000, 170000, 200000] })
    expect(view.tiles.flatMap((tile) => [tile.price, tile.mortgage, tile.buildingCost, ...tile.rents]).every(Number.isSafeInteger)).toBe(true)
    expect([...position.monopoly!.chance].sort((a, b) => a - b)).toEqual(Array.from({ length: 16 }, (_, id) => id))
    view.tiles[1]!.owner = 0
    view.players[0]!.cash = 1
    expect(estate(initial()).tiles[1]!.owner).toBe(-1)
    expect(estate(initial()).players[0]!.cash).toBe(150000)
  })

  it('管理结束后逐席申请，回到原玩家掷骰；经过出发港发放二万 cent', () => {
    let position = step(initial('normal', 3), { type: 'FINISH_MANAGEMENT' })
    for (const turn of [0, 1, 2]) {
      expect(position.state).toMatchObject({ phase: 'BUILD_REQUESTS', turn })
      expect(estate(position).turnOwner).toBe(0)
      expect(canConfigure(position.state)).toBe(false)
      position = step(position, { type: 'FINISH_BUILD_REQUESTS' })
    }
    expect(position.state).toMatchObject({ phase: 'ROLL', turn: 0 })
    estate(position).players[0]!.position = 39
    position = step(position, { type: 'ESTATE_ROLL' }, dice(1, 3))
    expect(estate(position)).toMatchObject({ dice: [1, 3], purchaseTile: 3 })
    expect(estate(position).players[0]).toMatchObject({ position: 3, cash: 170000 })
    expect(estate(position).effects).toContainEqual({ kind: 'SALARY', text: '经过出发港领取奖励', seat: 0, amount: 20000 })
  })

  it('买地准确扣款并交接；错误地产与余额不足拒绝且不污染原局面', () => {
    const position = initial('monopoly-buy')
    rejected(position, { type: 'BUY_PROPERTY', propertyId: 6 })
    rejected(position, { type: 'BUY_PROPERTY', propertyId: 8, extra: 1 })
    const next = step(position, { type: 'BUY_PROPERTY', propertyId: 8 })
    expect(estate(next).tiles[8]!.owner).toBe(0)
    expect(estate(next).players[0]!.cash).toBe(140000)
    expect(next.state).toMatchObject({ turn: 1, phase: 'MANAGEMENT' })
    expect(estate(next)).toMatchObject({ turnOwner: 1, purchaseTile: -1 })
    expect(estate(position).tiles[8]!.owner).toBe(-1)
    estate(position).players[0]!.cash = 9999
    rejected(position, { type: 'BUY_PROPERTY', propertyId: 8 })
  })

  it('BUY_PROPERTY 可省略 propertyId（取当前 purchaseTile）；显式错误编号与未知键仍 400', () => {
    const position = initial('monopoly-buy')
    rejected(position, { type: 'BUY_PROPERTY', propertyId: 9 })
    rejected(position, { type: 'BUY_PROPERTY', propertyId: '8' })
    rejected(position, { type: 'BUY_PROPERTY', propertyId: null })
    rejected(position, { type: 'BUY_PROPERTY', extra: 1 })
    rejected(initial('normal'), { type: 'BUY_PROPERTY' })
    const next = step(position, { type: 'BUY_PROPERTY' })
    expect(estate(next).tiles[8]!.owner).toBe(0)
    expect(estate(next).players[0]!.cash).toBe(140000)
    expect(estate(next)).toMatchObject({ turnOwner: 1, purchaseTile: -1 })
    expect(next.state).toMatchObject({ turn: 1, phase: 'MANAGEMENT' })
    // 原局面不被污染：仍可正常购买。
    expect(estate(position).tiles[8]!.owner).toBe(-1)
    expect(step(position, { type: 'BUY_PROPERTY' }).state).toMatchObject({ phase: 'MANAGEMENT', turn: 1 })
  })

  it('拒买拍卖保留回合归属、轮流响应并跳过最高报价方，只收赢家报价', () => {
    let position = step(initial('monopoly-buy', 4), { type: 'DECLINE_PURCHASE' })
    expect(position.state).toMatchObject({ phase: 'AUCTION', turn: 0 })
    expect(estate(position)).toMatchObject({ turnOwner: 0, purchaseTile: -1, auction: { propertyId: 8, activeSeats: [0, 1, 2, 3] } })
    // 500 不是代表候选中的 100，仍是合法自定义金额。
    position = step(position, { type: 'AUCTION_BID', amount: 500 })
    expect(position.state.turn).toBe(1)
    rejected(position, { type: 'AUCTION_BID', amount: 500 })
    rejected(position, { type: 'AUCTION_BID', amount: 150100 })
    position = step(position, { type: 'AUCTION_BID', amount: 700 })
    expect(position.state.turn).toBe(2)
    position = step(position, { type: 'AUCTION_WITHDRAW' })
    expect(position.state.turn).toBe(3)
    position = step(position, { type: 'AUCTION_WITHDRAW' })
    expect(position.state.turn).toBe(0)
    position = step(position, { type: 'AUCTION_WITHDRAW' })
    expect(position.state).toMatchObject({ phase: 'MANAGEMENT', turn: 1 })
    expect(estate(position)).toMatchObject({ auction: null, turnOwner: 1 })
    expect(estate(position).tiles[8]!.owner).toBe(1)
    expect(estate(position).players.map((player) => player.cash)).toEqual([150000, 149300, 150000, 150000])
  })

  it('全员退出拍卖地产留在银行，原玩家不被迫买入', () => {
    let position = initial('monopoly-auction', 3)
    for (let turn = 0; turn < 3; turn += 1) {
      expect(position.state.turn).toBe(turn)
      position = step(position, { type: 'AUCTION_WITHDRAW' })
    }
    expect(estate(position).tiles[8]!.owner).toBe(-1)
    expect(estate(position).players.every((player) => player.cash === 150000)).toBe(true)
    expect(position.state).toMatchObject({ turn: 1, phase: 'MANAGEMENT' })
  })

  it.each([0, 99, 101, 150.5, '100', null, NaN, Infinity, Number.MAX_SAFE_INTEGER + 1])('拒绝非法报价 %s cent', (amount) => {
    rejected(initial('monopoly-auction'), { type: 'AUCTION_BID', amount })
  })

  it.each([
    { type: 'ESTATE_ROLL', dice: [6, 6] }, { type: 'FINISH_MANAGEMENT', userId: 1 },
    { type: 'BUY_PROPERTY', propertyId: 40 }, { type: 'BUY_PROPERTY', propertyId: 6 },
    { type: 'BUY_PROPERTY', propertyId: '8' }, { type: 'BUY_PROPERTY', propertyId: 8, extra: 1 },
    { type: 'DECLINE_PURCHASE', propertyId: 8 }, { type: 'TRANSFER_MORTGAGE_CHOICE', propertyId: 5, redeem: 'true' },
    { type: 'ROLL' }, { type: 'PAY_DEBT' }, null,
  ])('拒绝越权字段、未知或不完整动作 %#', (action) => {
    rejected(initial('monopoly-buy'), action)
  })
})

describe('simulated MONOPOLY 多资产交易、费用和债务恢复', () => {
  it.each([false, true])('多地契、双向现金、两类出狱卡原子交换，即时赎回=%s', (redeem) => {
    const position = initial('monopoly-trade')
    const view = estate(position)
    view.tiles[6]!.owner = 0
    view.tiles[1]!.mortgaged = true
    view.players[1]!.jailCards = ['COMMUNITY_JAIL']
    position.monopoly!.community = position.monopoly!.community.filter((card) => card !== 0)
    const action = offer({ giveCash: 12345, receiveCash: 2345, giveProperties: [1, 6], giveCards: ['CHANCE_JAIL'], receiveCards: ['COMMUNITY_JAIL'], redeemProperties: redeem ? [1, 5] : [] })
    const proposed = step(position, action)
    expect(proposed.state).toMatchObject({ phase: 'TRADE', turn: 1 })
    expect(estate(proposed).players).toEqual(view.players)
    expect(estate(proposed).tiles).toEqual(view.tiles)
    const accepted = step(proposed, { type: 'ACCEPT_TRADE' })
    const result = estate(accepted)
    expect(result.players.map((player) => player.cash)).toEqual(redeem ? [129000, 156700] : [139000, 159700])
    expect([1, 6, 3, 5].map((id) => result.tiles[id]!.owner)).toEqual([1, 1, 0, 0])
    expect([1, 5].map((id) => result.tiles[id]!.mortgaged)).toEqual([!redeem, !redeem])
    expect(result.players.map((player) => player.jailCards)).toEqual([['COMMUNITY_JAIL'], ['CHANCE_JAIL']])
    expect(result.players.every((player) => Number.isSafeInteger(player.cash))).toBe(true)
    expect(result.trade).toBeNull()
    expect(accepted.state).toMatchObject({ turn: 0, phase: 'MANAGEMENT' })
    expect(estate(proposed).tiles[1]!.owner).toBe(0)
  })

  it.each([
    { targetSeat: 0 }, { targetSeat: 3 }, { giveCash: -1 }, { giveCash: 0.1 }, { giveCash: '1' },
    { giveCash: Number.MAX_SAFE_INTEGER + 1 }, { giveProperties: [1, 1] }, { receiveProperties: [1] },
    { receiveProperties: [39] }, { giveCards: ['COMMUNITY_JAIL'] }, { giveCards: ['CHANCE_JAIL', 'CHANCE_JAIL'] },
    { redeemProperties: [3] }, { redeemProperties: [15] }, { giveProperties: null },
    { giveProperties: [], receiveProperties: [] }, { giveCash: 150001 },
  ])('拒绝非法交易清单、所有权、cash/费用边界 %#', (patch) => {
    rejected(initial('monopoly-trade'), { ...offer(), ...patch })
  })

  it('整组有建筑不能交易；接受时复验现金；失败保留原报价与所有资产', () => {
    const position = initial('monopoly-trade')
    estate(position).tiles[6]!.owner = 0
    estate(position).tiles[8]!.owner = 0
    estate(position).tiles[9]!.owner = 0
    estate(position).tiles[8]!.level = 1
    rejected(position, offer({ giveProperties: [6] }))
    let proposed = step(position, offer({ giveProperties: [], receiveProperties: [], receiveCash: 1000 }))
    estate(proposed).players[1]!.cash = 999
    rejected(proposed, { type: 'ACCEPT_TRADE' })
    proposed = step(proposed, { type: 'REJECT_TRADE' })
    expect(proposed.state).toMatchObject({ phase: 'MANAGEMENT', turn: 0 })
    expect(estate(proposed).trade).toBeNull()
  })

  it('现金足够交换但不够接收抵押费用时拒绝；还价只允许发回报价方', () => {
    const position = initial('monopoly-trade', 3)
    estate(position).players[0]!.cash = 999
    rejected(position, offer())
    estate(position).players[0]!.cash = 150000
    let proposed = step(position, offer())
    rejected(proposed, offer({ type: 'COUNTER_TRADE', targetSeat: 2, giveProperties: [3], receiveProperties: [1] }))
    proposed = step(proposed, offer({ type: 'COUNTER_TRADE', targetSeat: 0, giveProperties: [3, 5], receiveProperties: [1], receiveCash: 1 }))
    expect(proposed.state).toMatchObject({ turn: 0, phase: 'TRADE' })
    proposed = step(proposed, { type: 'ACCEPT_TRADE' })
    expect(proposed.state).toMatchObject({ turn: 0, phase: 'MANAGEMENT' })
    expect(estate(proposed).players.map((player) => player.cash)).toEqual([148999, 150001, 150000])
  })

  it('可变现总额恰等于债务时禁止破产，三次抵押自动清偿并恢复回合', () => {
    let position = initial('monopoly-debt')
    rejected(position, { type: 'DECLARE_BANKRUPTCY' })
    for (const id of [5, 15]) {
      position = step(position, { type: 'MORTGAGE', propertyId: id })
      expect(position.state.phase).toBe('DEBT')
    }
    position = step(position, { type: 'MORTGAGE', propertyId: 24 })
    expect(estate(position).debt).toBeNull()
    expect(estate(position).players.map((player) => player.cash)).toEqual([0, 225000])
    expect(position.state).toMatchObject({ phase: 'MANAGEMENT', turn: 1 })
  })

  it('债务中多资产换现金获救，交易回应结束后支付原债权人而非直接跳回合', () => {
    let position = initial('monopoly-debt', 3)
    const action = offer({ targetSeat: 2, giveProperties: [5, 15], receiveProperties: [], receiveCash: 32000 })
    position = step(position, action)
    expect(position.state).toMatchObject({ turn: 2, phase: 'TRADE' })
    expect(estate(position).debt?.amount).toBe(75000)
    position = step(position, { type: 'ACCEPT_TRADE' })
    expect(estate(position).players.map((player) => player.cash)).toEqual([0, 225000, 118000])
    expect([5, 15, 24].map((id) => estate(position).tiles[id]!.owner)).toEqual([2, 2, 0])
    expect(estate(position).debt).toBeNull()
    expect(position.state).toMatchObject({ turn: 1, phase: 'MANAGEMENT' })
  })

  it('救援交易被拒绝后仍停在原债务，不丢失恢复点', () => {
    const position = initial('monopoly-debt')
    const declined = step(step(position, offer({ giveProperties: [5], receiveProperties: [], receiveCash: 1000 })), { type: 'REJECT_TRADE' })
    expect(declined.state).toMatchObject({ phase: 'DEBT', turn: 0 })
    expect(estate(declined).debt).toEqual(estate(position).debt)
    expect(declined.monopoly!.stack).toEqual(position.monopoly!.stack)
  })

  it('对玩家破产后继承抵押地产，先付利息再选择本金，不重收利息', () => {
    const position = initial('normal', 3)
    Object.assign(position.state, { phase: 'DEBT', turn: 0 })
    Object.assign(estate(position), { debt: { debtor: 0, creditor: 1, amount: 2000, reason: 'simulated 租金' } })
    estate(position).players[0]!.cash = 100
    Object.assign(estate(position).tiles[5]!, { owner: 0, mortgaged: true })
    position.monopoly!.stack = [{ kind: 'LANDING' }]
    let next = step(position, { type: 'DECLARE_BANKRUPTCY' })
    expect(next.state).toMatchObject({ phase: 'TRANSFER', turn: 1, finished: false })
    expect(estate(next).players[0]).toMatchObject({ bankrupt: true, cash: 0 })
    expect(estate(next).players[1]!.cash).toBe(149100)
    expect(estate(next).tiles[5]).toMatchObject({ owner: 1, mortgaged: true })
    next = step(next, { type: 'TRANSFER_MORTGAGE_CHOICE', propertyId: 5, redeem: true })
    expect(estate(next).players[1]!.cash).toBe(139100)
    expect(estate(next).tiles[5]!.mortgaged).toBe(false)
    expect(next.state).toMatchObject({ phase: 'MANAGEMENT', turn: 1 })
  })

  it('对银行破产后未抵押地产逐项拍卖，人类竞价窗口不会被一次跳过', () => {
    const position = initial('normal', 3)
    position.state.phase = 'DEBT'
    estate(position).players[0]!.cash = 0
    estate(position).tiles[5]!.owner = 0
    estate(position).tiles[15]!.owner = 0
    estate(position).debt = { debtor: 0, creditor: -1, amount: 20001, reason: 'simulated 税费' }
    position.monopoly!.stack = [{ kind: 'LANDING' }]
    let next = step(position, { type: 'DECLARE_BANKRUPTCY' })
    for (const id of [5, 15]) {
      expect(next.state).toMatchObject({ phase: 'AUCTION', turn: 1 })
      expect(estate(next).auction).toMatchObject({ propertyId: id, activeSeats: [1, 2] })
      next = step(next, { type: 'AUCTION_BID', amount: 100 })
      next = step(next, { type: 'AUCTION_WITHDRAW' })
      expect(estate(next).tiles[id]!.owner).toBe(1)
    }
    expect(next.state).toMatchObject({ phase: 'MANAGEMENT', turn: 1 })
    expect(estate(next).players[1]!.cash).toBe(149800)
  })
})

describe('simulated MONOPOLY 建筑、监狱与公开投影', () => {
  it('建售均匀、抵押前必须出售整组建筑，抵押后赎回含百分之十利息', () => {
    let position = step(initial('monopoly-build'), { type: 'REQUEST_BUILD', propertyId: 1 })
    expect(estate(position)).toMatchObject({ bankHouses: 31 })
    rejected(position, { type: 'REQUEST_BUILD', propertyId: 1 })
    rejected(position, { type: 'MORTGAGE', propertyId: 3 })
    position = step(position, { type: 'REQUEST_BUILD', propertyId: 3 })
    position = step(position, { type: 'SELL_BUILDING', propertyId: 1 })
    rejected(position, { type: 'SELL_BUILDING', propertyId: 1 })
    position = step(position, { type: 'SELL_GROUP', propertyId: 3 })
    expect(estate(position).bankHouses).toBe(32)
    expect(estate(position).players[0]!.cash).toBe(145000)
    position = step(position, { type: 'MORTGAGE', propertyId: 1 })
    expect(estate(position).players[0]!.cash).toBe(148000)
    position = step(position, { type: 'REDEEM', propertyId: 1 })
    expect(estate(position).players[0]!.cash).toBe(144700)
    expect(estate(position).tiles[1]!.mortgaged).toBe(false)
  })

  it('第三次非双骰触发出狱费债务，抵押清偿后按已掷点数继续移动', () => {
    const position = initial('monopoly-jail')
    estate(position).players[0]!.cash = 0
    estate(position).tiles[5]!.owner = 0
    let next = step(position, { type: 'ESTATE_ROLL' }, dice(1, 2))
    expect(next.state).toMatchObject({ phase: 'DEBT', turn: 0 })
    expect(estate(next).debt).toMatchObject({ amount: 5000, creditor: -1 })
    next = step(next, { type: 'MORTGAGE', propertyId: 5 })
    expect(estate(next).players[0]).toMatchObject({ position: 13, jailTurns: 0, cash: 5000 })
    expect(next.state).toMatchObject({ phase: 'PURCHASE', turn: 0 })
    expect(estate(next).purchaseTile).toBe(13)
  })

  it('出狱卡回到对应私有牌堆；正常双骰连掷第三次入狱并交接', () => {
    const jailed = initial('monopoly-jail')
    const released = step(jailed, { type: 'USE_JAIL_CARD', cardId: 'COMMUNITY_JAIL' })
    expect(estate(released).players[0]).toMatchObject({ jailTurns: 0, jailCards: [], cash: 150000 })
    expect(released.monopoly!.community).toHaveLength(16)
    expect(released.state.phase).toBe('ROLL')
    const position = initial()
    position.state.phase = 'ROLL'
    estate(position).doubles = 2
    const next = step(position, { type: 'ESTATE_ROLL' }, dice(4, 4))
    expect(estate(next).players[0]).toMatchObject({ position: 10, jailTurns: 1, cash: 150000 })
    expect(estate(next).doubles).toBe(0)
    expect(next.state).toMatchObject({ phase: 'MANAGEMENT', turn: 1 })
  })

  it.each<Scenario>(['normal', 'monopoly-buy', 'monopoly-auction', 'monopoly-trade', 'monopoly-build', 'monopoly-debt', 'monopoly-jail', 'monopoly-transfer'])('%s 场景提供非空、可执行的公开动作和仅本地策略', (scene) => {
    const position = initial(scene)
    const actions = monopolyActions({ state: position.state, monopoly: position.monopoly! })
    expect(actions.length).toBeGreaterThan(0)
    for (const action of actions) expect(() => step(position, action)).not.toThrow()
    expect(actions).toContainEqual(chooseAiAction(position))
    expectPublic(publicState(position.state, 0))
  })

  it('公开投影逐层丢弃内部牌序/恢复栈/新增私有字段，修改响应不污染局面', () => {
    const position = step(initial('monopoly-trade'), offer())
    Object.assign(position.state, { seed: 'private-sentinel', stack: position.monopoly!.stack })
    Object.assign(estate(position), { chance: position.monopoly!.chance, community: position.monopoly!.community, buildRequests: ['private-sentinel'] })
    Object.assign(estate(position).players[0]!, { privateNote: 'private-sentinel' })
    Object.assign(estate(position).tiles[1]!, { privateNote: 'private-sentinel' })
    Object.assign(estate(position).trade!, { privateNote: 'private-sentinel' })
    Object.assign(estate(position).effects[0]!, { privateNote: 'private-sentinel' })
    const view = publicState(position.state, 0)
    expectPublic(view)
    expect(publicState(position.state, 1)).toEqual(view)
    view.monopoly!.players[0]!.cash = 0
    view.monopoly!.players[0]!.jailCards.length = 0
    view.monopoly!.tiles[1]!.rents[0] = 0
    view.monopoly!.trade!.giveProperties.length = 0
    view.monopoly!.actions.length = 0
    expect(estate(position).players[0]!.cash).toBe(150000)
    expect(estate(position).players[0]!.jailCards).toEqual(['CHANCE_JAIL'])
    expect(estate(position).tiles[1]!.rents[0]).toBe(200)
    expect(estate(position).trade!.giveProperties).toEqual([1])
    expect(estate(position).actions.length).toBeGreaterThan(0)
  })
})

describe('simulated MONOPOLY 完整 mock 接口链路', () => {
  let service: ReturnType<typeof createGameMockService>
  let token: string
  let sequence: number
  let random: ReturnType<typeof vi.fn<Random>>

  /** 所有成功响应先验证 simulated，不能将内存接口当作真实服务成功。 */
  const data = <T>(response: MockResponse): T => {
    expect(response.status, response.body.msg).toBe(200)
    expect(response.body).toMatchObject({ code: 200, simulated: true })
    return response.body.data as T
  }
  const request = (method: string, path: string, body?: unknown, authorization = token) => service.handle({ method, path: `/dev-api${path}`, body, authorization: `Bearer ${authorization}` })
  const config = (agents = 1, firstPlayer: CreateMatch['firstPlayer'] = 'HUMAN'): CreateMatch => ({ commandId: `create-${sequence++}`, gameType: 'MONOPOLY', agents: seedAgents().slice(0, agents), firstPlayer, mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false })
  const create = (scene: Scenario = 'normal', agents = 1, first: CreateMatch['firstPlayer'] = 'HUMAN') => {
    data(request('POST', '/__mock/scenario', { scenario: scene }))
    return data<GameMatch>(request('POST', '/game/matches', config(agents, first)))
  }
  const get = (match: GameMatch) => data<GameMatch>(request('GET', `/game/matches/${match.id}/updates?afterSeq=${match.version}`))
  const act = (match: GameMatch, action: unknown, commandId = `action-${sequence++}`) => request('POST', `/game/matches/${match.id}/actions`, { commandId, expectedVersion: match.version, action })
  const ai = (match: GameMatch) => request('POST', `/game/matches/${match.id}/ai-turns`, { expectedVersion: match.version })
  const preferences = (match: GameMatch) => ({ commandId: `settings-${sequence++}`, expectedVersion: match.version, mode: 'TEXT_ONLY', reasoningEffort: '', thinkingEnabled: false })
  const abandon = (match: GameMatch) => data<GameMatch>(request('POST', `/game/matches/${match.id}/abandon`))
  const replay = (match: GameMatch) => data<GameReplay>(request('GET', `/game/matches/${match.id}/replay`))

  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-01-01T12:00:00Z'))
    sequence = 0
    random = vi.fn(() => 0.5)
    service = createGameMockService({ random })
    // 公开演示登录口令从环境注入，测试不保存会话令牌或真实凭证。
    const response = service.handle({ method: 'POST', path: '/dev-api/login', body: { username: 'mock-player', password: 'mock123' } })
    expect(response.status).toBe(200)
    token = String(response.body.token)
  })
  afterEach(() => {
    service.dispose()
    expect(vi.getTimerCount()).toBe(0)
    vi.useRealTimers()
    vi.restoreAllMocks()
  })

  it.each([1, 2, 3])('广场/详情/创建/列表/续局贯通，%i 个 AI，规则版本与必需字段一致', (agents) => {
    const catalog = data<GameCatalog[]>(request('GET', '/game/catalog'))
    const detail = data<GameCatalog>(request('GET', '/game/catalog/MONOPOLY'))
    expect(catalog).toContainEqual(detail)
    expect(detail).toMatchObject({ type: 'MONOPOLY', minAi: 1, maxAi: 3, simulated: true })
    expect(detail.rules.join('')).toContain('简化模拟')
    const match = create('normal', agents)
    expect(match).toMatchObject({ ruleVersion: detail.ruleVersion, simulated: true, canConfigure: true, version: 0 })
    expect(match.state.ruleVersion).toBe(detail.ruleVersion)
    expect(match.seats).toHaveLength(agents + 1)
    expect(match.state.monopoly!.players).toHaveLength(agents + 1)
    // mock-player 混合列表另含种子冒险存档 simulated-adventure；本用例只核对新建对局。
    expect(data<GameMatch[]>(request('GET', '/game/matches')).filter((item) => item.id !== 'simulated-adventure')).toEqual([match])
    expect(get(match)).toEqual(match)
    expectPublic(match.state)
    const saved = structuredClone(match)
    match.state.monopoly!.players[0]!.cash = 0
    expect(get(match)).toEqual(saved)
  })

  it('创建幂等、双标签页同版本竞争仅一次成交、重试无重复动作、失败不占命令号', async () => {
    data(request('POST', '/__mock/scenario', { scenario: 'monopoly-buy' }))
    const input = config()
    const match = data<GameMatch>(request('POST', '/game/matches', input))
    expect(data<GameMatch>(request('POST', '/game/matches', input))).toEqual(match)
    // 两个微任务模拟两个标签页；这里验证内存串行版本控制，不代表数据库并发测试。
    const responses = await Promise.all([
      Promise.resolve().then(() => act(match, { type: 'BUY_PROPERTY', propertyId: 8 }, 'tab-a')),
      Promise.resolve().then(() => act(match, { type: 'DECLINE_PURCHASE' }, 'tab-b')),
    ])
    expect(responses.map((response) => response.status)).toEqual([200, 409])
    const bought = data<GameMatch>(responses[0]!)
    expect(bought).toMatchObject({ version: 1, simulated: true })
    expect(bought.moves).toHaveLength(1)
    expect(data<GameMatch>(act(match, { type: 'BUY_PROPERTY', propertyId: 8 }, 'tab-a'))).toEqual(bought)
    const second = create('monopoly-buy')
    expect(act(second, { type: 'BUY_PROPERTY', propertyId: 9 }, 'retry').status).toBe(400)
    expect(get(second)).toEqual(second)
    expect(data<GameMatch>(act(second, { type: 'BUY_PROPERTY', propertyId: 8 }, 'retry')).version).toBe(1)
    // 契约允许 BUY_PROPERTY 省略 propertyId：取当前待购地产并完成扣款过户。
    const third = create('monopoly-buy')
    const auto = data<GameMatch>(act(third, { type: 'BUY_PROPERTY' }, 'default-buy'))
    expect(auto).toMatchObject({ version: 1, status: 'PLAYING' })
    expect(auto.state.monopoly!.tiles[8]!.owner).toBe(0)
    expect(auto.state.monopoly!.players[0]!.cash).toBe(140000)
    expect(auto.moves[0]?.action).toEqual({ type: 'BUY_PROPERTY' })
  })

  it('拒买后人类报价与 AI 退出逐步交接，GET 不驱动任务，LOCAL 不记模型费用', () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValue(new Error('测试禁止联网'))
    let match = create('monopoly-buy', 2)
    match = data<GameMatch>(act(match, { type: 'DECLINE_PURCHASE' }))
    match = data<GameMatch>(act(match, { type: 'AUCTION_BID', amount: 500 }))
    expect(match.state).toMatchObject({ phase: 'AUCTION', turn: 1 })
    expect(match.state.monopoly!.turnOwner).toBe(0)
    vi.advanceTimersByTime(60000)
    expect(get(match)).toEqual(match)
    for (const seat of [1, 2]) {
      expect(match.state.turn).toBe(seat)
      const queued = data<GameMatch>(ai(match))
      expect(data<GameMatch>(ai(match))).toEqual(queued)
      expect(queued).toMatchObject({ canConfigure: false, job: { source: 'LOCAL', phase: 'QUEUED' } })
      expect(act(match, { type: 'AUCTION_WITHDRAW' }).status).toBe(409)
      vi.runAllTimers()
      const completed = get(match)
      expect(completed).toMatchObject({ version: match.version + 1, job: { source: 'LOCAL', phase: 'FALLBACK' } })
      expect(data<GameMatch>(ai(match))).toEqual(completed)
      match = completed
    }
    expect(match.state).toMatchObject({ phase: 'MANAGEMENT', turn: 1 })
    expect(match.state.monopoly!.tiles[8]!.owner).toBe(0)
    expect(match.state.monopoly!.players[0]!.cash).toBe(149500)
    expect(match.moves.map((move) => move.source)).toEqual(['HUMAN', 'HUMAN', 'LOCAL', 'LOCAL'])
    const adminLogin = service.handle({ method: 'POST', path: '/dev-api/login', body: { username: 'mock-admin', password: 'mock123' } })
    expect(adminLogin.status).toBe(200)
    expect(data(request('GET', '/monitor/gameAi/calls', undefined, String(adminLogin.body.token)))).toEqual([])
    expect(fetch).not.toHaveBeenCalled()
  })

  it.each<Scenario>(['monopoly-buy', 'monopoly-auction', 'monopoly-jail', 'monopoly-debt', 'monopoly-transfer'])('%s 不可配置阶段必须在 settings 入口拒绝且不增版本', (scene) => {
    const match = create(scene)
    expect(match.canConfigure).toBe(false)
    // 正向断言保留真实失败，不能用 it.fails/skip 把接入缺陷伪装成通过。
    const response = request('POST', `/game/matches/${match.id}/settings`, preferences(match))
    expect(response.status).toBe(409)
    expect(get(match)).toEqual(match)
  })

  it('交易回复阶段不可配置，不允许更换等待回应的席位配置', () => {
    let match = create('monopoly-trade')
    match = data<GameMatch>(act(match, offer()))
    expect(match.canConfigure).toBe(false)
    expect(request('POST', `/game/matches/${match.id}/settings`, preferences(match)).status).toBe(409)
    expect(get(match)).toEqual(match)
  })

  it('多资产债务救援贯通 actions/ai-turns/updates，并保留公开回放', () => {
    let match = create('monopoly-debt', 2)
    match = data<GameMatch>(act(match, offer({ targetSeat: 2, giveProperties: [5, 15], receiveProperties: [], receiveCash: 32000 })))
    data(ai(match))
    vi.runAllTimers()
    match = get(match)
    expect(match.state).toMatchObject({ phase: 'MANAGEMENT', turn: 1 })
    expect(match.state.monopoly!.debt).toBeNull()
    expect(match.state.monopoly!.players.map((player) => player.cash)).toEqual([0, 225000, 118000])
    const record = replay(abandon(match))
    expect(record.events.map((event) => event.eventType)).toEqual(['INITIAL', 'ACTION', 'ACTION', 'ABANDON'])
    expect(record.frames[1]!.monopoly!.trade).toMatchObject({ from: 0, to: 2, giveProperties: [5, 15], receiveCash: 32000 })
    expect(record.frames[2]!.monopoly!.trade).toBeNull()
    for (const frame of record.frames) expectPublic(frame)
  })

  it('设置/动作/双骰/放弃事件对齐，回放不重新随机，历史副本与动画不串帧', () => {
    let match = create()
    expect(request('GET', `/game/matches/${match.id}/replay`).status).toBe(409)
    const settings = preferences(match)
    match = data<GameMatch>(request('POST', `/game/matches/${match.id}/settings`, settings))
    expect(data<GameMatch>(request('POST', `/game/matches/${match.id}/settings`, settings))).toEqual(match)
    match = data<GameMatch>(act(match, { type: 'FINISH_MANAGEMENT' }))
    match = data<GameMatch>(act(match, { type: 'FINISH_BUILD_REQUESTS' }))
    data(ai(match)); vi.runAllTimers(); match = get(match)
    expect(match.state).toMatchObject({ phase: 'ROLL', turn: 0 })
    match = data<GameMatch>(act(match, { type: 'ESTATE_ROLL' }))
    expect(match.state.monopoly!.dice).toEqual([4, 4])
    match = data<GameMatch>(act(match, { type: 'BUY_PROPERTY', propertyId: 8 }))
    const done = abandon(match)
    expect(done.canConfigure).toBe(false)
    random.mockClear()
    const record = replay(done)
    expect(record.events.map((event) => event.eventType)).toEqual(['INITIAL', 'SETTINGS', 'ACTION', 'ACTION', 'ACTION', 'ACTION', 'ACTION', 'ABANDON'])
    expect(record.events.map((event) => event.seq)).toEqual(Array.from({ length: 8 }, (_, seq) => seq))
    expect(record.frames).toHaveLength(record.events.length)
    expect(record.events.map((event) => event.configVersion)).toEqual([0, 1, 1, 1, 1, 1, 1, 1])
    expect(record.events[5]!.randomEvent).toEqual({ diceValues: [4, 4] })
    expect(record.events[5]!.effects).toContainEqual({ kind: 'DICE', text: '掷出双骰', seat: 0, dice: [4, 4] })
    expect(record.events.filter((event) => event.eventType !== 'ACTION').every((event) => event.move == null && event.effects?.length === 0)).toBe(true)
    record.events.forEach((event, index) => expect(event.effects).toEqual(record.frames[index]!.monopoly!.effects))
    expect(record.frames[5]!.monopoly!.tiles[8]!.owner).toBe(-1)
    expect(record.frames[6]!.monopoly!.tiles[8]!.owner).toBe(0)
    for (const frame of record.frames) expectPublic(frame)
    expect(replay(done)).toEqual(record)
    record.frames[0]!.monopoly!.players[0]!.cash = -1
    expect(replay(done).frames[0]!.monopoly!.players[0]!.cash).toBe(150000)
    expect(random).not.toHaveBeenCalled()
  })

  it.each<Scenario>(['near-win', 'near-loss'])('%s 以最后存活席位结算，finished 无动作且回放不泄露运行时', (scene) => {
    let match = create(scene, 3)
    if (match.state.turn === match.humanSeat) match = data<GameMatch>(act(match, { type: 'DECLARE_BANKRUPTCY' }))
    else { data(ai(match)); vi.runAllTimers(); match = get(match) }
    expect(match).toMatchObject({ status: 'FINISHED', simulated: true, canConfigure: false })
    expect(match.state).toMatchObject({ phase: 'FINISHED', finished: true })
    expect(match.result).toContain(scene === 'near-win' ? '你获胜' : '落败')
    expect(match.result).toContain('simulated')
    expect(match.state.monopoly!.actions).toEqual([])
    expect(act(match, { type: 'FINISH_MANAGEMENT' }).status).toBe(409)
    const record = replay(match)
    expect(record.events.map((event) => event.eventType)).toEqual(['INITIAL', 'ACTION'])
    expect(record.frames.at(-1)).toEqual(match.state)
    record.frames.forEach(expectPublic)
  })

  it('放弃取消待执行 LOCAL 任务，旧计时器不会写入迟到动作', () => {
    const match = create('normal', 1, 'AI')
    data(ai(match))
    const done = abandon(match)
    expect(done).toMatchObject({ status: 'ABANDONED', version: 1, canConfigure: false, job: { phase: 'CANCELLED' } })
    vi.runAllTimers()
    expect(get(done)).toEqual(done)
    expect(replay(done).events.map((event) => event.eventType)).toEqual(['INITIAL', 'ABANDON'])
  })
})
