import type { GameAction, MonopolyTile, MonopolyTrade, MonopolyTradeInput, MonopolyView } from '@/types/game'

/** 界面只解释公开契约并校验输入；最终成交、库存与阶段裁决始终由服务端完成。 */
export const monopolyPhases: Record<string, string> = {
  MANAGEMENT: '资产管理', BUILD_REQUESTS: '建造意向', ROLL: '等待掷骰', JAIL: '监狱选择',
  PURCHASE: '购买地契', AUCTION: '公开竞拍', TRADE: '交易回应', DEBT: '债务救援',
  TRANSFER: '抵押继承', FINISHED: '海湾结算',
}

/** 十进制文本直接转整数最小单位，禁止指数、负数、隐式浮点舍入与安全整数溢出。 */
export function parseMoney(text: string, whole = false): number | null {
  const value = text.trim()
  if (!(whole ? /^\d+$/ : /^\d+(?:\.\d{1,2})?$/).test(value) || value.length > 20) return null
  const [units = '0', cents = ''] = value.split('.')
  const result = BigInt(units) * 100n + BigInt(cents.padEnd(2, '0'))
  return result <= BigInt(Number.MAX_SAFE_INTEGER) ? Number(result) : null
}

/** 格式化保留非整币的两位小数，150000 → 1,500，750 → 7.50。 */
export function money(value: number): string {
  if (!Number.isSafeInteger(value)) return '金额无效'
  const amount = BigInt(value)
  const absolute = amount < 0n ? -amount : amount
  const units = (absolute / 100n).toLocaleString('zh-CN')
  const cents = absolute % 100n
  return `${amount < 0n ? '−' : ''}${units}${cents ? `.${String(cents).padStart(2, '0')}` : ''}`
}

/** 编辑框不使用本地化千分位；安全整数转文本也不经过浮点除法。 */
export function moneyInput(value: number): string {
  if (!Number.isSafeInteger(value) || value < 0) return ''
  return `${BigInt(value) / 100n}.${String(BigInt(value) % 100n).padStart(2, '0')}`
}

export const isProperty = (tile: MonopolyTile) => ['STREET', 'STATION', 'UTILITY'].includes(tile.kind)
export const groupTiles = (view: MonopolyView, tile: MonopolyTile) => tile.kind === 'STREET'
  ? view.tiles.filter((item) => item.kind === 'STREET' && item.group === tile.group) : [tile]
export const transferable = (view: MonopolyView, tile: MonopolyTile) => isProperty(tile) && groupTiles(view, tile).every((item) => item.level === 0)

/** 给所有地块做公开规则校验，不能只允许 actions 中那几个代表 propertyId。 */
export function propertyProblem(view: MonopolyView, seat: number, tile: MonopolyTile, type: GameAction['type']): string {
  const player = view.players.find((item) => item.seat === seat)
  if (!player || player.bankrupt || tile.owner !== seat || !isProperty(tile)) return '只能经营自己的有效地契'
  const group = groupTiles(view, tile)
  if (type === 'REQUEST_BUILD') {
    if (tile.kind !== 'STREET' || tile.level >= 5) return '只有未满级街道可以建造'
    if (group.some((item) => item.owner !== seat || item.mortgaged)) return '须持有完整且均未抵押的街区'
    if (tile.level !== Math.min(...group.map((item) => item.level))) return '均匀建造：先建最低等级地块'
    if (player.cash < tile.buildingCost) return '现金不足以提交本次建造意向'
  } else if (type === 'SELL_BUILDING') {
    if (tile.level <= 0) return '此地块没有建筑'
    if (tile.level !== Math.max(...group.map((item) => item.level))) return '均匀出售：先卖最高等级建筑'
    if (tile.level === 5 && view.bankHouses < 4) return '酒店降级需要银行至少四屋，可考虑整组出售'
  } else if (type === 'SELL_GROUP') {
    if (tile.kind !== 'STREET' || group.some((item) => item.owner !== seat) || !group.some((item) => item.level > 0)) return '只能清售自己的整组建筑，地契仍保留'
  } else if (type === 'MORTGAGE') {
    if (tile.mortgaged) return '此地契已经抵押'
    if (!transferable(view, tile)) return '同组建筑必须先全部出售'
  } else if (type === 'REDEEM') {
    if (!tile.mortgaged) return '此地契未抵押'
    if (player.cash < mortgageFee(tile, true)) return '现金不足以支付本金与 10% 利息'
  }
  return ''
}

/** 固定地契抵押额以十分之一精确计息；非整数结果拒绝，不静默截断。 */
export function mortgageFee(tile: MonopolyTile, redeem: boolean): number {
  const fee = tile.mortgage / 10 + (redeem ? tile.mortgage : 0)
  return Number.isSafeInteger(fee) ? fee : NaN
}

