import type { GameAction, GameState, MonopolyEffect, MonopolyTile, MonopolyView } from '../types/game'
import type { Scenario } from './fixtures'
import { monopolyLabels, monopolyTiles } from './monopolyData'
import { jailCards, monopolyAction, tradeFees, validateTrade } from './monopolyTrade'
import { ensure, integer, MockError } from './protocol'

/** 中断恢复只保存在模拟引擎内部，不能出现在公开状态或回放中。 */
type Continuation = { kind: 'PHASE'; phase: string; turn: number } | { kind: 'LANDING' | 'TRANSFERS' | 'BANK_AUCTIONS' | 'BUILDS' } | { kind: 'MOVE'; distance: number }
export interface MonopolyRuntime {
  stack: Continuation[]
  buildSeats: number[]
  buildRequests: { seat: number; propertyId: number }[]
  transfers: { seat: number; propertyId: number; interestPaid: boolean }[]
  bankAuctions: number[]
  chance: number[]
  community: number[]
}
export interface MonopolyPosition { state: GameState; monopoly: MonopolyRuntime }
type Random = () => number
const viewOf = (position: MonopolyPosition) => position.state.monopoly!
const playerOf = (position: MonopolyPosition) => viewOf(position).players[position.state.turn]!
const living = (view: MonopolyView) => view.players.filter((player) => !player.bankrupt).map((player) => player.seat)
const groupOf = (view: MonopolyView, tile: MonopolyTile) => view.tiles.filter((item) => item.kind === 'STREET' && item.group === tile.group)
const isAssetPhase = (phase: string) => ['MANAGEMENT', 'BUILD_REQUESTS', 'DEBT'].includes(phase)

/** 金额只经安全整数运算写回，禁止浮点或溢出的现金状态。 */
function cash(position: MonopolyPosition, seat: number, delta: number) {
  const player = viewOf(position).players[seat]!
  ensure(integer(player.cash + delta, 0, Number.MAX_SAFE_INTEGER), '现金不足或超出安全整数范围')
  player.cash += delta
}

/** effects 每次提交先清空，只记录当前动作已发生的公开事件。 */
function effect(position: MonopolyPosition, kind: string, text: string, extra: Omit<MonopolyEffect, 'kind' | 'text'> = {}) {
  viewOf(position).effects.push({ kind, text, ...extra })
}

/** 种子随机只用于私有牌堆洗牌与掷骰；不写入公开协议。 */
function deck(random: Random): number[] {
  const cards = Array.from({ length: 16 }, (_, index) => index)
  for (let index = cards.length - 1; index > 0; index -= 1) {
    const target = Math.floor(random() * (index + 1))
    ;[cards[index], cards[target]] = [cards[target]!, cards[index]!]
  }
  return cards
}

/** 下一个存活席位的管理阶段；原回合玩家破产时也能安全前进。 */
function nextTurn(position: MonopolyPosition) {
  const view = viewOf(position)
  let next = view.turnOwner
  do { next = (next + 1) % view.players.length } while (view.players[next]!.bankrupt)
  if (next <= view.turnOwner) view.round += 1
  view.turnOwner = next
  view.doubles = 0
  position.state.turn = next
  position.state.phase = 'MANAGEMENT'
}

/** 消费一层恢复点；嵌套债务、继承和拍卖均回到原规则阶段而非任意新回合。 */
function resume(position: MonopolyPosition) {
  if (position.state.finished) return
  const view = viewOf(position)
  const point = position.monopoly.stack.pop()
  if (!point) { nextTurn(position); return }
  if (point.kind === 'PHASE') {
    if (view.players[point.turn]!.bankrupt) { resume(position); return }
    position.state.phase = point.phase
    position.state.turn = point.turn
  } else if (point.kind === 'LANDING') {
    if (view.doubles > 0 && !view.players[view.turnOwner]!.bankrupt && view.players[view.turnOwner]!.jailTurns === 0) {
      position.state.turn = view.turnOwner
      position.state.phase = 'ROLL'
    } else nextTurn(position)
  } else if (point.kind === 'MOVE') {
    if (view.players[view.turnOwner]!.bankrupt) { resume(position); return }
    view.players[view.turnOwner]!.jailTurns = 0
    move(position, point.distance)
  } else if (point.kind === 'TRANSFERS') transferNext(position)
  else if (point.kind === 'BANK_AUCTIONS') bankAuctionNext(position)
  else resolveBuilds(position)
}

/** 立即支付或建立可救援债务；调用方预先存好付款后的恢复点。 */
function pay(position: MonopolyPosition, debtor: number, creditor: number, amount: number, reason: string) {
  const view = viewOf(position)
  if (view.players[debtor]!.cash < amount) {
    view.debt = { debtor, creditor, amount, reason }
    position.state.turn = debtor
    position.state.phase = 'DEBT'
    effect(position, 'DEBT', reason, { seat: debtor, amount })
    return
  }
  cash(position, debtor, -amount)
  if (creditor >= 0) cash(position, creditor, amount)
  effect(position, 'PAYMENT', reason, { seat: debtor, from: debtor, to: creditor, amount })
  resume(position)
}

