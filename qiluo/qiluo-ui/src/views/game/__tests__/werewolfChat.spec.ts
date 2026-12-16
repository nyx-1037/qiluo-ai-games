// @vitest-environment happy-dom
import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import WerewolfChat from '@/components/game/WerewolfChat.vue'
import type { GameAction, GameSeat, GameState, WerewolfChatMessage, WerewolfPrivateInfo, WerewolfView } from '@/types/game'

/** 测试只声明契约快照与合法动作，不导入规则引擎，也不请求后端或模型。 */
const seats: GameSeat[] = [0, 1, 2, 3, 4, 5].map((seat) => ({ seat, name: `玩家 ${seat + 1}`, avatar: 'orbit', human: seat === 0, personality: '' }))
const cleanups: (() => void)[] = []
const villager: WerewolfPrivateInfo = { role: 'VILLAGER', teammates: [], seerChecks: [], witch: { antidote: false, poison: false } }

function makeView(overrides: Partial<WerewolfView> = {}): WerewolfView {
  return {
    day: 1, phase: 'DISCUSSION', alive: [true, true, true, true, true, true],
    players: [0, 1, 2, 3, 4, 5].map((seat) => ({ seat, alive: true, votes: 0 })),
    chat: [], speechOrder: [0, 1, 2, 3, 4, 5], voteOrder: [0, 1, 2, 3, 4, 5], votes: {}, lastDeaths: [], winReason: '',
    you: { ...villager }, actions: [], ...overrides,
  }
}
function makeState(view: Partial<WerewolfView> = {}, state: Partial<GameState> = {}): GameState {
  return { type: 'WEREWOLF', turn: 0, phase: 'DISCUSSION', winner: -1, finished: false, werewolf: makeView(view), ...state }
}
type ChatProps = { state: GameState; seats: GameSeat[]; humanSeat: number; disabled?: boolean; busy?: boolean; readonly?: boolean; reducedMotion?: boolean }
function mountChat(props: Partial<ChatProps> = {}) {
  const wrapper = mount(WerewolfChat, { attachTo: document.body, props: { state: makeState(), seats, humanSeat: 0, ...props } })
  cleanups.push(() => wrapper.unmount())
  return wrapper
}
const action = (name: string) => `[data-action="${name}"]`
afterEach(() => cleanups.splice(0).forEach((cleanup) => cleanup()))

