import type { GameAction, MonopolyTrade, MonopolyView } from '../types/game'
import { ensure, integer, object } from './protocol'

const tradeFields = ['targetSeat', 'giveCash', 'receiveCash', 'giveProperties', 'receiveProperties', 'giveCards', 'receiveCards', 'redeemProperties']
const fields: Record<string, string[]> = {
  ESTATE_ROLL: [], BUY_PROPERTY: ['propertyId'], DECLINE_PURCHASE: [], AUCTION_BID: ['amount'], AUCTION_WITHDRAW: [],
  REQUEST_BUILD: ['propertyId'], FINISH_BUILD_REQUESTS: [], SELL_BUILDING: ['propertyId'], SELL_GROUP: ['propertyId'],
  MORTGAGE: ['propertyId'], REDEEM: ['propertyId'], TRANSFER_MORTGAGE_CHOICE: ['propertyId', 'redeem'],
  PROPOSE_TRADE: tradeFields, COUNTER_TRADE: tradeFields, ACCEPT_TRADE: [], REJECT_TRADE: [],
  PAY_JAIL: [], USE_JAIL_CARD: ['cardId'], FINISH_MANAGEMENT: [], DECLARE_BANKRUPTCY: [],
}
export const jailCards = ['CHANCE_JAIL', 'COMMUNITY_JAIL'] as const

/** 严格匹配动作字段；自定义金额/交易独立校验，不能依赖代表候选的 includes。 */
export function monopolyAction(input: unknown): GameAction {
  const data = object(input)
  ensure(typeof data.type === 'string' && Object.hasOwn(fields, data.type), '未知地产动作')
  const expected = ['type', ...fields[data.type]!]
  // BUY_PROPERTY 的 propertyId 可省略（取当前待购地产）；显式提供时仍按整数校验，未知键一律拒绝。
  const optional = data.type === 'BUY_PROPERTY' ? ['propertyId'] : []
  const required = expected.filter((key) => !optional.includes(key))
  ensure(Object.keys(data).every((key) => expected.includes(key)) && required.every((key) => Object.hasOwn(data, key)), '地产动作必须包含且仅包含契约字段')
  if ('propertyId' in data) ensure(integer(data.propertyId, 0, 39), '地产编号须为地图内整数')
  if ('amount' in data) ensure(integer(data.amount, 100, Number.MAX_SAFE_INTEGER) && data.amount % 100 === 0, '报价须为一百 cent 的整数倍')
  if ('redeem' in data) ensure(typeof data.redeem === 'boolean', '赎回选择必须为布尔值')
  if ('cardId' in data) ensure(jailCards.some((id) => id === data.cardId), '未知出狱卡')
  if ('targetSeat' in data) {
    ensure(integer(data.targetSeat, 0, 3), '交易目标席位不合法')
    for (const field of ['giveCash', 'receiveCash']) ensure(integer(data[field], 0, Number.MAX_SAFE_INTEGER), '交易现金必须为非负整数 cent')
    for (const field of ['giveProperties', 'receiveProperties', 'redeemProperties', 'giveCards', 'receiveCards']) {
      const items = data[field]
      ensure(Array.isArray(items) && new Set(items).size === items.length, '交易清单必须是无重复项数组')
      ensure(items.every((item) => field.endsWith('Cards') ? jailCards.some((id) => id === item) : integer(item, 0, 39)), '交易清单编号不合法')
    }
  }
  return structuredClone(data) as unknown as GameAction
}

/** 按接收方收取抵押利息；选择即时赎回时同时支付本金。 */
export function tradeFees(view: MonopolyView, properties: number[], redeem: number[]): number {
  return properties.reduce((sum, id) => {
    const tile = view.tiles[id]!
    return sum + (tile.mortgaged ? tile.mortgage / 10 + (redeem.includes(id) ? tile.mortgage : 0) : 0)
  }, 0)
}

/** 报价与接受均复验所有权、整组建筑、卡片及双方净现金和抵押费。 */
export function validateTrade(view: MonopolyView, action: GameAction, from: number): MonopolyTrade {
  const { targetSeat: to, giveCash, receiveCash, giveProperties, receiveProperties, giveCards, receiveCards, redeemProperties } = action as Required<GameAction>
  ensure(to !== from && view.players[to] && !view.players[to]!.bankrupt && !view.players[from]!.bankrupt, '交易对象必须为其他未破产玩家')
  ensure(giveCash + receiveCash + giveProperties.length + receiveProperties.length + giveCards.length + receiveCards.length > 0, '不能提交空交易')
  const validateSide = (seat: number, properties: number[], cards: string[]) => {
    for (const id of properties) {
      const tile = view.tiles[id]!
      ensure(tile.owner === seat && tile.mortgage > 0, '只能交易属于自己的地产')
      ensure(tile.level === 0 && (tile.kind !== 'STREET' || view.tiles.filter((item) => item.kind === 'STREET' && item.group === tile.group).every((item) => item.level === 0)), '有建筑的整组不能拆分交易')
    }
    ensure(cards.every((id) => view.players[seat]!.jailCards.includes(id)), '只能交易持有的出狱卡')
  }
  validateSide(from, giveProperties, giveCards)
  validateSide(to, receiveProperties, receiveCards)
  ensure(redeemProperties.every((id) => [...giveProperties, ...receiveProperties].includes(id) && view.tiles[id]!.mortgaged), '赎回清单只能包含本次转让的抵押地产')
  const balances = [view.players[from]!.cash - giveCash + receiveCash - tradeFees(view, receiveProperties, redeemProperties), view.players[to]!.cash + giveCash - receiveCash - tradeFees(view, giveProperties, redeemProperties)]
  ensure(balances.every((cash) => integer(cash, 0, Number.MAX_SAFE_INTEGER)), '交易双方必须能支付净现金及抵押费用')
  return { from, to, targetSeat: to, giveCash, receiveCash, giveProperties: [...giveProperties], receiveProperties: [...receiveProperties], giveCards: [...giveCards], receiveCards: [...receiveCards], redeemProperties: [...redeemProperties] }
}