/** 资产处置或交易使现金充足时自动清偿，不需要额外虚构 PAY_DEBT 动作。 */
function settleDebt(position: MonopolyPosition) {
  const view = viewOf(position)
  const debt = view.debt
  if (position.state.phase !== 'DEBT' || !debt || view.players[debt.debtor]!.cash < debt.amount) return
  view.debt = null
  pay(position, debt.debtor, debt.creditor, debt.amount, debt.reason)
}

/** 入狱不领取绕圈奖励，也清除双骰奖励。 */
function jail(position: MonopolyPosition) {
  const view = viewOf(position)
  const player = view.players[view.turnOwner]!
  player.position = 10
  player.jailTurns = 1
  view.doubles = 0
  effect(position, 'JAIL', '进入监狱', { seat: player.seat, to: 10 })
  resume(position)
}

/** 地产租金：完整色组、车站数量与公用事业按本次双骰计算。 */
function rent(view: MonopolyView, tile: MonopolyTile): number {
  if (tile.kind === 'STREET') return tile.rents[tile.level]! * (tile.level === 0 && groupOf(view, tile).every((item) => item.owner === tile.owner) ? 2 : 1)
  const count = view.tiles.filter((item) => item.kind === tile.kind && item.owner === tile.owner).length
  if (tile.kind === 'STATION') return tile.rents[count - 1]!
  return view.dice.reduce((sum, die) => sum + die, 0) * tile.rents[count > 1 ? 1 : 0]!
}

/** 简化但可玩的十六张卡组：移动、收支、修缮、监狱与出狱卡；私有顺序不公开。 */
function draw(position: MonopolyPosition, community: boolean) {
  const view = viewOf(position)
  const cards = community ? position.monopoly.community : position.monopoly.chance
  const card = cards.shift()!
  const id = community ? 'COMMUNITY_JAIL' : 'CHANCE_JAIL'
  const player = view.players[view.turnOwner]!
  if (card !== 0) cards.push(card)
  effect(position, 'CARD', `${community ? '社区' : '机会'}卡`, { seat: player.seat, cardId: card === 0 ? id : `${community ? 'COMMUNITY' : 'CHANCE'}_${card}` })
  if (card === 0) { player.jailCards.push(id); resume(position); return }
  if (card === 1) { jail(position); return }
  if (card === 2) { move(position, (40 - player.position) % 40); return }
  if (!community && card === 3) { move(position, -3); return }
  if (!community && [4, 5, 6].includes(card)) {
    const target = card === 4 ? 24 : card === 5 ? 11 : 39
    move(position, (target - player.position + 40) % 40)
    return
  }
  if (card === 7) {
    const amount = view.tiles.filter((tile) => tile.owner === player.seat).reduce((sum, tile) => sum + (tile.level === 5 ? 10000 : tile.level * 2500), 0)
    pay(position, player.seat, -1, amount, '卡牌建筑修缮费')
  } else if ([8, 9, 10].includes(card)) pay(position, player.seat, -1, card === 8 ? 5000 : card === 9 ? 10000 : 15000, '卡牌费用')
  else { cash(position, player.seat, card === 15 ? 20000 : 10000); effect(position, 'INCOME', '收到卡牌奖励', { seat: player.seat, amount: card === 15 ? 20000 : 10000 }); resume(position) }
}

/** 移动仅由引擎骰子或卡牌驱动；落点强制事件完成前保留 LANDING 恢复点。 */
function move(position: MonopolyPosition, distance: number) {
  const view = viewOf(position)
  const player = view.players[view.turnOwner]!
  const from = player.position
  if (distance > 0 && from + distance >= 40) { cash(position, player.seat, 20000); effect(position, 'SALARY', '经过出发港领取奖励', { seat: player.seat, amount: 20000 }) }
  player.position = (from + distance + 40) % 40
  effect(position, 'MOVE', '移动到落点', { seat: player.seat, from, to: player.position })
  const tile = view.tiles[player.position]!
  if (tile.mortgage > 0) {
    if (tile.owner < 0) { view.purchaseTile = tile.id; position.state.turn = player.seat; position.state.phase = 'PURCHASE' }
    else if (tile.owner !== player.seat && !tile.mortgaged) pay(position, player.seat, tile.owner, rent(view, tile), `支付${tile.name}租金`)
    else resume(position)
  } else if (tile.kind === 'TAX') pay(position, player.seat, -1, tile.price, tile.name)
  else if (tile.kind === 'GO_TO_JAIL') jail(position)
  else if (tile.kind === 'CHANCE' || tile.kind === 'COMMUNITY') draw(position, tile.kind === 'COMMUNITY')
  else resume(position)
}

/** 建房/卖房遵守色组均匀规则，酒店与房屋库存独立。 */
function canBuild(position: MonopolyPosition, tile: MonopolyTile, seat: number, checkCash = true) {
  const view = viewOf(position)
  ensure(tile.kind === 'STREET' && tile.owner === seat && tile.level < 5, '只能在自己的街道建房')
  const group = groupOf(view, tile)
  ensure(group.every((item) => item.owner === seat && !item.mortgaged) && tile.level === Math.min(...group.map((item) => item.level)), '建房需要完整未抵押色组并均匀建设')
  if (checkCash) ensure(view.players[seat]!.cash >= tile.buildingCost, '建房现金不足')
}