describe('狼人杀聊天舞台', () => {
  it('夜间狼人选择目标并提交袭击动作', async () => {
    const you: WerewolfPrivateInfo = { ...villager, role: 'WOLF', teammates: [1] }
    const wrapper = mountChat({ state: makeState({ phase: 'NIGHT', you }, { turn: 0, phase: 'NIGHT' }) })
    expect(wrapper.find('.ww').exists()).toBe(true)
    expect(wrapper.find('.ww-night-panel').exists()).toBe(true)
    expect(wrapper.get('.ww-head-title').text()).toContain('天黑请闭眼')
    expect(wrapper.get('.ww-role-chip').text()).toBe('狼人')
    // 狼队友（1 号）不能成为袭击目标
    expect(wrapper.find(`${action('night')}`).exists()).toBe(true)
    expect(wrapper.find('.ww-target[data-seat="1"]').exists()).toBe(false)
    await wrapper.get('.ww-target[data-seat="2"]').trigger('click')
    await wrapper.get(action('night')).trigger('click')
    expect(wrapper.emitted('action')?.[0]?.[0]).toEqual({ type: 'WEREWOLF_NIGHT', targetSeat: 2 })
  })

  it('女巫夜可同时使用解药与毒药并原样透传字段', async () => {
    const you: WerewolfPrivateInfo = { ...villager, role: 'WITCH', witch: { antidote: true, poison: true }, witchVictim: 2 }
    const wrapper = mountChat({ state: makeState({ phase: 'NIGHT', you }, { turn: 0, phase: 'NIGHT' }) })
    expect(wrapper.text()).toContain('今晚 玩家 3 被袭击')
    await wrapper.get('.ww-check input').setValue(true)
    await wrapper.get('.ww-target[data-seat="4"]').trigger('click')
    await wrapper.get(action('night')).trigger('click')
    expect(wrapper.emitted('action')?.[0]?.[0]).toEqual({ type: 'WEREWOLF_NIGHT', save: true, poisonTarget: 4 })
  })

  it('白天轮到人类时发送公开发言，跳过不带 message', async () => {
    const wrapper = mountChat({ state: makeState({ phase: 'DISCUSSION' }) })
    const input = wrapper.get('textarea')
    expect(input.attributes('maxlength')).toBe('200')
    await input.setValue('  我先听一听。  ')
    await wrapper.get(action('send')).trigger('click')
    expect(wrapper.emitted('action')?.[0]?.[0]).toEqual({ type: 'WEREWOLF_SPEAK', message: '我先听一听。' })
    await wrapper.get(action('skip')).trigger('click')
    expect(wrapper.emitted('action')?.[1]?.[0]).toEqual({ type: 'WEREWOLF_SPEAK' })
    expect(Object.keys(wrapper.emitted('action')![1]![0] as object)).toEqual(['type'])
  })

  it('投票阶段显示目标并提交投票', async () => {
    const wrapper = mountChat({ state: makeState({ phase: 'VOTE' }, { turn: 0, phase: 'VOTE' }) })
    expect(wrapper.get(action('vote')).attributes('disabled')).toBeDefined()
    expect(wrapper.findAll('.ww-target')).toHaveLength(5)
    await wrapper.get('.ww-target[data-seat="2"]').trigger('click')
    await wrapper.get(action('vote')).trigger('click')
    expect(wrapper.emitted('action')?.[0]?.[0]).toEqual({ type: 'WEREWOLF_VOTE', targetSeat: 2 })
  })

  it('聊天流按 kind 渲染，文本只做插值', async () => {
    const chat: WerewolfChatMessage[] = [
      { id: 1, kind: 'NIGHT', day: 1, text: '天黑请闭眼' },
      { id: 2, kind: 'SPEECH', day: 1, seat: 1, text: '我是好人 <img src=x onerror=alert(1)>' },
      { id: 3, kind: 'VOTE', day: 1, seat: 1, targetSeat: 2, text: '放逐' },
      { id: 4, kind: 'DEATH', day: 2, targetSeat: 3, text: '倒牌' },
      { id: 5, kind: 'SYSTEM', day: 2, text: '<b>天亮</b>' },
    ]
    const wrapper = mountChat({ state: makeState({ phase: 'DISCUSSION', chat }) })
    expect(wrapper.findAll('.ww-day')).toHaveLength(2)
    expect(wrapper.findAll('.ww-system').length).toBe(2)
    expect(wrapper.findAll('.ww-vote-card')).toHaveLength(1)
    expect(wrapper.findAll('.ww-death')).toHaveLength(1)
    expect(wrapper.findAll('.ww-bubble')).toHaveLength(1)
    expect(wrapper.get('.ww-bubble').text()).toBe('我是好人 <img src=x onerror=alert(1)>')
    expect(wrapper.get('.ww-bubble').find('img').exists()).toBe(false)
    expect(wrapper.find('.ww-system b').exists()).toBe(false)
    expect(wrapper.text()).toContain('<b>天亮</b>')
    expect(wrapper.get('.ww-death').text()).toContain('玩家 4 出局')
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('回放只读时隐藏输入与夜间面板', () => {
    const wrapper = mountChat({ state: makeState({ phase: 'NIGHT' }, { phase: 'NIGHT' }), readonly: true })
    expect(wrapper.find('textarea').exists()).toBe(false)
    expect(wrapper.find('.ww-night-panel').exists()).toBe(false)
    expect(wrapper.get('.ww-composer').text()).toContain('回放模式')
  })

  it('非当前席位只显示等待提示', () => {
    const wrapper = mountChat({ state: makeState({ phase: 'NIGHT' }, { turn: 0, phase: 'NIGHT' }), humanSeat: 1 })
    expect(wrapper.find('.ww-night-panel').exists()).toBe(false)
    expect(wrapper.get('.ww-hint').text()).toContain('夜晚正在结算')
  })

  it('缺少狼人杀投影时不崩溃，reducedMotion 挂载降级类', () => {
    const state: GameState = { type: 'WEREWOLF', turn: 0, phase: 'PLAY', winner: -1, finished: false }
    const wrapper = mountChat({ state, reducedMotion: true })
    expect(wrapper.get('.ww').classes()).toContain('is-reduced')
    expect(wrapper.find('.ww-stream').exists()).toBe(true)
    expect(wrapper.emitted('action')).toBeUndefined()
  })

  it('回合未轮到、终局、禁用、忙碌时不发出动作', async () => {
    const flags = ['turn', 'finished', 'disabled', 'busy'] as const
    for (const flag of flags) {
      const state = makeState({ phase: 'DISCUSSION' })
      if (flag === 'turn') state.turn = 1
      if (flag === 'finished') {
        Object.assign(state.werewolf!, { phase: 'FINISHED', winnerTeam: 'WOLVES', winReason: '狼人全部出局' })
        state.finished = true
      }
      const wrapper = mountChat({ state, disabled: flag === 'disabled', busy: flag === 'busy' })
      const input = wrapper.find('textarea')
      if (input.exists()) {
        await input.setValue('我要发言')
        const send = wrapper.find(action('send'))
        if (send.exists()) await send.trigger('click')
      }
      expect(wrapper.emitted('action')).toBeUndefined()
      wrapper.unmount()
    }
  })
})
