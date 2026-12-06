// @vitest-environment happy-dom
import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import WerewolfChat from '@/components/game/WerewolfChat.vue'
import type { GameAction, GameSeat, GameState, WerewolfChatMessage, WerewolfPlayer, WerewolfPrivateInfo, WerewolfView } from '@/types/game'

/** 测试只声明契约快照与合法动作，不导入规则引擎，也不请求后端或模型。 */
const seats: GameSeat[] = [0, 1, 2, 3, 4].map((seat) => ({ seat, name: `玩家 ${seat + 1}`, avatar: 'orbit', human: seat === 0, personality: '' }))
const cleanups: (() => void)[] = []
const villager: WerewolfPrivateInfo = { role: 'VILLAGER', teammates: [], seerChecks: [], witch: { antidote: false, poison: false } }
const chat: WerewolfChatMessage[] = [
  { id: 1, kind: 'NIGHT', day: 1, text: '天黑请闭眼' },
  { id: 2, kind: 'SPEECH', day: 1, seat: 1, text: '我是好人 <img src=x onerror=alert(1)>' },
  { id: 3, kind: 'VOTE', day: 1, seat: 1, targetSeat: 2, text: '放逐' },
  { id: 4, kind: 'DEATH', day: 2, seat: 2, text: '倒牌' },
  { id: 5, kind: 'SYSTEM', day: 2, text: '<b>天亮</b>' },
  { id: 6, kind: 'REVEAL', day: 2, seat: 2, text: '身份公开' },
]
const revealed: WerewolfPlayer[] = [
  { seat: 0, alive: true, votes: 0 },
  { seat: 1, alive: true, votes: 2 },
  { seat: 2, alive: true, votes: 0 },
  { seat: 3, alive: false, votes: 0, role: 'SEER' },
  { seat: 4, alive: true, votes: 0 },
]