/** 统一扣款与库存转换，拍卖建房也必须重新核验所有权和均匀建设。 */
function build(position: MonopolyPosition, tile: MonopolyTile, seat: number, amount: number) {
  const view = viewOf(position)
  canBuild(position, tile, seat, false)
  ensure(tile.level === 4 ? view.bankHotels > 0 : view.bankHouses > 0, '银行建筑库存不足')
  cash(position, seat, -amount)
  if (tile.level === 4) { view.bankHotels -= 1; view.bankHouses += 4 } else view.bankHouses -= 1
  tile.level += 1
  effect(position, 'BUILD', '建造建筑', { seat, propertyId: tile.id, amount })
}

/** 完成申请后按库存分配，竞争最后一批房屋/酒店时使用轮流竞价界面。 */
function resolveBuilds(position: MonopolyPosition) {
  const runtime = position.monopoly
  const view = viewOf(position)
  while (runtime.buildRequests.length) {
    const request = runtime.buildRequests.shift()!
    const tile = view.tiles[request.propertyId]!
    try { canBuild(position, tile, request.seat) } catch (error) { if (error instanceof MockError) continue; throw error }
    const hotel = tile.level === 4
    const stock = hotel ? view.bankHotels : view.bankHouses
    if (stock === 0) continue
    const others = runtime.buildRequests.filter((item) => (view.tiles[item.propertyId]!.level === 4) === hotel)
    if (others.length + 1 > stock) {
      runtime.buildRequests.unshift(request)
      position.state.phase = 'AUCTION'
      position.state.turn = request.seat
      view.auction = { kind: hotel ? 'HOTEL' : 'HOUSE', propertyId: tile.id, highestBid: 0, highestSeat: -1, activeSeats: [...new Set([request.seat, ...others.map((item) => item.seat)])] }
      runtime.stack.push({ kind: 'BUILDS' })
      return
    }
    build(position, tile, request.seat, tile.buildingCost)
  }
  position.state.turn = view.turnOwner
  position.state.phase = view.players[view.turnOwner]!.jailTurns > 0 ? 'JAIL' : 'ROLL'
}

/** 拍卖开始后原回合归属不变，竞拍者 turn 独立轮转。 */
function startAuction(position: MonopolyPosition, propertyId: number) {
  const view = viewOf(position)
  const activeSeats = living(view)
  view.auction = { kind: 'PROPERTY', propertyId, highestBid: 0, highestSeat: -1, activeSeats }
  position.state.phase = 'AUCTION'
  position.state.turn = activeSeats.find((seat) => seat >= view.turnOwner) ?? activeSeats[0]!
}

/** 仅一个有效赢家剩余时成交；所有人退出则地产留在银行。 */
function auctionAction(position: MonopolyPosition, action: GameAction) {
  const view = viewOf(position)
  const auction = view.auction!
  const seat = position.state.turn
  ensure(auction.activeSeats.includes(seat) && auction.highestSeat !== seat, '当前席位不是待回应竞拍者')
  if (action.type === 'AUCTION_BID') {
    ensure(action.amount! > auction.highestBid && action.amount! <= playerOf(position).cash, '报价必须高于现价且不能超过现金')
    auction.highestBid = action.amount!
    auction.highestSeat = seat
    effect(position, 'BID', '提交竞拍报价', { seat, amount: action.amount!, propertyId: auction.propertyId })
  } else {
    ensure(action.type === 'AUCTION_WITHDRAW', '拍卖中只能报价或退出')
    auction.activeSeats = auction.activeSeats.filter((item) => item !== seat)
    effect(position, 'WITHDRAW', '退出本场拍卖', { seat })
  }
  if (auction.activeSeats.length === 0 || (auction.activeSeats.length === 1 && auction.highestSeat === auction.activeSeats[0])) {
    if (auction.highestSeat >= 0) {
      if (auction.kind === 'PROPERTY') {
        cash(position, auction.highestSeat, -auction.highestBid)
        view.tiles[auction.propertyId]!.owner = auction.highestSeat
        effect(position, 'PURCHASE', '拍卖成交', { seat: auction.highestSeat, propertyId: auction.propertyId, amount: auction.highestBid })
      } else {
        const request = position.monopoly.buildRequests.find((item) => item.seat === auction.highestSeat && (view.tiles[item.propertyId]!.level === 4) === (auction.kind === 'HOTEL'))!
        build(position, view.tiles[request.propertyId]!, request.seat, auction.highestBid)
        position.monopoly.buildRequests = position.monopoly.buildRequests.filter((item) => item !== request)
      }
    } else if (auction.kind !== 'PROPERTY') {
      // 无人承接时移除该批次，避免退出后立即重新进入同一拍卖。
      position.monopoly.buildRequests = position.monopoly.buildRequests.filter((item) => (view.tiles[item.propertyId]!.level === 4) !== (auction.kind === 'HOTEL'))
    }
    view.auction = null
    resume(position)
    return
  }
  let next = seat
  do { next = (next + 1) % view.players.length } while (!auction.activeSeats.includes(next) || auction.highestSeat === next)
  position.state.turn = next
}

