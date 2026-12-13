import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createRenderer, defineComponent, h, nextTick, ref } from 'vue'
import { useGameMatch } from '@/composables/useGameMatch'
import { gameErrorText } from '@/api/game'
import type { GameMatch } from '@/types/game'
import type { ApiResponse } from '@/types/api'

const api = vi.hoisted(() => ({
  getMatch: vi.fn(), getMatchUpdates: vi.fn(), requestAiTurn: vi.fn(), submitAction: vi.fn(), abandonMatch: vi.fn(), changeMatchSettings: vi.fn(), setAutopilot: vi.fn(),
}))
vi.mock('@/api/game', async (importOriginal) => ({
  ...await importOriginal<typeof import('@/api/game')>(), ...api,
}))

type HostNode = { parent: HostNode | null; children: HostNode[]; text: string }
const node = (text = ''): HostNode => ({ parent: null, children: [], text })
const renderer = createRenderer<HostNode, HostNode>({
  createElement: () => node(), createText: node, createComment: node,
  setText: (element, text) => { element.text = text },
  setElementText: (element, text) => { element.text = text },
  parentNode: (element) => element.parent,
  nextSibling: (element) => element.parent?.children[(element.parent.children.indexOf(element)) + 1] ?? null,
  patchProp: () => undefined,
  insert: (child, parent, anchor) => {
    if (child.parent) child.parent.children = child.parent.children.filter((item) => item !== child)
    child.parent = parent
    const index = anchor ? parent.children.indexOf(anchor) : -1
    if (index < 0) parent.children.push(child)
    else parent.children.splice(index, 0, child)
  },
  remove: (child) => {
    if (child.parent) child.parent.children = child.parent.children.filter((item) => item !== child)
    child.parent = null
  },
})
/** 多人对局：0 基席位；turnAutomated 由服务端声明。 */
const multiMatch = (turn: number, version = 1, automated = false): GameMatch => ({
  id: 'match-multi', gameType: 'GOMOKU', ruleVersion: 'gomoku-free-15-v1', status: 'PLAYING', version, humanSeat: 0, mySeat: 0,
  arena: 'MULTI', turnAutomated: automated, turnDeadline: '2026-01-01T00:03:00', offlineSeconds: 120, turnSeconds: 180,
  seats: [
    { seat: 0, name: '我', avatar: '', human: true, personality: '', control: 'SELF', hosted: false, online: true, offlineSince: null },
    { seat: 1, name: '对手', avatar: '', human: true, personality: '', control: 'HUMAN', hosted: false, online: true, offlineSince: null },
  ],
  state: { type: 'GOMOKU', turn, phase: 'PLAY', winner: -1, finished: false },
  canConfigure: true, mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false,
  createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z', moves: [],
})
const response = (data: GameMatch): ApiResponse<GameMatch> => ({ code: 200, msg: '', data })
let state: ReturnType<typeof useGameMatch>
let unmount: (() => void) | undefined
let visibility: EventTarget & { hidden: boolean }
const flush = async () => { await nextTick(); await Promise.resolve(); await nextTick() }
function mount(initiallyEnabled = true) {
  const id = ref('match-multi')
  const enabled = ref(initiallyEnabled)
  const pauseAi = ref(false)
  const screen = defineComponent({ setup() { state = useGameMatch(id, enabled, pauseAi); return () => h('div') } })
  const app = renderer.createApp({ render: () => h(screen) })
  app.mount(node())
  unmount = () => app.unmount()
  return { enabled }
}
function hide(value: boolean) { visibility.hidden = value; visibility.dispatchEvent(new Event('visibilitychange')) }

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2026-01-01T00:00:00Z'))
  vi.resetAllMocks()
  visibility = Object.assign(new EventTarget(), { hidden: false })
  vi.stubGlobal('document', visibility)
})
afterEach(() => {
  unmount?.()
  unmount = undefined
  expect(vi.getTimerCount()).toBe(0)
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('多人对局的回合分类与心跳', () => {
  it('服务端 turnAutomated=false 时只等待其他真人，不请求 ai-turns', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch(1, 1, false)))
    api.getMatchUpdates.mockResolvedValue(response(multiMatch(1, 1, false)))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(4000)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(2)
    expect(state.turnAutomated.value).toBe(false)
    expect(state.myTurn.value).toBe(false)
    expect(state.canAct.value).toBe(false)
  })

  it('多人局轮到自己时保持约 10 秒低速心跳而不是 2 秒', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch(0, 1, false)))
    api.getMatchUpdates.mockResolvedValue(response(multiMatch(0, 1, false)))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(8000)
    expect(api.getMatchUpdates).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(1)
    expect(state.myTurn.value).toBe(true)
    expect(state.canAct.value).toBe(true)
  })

  it('页面隐藏时改为 15 秒只读心跳，绝不 POST ai-turns', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch(1, 1, true)))
    api.getMatchUpdates.mockResolvedValue(response(multiMatch(1, 1, true)))
    mount()
    await flush()
    hide(true)
    await vi.advanceTimersByTimeAsync(14999)
    expect(api.getMatchUpdates).not.toHaveBeenCalled()
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(1)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(1)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    hide(false)
    await flush()
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
  })

  it('多人局版本冲突自动同步后继续，不写入错误条', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch(1, 1, true)))
    api.requestAiTurn.mockRejectedValueOnce({ response: { status: 409 } }).mockResolvedValue(response(multiMatch(0, 3, false)))
    api.getMatchUpdates.mockResolvedValue(response(multiMatch(1, 2, true)))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
    expect(api.requestAiTurn.mock.calls[0]![1]).toBe(1)
    expect(state.error.value).toBe('')
    expect(state.notice.value).toContain('局面已更新')
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.getMatchUpdates).toHaveBeenCalledWith('match-multi', 1, expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
    expect(state.match.value?.version).toBe(2)
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(2)
    expect(api.requestAiTurn.mock.calls[1]![1]).toBe(2)
  })

  it('服务端声明自动执行的托管席位由任一参与者请求 ai-turns', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch(1, 1, true)))
    api.requestAiTurn.mockResolvedValue(response(multiMatch(0, 2, false)))
    mount()
    await flush()
    expect(state.turnAutomated.value).toBe(true)
    expect(state.canAct.value).toBe(false)
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenCalledWith('match-multi', 1, expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
  })

  it('系统代管我的席位时仍按 2 秒推进本回合，不被 10 秒心跳节流', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch(0, 1, true)))
    api.requestAiTurn.mockResolvedValue(response(multiMatch(0, 2, true)))
    mount()
    await flush()
    expect(state.myTurn.value).toBe(true)
    expect(state.canAct.value).toBe(false)
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
  })

  it('多人局业务错误仍然停链并显示业务错误条', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch(1, 1, false)))
    api.getMatchUpdates.mockRejectedValue({ response: { status: 404 } })
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(2000)
    expect(state.error.value).toContain('记录不存在')
    expect(state.connection.value).toBeUndefined()
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(1)
  })
})