/** 还价从当前响应者视角重建，不把原发起者的 give/receive 原样提交。 */
export function counterOffer(trade: MonopolyTrade, responder: number): MonopolyTradeInput {
  const reverse = responder === trade.to
  return {
    targetSeat: reverse ? trade.from : trade.to,
    giveCash: reverse ? trade.receiveCash : trade.giveCash,
    receiveCash: reverse ? trade.giveCash : trade.receiveCash,
    giveProperties: [...(reverse ? trade.receiveProperties : trade.giveProperties)],
    receiveProperties: [...(reverse ? trade.giveProperties : trade.receiveProperties)],
    giveCards: [...(reverse ? trade.receiveCards : trade.giveCards)],
    receiveCards: [...(reverse ? trade.giveCards : trade.receiveCards)],
    redeemProperties: [...trade.redeemProperties],
  }
}

/** 交易预览含双方接收抵押物的银行费用；BigInt 中间运算避免先溢出后校验。 */
export function tradePreview(view: MonopolyView, fromSeat: number, trade: MonopolyTradeInput) {
  const from = view.players.find((item) => item.seat === fromSeat)
  const to = view.players.find((item) => item.seat === trade.targetSeat)
  const result = { giveFee: 0, receiveFee: 0, fromBalance: 0, toBalance: 0, error: '' }
  const fail = (error: string) => ({ ...result, error })
  if (!from || !to || from.bankrupt || to.bankrupt || fromSeat === to.seat) return fail('请选择另一位未破产玩家')
  if (![from.cash, to.cash, trade.giveCash, trade.receiveCash].every((value) => Number.isSafeInteger(value) && value >= 0)) return fail('现金须为安全的非负金额，最多两位小数')
  for (const list of [trade.giveProperties, trade.receiveProperties, trade.giveCards, trade.receiveCards, trade.redeemProperties]) {
    if (new Set<string | number>(list).size !== list.length) return fail('交易清单不能重复')
  }
  const giving = view.tiles.filter((tile) => trade.giveProperties.includes(tile.id))
  const receiving = view.tiles.filter((tile) => trade.receiveProperties.includes(tile.id))
  if (giving.length !== trade.giveProperties.length || receiving.length !== trade.receiveProperties.length
    || giving.some((tile) => tile.owner !== fromSeat || !transferable(view, tile))
    || receiving.some((tile) => tile.owner !== to.seat || !transferable(view, tile))) return fail('地产归属已变化，或同组尚有建筑；请重新选择')
  if (trade.giveCards.some((card) => !from.jailCards.includes(card)) || trade.receiveCards.some((card) => !to.jailCards.includes(card))) return fail('出狱卡归属已变化')
  const mortgaged = [...giving, ...receiving].filter((tile) => tile.mortgaged)
  if (trade.redeemProperties.some((id) => !mortgaged.some((tile) => tile.id === id))) return fail('解押清单只能包含本次转让的抵押地产')
  if (!trade.giveCash && !trade.receiveCash && !giving.length && !receiving.length && !trade.giveCards.length && !trade.receiveCards.length) return fail('请至少选择一项现金、地产或出狱卡')
  const fees = (tiles: MonopolyTile[]) => tiles.filter((tile) => tile.mortgaged).map((tile) => mortgageFee(tile, trade.redeemProperties.includes(tile.id)))
  const giveFees = fees(receiving)
  const receiveFees = fees(giving)
  if ([...giveFees, ...receiveFees].some((fee) => !Number.isSafeInteger(fee))) return fail('地契费用无效，请同步状态')
  const sum = (values: number[]) => values.reduce((total, value) => total + BigInt(value), 0n)
  const giveFee = sum(giveFees)
  const receiveFee = sum(receiveFees)
  const fromBalance = BigInt(from.cash) - BigInt(trade.giveCash) + BigInt(trade.receiveCash) - giveFee
  const toBalance = BigInt(to.cash) - BigInt(trade.receiveCash) + BigInt(trade.giveCash) - receiveFee
  if ([giveFee, receiveFee, fromBalance, toBalance].some((value) => value > BigInt(Number.MAX_SAFE_INTEGER) || value < -BigInt(Number.MAX_SAFE_INTEGER))) return fail('交易金额超出安全范围')
  Object.assign(result, { giveFee: Number(giveFee), receiveFee: Number(receiveFee), fromBalance: Number(fromBalance), toBalance: Number(toBalance) })
  if (fromBalance < 0n || toBalance < 0n) result.error = '交易后至少一方无法支付现金与抵押费用'
  return result
}

/** 40 格固定环线只决定视图位置，不生成任何游戏随机结果。 */
export function tilePosition(id: number) {
  if (id <= 10) return { gridRow: 11, gridColumn: 11 - id }
  if (id <= 20) return { gridRow: 21 - id, gridColumn: 1 }
  if (id <= 30) return { gridRow: 1, gridColumn: id - 19 }
  return { gridRow: id - 29, gridColumn: 11 }
}

/** 仅决定棋子/地契的装饰模型；公用事业按固定地块 id 区分电力与供水。 */
export const tileIcon = (tile: MonopolyTile) => {
  if (tile.kind === 'UTILITY') return tile.id === 12 ? 'electric' : 'water'
  return ({ STREET: 'house', STATION: 'station', GO: 'go', JAIL: 'jail', GO_TO_JAIL: 'gojail', TAX: 'coins', PARKING: 'park', CHANCE: 'chance', COMMUNITY: 'community' } as Record<string, string>)[tile.kind] ?? 'utility'
}
