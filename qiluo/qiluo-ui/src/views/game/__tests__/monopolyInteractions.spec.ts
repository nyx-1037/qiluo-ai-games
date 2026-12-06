// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import MonopolyBoard from '@/components/game/MonopolyBoard.vue'
import MonopolyTrade from '@/components/game/MonopolyTrade.vue'
import type { GameSeat, GameState, MonopolyTile, MonopolyTradeInput, MonopolyView } from '@/types/game'

/** 仅构造冻结契约的公开快照，不引入 mock 引擎、随机结果或网络请求。金额统一为 cent。 */
const seats: GameSeat[] = [0, 1, 2].map((seat) => ({
  seat, name: `玩家${seat + 1}`, avatar: 'boat', human: seat === 0, personality: '',
}))
const cleanups: (() => void)[] = []

/** 未参与断言的格子使用公共地点占位；各用例显式声明产权、街区与建筑。 */
function makeView(overrides: Partial<MonopolyView> = {}): MonopolyView {
  const tiles: MonopolyTile[] = Array.from({ length: 40 }, (_, id) => ({
    id, name: `地点${id}`, kind: id === 0 ? 'GO' : 'PARKING', group: -1,
    price: 0, buildingCost: 0, mortgage: 0, rents: [], owner: -1, level: 0, mortgaged: false,
  }))
  for (const [id, owner, group] of [[1, 0, 0], [3, 0, 0], [5, 0, 1], [6, 0, 1], [8, 1, 2], [9, 1, 2], [11, 2, 3], [13, 2, 3], [15, -1, 4]]) {
    Object.assign(tiles[id!]!, {
      kind: 'STREET', name: `海湾街${id}`, owner, group, price: 10000,
      buildingCost: 5000, mortgage: 5000, rents: [200, 1000, 3000, 9000, 16000, 25000],
    })
  }
  return {
    turnOwner: 0, round: 1, dice: [], doubles: 0, bankHouses: 32, bankHotels: 12,
    players: seats.map(({ seat }) => ({ seat, position: 0, cash: 150000, jailTurns: 0, bankrupt: false, jailCards: [`card-${seat}`] })),
    tiles, purchaseTile: -1, auction: null, trade: null, debt: null, effects: [],
    actions: [{ type: 'FINISH_MANAGEMENT' }], ...overrides,
  }
}

/** 新对象模拟父页面收到服务端快照；不访问组件 setup 私有状态。 */
function makeState(view: MonopolyView, phase = 'MANAGEMENT'): GameState {
  return { type: 'MONOPOLY', turn: 0, phase, winner: -1, finished: false, monopoly: view }
}
function mountBoard(view = makeView(), phase = 'MANAGEMENT', props: Partial<InstanceType<typeof MonopolyBoard>['$props']> = {}) {
  const wrapper = mount(MonopolyBoard, { props: { state: makeState(view, phase), seats, humanSeat: 0, ...props } })
  cleanups.push(() => wrapper.unmount())
  return wrapper
}
function mountTrade(view: MonopolyView, props: Partial<InstanceType<typeof MonopolyTrade>['$props']> = {}) {
  const wrapper = mount(MonopolyTrade, {
    props: { view, seats, humanSeat: 0, disabled: false, kinds: ['PROPOSE_TRADE', 'COUNTER_TRADE', 'ACCEPT_TRADE', 'REJECT_TRADE'], ...props },
  })
  cleanups.push(() => wrapper.unmount())
  return wrapper
}
/** 用公开可访问名称选择地图，确保点击实际按钮并走父子 emit 链。 */
async function selectTile(wrapper: ReturnType<typeof mountBoard>, id: number) {
  await wrapper.get('[data-view="map"]').trigger('click')
  await wrapper.get(`.mn-tile[aria-label^="${id} 号"]`).trigger('click')
}
const actionButton = (type: string) => `[data-action="${type}"]`
const emptyOffer = (): MonopolyTradeInput => ({
  targetSeat: 1, giveCash: 0, receiveCash: 0, giveProperties: [], receiveProperties: [], giveCards: [], receiveCards: [], redeemProperties: [],
})

