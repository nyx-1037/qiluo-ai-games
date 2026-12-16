// @vitest-environment happy-dom
import { afterEach, describe, expect, it } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import DoudizhuBoard from '@/components/game/DoudizhuBoard.vue'
import type { GameSeat, GameState } from '@/types/game'

const seats: GameSeat[] = [0, 1, 2].map((seat) => ({
  seat, name: `玩家${seat + 1}`, avatar: 'boat', human: seat === 0, personality: '',
}))
const cleanups: (() => void)[] = []

function makeState(overrides: Partial<GameState> = {}): GameState {
  return {
    type: 'DOUDIZHU', turn: 0, phase: 'PLAY', winner: -1, finished: false,
    hands: [[3, 52, 17, 8], [], []], handCounts: [4, 17, 17],
    bottom: [0, 1, 2], landlord: 0, ...overrides,
  }
}

function mountBoard(props: Partial<InstanceType<typeof DoudizhuBoard>['$props']> = {}) {
  const wrapper = mount(DoudizhuBoard, {
    props: { state: makeState(), seats, humanSeat: 0, selected: [], selectionLabel: '', ...props },
  })
  cleanups.push(() => wrapper.unmount())
  return wrapper
}

afterEach(() => cleanups.splice(0).forEach((cleanup) => cleanup()))

describe('斗地主手牌对齐', () => {
  it('默认居中，并同步对齐按钮的 aria-pressed', () => {
    const wrapper = mountBoard()
    const hand = wrapper.get('.ql-hand')
    expect(hand.attributes('data-alignment')).toBe('center')
    expect(hand.classes()).toContain('ql-hand--center')
    expect(wrapper.get('[data-hand-align="center"]').attributes('aria-pressed')).toBe('true')
    expect(wrapper.get('[data-hand-align="left"]').attributes('aria-pressed')).toBe('false')
    expect(wrapper.get('[data-hand-align="right"]').attributes('aria-pressed')).toBe('false')
  })

  it('切换左右对齐时更新可访问状态与手牌类', async () => {
    const wrapper = mountBoard()
    const left = wrapper.find('[data-hand-align="left"]')
    const right = wrapper.find('[data-hand-align="right"]')
    expect(left.exists()).toBe(true)
    expect(right.exists()).toBe(true)

    await left.trigger('click')
    expect(wrapper.get('.ql-hand').attributes('data-alignment')).toBe('left')
    expect(wrapper.get('.ql-hand').classes()).toContain('ql-hand--left')
    expect(left.attributes('aria-pressed')).toBe('true')
    expect(wrapper.get('[data-hand-align="center"]').attributes('aria-pressed')).toBe('false')

    await right.trigger('click')
    expect(wrapper.get('.ql-hand').attributes('data-alignment')).toBe('right')
    expect(wrapper.get('.ql-hand').classes()).toContain('ql-hand--right')
    expect(right.attributes('aria-pressed')).toBe('true')
    expect(left.attributes('aria-pressed')).toBe('false')
  })
})

describe('斗地主发牌签名与减少动画', () => {
  it('同手牌的普通局面同步保留发牌签名和入场类', async () => {
    const wrapper = mountBoard()
    const hand = wrapper.get('.ql-hand')
    const handElement = hand.element
    expect(hand.attributes('data-deal-signature')).toBe('52,17,8,3')
    expect(hand.classes()).toContain('dealing')

    await wrapper.setProps({ state: makeState({ turn: 1, lastSeat: 1, lastCards: [12], passes: 0 }) })
    expect(wrapper.get('.ql-hand').attributes('data-deal-signature')).toBe('52,17,8,3')
    expect(wrapper.get('.ql-hand').classes()).toContain('dealing')
    expect(wrapper.get('.ql-hand').element).toBe(handElement)
  })

  it('普通出牌不重置发牌签名，清空后重新发牌才生成新签名', async () => {
    const wrapper = mountBoard()
    await wrapper.setProps({ state: makeState({
      turn: 1, hands: [[52, 17, 8], [], []], handCounts: [3, 17, 17], lastSeat: 0, lastCards: [3],
    }) })
    expect(wrapper.get('.ql-hand').attributes('data-deal-signature')).toBe('52,17,8,3')
    expect(wrapper.get('.ql-hand').classes()).not.toContain('dealing')

    await wrapper.setProps({ state: makeState({ phase: 'FINISHED', finished: true, hands: [[], [], []], handCounts: [0, 0, 0] }) })
    await wrapper.setProps({ state: makeState({ phase: 'BIDDING', hands: [[0, 1, 2, 3, 4], [], []], handCounts: [5, 17, 17], landlord: undefined }) })
    expect(wrapper.get('.ql-hand').attributes('data-deal-signature')).toBe('4,3,2,1,0')
    expect(wrapper.get('.ql-hand').classes()).toContain('dealing')
  })

  it('全不叫后在同一 BID 阶段替换整手牌会重新逐张发牌', async () => {
    const wrapper = mountBoard({ state: makeState({ phase: 'BID', landlord: undefined }) })
    const previousHand = wrapper.get('.ql-hand').element
    await wrapper.setProps({ state: makeState({
      phase: 'BID', landlord: undefined, turn: 1, hands: [[1, 2, 5, 52], [], []], handCounts: [4, 17, 17], bottom: [7, 11, 15],
    }) })
    expect(wrapper.get('.ql-hand').attributes('data-deal-signature')).toBe('52,5,2,1')
    expect(wrapper.get('.ql-hand').classes()).toContain('dealing')
    expect(wrapper.get('.ql-hand').element).not.toBe(previousHand)
  })

  it('reducedMotion 在根节点提供可测试的减少动画类', () => {
    const wrapper = mountBoard({ reducedMotion: true })
    expect(wrapper.get('.ql-card-table').classes()).toContain('ql-reduced-motion')
    expect(wrapper.get('.ql-hand').classes()).toContain('dealing')
  })
})