function makeView(overrides: Partial<WerewolfView> = {}): WerewolfView {
  return {
    day: 1, phase: 'DISCUSSION', alive: [true, true, true, true, true],
    players: [0, 1, 2, 3, 4].map((seat) => ({ seat, alive: true, votes: 0 })),
    chat: [], speechOrder: [0, 1, 2, 3, 4], voteOrder: [0, 1, 2, 3, 4], votes: {}, lastDeaths: [], winReason: '',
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
/** 使用真实控件模拟交互，只断言 DOM 和公开 emit，不访问 setup 私有状态。 */
const action = (name: string) => `[data-action="${name}"]`
afterEach(() => cleanups.splice(0).forEach((cleanup) => cleanup()))

describe('聊天流按 kind 渲染', () => {
  it('系统条、出局公告、投票条与发言气泡分区渲染，文本只做插值', () => {
    const wrapper = mountChat({ state: makeState({ chat }) })
    expect(wrapper.findAll('.ql-ww-day')).toHaveLength(2)
    expect(wrapper.findAll('.ql-ww-system')).toHaveLength(3)
    expect(wrapper.findAll('.ql-ww-vote')).toHaveLength(1)
    expect(wrapper.findAll('.ql-ww-death')).toHaveLength(1)
    expect(wrapper.findAll('.ql-ww-bubble')).toHaveLength(1)
    expect(wrapper.get('.ql-ww-stream').attributes('aria-live')).toBe('polite')
    expect(wrapper.get('.ql-ww-meta strong').text()).toBe('玩家 2')
    expect(wrapper.get('.ql-ww-bubble').text()).toBe('我是好人 <img src=x onerror=alert(1)>')
    expect(wrapper.find('.ql-ww-stream img').exists()).toBe(false)
    expect(wrapper.find('.ql-ww-system b').exists()).toBe(false)
    expect(wrapper.text()).toContain('<b>天亮</b>')
    expect(wrapper.get('.ql-ww-death').text()).toContain('玩家 3 出局')
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})

describe('DISCUSSION 发言与关注目标', () => {
  it('发送带 message 的 WEREWOLF_SPEAK，空文本不带 message', async () => {
    const actions: GameAction[] = [{ type: 'WEREWOLF_SPEAK' }, { type: 'WEREWOLF_SPEAK', targetSeat: 2 }]
    const wrapper = mountChat({ state: makeState({ phase: 'DISCUSSION', actions }) })
    const input = wrapper.get('textarea')
    expect(input.attributes('maxlength')).toBe('240')
    expect(wrapper.get('label').attributes('for')).toBe(input.attributes('id'))
    await input.setValue('  我是预言家  ')
    await wrapper.get(`${action('speak-target')}[data-seat="2"]`).trigger('click')
    await wrapper.get(action('speak')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'WEREWOLF_SPEAK', message: '我是预言家', targetSeat: 2 }]])
    await wrapper.get(action('speak')).trigger('click')
    expect(wrapper.emitted('action')![1]).toEqual([{ type: 'WEREWOLF_SPEAK' }])
    expect(Object.keys(wrapper.emitted('action')![1]![0] as object)).toEqual(['type'])
  })

  it('超过 240 字的发言在提交时截断', async () => {
    const wrapper = mountChat({ state: makeState({ phase: 'DISCUSSION', actions: [{ type: 'WEREWOLF_SPEAK' }] }) })
    await wrapper.get('textarea').setValue('字'.repeat(300))
    expect(wrapper.get('.ql-ww-count').text()).toContain('/240')
    await wrapper.get(action('speak')).trigger('click')
    const emitted = wrapper.emitted('action')!
    expect(emitted).toHaveLength(1)
    expect((emitted[0]![0] as GameAction).message).toBe('字'.repeat(240))
  })
})

describe('VOTE 与 NIGHT 行动', () => {
  it('VOTE 为每个合法目标生成按钮并发出 WEREWOLF_VOTE', async () => {
    const actions: GameAction[] = [{ type: 'WEREWOLF_VOTE', targetSeat: 1 }, { type: 'WEREWOLF_VOTE', targetSeat: 3 }]
    const wrapper = mountChat({ state: makeState({ phase: 'VOTE', actions }) })
    const buttons = wrapper.findAll(action('vote'))
    expect(buttons).toHaveLength(2)
    expect(buttons[0]!.attributes('aria-label')).toContain('玩家 2')
    await wrapper.get(`${action('vote')}[data-seat="3"]`).trigger('click')
    expect(wrapper.emitted('action')).toEqual([[{ type: 'WEREWOLF_VOTE', targetSeat: 3 }]])
  })

  it('NIGHT 狼人与预言家按服务端目标发出 WEREWOLF_NIGHT', async () => {
    const actions: GameAction[] = [{ type: 'WEREWOLF_NIGHT', targetSeat: 2 }, { type: 'WEREWOLF_NIGHT', targetSeat: 3 }]
    const wolf = mountChat({ state: makeState({ phase: 'NIGHT', step: 'WOLF', actions, you: { ...villager, role: 'WOLF' } }) })
    expect(wolf.get(`${action('night-target')}[data-seat="2"]`).attributes('aria-label')).toContain('袭击')
    await wolf.get(`${action('night-target')}[data-seat="3"]`).trigger('click')
    expect(wolf.emitted('action')).toEqual([[{ type: 'WEREWOLF_NIGHT', targetSeat: 3 }]])

    const seer = mountChat({ state: makeState({ phase: 'NIGHT', step: 'SEER', actions, you: { ...villager, role: 'SEER' } }) })
    expect(seer.get(`${action('night-target')}[data-seat="2"]`).attributes('aria-label')).toContain('查验')
    await seer.get(`${action('night-target')}[data-seat="2"]`).trigger('click')
    expect(seer.emitted('action')).toEqual([[{ type: 'WEREWOLF_NIGHT', targetSeat: 2 }]])
  })

  it('NIGHT 女巫的解药、毒药与什么都不做原样透传字段组合', async () => {
    const actions: GameAction[] = [
      { type: 'WEREWOLF_NIGHT', save: true },
      { type: 'WEREWOLF_NIGHT', poisonTarget: 4 },
      { type: 'WEREWOLF_NIGHT', save: false },
    ]
    const you: WerewolfPrivateInfo = { role: 'WITCH', teammates: [], seerChecks: [], witch: { antidote: true, poison: true }, witchVictim: 3 }
    const wrapper = mountChat({ state: makeState({ phase: 'NIGHT', step: 'WITCH', actions, you }) })
    await wrapper.get(action('night-save')).trigger('click')
    await wrapper.get(`${action('night-poison')}[data-seat="4"]`).trigger('click')
    await wrapper.get(action('night-pass')).trigger('click')
    expect(wrapper.emitted('action')).toEqual([
      [{ type: 'WEREWOLF_NIGHT', save: true }],
      [{ type: 'WEREWOLF_NIGHT', poisonTarget: 4 }],
      [{ type: 'WEREWOLF_NIGHT', save: false }],
    ])
  })
})

describe('私密信息只展示 you 投影', () => {
  it('狼人只看到自己的身份与队友，不展示他人已公开身份', () => {
    const you: WerewolfPrivateInfo = { role: 'WOLF', teammates: [1, 2], seerChecks: [], witch: { antidote: false, poison: false } }
    const wrapper = mountChat({ state: makeState({ you, players: revealed, chat }) })
    const card = wrapper.get('.ql-ww-private').text()
    expect(card).toContain('你的身份 · 狼人')
    expect(card).toContain('狼队友：玩家 2、玩家 3')
    expect(wrapper.text()).not.toContain('预言家')
  })

  it('预言家查验记录与女巫药水、被袭击提示来自 you', () => {
    const seer = mountChat({ state: makeState({ you: { ...villager, role: 'SEER', seerChecks: [{ seat: 2, wolf: true, day: 1 }, { seat: 3, wolf: false, day: 2 }] } }) })
    const seerCard = seer.get('.ql-ww-private').text()
    expect(seerCard).toContain('第 1 天 · 玩家 3：狼人')
    expect(seerCard).toContain('第 2 天 · 玩家 4：好人')

    const witch = mountChat({ state: makeState({ you: { ...villager, role: 'WITCH', witch: { antidote: true, poison: false }, witchVictim: 3 } }) })
    const witchCard = witch.get('.ql-ww-private').text()
    expect(witchCard).toContain('解药：可用')
    expect(witchCard).toContain('毒药：已用')
    expect(witchCard).toContain('今晚有人被袭击')
  })
})

describe('回合、终局与只读边界', () => {
  it.each(['turn', 'finished', 'readonly', 'disabled', 'busy'] as const)('%s 时不发出动作', async (flag) => {
    const state = makeState({ phase: 'DISCUSSION', actions: [{ type: 'WEREWOLF_SPEAK' }, { type: 'WEREWOLF_SPEAK', targetSeat: 2 }] })
    if (flag === 'turn') state.turn = 1
    if (flag === 'finished') {
      Object.assign(state.werewolf!, { phase: 'FINISHED', winnerTeam: 'WOLVES', winReason: '狼人全部出局' })
      state.finished = true
    }
    const wrapper = mountChat({ state, readonly: flag === 'readonly', disabled: flag === 'disabled', busy: flag === 'busy' })
    const input = wrapper.find('textarea')
    if (input.exists()) await input.setValue('我要发言')
    for (const button of wrapper.findAll('[data-action]')) await button.trigger('click')
    expect(wrapper.emitted('action')).toBeUndefined()
    if (flag === 'turn') expect(wrapper.get('.ql-ww-composer').text()).toContain('等待 2 号')
    if (flag === 'finished') expect(wrapper.get('.ql-ww-composer').text()).toContain('狼人阵营获胜 · 狼人全部出局')
    if (flag === 'readonly') expect(wrapper.get(action('speak')).attributes('disabled')).toBeDefined()
  })

  it('缺少狼人杀投影时只展示占位，reducedMotion 只影响动画类名', () => {
    const state: GameState = { type: 'WEREWOLF', turn: 0, phase: 'PLAY', winner: -1, finished: false }
    const wrapper = mountChat({ state, reducedMotion: true })
    expect(wrapper.classes()).toContain('ww-reduced')
    expect(wrapper.text()).toContain('暂无狼人杀对局数据')
    expect(wrapper.findAll('[data-action]')).toHaveLength(0)
    expect(wrapper.emitted('action')).toBeUndefined()
  })
})