// 先卸载真实组件，再检查动画定时器清理；失败也恢复时钟与 document getter。
afterEach(() => {
  cleanups.splice(0).forEach((cleanup) => cleanup())
  try {
    if (vi.isFakeTimers()) expect(vi.getTimerCount()).toBe(0)
  } finally {
    vi.useRealTimers()
    vi.restoreAllMocks()
  }
})

describe('大富翁地契浏览与购买意图', () => {
  it('路线、40 格地图、地契列表和对手资产均可选择同一详情，不提交操作', async () => {
    const wrapper = mountBoard()
    await wrapper.get('[data-tile="1"]').trigger('click')
    expect(wrapper.get('[aria-label="所选地契详情"] h3').text()).toBe('海湾街1')
    await selectTile(wrapper, 3)
    expect(wrapper.findAll('.mn-tile')).toHaveLength(40)
    expect(wrapper.get('.mn-tile[aria-label^="3 号"]').attributes('aria-pressed')).toBe('true')
    expect(wrapper.get('[aria-label="所选地契详情"] h3').text()).toBe('海湾街3')
    await wrapper.get('[data-view="deeds"]').trigger('click')
    await wrapper.findAll('.mn-deed-list button').find((button) => button.text().startsWith('5 ·'))!.trigger('click')
    expect(wrapper.get('[aria-label="所选地契详情"] h3').text()).toBe('海湾街5')
    await wrapper.get('.mn-player[data-seat="1"]').trigger('click')
    expect(wrapper.findAll('.mn-asset-chips button')).toHaveLength(2)
    await wrapper.findAll('.mn-asset-chips button')[0]!.trigger('click')
    expect(wrapper.get('[aria-label="所选地契详情"] h3').text()).toBe('海湾街8')
    expect(wrapper.find('.mn-deed-actions').exists()).toBe(false)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it.each(['BUY_PROPERTY', 'DECLINE_PURCHASE'] as const)('%s 只发出一次真实购买/拒买意图，不本地改钱或产权', async (type) => {
    const view = makeView({ purchaseTile: 15, actions: [{ type: 'BUY_PROPERTY' }, { type: 'DECLINE_PURCHASE' }] })
    const before = structuredClone(view)
    const wrapper = mountBoard(view, 'PURCHASE')
    expect(wrapper.get('[aria-label="所选地契详情"] h3').text()).toBe('海湾街15')
    await wrapper.get(actionButton(type)).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type }]])
    expect(view).toEqual(before)
  })

  it('现金不足时不能购买，但仍可拒买进入拍卖', async () => {
    const view = makeView({ purchaseTile: 15, actions: [{ type: 'BUY_PROPERTY' }, { type: 'DECLINE_PURCHASE' }] })
    view.players[0]!.cash = 9900
    const wrapper = mountBoard(view, 'PURCHASE')
    expect(wrapper.get(actionButton('BUY_PROPERTY')).attributes('disabled')).toBeDefined()
    await wrapper.get(actionButton('BUY_PROPERTY')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.get(actionButton('DECLINE_PURCHASE')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'DECLINE_PURCHASE' }]])
  })

  it('缺失或不完整投影显示恢复提示，不暴露可操作棋盘', async () => {
    const wrapper = mountBoard(makeView(), 'ROLL', { state: { type: 'MONOPOLY', turn: 0, phase: 'ROLL', winner: -1, finished: false } })
    expect(wrapper.get('[role="status"]').text()).toContain('状态尚不完整')
    await wrapper.setProps({ state: makeState(makeView({ tiles: [] })) })
    expect(wrapper.find('button').exists()).toBe(false)
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})