/** 单栋出售保证均匀；银行不足四屋时酒店只能通过整组出售变现。 */
function sell(position: MonopolyPosition, tile: MonopolyTile, wholeGroup: boolean) {
  const view = viewOf(position)
  ensure(tile.owner === position.state.turn && tile.kind === 'STREET', '只能出售自己的建筑')
  const group = groupOf(view, tile)
  const tiles = wholeGroup ? group : [tile]
  ensure(tiles.every((item) => item.owner === position.state.turn) && tiles.some((item) => item.level > 0), '没有可出售的整组建筑')
  if (!wholeGroup) {
    ensure(tile.level > 0 && tile.level === Math.max(...group.map((item) => item.level)), '建筑必须均匀出售')
    ensure(tile.level !== 5 || view.bankHouses >= 4, '银行不足四栋房屋，请选择整组出售')
  }
  for (const item of tiles) {
    const sold = wholeGroup ? item.level : 1
    if (!sold) continue
    if (item.level === 5) { view.bankHotels += 1; if (!wholeGroup) view.bankHouses -= 4 }
    else view.bankHouses += sold
    item.level -= sold
    cash(position, position.state.turn, sold * item.buildingCost / 2)
    effect(position, 'SELL', '出售建筑', { seat: position.state.turn, propertyId: item.id, amount: sold * item.buildingCost / 2 })
  }
}

/** 破产判断按可变现建筑及尚未抵押资产计算，不强迫玩家接受假想交易。 */
function liquidation(view: MonopolyView, seat: number): number {
  return view.players[seat]!.cash + view.tiles.filter((tile) => tile.owner === seat).reduce((sum, tile) => sum + (tile.mortgaged ? 0 : tile.mortgage) + tile.level * tile.buildingCost / 2, 0)
}

/** 无主财产按稳定顺序拍卖，不能在一次动作中跳过人类竞拍。 */
function bankAuctionNext(position: MonopolyPosition) {
  const propertyId = position.monopoly.bankAuctions.shift()
  if (propertyId == null) { resume(position); return }
  position.monopoly.stack.push({ kind: 'BANK_AUCTIONS' })
  startAuction(position, propertyId)
}

/** 接收抵押地产先支付即时利息，再允许选择是否赎回本金。 */
function transferNext(position: MonopolyPosition) {
  const runtime = position.monopoly
  const view = viewOf(position)
  const entry = runtime.transfers[0]
  if (!entry) { resume(position); return }
  if (view.players[entry.seat]!.bankrupt || view.tiles[entry.propertyId]!.owner !== entry.seat) { runtime.transfers.shift(); transferNext(position); return }
  if (!entry.interestPaid) {
    entry.interestPaid = true
    runtime.stack.push({ kind: 'TRANSFERS' })
    pay(position, entry.seat, -1, view.tiles[entry.propertyId]!.mortgage / 10, '继承抵押地产利息')
    return
  }
  position.state.turn = entry.seat
  position.state.phase = 'TRANSFER'
}

/** 资产先移交再处理中断；最后一个存活席位获胜时终止所有恢复流程。 */
function bankrupt(position: MonopolyPosition) {
  const view = viewOf(position)
  const debt = view.debt!
  ensure(debt && debt.debtor === position.state.turn && liquidation(view, debt.debtor) < debt.amount, '仍有可偿清债务的资产，不能宣布破产')
  const debtor = view.players[debt.debtor]!
  const assets = view.tiles.filter((tile) => tile.owner === debtor.seat)
  for (const tile of assets) {
    debtor.cash += tile.level * tile.buildingCost / 2
    if (tile.level === 5) view.bankHotels += 1
    else view.bankHouses += tile.level
    tile.level = 0
    tile.owner = debt.creditor
    if (debt.creditor < 0) { tile.mortgaged = false; position.monopoly.bankAuctions.push(tile.id) }
    else if (tile.mortgaged) position.monopoly.transfers.push({ seat: debt.creditor, propertyId: tile.id, interestPaid: false })
  }
  if (debt.creditor >= 0) {
    cash(position, debt.creditor, debtor.cash)
    view.players[debt.creditor]!.jailCards.push(...debtor.jailCards)
  } else for (const card of debtor.jailCards) (card === 'CHANCE_JAIL' ? position.monopoly.chance : position.monopoly.community).push(0)
  debtor.cash = 0
  debtor.jailCards = []
  debtor.bankrupt = true
  view.debt = null
  effect(position, 'BANKRUPTCY', '玩家破产', { seat: debtor.seat, to: debt.creditor })
  const survivors = living(view)
  if (survivors.length === 1) {
    Object.assign(position.state, { finished: true, winner: survivors[0], phase: 'FINISHED', turn: survivors[0] })
    position.monopoly.stack = []
    view.auction = null
    view.trade = null
    return
  }
  if (debt.creditor < 0) bankAuctionNext(position)
  else transferNext(position)
}