describe('回合计时与提交断网恢复', () => {
  it('回合剩余时间以服务端 turnRemainingMs 为锚，刷新后不回到满额', async () => {
    api.getMatch.mockResolvedValue(response({ ...multiMatch(0, 1, false), turnSeconds: 180, turnRemainingMs: 42000 }))
    api.getMatchUpdates.mockResolvedValue(response({ ...multiMatch(0, 1, false), turnSeconds: 180, turnRemainingMs: 42000 }))
    mount()
    await flush()
    expect(state.turnRemaining.value).toBe(42)
    expect(state.turnElapsed.value).toBe(138)
    await vi.advanceTimersByTimeAsync(3000)
    expect(state.turnRemaining.value).toBe(39)
    api.getMatch.mockResolvedValue(response({ ...multiMatch(0, 2, false), turnSeconds: 180, turnRemainingMs: 10000 }))
    await state.refresh()
    expect(state.turnRemaining.value).toBe(10)
  })

  it('提交动作断网时不停链：连接条、心跳与恢复后自动同步都保持，并明示已生效', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch(0, 1, false)))
    api.submitAction.mockRejectedValueOnce({ code: 'ERR_NETWORK' })
    api.getMatchUpdates.mockResolvedValue(response(multiMatch(0, 2, false)))
    mount()
    await flush()
    expect(await state.act({ type: 'PASS' })).toBe(false)
    expect(state.error.value).toBe('')
    expect(state.connection.value?.kind).toBe('network')
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.getMatchUpdates).toHaveBeenCalledWith('match-multi', 1, expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
    expect(state.notice.value).toContain('已生效')
    expect(state.connection.value).toBeUndefined()
    // 恢复后轮询继续，不会被错误条或连接条停链。
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(2)
    expect(state.error.value).toBe('')
  })

  it('提交动作断网恢复后版本未变时提示未生效并允许重新落子', async () => {
    api.getMatch.mockResolvedValue(response(multiMatch(0, 1, false)))
    api.submitAction.mockRejectedValueOnce({ code: 'ECONNABORTED' })
    api.getMatchUpdates.mockResolvedValue(response(multiMatch(0, 1, false)))
    mount()
    await flush()
    expect(await state.act({ type: 'PASS' })).toBe(false)
    expect(state.connection.value?.kind).toBe('network')
    await vi.advanceTimersByTimeAsync(2000)
    expect(state.notice.value).toContain('未生效，请重新落子')
    expect(state.canAct.value).toBe(true)
    expect(api.submitAction).toHaveBeenCalledWith('match-multi', expect.any(Object), expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
  })
})

describe('游戏错误文案', () => {
  it('429 只提示自动重试，不提额度', () => {
    const text = gameErrorText({ response: { status: 429 } })
    expect(text).toContain('请求过于频繁')
    expect(text).toContain('正在自动重试')
    expect(text).not.toContain('额度')
  })

  it('423 从服务端原文提取封禁分钟数', () => {
    expect(gameErrorText({ response: { status: 423, data: { msg: '请求过于频繁，访问已被临时封禁，请于 10 分钟后再试' } } }))
      .toBe('访问受限，约 10 分钟后恢复')
    expect(gameErrorText({ response: { status: 423 } })).toBe('访问受限，正在等待限制解除')
  })
})