describe('大富翁自由竞拍与后果确认', () => {
  const auction = () => makeView({
    auction: { kind: 'PROPERTY', propertyId: 15, highestBid: 1000, highestSeat: 1, activeSeats: [0, 1, 2] },
    actions: [{ type: 'AUCTION_BID', amount: 1100 }, { type: 'AUCTION_WITHDRAW' }],
  })

  it('自由报价不限于代表候选，将整数游戏币精确转成 cent', async () => {
    const wrapper = mountBoard(auction(), 'AUCTION')
    expect(wrapper.get<HTMLInputElement>('[data-field="bid"]').element.value).toBe('11')
    await wrapper.get('[data-field="bid"]').setValue('51')
    await wrapper.get('.mn-decision form').trigger('submit')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'AUCTION_BID', amount: 5100 }]])
  })

  it.each(['', '0', '10', '10.5', '-1', '1e2', '1501', '90071992547410', 'Infinity'])('拒绝非法或资金不足报价 %j，即使提交表单也不能 emit', async (text) => {
    const wrapper = mountBoard(auction(), 'AUCTION')
    await wrapper.get('[data-field="bid"]').setValue(text)
    expect(wrapper.get(actionButton('AUCTION_BID')).attributes('disabled')).toBeDefined()
    await wrapper.get('.mn-decision form').trigger('submit')
    expect(wrapper.get('.mn-decision [role="alert"]').text()).not.toBe('')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('新最高价更新编辑框，退出必须二次确认且可以取消', async () => {
    const wrapper = mountBoard(auction(), 'AUCTION')
    const updated = auction()
    updated.auction!.highestBid = 2500
    await wrapper.setProps({ state: makeState(updated, 'AUCTION') })
    expect(wrapper.get<HTMLInputElement>('[data-field="bid"]').element.value).toBe('26')
    await wrapper.get(actionButton('AUCTION_WITHDRAW')).trigger('click')
    expect(wrapper.get('[role="alertdialog"]').text()).toContain('不能重新加入')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.get('[role="alertdialog"] button').trigger('click')
    expect(wrapper.find('[role="alertdialog"]').exists()).toBe(false)
    await wrapper.get(actionButton('AUCTION_WITHDRAW')).trigger('click')
    await wrapper.get(actionButton('confirm-consequence')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'AUCTION_WITHDRAW' }]])
  })
})

describe('债务窗口可变现资产与均匀出售', () => {
  /** 债务席位不同于原回合拥有者，现金不足也必须允许卖房与抵押。 */
  function debtView() {
    const view = makeView({ turnOwner: 1, debt: { debtor: 0, creditor: 1, amount: 20000, reason: '租金' }, actions: [{ type: 'MORTGAGE', propertyId: 5 }, { type: 'SELL_BUILDING', propertyId: 1 }, { type: 'DECLARE_BANKRUPTCY' }] })
    view.players[0]!.cash = 1000
    view.tiles[1]!.level = 2
    view.tiles[3]!.level = 1
    return view
  }

  it('可抵押非代表候选的另一地契；只按当前决策席位经营', async () => {
    const view = debtView()
    const before = structuredClone(view)
    const wrapper = mountBoard(view, 'DEBT')
    await selectTile(wrapper, 6)
    await wrapper.get(actionButton('MORTGAGE')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'MORTGAGE', propertyId: 6 }]])
    expect(view).toEqual(before)
  })

  it('有建筑街区不能抵押，低层不能先卖，高层可出售', async () => {
    const wrapper = mountBoard(debtView(), 'DEBT')
    await selectTile(wrapper, 3)
    for (const type of ['MORTGAGE', 'SELL_BUILDING']) {
      expect(wrapper.get(actionButton(type)).attributes('disabled')).toBeDefined()
      await wrapper.get(actionButton(type)).trigger('click')
    }
    expect(wrapper.emitted('action')).toBeUndefined()
    await selectTile(wrapper, 1)
    await wrapper.get(actionButton('SELL_BUILDING')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'SELL_BUILDING', propertyId: 1 }]])
  })

  it('银行不足四屋时酒店不能降级，但整组清售确认后可提交', async () => {
    const view = debtView()
    view.bankHouses = 3
    view.tiles[1]!.level = 5
    view.tiles[3]!.level = 5
    const wrapper = mountBoard(view, 'DEBT')
    await selectTile(wrapper, 1)
    expect(wrapper.get(actionButton('SELL_BUILDING')).attributes('disabled')).toBeDefined()
    await wrapper.get(actionButton('SELL_BUILDING')).trigger('click')
    await wrapper.get(actionButton('SELL_GROUP')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.get(actionButton('confirm-consequence')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'SELL_GROUP', propertyId: 1 }]])
    expect(view.tiles[1]!.level).toBe(5)
  })

  it('新快照撤销过期的整组清售确认', async () => {
    const view = debtView()
    const wrapper = mountBoard(view, 'DEBT')
    await selectTile(wrapper, 1)
    await wrapper.get(actionButton('SELL_GROUP')).trigger('click')
    const next = structuredClone(view)
    next.tiles[1]!.owner = 1
    await wrapper.setProps({ state: makeState(next, 'DEBT') })
    expect(wrapper.find('[role="alertdialog"]').exists()).toBe(false)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('破产确认期间进入 busy 不能提交，解除后才发送意图', async () => {
    const wrapper = mountBoard(debtView(), 'DEBT')
    await wrapper.get(actionButton('DECLARE_BANKRUPTCY')).trigger('click')
    await wrapper.setProps({ busy: true })
    await wrapper.get(actionButton('confirm-consequence')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.setProps({ busy: false })
    await wrapper.get(actionButton('confirm-consequence')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'DECLARE_BANKRUPTCY' }]])
  })
})