/** 交易暂不转移任何资产，接受时以当前版本重新验证并原子结算双方费用。 */
function tradeAction(position: MonopolyPosition, action: GameAction) {
  const view = viewOf(position)
  const seat = position.state.turn
  if (action.type === 'PROPOSE_TRADE' || action.type === 'COUNTER_TRADE') {
    if (action.type === 'COUNTER_TRADE') ensure(position.state.phase === 'TRADE' && view.trade?.to === seat && action.targetSeat === view.trade.from, '还价只能发给原报价方')
    else ensure(['MANAGEMENT', 'DEBT'].includes(position.state.phase), '当前阶段不能提出交易')
    const trade = validateTrade(view, action, seat)
    if (action.type === 'PROPOSE_TRADE') position.monopoly.stack.push({ kind: 'PHASE', phase: position.state.phase, turn: seat })
    view.trade = trade
    position.state.phase = 'TRADE'
    position.state.turn = trade.to
    effect(position, 'TRADE_OFFER', '等待交易回应', { from: trade.from, to: trade.to })
    return
  }
  ensure(position.state.phase === 'TRADE' && view.trade?.to === seat, '当前没有待回应交易')
  const trade = view.trade
  if (action.type === 'ACCEPT_TRADE') {
    validateTrade(view, { type: 'PROPOSE_TRADE', ...trade }, trade.from)
    const from = view.players[trade.from]!
    const to = view.players[trade.to]!
    const fromDelta = trade.receiveCash - trade.giveCash - tradeFees(view, trade.receiveProperties, trade.redeemProperties)
    const toDelta = trade.giveCash - trade.receiveCash - tradeFees(view, trade.giveProperties, trade.redeemProperties)
    cash(position, from.seat, fromDelta)
    cash(position, to.seat, toDelta)
    for (const id of trade.giveProperties) view.tiles[id]!.owner = to.seat
    for (const id of trade.receiveProperties) view.tiles[id]!.owner = from.seat
    for (const id of trade.redeemProperties) view.tiles[id]!.mortgaged = false
    from.jailCards = [...from.jailCards.filter((id) => !trade.giveCards.includes(id)), ...trade.receiveCards]
    to.jailCards = [...to.jailCards.filter((id) => !trade.receiveCards.includes(id)), ...trade.giveCards]
    effect(position, 'TRADE_ACCEPTED', '交易已原子结算', { from: from.seat, to: to.seat })
  } else ensure(action.type === 'REJECT_TRADE', '请选择接受、拒绝或还价')
  view.trade = null
  resume(position)
}

