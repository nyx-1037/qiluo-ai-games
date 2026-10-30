import type { MonopolyTile } from '../types/game'

/** 已确认设计稿的经典四十格地图；表内金额为游戏币，公开时统一乘一百。 */
const streets: [number, string, number, number, number, ...number[]][] = [
  [1, '旧码头', 0, 60, 50, 2, 10, 30, 90, 160, 250], [3, '渔人巷', 0, 60, 50, 4, 20, 60, 180, 320, 450],
  [6, '白帆街', 1, 100, 50, 6, 30, 90, 270, 400, 550], [8, '海风路', 1, 100, 50, 6, 30, 90, 270, 400, 550], [9, '栈桥里', 1, 120, 50, 8, 40, 100, 300, 450, 600],
  [11, '花园街', 2, 140, 100, 10, 50, 150, 450, 625, 750], [13, '樱花巷', 2, 140, 100, 10, 50, 150, 450, 625, 750], [14, '剧院路', 2, 160, 100, 12, 60, 180, 500, 700, 900],
  [16, '咖啡街', 3, 180, 100, 14, 70, 200, 550, 750, 950], [18, '艺术大道', 3, 180, 100, 14, 70, 200, 550, 750, 950], [19, '日落广场', 3, 200, 100, 16, 80, 220, 600, 800, 1000],
  [21, '红枫路', 4, 220, 150, 18, 90, 250, 700, 875, 1050], [23, '博物馆街', 4, 220, 150, 18, 90, 250, 700, 875, 1050], [24, '城市大道', 4, 240, 150, 20, 100, 300, 750, 925, 1100],
  [26, '金沙湾', 5, 260, 150, 22, 110, 330, 800, 975, 1150], [27, '滨海大道', 5, 260, 150, 22, 110, 330, 800, 975, 1150], [29, '灯塔路', 5, 280, 150, 24, 120, 360, 850, 1025, 1200],
  [31, '翡翠园', 6, 300, 200, 26, 130, 390, 900, 1100, 1275], [32, '湖畔新城', 6, 300, 200, 26, 130, 390, 900, 1100, 1275], [34, '云端大道', 6, 320, 200, 28, 150, 450, 1000, 1200, 1400],
  [37, '星光半岛', 7, 350, 200, 35, 175, 500, 1100, 1300, 1500], [39, '皇家海湾', 7, 400, 200, 50, 200, 600, 1400, 1700, 2000],
]
const others: [number, string, MonopolyTile['kind'], number?][] = [
  [0, '出发港', 'GO'], [2, '社区', 'COMMUNITY'], [4, '所得税', 'TAX', 200], [5, '港口站', 'STATION', 200],
  [7, '机会', 'CHANCE'], [10, '监狱', 'JAIL'], [12, '电力', 'UTILITY', 150], [15, '花园站', 'STATION', 200],
  [17, '社区', 'COMMUNITY'], [20, '海湾广场', 'PARKING'], [22, '机会', 'CHANCE'], [25, '中央站', 'STATION', 200],
  [28, '供水', 'UTILITY', 150], [30, '前往监狱', 'GO_TO_JAIL'], [33, '社区', 'COMMUNITY'], [35, '北岸站', 'STATION', 200],
  [36, '机会', 'CHANCE'], [38, '奢侈税', 'TAX', 100],
]

/** 每局独立创建地产对象，禁止在种子地图上记录所有权。 */
export function monopolyTiles(): MonopolyTile[] {
  const tiles = streets.map(([id, name, group, price, buildingCost, ...rents]): MonopolyTile => ({
    id, name, kind: 'STREET', group, price: price * 100, buildingCost: buildingCost * 100,
    mortgage: price * 50, rents: rents.map((rent) => rent * 100), owner: -1, level: 0, mortgaged: false,
  }))
  tiles.push(...others.map(([id, name, kind, price = 0]): MonopolyTile => ({
    id, name, kind, group: -1, price: price * 100, buildingCost: 0,
    mortgage: ['STATION', 'UTILITY'].includes(kind) ? price * 50 : 0,
    rents: kind === 'STATION' ? [2500, 5000, 10000, 20000] : kind === 'UTILITY' ? [400, 1000] : [],
    owner: -1, level: 0, mortgaged: false,
  })))
  return tiles.sort((a, b) => a.id - b.id)
}

/** UI 动作日志只描述已提交的公开意图，不输出内部牌序。 */
export const monopolyLabels: Record<string, string> = {
  ESTATE_ROLL: '掷双骰', BUY_PROPERTY: '购买地产', DECLINE_PURCHASE: '拒绝购买，进入拍卖',
  AUCTION_BID: '拍卖报价', AUCTION_WITHDRAW: '退出本场拍卖', REQUEST_BUILD: '申请建房',
  FINISH_BUILD_REQUESTS: '完成建房申请', SELL_BUILDING: '出售建筑', SELL_GROUP: '整组出售建筑',
  MORTGAGE: '抵押地产', REDEEM: '赎回地产', TRANSFER_MORTGAGE_CHOICE: '处理继承抵押地产',
  PROPOSE_TRADE: '提出交易', ACCEPT_TRADE: '接受交易', REJECT_TRADE: '拒绝交易', COUNTER_TRADE: '提出还价',
  PAY_JAIL: '支付出狱费用', USE_JAIL_CARD: '使用出狱卡', FINISH_MANAGEMENT: '结束资产管理', DECLARE_BANKRUPTCY: '宣布破产',
}