describe('斗地主对手牌背', () => {
  it('按手牌张数渲染对手牌背，出牌后同步增减', async () => {
    const wrapper = mountBoard()
    expect(wrapper.get('.ql-seat-hand[data-seat="1"]').findAll('.ql-playing-card')).toHaveLength(17)
    expect(wrapper.get('.ql-seat-hand[data-seat="2"]').findAll('.ql-playing-card')).toHaveLength(17)
    expect(wrapper.get('.ql-table-seat').text()).toContain('17 张')

    await wrapper.setProps({ state: makeState({ turn: 1, handCounts: [4, 20, 16] }) })
    expect(wrapper.get('.ql-seat-hand[data-seat="1"]').findAll('.ql-playing-card')).toHaveLength(20)
    expect(wrapper.get('.ql-seat-hand[data-seat="2"]').findAll('.ql-playing-card')).toHaveLength(16)
  })

  it('对手没有手牌时不渲染牌背', () => {
    const wrapper = mountBoard({ state: makeState({ phase: 'FINISHED', finished: true, hands: [[], [], []], handCounts: [0, 0, 0] }) })
    expect(wrapper.find('.ql-seat-hand').exists()).toBe(false)
    expect(wrapper.get('.ql-table-seat').text()).toContain('0 张')
  })
})

describe('斗地主展开面板过渡降级', () => {
  it('零尺寸环境直接切换，不残留过渡类和内联高度', async () => {
    const wrapper = mountBoard()
    const toggle = () => wrapper.findAll('button').find((button) => /展开选牌面板|收起选牌面板/.test(button.text()))!
    await toggle().trigger('click')
    await flushPromises()
    const scroll = wrapper.get('.ql-hand-scroll')
    expect(scroll.classes()).toContain('expanded')
    expect(wrapper.get('[aria-expanded="true"]').exists()).toBe(true)
    expect(scroll.classes()).not.toContain('is-flipping')
    expect(scroll.attributes('style') ?? '').not.toContain('height')
    expect(wrapper.get('.ql-hand-card').attributes('style') ?? '').not.toContain('--ql-flip-x')
    await toggle().trigger('click')
    await flushPromises()
    expect(scroll.classes()).not.toContain('expanded')
    expect(wrapper.findAll('.ql-hand-card')).toHaveLength(4)
  })

  it('reducedMotion 不进入过渡分支', async () => {
    const wrapper = mountBoard({ reducedMotion: true })
    const toggle = wrapper.findAll('button').find((button) => button.text().includes('展开选牌面板'))!
    await toggle.trigger('click')
    expect(wrapper.get('.ql-hand-scroll').classes()).toContain('expanded')
    expect(wrapper.get('.ql-hand-scroll').classes()).not.toContain('is-flipping')
  })
})

describe('斗地主座位形象', () => {
  it('两名 AI 与玩家位都使用高保真形象，同局主题不同', () => {
    const wrapper = mountBoard()
    const opponents = wrapper.findAll('.ql-seat-head .ql-chibi')
    expect(opponents).toHaveLength(2)
    expect(new Set(opponents.map((item) => item.attributes('data-theme'))).size).toBe(2)
    expect(wrapper.get('.ql-player-seat .ql-chibi').attributes('data-theme')).toBe('ocean')
    expect(wrapper.get('.ql-seat-hand[data-seat="1"]').exists()).toBe(true)
  })
})