/** 已解析的动作仅在当前规则阶段执行；调用者负责复制，失败不污染原局面。 */
function execute(position: MonopolyPosition, action: GameAction, random: Random) {
  const state = position.state
  const view = viewOf(position)
  const runtime = position.monopoly
  const seat = state.turn
  const player = playerOf(position)
  ensure(!state.finished && !player.bankrupt, '当前玩家不能执行动作', 409)
  if (state.phase === 'AUCTION') { auctionAction(position, action); return }
  if (['PROPOSE_TRADE', 'COUNTER_TRADE', 'ACCEPT_TRADE', 'REJECT_TRADE'].includes(action.type)) { tradeAction(position, action); settleDebt(position); return }
  const tile = action.propertyId == null ? undefined : view.tiles[action.propertyId]
  switch (action.type) {
    case 'FINISH_MANAGEMENT':
      ensure(state.phase === 'MANAGEMENT' && seat === view.turnOwner, '当前不是回合管理阶段')
      state.phase = 'BUILD_REQUESTS'
      runtime.buildSeats = living(view).sort((a, b) => (a - seat + view.players.length) % view.players.length - (b - seat + view.players.length) % view.players.length)
      runtime.buildRequests = []
      break
    case 'FINISH_BUILD_REQUESTS':
      ensure(state.phase === 'BUILD_REQUESTS', '当前不是建房申请阶段')
      runtime.buildSeats.shift()
      if (runtime.buildSeats.length) state.turn = runtime.buildSeats[0]!
      else resolveBuilds(position)
      break
    case 'REQUEST_BUILD':
      ensure(state.phase === 'BUILD_REQUESTS' || state.phase === 'MANAGEMENT', '只能在管理或建房申请阶段建房')
      canBuild(position, tile!, seat)
      if (state.phase === 'MANAGEMENT') build(position, tile!, seat, tile!.buildingCost)
      else {
        ensure(!runtime.buildRequests.some((item) => item.seat === seat), '每个申请窗口每人提交一处建筑申请')
        ensure(tile!.level === 4 ? view.bankHotels > 0 : view.bankHouses > 0, '银行建筑库存不足')
        runtime.buildRequests.push({ seat, propertyId: tile!.id })
        effect(position, 'BUILD_REQUEST', '已登记本窗口建筑申请', { seat, propertyId: tile!.id })
      }
      break
    case 'ESTATE_ROLL': {
      ensure(['ROLL', 'JAIL'].includes(state.phase) && seat === view.turnOwner, '当前不能掷骰')
      view.dice = [Math.floor(random() * 6) + 1, Math.floor(random() * 6) + 1]
      effect(position, 'DICE', '掷出双骰', { seat, dice: [...view.dice] })
      const doubles = view.dice[0] === view.dice[1]
      const distance = view.dice[0]! + view.dice[1]!
      runtime.stack.push({ kind: 'LANDING' })
      if (state.phase === 'JAIL') {
        view.doubles = 0
        if (doubles) { player.jailTurns = 0; move(position, distance) }
        else if (player.jailTurns < 3) { player.jailTurns += 1; resume(position) }
        else { runtime.stack.push({ kind: 'MOVE', distance }); pay(position, seat, -1, 5000, '第三次未掷出双骰，强制支付出狱费') }
      } else {
        view.doubles = doubles ? view.doubles + 1 : 0
        if (view.doubles === 3) jail(position)
        else move(position, distance)
      }
      break
    }
    case 'BUY_PROPERTY': {
      // 契约允许省略 propertyId：缺省取当前待购地产；显式提供时必须等于 purchaseTile。
      const id = action.propertyId ?? view.purchaseTile
      const target = id >= 0 ? view.tiles[id] : undefined
      ensure(state.phase === 'PURCHASE' && target !== undefined && id === view.purchaseTile && target.owner < 0, '不是当前待购地产')
      cash(position, seat, -target.price)
      target.owner = seat
      view.purchaseTile = -1
      effect(position, 'PURCHASE', '购买地产', { seat, propertyId: target.id, amount: target.price })
      resume(position)
      break
    }
    case 'DECLINE_PURCHASE': {
      ensure(state.phase === 'PURCHASE', '当前没有待购地产')
      const id = view.purchaseTile
      view.purchaseTile = -1
      startAuction(position, id)
      break
    }
    case 'SELL_BUILDING': case 'SELL_GROUP':
      ensure(isAssetPhase(state.phase), '当前不能出售建筑')
      sell(position, tile!, action.type === 'SELL_GROUP')
      break
    case 'MORTGAGE':
      ensure(isAssetPhase(state.phase) && tile!.owner === seat && tile!.mortgage > 0 && !tile!.mortgaged, '当前不能抵押该地产')
      ensure(tile!.level === 0 && (tile!.kind !== 'STREET' || groupOf(view, tile!).every((item) => item.level === 0)), '整组建筑出售后才能抵押')
      tile!.mortgaged = true
      cash(position, seat, tile!.mortgage)
      effect(position, 'MORTGAGE', '地产抵押', { seat, propertyId: tile!.id, amount: tile!.mortgage })
      break
    case 'REDEEM':
      ensure(['MANAGEMENT', 'BUILD_REQUESTS'].includes(state.phase) && tile!.owner === seat && tile!.mortgaged, '当前不能赎回该地产')
      cash(position, seat, -(tile!.mortgage + tile!.mortgage / 10))
      tile!.mortgaged = false
      effect(position, 'REDEEM', '赎回地产并支付利息', { seat, propertyId: tile!.id, amount: tile!.mortgage * 11 / 10 })
      break
    case 'TRANSFER_MORTGAGE_CHOICE': {
      const entry = runtime.transfers[0]
      ensure(state.phase === 'TRANSFER' && entry?.seat === seat && entry.propertyId === tile!.id && entry.interestPaid, '不是当前待处理的继承抵押地产')
      if (action.redeem) { cash(position, seat, -tile!.mortgage); tile!.mortgaged = false }
      runtime.transfers.shift()
      effect(position, 'TRANSFER', action.redeem ? '继承时赎回地产' : '继承后保留抵押', { seat, propertyId: tile!.id })
      transferNext(position)
      break
    }
    case 'PAY_JAIL': case 'USE_JAIL_CARD':
      ensure(state.phase === 'JAIL' && player.jailTurns > 0, '当前玩家不在监狱决策阶段')
      if (action.type === 'PAY_JAIL') cash(position, seat, -5000)
      else {
        ensure(player.jailCards.includes(action.cardId!), '没有这张出狱卡')
        player.jailCards = player.jailCards.filter((id) => id !== action.cardId)
        ;(action.cardId === 'CHANCE_JAIL' ? runtime.chance : runtime.community).push(0)
      }
      player.jailTurns = 0
      state.phase = 'ROLL'
      effect(position, 'RELEASE', '玩家出狱，等待正常掷骰', { seat })
      break
    case 'DECLARE_BANKRUPTCY':
      ensure(state.phase === 'DEBT', '仅债务阶段可宣布破产')
      bankrupt(position)
      break
    default: ensure(false, '当前阶段不支持该动作')
  }
  settleDebt(position)
}