describe('双边交易的真实表单、checkbox 与 emit', () => {
  it('多地契、双方现金、出狱卡和赎回选择一起提交；确认前不转移资产', async () => {
    const view = makeView()
    view.tiles[1]!.mortgaged = true
    view.tiles[8]!.mortgaged = true
    const before = structuredClone(view)
    const wrapper = mountBoard(view)
    await wrapper.get(actionButton('PROPOSE_TRADE')).trigger('click')
    await wrapper.get('[data-field="giveCash"]').setValue('12.34')
    await wrapper.get('[data-field="receiveCash"]').setValue('7.50')
    for (const choice of ['give-1', 'give-3', 'receive-8', 'receive-9']) {
      await wrapper.get(`[data-property="${choice}"]`).setValue(true)
    }
    await wrapper.get('[data-card="give-card-0"]').setValue(true)
    await wrapper.get('[data-card="receive-card-1"]').setValue(true)
    await wrapper.get('[data-redeem="8"]').setValue(true)
    expect(wrapper.get<HTMLInputElement>('[data-redeem="1"]').element.checked).toBe(false)
    // 接收 8 号地契解押 5500；对方保留 1 号抵押仅付 500，预览同时扣除现金差额。
    expect(wrapper.get('.mn-trade .mn-kv').text()).toContain('55 / 1,440.16')
    expect(wrapper.get('.mn-trade .mn-kv').text()).toContain('5 / 1,499.84')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.get('.mn-trade form').trigger('submit')
    expect(wrapper.emitted('action')).toEqual([[{
      type: 'PROPOSE_TRADE', targetSeat: 1, giveCash: 1234, receiveCash: 750,
      giveProperties: [1, 3], receiveProperties: [8, 9], giveCards: ['card-0'], receiveCards: ['card-1'], redeemProperties: [8],
    }]])
    expect(view).toEqual(before)
  })

  it('取消地产勾选会清理对应赎回项，切换对手只清除原对手清单', async () => {
    const view = makeView()
    view.tiles[1]!.mortgaged = true
    view.tiles[8]!.mortgaged = true
    const wrapper = mountTrade(view)
    await wrapper.get('[data-field="giveCash"]').setValue('1.01')
    await wrapper.get('[data-field="receiveCash"]').setValue('2')
    await wrapper.get('[data-property="give-1"]').setValue(true)
    await wrapper.get('[data-property="receive-8"]').setValue(true)
    await wrapper.get('[data-card="receive-card-1"]').setValue(true)
    await wrapper.get('[data-redeem="1"]').setValue(true)
    await wrapper.get('[data-redeem="8"]').setValue(true)
    await wrapper.get('[data-property="receive-8"]').setValue(false)
    expect(wrapper.find('[data-redeem="8"]').exists()).toBe(false)
    await wrapper.get('[data-property="receive-8"]').setValue(true)
    expect(wrapper.get<HTMLInputElement>('[data-redeem="8"]').element.checked).toBe(false)
    await wrapper.get('[data-redeem="8"]').setValue(true)
    // 原生 select 的 DOM value 为字符串，Vue 的 .number 再转换成契约席位编号。
    await wrapper.get('[data-field="targetSeat"]').setValue('2')
    await wrapper.get('form').trigger('submit')
    expect(wrapper.emitted('action')).toEqual([[{
      type: 'PROPOSE_TRADE', ...emptyOffer(), targetSeat: 2, giveCash: 101, giveProperties: [1], redeemProperties: [1],
    }]])
  })

  it.each(['', '-1', '0.001', '1e2', '1500.01', '90071992547410'])('拒绝非法现金报价 %j，不依赖 disabled 按钮阻止提交', async (text) => {
    const wrapper = mountTrade(makeView())
    await wrapper.get('[data-field="giveCash"]').setValue(text)
    await wrapper.get('form').trigger('submit')
    expect(wrapper.get('[role="alert"]').text()).not.toBe('')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('拒绝空报价，接收抵押地产的本金与利息也计入资金校验', async () => {
    const view = makeView()
    view.players[0]!.cash = 1000
    view.tiles[8]!.mortgaged = true
    const wrapper = mountTrade(view)
    await wrapper.get('form').trigger('submit')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.get('[data-property="receive-8"]').setValue(true)
    await wrapper.get('[data-redeem="8"]').setValue(true)
    await wrapper.get('form').trigger('submit')
    expect(wrapper.get('[role="alert"]').text()).toContain('无法支付')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.get('[data-redeem="8"]').setValue(false)
    await wrapper.get('form').trigger('submit')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'PROPOSE_TRADE', ...emptyOffer(), receiveProperties: [8] }]])
  })

  it('有建筑的整个街区不可选；已选地契归属改变后拒绝过期报价', async () => {
    const view = makeView()
    view.tiles[1]!.level = 1
    const wrapper = mountTrade(view)
    expect(wrapper.find('[data-property="give-1"]').exists()).toBe(false)
    expect(wrapper.find('[data-property="give-3"]').exists()).toBe(false)
    await wrapper.get('[data-property="give-5"]').setValue(true)
    const next = structuredClone(view)
    next.tiles[5]!.owner = 2
    await wrapper.setProps({ view: next })
    await wrapper.get('form').trigger('submit')
    expect(wrapper.get('[role="alert"]').text()).toContain('归属已变化')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('相同快照不清空草稿，新报价撤销旧草稿并显示响应窗口', async () => {
    const view = makeView()
    const wrapper = mountTrade(view)
    await wrapper.get('[data-field="giveCash"]').setValue('1.23')
    await wrapper.setProps({ view: structuredClone(view) })
    expect(wrapper.get<HTMLInputElement>('[data-field="giveCash"]').element.value).toBe('1.23')
    await wrapper.setProps({ view: { ...view, trade: { ...emptyOffer(), targetSeat: 0, from: 1, to: 0, giveCash: 200 } } })
    expect(wrapper.find('form').exists()).toBe(false)
    await wrapper.get(actionButton('ACCEPT_TRADE')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'ACCEPT_TRADE' }]])
  })

  it.each(['ACCEPT_TRADE', 'REJECT_TRADE'] as const)('只有响应方可 %s，动作不携带伪造身份或资产结果', async (type) => {
    const view = makeView({ trade: { ...emptyOffer(), from: 0, to: 1, giveCash: 100 } })
    const wrapper = mountTrade(view)
    await wrapper.get(actionButton(type)).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.setProps({ humanSeat: 1 })
    await wrapper.get(actionButton(type)).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type }]])
  })

  it('还价反转双方现金、地契与卡牌，并保持双方抵押接收选择', async () => {
    const view = makeView({ trade: {
      from: 0, to: 1, targetSeat: 1, giveCash: 1234, receiveCash: 750,
      giveProperties: [1, 3], receiveProperties: [8, 9], giveCards: ['card-0'], receiveCards: ['card-1'], redeemProperties: [1, 8],
    } })
    view.tiles[1]!.mortgaged = true
    view.tiles[8]!.mortgaged = true
    const wrapper = mountTrade(view, { humanSeat: 1 })
    await wrapper.get(actionButton('COUNTER_TRADE')).trigger('click')
    expect(wrapper.get<HTMLInputElement>('[data-field="giveCash"]').element.value).toBe('7.50')
    expect(wrapper.get<HTMLInputElement>('[data-property="give-8"]').element.checked).toBe(true)
    expect(wrapper.get<HTMLInputElement>('[data-property="receive-1"]').element.checked).toBe(true)
    await wrapper.get('form').trigger('submit')
    expect(wrapper.emitted('action')).toEqual([[{
      type: 'COUNTER_TRADE', targetSeat: 0, giveCash: 750, receiveCash: 1234,
      giveProperties: [8, 9], receiveProperties: [1, 3], giveCards: ['card-1'], receiveCards: ['card-0'], redeemProperties: [1, 8],
    }]])
  })
})