/** 仅产生有限代表：各合法动作类别至少一项；自定义金额与交易走独立 execute 校验。 */
export function monopolyActions(position: MonopolyPosition): GameAction[] {
  const { state } = position
  if (state.finished) return []
  const view = viewOf(position)
  const seat = state.turn
  const candidates: GameAction[] = []
  if (state.phase === 'AUCTION') {
    candidates.push({ type: 'AUCTION_BID', amount: view.auction!.highestBid + 100 }, { type: 'AUCTION_WITHDRAW' })
  } else if (state.phase === 'TRADE') {
    candidates.push({ type: 'ACCEPT_TRADE' }, { type: 'REJECT_TRADE' })
    const trade = view.trade!
    candidates.push({ type: 'COUNTER_TRADE', targetSeat: trade.from, giveCash: trade.receiveCash, receiveCash: trade.giveCash,
      giveProperties: [...trade.receiveProperties], receiveProperties: [...trade.giveProperties], giveCards: [...trade.receiveCards], receiveCards: [...trade.giveCards], redeemProperties: [...trade.redeemProperties] })
  } else if (state.phase === 'TRANSFER') {
    const propertyId = position.monopoly.transfers[0]!.propertyId
    candidates.push({ type: 'TRANSFER_MORTGAGE_CHOICE', propertyId, redeem: false }, { type: 'TRANSFER_MORTGAGE_CHOICE', propertyId, redeem: true })
  } else if (state.phase === 'PURCHASE') {
    candidates.push({ type: 'BUY_PROPERTY', propertyId: view.purchaseTile }, { type: 'DECLINE_PURCHASE' })
  } else if (state.phase === 'ROLL' || state.phase === 'JAIL') {
    candidates.push({ type: 'ESTATE_ROLL' })
    if (state.phase === 'JAIL') candidates.push({ type: 'PAY_JAIL' }, ...playerOf(position).jailCards.map((cardId): GameAction => ({ type: 'USE_JAIL_CARD', cardId })))
  } else if (isAssetPhase(state.phase)) {
    if (state.phase === 'MANAGEMENT') candidates.push({ type: 'FINISH_MANAGEMENT' })
    if (state.phase === 'BUILD_REQUESTS') candidates.push({ type: 'FINISH_BUILD_REQUESTS' })
    if (state.phase === 'DEBT') candidates.push({ type: 'DECLARE_BANKRUPTCY' })
    for (const tile of view.tiles.filter((item) => item.owner === seat)) {
      for (const type of ['REQUEST_BUILD', 'SELL_BUILDING', 'SELL_GROUP', 'MORTGAGE', 'REDEEM'] as const) candidates.push({ type, propertyId: tile.id })
    }
    if (state.phase !== 'BUILD_REQUESTS') {
      for (const targetSeat of living(view).filter((item) => item !== seat)) {
        const own = view.tiles.find((tile) => tile.owner === seat && tile.level === 0 && (tile.kind !== 'STREET' || groupOf(view, tile).every((item) => item.level === 0)))
        const theirs = view.tiles.find((tile) => tile.owner === targetSeat && tile.level === 0 && (tile.kind !== 'STREET' || groupOf(view, tile).every((item) => item.level === 0)))
        candidates.push({ type: 'PROPOSE_TRADE', targetSeat, giveCash: own ? 0 : playerOf(position).cash > 0 ? 1 : 0, receiveCash: 0,
          giveProperties: own ? [own.id] : [], receiveProperties: theirs ? [theirs.id] : [], giveCards: [...playerOf(position).jailCards], receiveCards: [], redeemProperties: [] })
      }
    }
  }
  return candidates.filter((action) => {
    try { execute(structuredClone(position), action, () => 0.5); return true }
    catch (error) { if (error instanceof MockError) return false; throw error }
  })
}

/** 全阶段本地策略只读取公开代表动作，不调用模型，也不查看牌序或恢复栈。 */
export function chooseMonopolyAction(state: GameState): GameAction {
  const actions = state.monopoly!.actions
  const priority = state.phase === 'DEBT' ? ['SELL_BUILDING', 'SELL_GROUP', 'MORTGAGE', 'DECLARE_BANKRUPTCY', 'PROPOSE_TRADE']
    : state.phase === 'AUCTION' ? ['AUCTION_WITHDRAW']
      : state.phase === 'TRADE' ? ['ACCEPT_TRADE', 'REJECT_TRADE']
        : ['BUY_PROPERTY', 'USE_JAIL_CARD', 'PAY_JAIL', 'ESTATE_ROLL', 'FINISH_MANAGEMENT', 'FINISH_BUILD_REQUESTS', 'TRANSFER_MORTGAGE_CHOICE', 'DECLINE_PURCHASE']
  const action = priority.map((type) => actions.find((item) => item.type === type)).find(Boolean) ?? actions[0]
  ensure(action, '模拟局面没有可执行动作', 409)
  return structuredClone(action)
}

/** 对外入口先复制并严格解析，成功后才重建有限合法动作。 */
export function applyMonopoly(position: MonopolyPosition, input: unknown, random: Random) {
  const action = monopolyAction(input)
  const next = structuredClone(position)
  viewOf(next).effects = []
  execute(next, action, random)
  viewOf(next).actions = monopolyActions(next)
  return { position: next, action, text: `simulated · ${monopolyLabels[action.type]}${action.amount == null ? '' : ` ${action.amount / 100}`}` }
}

/** 白名单公开投影，逐层构造，额外运行时字段不会随响应/历史帧泄露。 */
export function publicMonopoly(state: GameState): GameState {
  const view = state.monopoly!
  return { type: 'MONOPOLY', ruleVersion: state.ruleVersion, turn: state.turn, phase: state.phase, winner: state.winner, finished: state.finished,
    monopoly: { turnOwner: view.turnOwner, round: view.round, dice: [...view.dice], doubles: view.doubles, bankHouses: view.bankHouses, bankHotels: view.bankHotels,
      players: view.players.map(({ seat, position, cash, jailTurns, bankrupt, jailCards }) => ({ seat, position, cash, jailTurns, bankrupt, jailCards: [...jailCards] })),
      tiles: view.tiles.map(({ id, kind, name, group, price, buildingCost, mortgage, rents, owner, level, mortgaged }) => ({ id, kind, name, group, price, buildingCost, mortgage, rents: [...rents], owner, level, mortgaged })),
      purchaseTile: view.purchaseTile,
      auction: view.auction ? { kind: view.auction.kind, propertyId: view.auction.propertyId, highestBid: view.auction.highestBid, highestSeat: view.auction.highestSeat, activeSeats: [...view.auction.activeSeats] } : null,
      trade: view.trade ? { from: view.trade.from, to: view.trade.to, targetSeat: view.trade.targetSeat, giveCash: view.trade.giveCash, receiveCash: view.trade.receiveCash,
        giveProperties: [...view.trade.giveProperties], receiveProperties: [...view.trade.receiveProperties], giveCards: [...view.trade.giveCards], receiveCards: [...view.trade.receiveCards], redeemProperties: [...view.trade.redeemProperties] } : null,
      debt: view.debt ? { debtor: view.debt.debtor, creditor: view.debt.creditor, amount: view.debt.amount, reason: view.debt.reason } : null,
      effects: view.effects.map(({ kind, text, seat, from, to, amount, propertyId, dice, cardId }) => ({ kind, text, ...(seat == null ? {} : { seat }), ...(from == null ? {} : { from }), ...(to == null ? {} : { to }), ...(amount == null ? {} : { amount }), ...(propertyId == null ? {} : { propertyId }), ...(dice ? { dice: [...dice] } : {}), ...(cardId ? { cardId } : {}) })),
      actions: view.actions.map(monopolyAction),
    } }
}

/** 创建开发模拟：普通开局公平初始资产，场景只注入 UI 所需的合法恢复点。 */
export function initialMonopoly(seats: number, human: number, turn: number, scenario: Scenario, random: Random): MonopolyPosition {
  ensure(integer(seats, 2, 4) && integer(human, 0, seats - 1) && integer(turn, 0, seats - 1), '大富翁需要二至四个合法席位')
  const monopoly: MonopolyRuntime = { stack: [], buildSeats: [], buildRequests: [], transfers: [], bankAuctions: [], chance: deck(random), community: deck(random) }
  const view: MonopolyView = { turnOwner: turn, round: 1, dice: [], doubles: 0, bankHouses: 32, bankHotels: 12,
    players: Array.from({ length: seats }, (_, seat) => ({ seat, position: 0, cash: 150000, jailTurns: 0, bankrupt: false, jailCards: [] })),
    tiles: monopolyTiles(), purchaseTile: -1, auction: null, trade: null, debt: null, effects: [], actions: [] }
  const state: GameState = { type: 'MONOPOLY', ruleVersion: 'monopoly-qiluo-classic-v1', turn, phase: 'MANAGEMENT', finished: false, winner: -1, monopoly: view }
  const position = { state, monopoly }
  if (scenario.startsWith('monopoly-')) { state.turn = human; view.turnOwner = human }
  const opponent = (human + 1) % seats
  if (scenario === 'monopoly-buy' || scenario === 'monopoly-auction') {
    state.phase = 'PURCHASE'; view.purchaseTile = 8; view.players[human]!.position = 8; view.dice = [3, 5]; monopoly.stack.push({ kind: 'LANDING' })
    if (scenario === 'monopoly-auction') { view.purchaseTile = -1; startAuction(position, 8) }
  } else if (scenario === 'monopoly-trade') {
    view.tiles[1]!.owner = human; view.tiles[3]!.owner = opponent; view.tiles[5]!.owner = opponent
    view.tiles[5]!.mortgaged = true; view.players[human]!.jailCards = ['CHANCE_JAIL']; monopoly.chance = monopoly.chance.filter((card) => card !== 0)
  } else if (scenario === 'monopoly-build') {
    view.tiles[1]!.owner = human; view.tiles[3]!.owner = human
  } else if (scenario === 'monopoly-jail') {
    state.phase = 'JAIL'; view.players[human]!.position = 10; view.players[human]!.jailTurns = 3
    view.players[human]!.jailCards = ['COMMUNITY_JAIL']; monopoly.community = monopoly.community.filter((card) => card !== 0)
  } else if (scenario === 'monopoly-debt') {
    state.phase = 'DEBT'; view.players[human]!.cash = 43000
    for (const id of [5, 15, 24]) view.tiles[id]!.owner = human
    view.debt = { debtor: human, creditor: opponent, amount: 75000, reason: '开发场景：租金债务救援' }; monopoly.stack.push({ kind: 'LANDING' })
  } else if (scenario === 'monopoly-transfer') {
    view.tiles[5]!.owner = human; view.tiles[5]!.mortgaged = true
    monopoly.transfers.push({ seat: human, propertyId: 5, interestPaid: false }); monopoly.stack.push({ kind: 'PHASE', phase: 'MANAGEMENT', turn: human }); transferNext(position)
  } else if (scenario === 'near-win' || scenario === 'near-loss') {
    const winner = scenario === 'near-win' ? human : opponent
    const loser = scenario === 'near-win' ? opponent : human
    for (const player of view.players) { player.bankrupt = player.seat !== winner && player.seat !== loser; if (player.bankrupt) player.cash = 0 }
    view.turnOwner = loser; state.turn = loser; state.phase = 'DEBT'; view.players[loser]!.cash = 0
    view.debt = { debtor: loser, creditor: winner, amount: 100, reason: '开发场景：最后一笔无法偿付的债务' }; monopoly.stack.push({ kind: 'LANDING' })
  }
  view.actions = monopolyActions(position)
  return position
}