describe('只读、busy 与其他不可操作状态', () => {
  it.each(['busy', 'disabled', 'readonly'] as const)('%s 仍能选地契但不能购买或发起经营动作', async (flag) => {
    const view = makeView({ purchaseTile: 15, actions: [{ type: 'BUY_PROPERTY' }, { type: 'DECLINE_PURCHASE' }] })
    const wrapper = mountBoard(view, 'PURCHASE', { [flag]: true })
    await selectTile(wrapper, 3)
    expect(wrapper.get('[aria-label="所选地契详情"] h3').text()).toBe('海湾街3')
    for (const button of wrapper.findAll('[data-action]')) await button.trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    if (flag === 'readonly') expect(wrapper.find('[data-action]').exists()).toBe(false)
    if (flag === 'busy') expect(wrapper.get('[aria-busy]').attributes('aria-busy')).toBe('true')
  })

  it.each(['otherTurn', 'finished', 'bankrupt'] as const)('%s 不能掷骰或提交经营动作', async (scenario) => {
    const view = makeView({ actions: [{ type: 'ESTATE_ROLL' }] })
    const state = makeState(view, 'ROLL')
    if (scenario === 'otherTurn') state.turn = 1
    if (scenario === 'finished') state.finished = true
    if (scenario === 'bankrupt') view.players[0]!.bankrupt = true
    const wrapper = mountBoard(view, 'ROLL', { state })
    await wrapper.get(actionButton('ESTATE_ROLL')).trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('已编辑的交易进入 busy 后即使触发表单也不能 emit，只读时隐藏编辑器', async () => {
    const wrapper = mountBoard()
    await wrapper.get(actionButton('PROPOSE_TRADE')).trigger('click')
    await wrapper.get('[data-field="giveCash"]').setValue('1')
    await wrapper.setProps({ busy: true })
    expect(wrapper.get('.mn-trade fieldset').attributes('disabled')).toBeDefined()
    await wrapper.get('.mn-trade form').trigger('submit')
    expect(wrapper.emitted('action')).toBeUndefined()
    await wrapper.setProps({ busy: false, readonly: true })
    expect(wrapper.find('.mn-trade form').exists()).toBe(false)
    expect(wrapper.find('.mn-trade [data-action]').exists()).toBe(false)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it.each(['disabled', 'readonly'] as const)('交易响应在 %s 下不能接受、拒绝或还价', async (flag) => {
    const view = makeView({ trade: { ...emptyOffer(), targetSeat: 0, from: 1, to: 0, giveCash: 100 } })
    const wrapper = mountTrade(view, { [flag]: true })
    for (const button of wrapper.findAll('[data-action]')) await button.trigger('click')
    expect(wrapper.find('form').exists()).toBe(false)
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})

describe('monopoly.effects 只播放确认结果，不驱动游戏', () => {
  /** 效果中骰子、位置来自测试快照，组件只能强调结果而不能再提交掷骰。 */
  function rolledView() {
    const view = makeView({ dice: [2, 3], effects: [{ kind: 'ROLL', text: '已确认前进五格', seat: 0, from: 0, to: 5, dice: [2, 3] }], actions: [{ type: 'FINISH_MANAGEMENT' }] })
    view.players[0]!.position = 5
    return view
  }

  it('点击掷骰仅 emit 一次，确认效果、动画结束和重复快照都不重提', async () => {
    vi.useFakeTimers()
    vi.spyOn(document, 'hidden', 'get').mockReturnValue(false)
    const wrapper = mountBoard(makeView({ actions: [{ type: 'ESTATE_ROLL' }] }), 'ROLL')
    await wrapper.get(actionButton('ESTATE_ROLL')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'ESTATE_ROLL' }]])
    const rolled = rolledView()
    await wrapper.setProps({ state: makeState(rolled) })
    expect(wrapper.findAll('.ql-dice3d__die')).toHaveLength(2)
    expect(wrapper.get('.ql-dice3d').attributes('data-rolling')).toBe('on')
    expect(wrapper.get('.mn-token.mn-confirmed').attributes('data-seat')).toBe('0')
    expect(wrapper.get('[aria-label="服务端已确认骰子"]').text()).toContain('2 + 3')
    expect(vi.getTimerCount()).toBe(1)
    // CSS 事件和时钟只能结束强调，不应产生新的命令。
    await wrapper.get('.ql-dice3d').trigger('animationend')
    await vi.advanceTimersByTimeAsync(650)
    expect(wrapper.get('.ql-dice3d').attributes('data-rolling')).toBe('off')
    expect(vi.getTimerCount()).toBe(0)
    await wrapper.setProps({ state: makeState(structuredClone(rolled)) })
    await wrapper.setProps({ state: makeState({ ...rolled, actions: [] }) })
    await vi.advanceTimersByTimeAsync(5000)
    expect(wrapper.find('.mn-confirmed').exists()).toBe(false)
    expect(vi.getTimerCount()).toBe(0)
    expect(wrapper.emitted('action')).toEqual([[{ type: 'ESTATE_ROLL' }]])
  })

  it.each(['initial', 'readonly', 'reducedMotion', 'hidden'] as const)('%s 展示最终状态而不重播动画或提交操作', async (scenario) => {
    vi.useFakeTimers()
    vi.spyOn(document, 'hidden', 'get').mockReturnValue(scenario === 'hidden')
    const wrapper = mountBoard(scenario === 'initial' ? rolledView() : makeView(), 'MANAGEMENT', {
      readonly: scenario === 'readonly', reducedMotion: scenario === 'reducedMotion',
    })
    if (scenario !== 'initial') await wrapper.setProps({ state: makeState(rolledView()) })
    expect(wrapper.get('[aria-label="服务端已确认骰子"]').text()).toContain('2 + 3')
    expect(wrapper.get('.ql-dice3d').attributes('data-rolling')).toBe('off')
    expect(vi.getTimerCount()).toBe(0)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('动画中启用 reducedMotion 立即清理，下一效果卸载也不遗留定时器', async () => {
    vi.useFakeTimers()
    vi.spyOn(document, 'hidden', 'get').mockReturnValue(false)
    const wrapper = mountBoard()
    await wrapper.setProps({ state: makeState(rolledView()) })
    expect(vi.getTimerCount()).toBe(1)
    await wrapper.setProps({ reducedMotion: true })
    expect(wrapper.get('.ql-dice3d').attributes('data-rolling')).toBe('off')
    expect(vi.getTimerCount()).toBe(0)
    await wrapper.setProps({ reducedMotion: false })
    const next = rolledView()
    next.effects[0]!.text = '下一次已确认前进五格'
    await wrapper.setProps({ state: makeState(next) })
    expect(vi.getTimerCount()).toBe(1)
    // afterEach 的真实卸载负责断言该定时器被清理，而不是测试主动 clearAllTimers。
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})
