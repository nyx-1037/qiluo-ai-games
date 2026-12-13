import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createRenderer, defineComponent, h, KeepAlive, nextTick, ref } from 'vue'
import { useGameMatch } from '@/composables/useGameMatch'
import type { AutopilotView, GameMatch, GameMove, MatchPreferences } from '@/types/game'
import type { ApiResponse } from '@/types/api'

const api = vi.hoisted(() => ({
  getMatch: vi.fn(), getMatchUpdates: vi.fn(), requestAiTurn: vi.fn(), submitAction: vi.fn(), abandonMatch: vi.fn(), changeMatchSettings: vi.fn(), setAutopilot: vi.fn(),
}))
// 使用真实响应和错误处理函数，但不发起 HTTP 请求。
vi.mock('@/api/game', async (importOriginal) => ({
  ...await importOriginal<typeof import('@/api/game')>(), ...api,
}))

type HostNode = { parent: HostNode | null; children: HostNode[]; text: string }
const node = (text = ''): HostNode => ({ parent: null, children: [], text })
const detach = (child: HostNode) => {
  if (child.parent) child.parent.children = child.parent.children.filter((item) => item !== child)
  child.parent = null
}
// 通过无 DOM 渲染器运行真实 Vue 生命周期和 KeepAlive，不替换生命周期钩子。
const renderer = createRenderer<HostNode, HostNode>({
  createElement: () => node(), createText: node, createComment: node,
  setText: (element, text) => { element.text = text },
  setElementText: (element, text) => { element.text = text },
  parentNode: (element) => element.parent,
  nextSibling: (element) => element.parent?.children[(element.parent.children.indexOf(element)) + 1] ?? null,
  patchProp: () => undefined,
  insert: (child, parent, anchor) => {
    detach(child)
    child.parent = parent
    const index = anchor ? parent.children.indexOf(anchor) : -1
    if (index < 0) parent.children.push(child)
    else parent.children.splice(index, 0, child)
  },
  remove: detach,
})
const move = (seq: number): GameMove => ({ seq, seat: 1, text: `公开动作 ${seq}`, source: 'LOCAL', action: { type: 'PASS' }, createdAt: '2026-01-01T00:00:00Z' })
const makeMatch = (turn = 1, version = 1): GameMatch => ({
  id: 'match-a', gameType: 'DOUDIZHU', ruleVersion: 'doudizhu-classic-v1', status: 'PLAYING', version, humanSeat: 0,
  seats: [], state: { type: 'DOUDIZHU', turn, phase: 'PLAY', winner: -1, finished: false },
  // 配置能力由服务端声明，测试快照必须包含冻结契约的必需字段。
  canConfigure: true,
  mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false,
  createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z', moves: [],
})
const pending = (match: GameMatch): GameMatch => ({ ...match, job: { id: `job-${match.version}`, phase: 'ANALYZING', source: '', message: '', elapsedMs: 0, startedAt: new Date().toISOString() } })
const response = (data: GameMatch): ApiResponse<GameMatch> => ({ code: 200, msg: '', data })
const preferences: MatchPreferences = { mode: 'TEXT_ONLY', reasoningEffort: 'low', thinkingEnabled: false }
const deferred = <T,>() => {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((complete) => { resolve = complete })
  return { promise, resolve }
}
let state: ReturnType<typeof useGameMatch>
let unmount: (() => void) | undefined
let visibility: EventTarget & { hidden: boolean }
const flush = async () => { await nextTick(); await Promise.resolve(); await nextTick() }
function mount(initiallyEnabled = true, initiallyPaused = false) {
  const shown = ref(true)
  const id = ref('match-a')
  const enabled = ref(initiallyEnabled)
  const pauseAi = ref(initiallyPaused)
  const screen = defineComponent({ setup() { state = useGameMatch(id, enabled, pauseAi); return () => h('div') } })
  const app = renderer.createApp({ render: () => h(KeepAlive, null, { default: () => shown.value ? h(screen) : null }) })
  app.mount(node())
  unmount = () => app.unmount()
  return { shown, id, enabled, pauseAi }
}
function hide(value: boolean) { visibility.hidden = value; visibility.dispatchEvent(new Event('visibilitychange')) }

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2026-01-01T00:00:00Z'))
  vi.resetAllMocks()
  visibility = Object.assign(new EventTarget(), { hidden: false })
  vi.stubGlobal('document', visibility)
  api.getMatch.mockResolvedValue(response(makeMatch()))
  api.getMatchUpdates.mockResolvedValue(response(pending(makeMatch())))
  api.requestAiTurn.mockResolvedValue(response(pending(makeMatch())))
  api.changeMatchSettings.mockResolvedValue(response({ ...makeMatch(1, 2), ...preferences }))
  api.setAutopilot.mockResolvedValue(response(makeMatch()))
})
afterEach(() => {
  unmount?.()
  unmount = undefined
  expect(vi.getTimerCount()).toBe(0)
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('可见且激活的对局串行请求链', () => {
  it('挂载与激活仅恢复一次，玩家回合不轮询', async () => {
    api.getMatch.mockResolvedValue(response(makeMatch(0)))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.getMatch).toHaveBeenCalledTimes(1)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    expect(api.getMatchUpdates).not.toHaveBeenCalled()
    expect(state.canAct.value).toBe(true)
  })

  it('先轮询在途任务，再请求下一 AI 席位，按服务端快照更新动作', async () => {
    api.getMatch.mockResolvedValue(response({ ...makeMatch(), moves: [move(1)] }))
    api.getMatchUpdates.mockResolvedValueOnce(response({ ...makeMatch(2, 2), moves: [move(2), move(1)] }))
    api.requestAiTurn.mockImplementation((_id, version) => Promise.resolve(response(pending(makeMatch(version === 1 ? 1 : 2, version)))))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(1999)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(1)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.getMatchUpdates).toHaveBeenCalledWith('match-a', 1, expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
    expect(state.match.value?.moves.map((item) => item.seq)).toEqual([1, 2])
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenLastCalledWith('match-a', 2, expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
  })

  it('同一局面已确认的 POST 不重复提交', async () => {
    api.requestAiTurn.mockResolvedValue(response(makeMatch()))
    api.getMatchUpdates.mockResolvedValue(response(makeMatch()))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(4)
  })

  it('慢查询期间不积压并行更新', async () => {
    const read = deferred<ApiResponse<GameMatch>>()
    api.getMatch.mockResolvedValue(response(pending(makeMatch())))
    api.getMatchUpdates.mockReturnValue(read.promise)
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(20000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(1)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    read.resolve(response(makeMatch(0, 2)))
    await flush()
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(1)
  })

  it('页面隐藏取消提交并拒收迟到结果，恢复先查询后按原版本重试', async () => {
    const post = deferred<ApiResponse<GameMatch>>()
    api.requestAiTurn.mockReturnValueOnce(post.promise)
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(2000)
    const signal = api.requestAiTurn.mock.calls[0]![2] as AbortSignal
    hide(true)
    expect(signal.aborted).toBe(true)
    post.resolve(response(makeMatch(2, 2)))
    await flush()
    expect(state.match.value?.version).toBe(1)
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
    hide(false)
    await flush()
    expect(api.getMatch).toHaveBeenCalledTimes(2)
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenLastCalledWith('match-a', 1, expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
  })

  it('可见性事件不唤醒失活的缓存页面', async () => {
    const { shown } = mount()
    await flush()
    shown.value = false
    await flush()
    hide(true)
    hide(false)
    await vi.advanceTimersByTimeAsync(10000)
    expect(state.active.value).toBe(false)
    expect(api.getMatch).toHaveBeenCalledTimes(1)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    shown.value = true
    await flush()
    expect(api.getMatch).toHaveBeenCalledTimes(2)
  })

  it('未确认玩家操作沿用命令编号，并禁止重复点击', async () => {
    api.getMatch.mockResolvedValue(response(makeMatch(0)))
    const post = deferred<ApiResponse<GameMatch>>()
    api.submitAction.mockReturnValueOnce(post.promise).mockResolvedValue(response(makeMatch(1, 2)))
    mount()
    await flush()
    const action = { type: 'PASS' } as const
    const first = state.act(action)
    expect(await state.act(action)).toBe(false)
    expect(api.submitAction).toHaveBeenCalledTimes(1)
    const command = api.submitAction.mock.calls[0]![1]
    hide(true)
    post.resolve(response(makeMatch(1, 2)))
    expect(await first).toBe(false)
    hide(false)
    await flush()
    expect(await state.act(action)).toBe(true)
    expect(api.submitAction.mock.calls[1]![1]).toEqual(command)
  })

  it('轮询时可以放弃，旧查询不覆盖放弃结果', async () => {
    const read = deferred<ApiResponse<GameMatch>>()
    api.getMatch.mockResolvedValue(response(pending(makeMatch())))
    api.getMatchUpdates.mockReturnValue(read.promise)
    api.abandonMatch.mockResolvedValue(response({ ...makeMatch(1, 2), status: 'ABANDONED' }))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(2000)
    expect(await state.abandon()).toBe(true)
    expect((api.getMatchUpdates.mock.calls[0]![2] as AbortSignal).aborted).toBe(true)
    read.resolve(response(makeMatch(0, 3)))
    await flush()
    expect(state.match.value?.status).toBe('ABANDONED')
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
  })

  it('终局即使附带旧任务也不轮询、不接受操作', async () => {
    api.getMatch.mockResolvedValue(response({ ...pending(makeMatch()), status: 'FINISHED' }))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(10000)
    expect(state.jobPending.value).toBe(false)
    expect(api.getMatchUpdates).not.toHaveBeenCalled()
    expect(await state.abandon()).toBe(false)
    expect(await state.act({ type: 'PASS' })).toBe(false)
    expect(await state.settings(preferences)).toBe(false)
    expect(api.abandonMatch).not.toHaveBeenCalled()
    expect(api.submitAction).not.toHaveBeenCalled()
    expect(api.changeMatchSettings).not.toHaveBeenCalled()
  })

  it('拒绝其他对局编号，不展示别人的存档', async () => {
    api.getMatch.mockResolvedValue(response({ ...makeMatch(), id: 'someone-else' }))
    mount()
    await flush()
    expect(state.match.value).toBeUndefined()
    expect(state.error.value).toContain('编号不一致')
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
  })

  it('路由与身份未获授权前不读取也不提交', async () => {
    const { enabled } = mount(false)
    await flush()
    hide(true)
    hide(false)
    await state.refresh()
    expect(await state.abandon()).toBe(false)
    expect(await state.settings(preferences)).toBe(false)
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.getMatch).not.toHaveBeenCalled()
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    expect(vi.getTimerCount()).toBe(0)
    enabled.value = true
    await flush()
    expect(api.getMatch).toHaveBeenCalledTimes(1)
  })

  it('离开路由或丢失身份立即取消请求并拒收迟到结果', async () => {
    const post = deferred<ApiResponse<GameMatch>>()
    api.requestAiTurn.mockReturnValueOnce(post.promise)
    const { enabled } = mount()
    await flush()
    await vi.advanceTimersByTimeAsync(2000)
    enabled.value = false
    expect((api.requestAiTurn.mock.calls[0]![2] as AbortSignal).aborted).toBe(true)
    expect(state.active.value).toBe(false)
    expect(vi.getTimerCount()).toBe(0)
    post.resolve(response(makeMatch(0, 2)))
    await flush()
    hide(true)
    hide(false)
    await vi.advanceTimersByTimeAsync(10000)
    expect(state.match.value?.version).toBe(1)
    expect(api.getMatch).toHaveBeenCalledTimes(1)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
    enabled.value = true
    await flush()
    expect(api.getMatch).toHaveBeenCalledTimes(2)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenLastCalledWith('match-a', 1, expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
  })

  it('重新授权不唤醒失活或隐藏页面', async () => {
    const { enabled, shown } = mount()
    await flush()
    enabled.value = false
    shown.value = false
    await flush()
    enabled.value = true
    await flush()
    expect(api.getMatch).toHaveBeenCalledTimes(1)
    hide(true)
    shown.value = true
    await flush()
    expect(api.getMatch).toHaveBeenCalledTimes(1)
    hide(false)
    await flush()
    expect(api.getMatch).toHaveBeenCalledTimes(2)
  })

  it('对局编号变化取消旧查询并清空旧记录', async () => {
    const oldRead = deferred<ApiResponse<GameMatch>>()
    api.getMatch.mockReturnValueOnce(oldRead.promise).mockResolvedValue(response({ ...makeMatch(0), id: 'match-b', moves: [move(2)] }))
    const { id } = mount()
    id.value = 'match-b'
    expect((api.getMatch.mock.calls[0]![1] as AbortSignal).aborted).toBe(true)
    await flush()
    oldRead.resolve(response({ ...makeMatch(), moves: [move(1)] }))
    await flush()
    expect(state.match.value?.id).toBe('match-b')
    expect(state.match.value?.moves.map((item) => item.seq)).toEqual([2])
  })

  it('较旧响应不能回退当前版本', async () => {
    api.getMatch.mockResolvedValue(response({ ...pending(makeMatch(1, 3)), moves: [move(3)] }))
    api.getMatchUpdates.mockResolvedValue(response({ ...makeMatch(0, 2), moves: [move(2)] }))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(2000)
    expect(state.match.value?.version).toBe(3)
    expect(state.match.value?.moves.map((item) => item.seq)).toEqual([3])
    expect(state.canAct.value).toBe(false)
  })

  it('长时间未推进时保留错误提示而非无限轮询', async () => {
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(124000)
    expect(state.error.value).toContain('已暂停自动请求')
    const calls = api.getMatchUpdates.mock.calls.length
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(calls)
    await state.refresh()
    expect(state.error.value).toBe('')
  })

  it('等待时间不受服务端时钟偏移影响，也不随轮询回退', async () => {
    const initial = pending(makeMatch())
    initial.job = { ...initial.job!, elapsedMs: 5000, startedAt: '2020-01-01T00:00:00Z' }
    api.getMatch.mockResolvedValue(response(initial))
    api.getMatchUpdates.mockResolvedValue(response(initial))
    mount()
    await flush()
    expect(state.elapsed.value).toBe(5000)
    await vi.advanceTimersByTimeAsync(3000)
    expect(state.elapsed.value).toBe(8000)
    const next = pending(makeMatch(2, 2))
    next.job = { ...next.job!, elapsedMs: 100 }
    api.getMatch.mockResolvedValue(response(next))
    await state.refresh()
    expect(state.elapsed.value).toBe(100)
  })

  it('拒绝不匹配的状态类型，不创建 AI 任务', async () => {
    const invalid = makeMatch()
    invalid.state.type = 'GOMOKU'
    api.getMatch.mockResolvedValue(response(invalid))
    mount()
    await flush()
    expect(state.match.value).toBeUndefined()
    expect(state.error.value).toContain('状态不完整')
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
  })

  // 语义变化（网络错误自动重连）：5xx 归入瞬时故障，页面显示连接条并按退避自动重试，不再停链要求手动同步。
  it('瞬时故障自动退避重试，恢复后自动续上并清除连接提示', async () => {
    api.getMatchUpdates.mockRejectedValueOnce({ response: { status: 500 } }).mockRejectedValueOnce({ code: 'ERR_NETWORK' }).mockResolvedValue(response(makeMatch(2, 2)))
    api.getMatch.mockResolvedValue(response(pending(makeMatch())))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(2000)
    expect(state.connection.value?.kind).toBe('network')
    expect(state.error.value).toBe('')
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(2)
    expect(state.connection.value?.retryInSeconds).toBe(4)
    await vi.advanceTimersByTimeAsync(4000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(3)
    expect(state.connection.value).toBeUndefined()
    expect(state.error.value).toBe('')
  })
})

describe('AI 托管', () => {
  const host: AutopilotView = { enabled: true, id: 3, name: '托管测试', avatar: 'calm', personality: '耐心' }
  const hosted = (match: GameMatch): GameMatch => ({ ...match, autopilot: host })
  const hostedJob = (match: GameMatch): GameMatch => ({ ...hosted(match), job: { id: 'host-job', phase: 'ANALYZING', source: '', message: '', elapsedMs: 0, startedAt: new Date().toISOString(), seat: match.humanSeat, version: match.version, autopilot: true } })

  it('开启托管后人类回合发起托管任务，托管期间棋盘不可手动操作', async () => {
    api.getMatch.mockResolvedValue(response(hosted(makeMatch(0))))
    api.requestAiTurn.mockResolvedValue(response(hostedJob(makeMatch(0))))
    api.getMatchUpdates.mockResolvedValue(response(hostedJob(makeMatch(0))))
    mount()
    await flush()
    expect(state.autopilot.value).toBe(true)
    expect(state.canAct.value).toBe(false)
    expect(await state.act({ type: 'PASS' })).toBe(false)
    expect(api.submitAction).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenCalledWith('match-a', 1, expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.getMatchUpdates).toHaveBeenCalledWith('match-a', 1, expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
  })

  it('托管回合同样只在可见页面推进，恢复后先同步再继续', async () => {
    api.getMatch.mockResolvedValue(response(hosted(makeMatch(0))))
    mount()
    await flush()
    hide(true)
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    hide(false)
    await flush()
    expect(api.getMatch).toHaveBeenCalledTimes(2)
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
  })

  it('开启托管携带当前版本与代打智能体，并立即发起托管回合', async () => {
    api.getMatch.mockResolvedValue(response(makeMatch(0)))
    api.setAutopilot.mockResolvedValue(response(hosted(makeMatch(0))))
    api.requestAiTurn.mockResolvedValue(response(hostedJob(makeMatch(0))))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    expect(await state.autopilotToggle(true, 3)).toBe(true)
    expect(api.setAutopilot).toHaveBeenCalledWith('match-a', { expectedVersion: 1, enabled: true, agentId: 3 }, expect.any(AbortSignal))
    expect(state.canAct.value).toBe(false)
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
  })

  it('立即接管停止托管轮询，玩家可手动操作且不再创建任务', async () => {
    api.getMatch.mockResolvedValue(response(hostedJob(makeMatch(0))))
    api.getMatchUpdates.mockResolvedValue(response(hostedJob(makeMatch(0))))
    api.setAutopilot.mockResolvedValue(response({ ...makeMatch(0), autopilot: { ...host, enabled: false }, job: { ...hostedJob(makeMatch(0)).job!, phase: 'CANCELLED' } }))
    api.submitAction.mockResolvedValue(response(makeMatch(1, 2)))
    mount()
    await flush()
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(1)
    expect(await state.autopilotToggle(false)).toBe(true)
    expect(api.setAutopilot).toHaveBeenCalledWith('match-a', { expectedVersion: 1, enabled: false }, expect.any(AbortSignal))
    expect(state.autopilot.value).toBe(false)
    expect(state.canAct.value).toBe(true)
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(1)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    expect(await state.act({ type: 'PASS' })).toBe(true)
  })

  it('托管开关被服务端拒绝时只提示，不中断轮询链', async () => {
    api.getMatch.mockResolvedValue(response(hosted(makeMatch(0))))
    api.setAutopilot.mockRejectedValue({ response: { status: 409 } })
    mount()
    await flush()
    expect(await state.autopilotToggle(false)).toBe(false)
    expect(state.error.value).toBe('')
    expect(state.submitting.value).toBe(false)
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
  })
})

describe('回合边界设置', () => {
  it('打开面板暂停新 AI 任务，关闭后才继续', async () => {
    const { pauseAi } = mount(true, true)
    await flush()
    expect(state.canConfigure.value).toBe(true)
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    expect(api.getMatchUpdates).not.toHaveBeenCalled()
    pauseAi.value = false
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.requestAiTurn).toHaveBeenCalledTimes(1)
  })

  it('暂停期间继续查询已发任务，但不驱动下一 AI', async () => {
    api.getMatch.mockResolvedValue(response(pending(makeMatch())))
    api.getMatchUpdates.mockResolvedValue(response(makeMatch(2, 2)))
    mount(true, true)
    await flush()
    expect(state.canConfigure.value).toBe(false)
    expect(await state.settings(preferences)).toBe(false)
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.getMatchUpdates).toHaveBeenCalledTimes(1)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    expect(api.changeMatchSettings).not.toHaveBeenCalled()
    expect(state.canConfigure.value).toBe(true)
  })

  it.each(['QUEUED', 'ANALYZING', 'DECIDING'] as const)('%s 阶段拒绝设置', async (phase) => {
    const value = pending(makeMatch())
    value.job!.phase = phase
    api.getMatch.mockResolvedValue(response(value))
    mount(true, true)
    await flush()
    expect(state.canConfigure.value).toBe(false)
    expect(await state.settings(preferences)).toBe(false)
    expect(api.changeMatchSettings).not.toHaveBeenCalled()
  })

  it('飞行棋配置能力随服务端确认更新，不从阶段自行推断', async () => {
    const value: GameMatch = { ...makeMatch(0), canConfigure: false, gameType: 'AEROPLANE', ruleVersion: 'aeroplane-qiluo-v1', state: { type: 'AEROPLANE', turn: 0, phase: 'MOVE', finished: false, winner: -1 } }
    api.getMatch.mockResolvedValue(response(value))
    mount(true, true)
    await flush()
    expect(state.canConfigure.value).toBe(false)
    expect(await state.settings(preferences)).toBe(false)
    api.getMatch.mockResolvedValue(response({ ...value, version: 2, state: { ...value.state, phase: 'ROLL' } }))
    await state.refresh()
    expect(state.canConfigure.value).toBe(false)
    api.getMatch.mockResolvedValue(response({ ...value, version: 3, canConfigure: true, state: { ...value.state, phase: 'ROLL' } }))
    await state.refresh()
    expect(state.canConfigure.value).toBe(true)
  })

  it('设置请求携带命令和版本、省略 agents，并使用完整返回对局', async () => {
    mount(true, true)
    await flush()
    expect(await state.settings(preferences)).toBe(true)
    const body = api.changeMatchSettings.mock.calls[0]![1]
    expect(body).toEqual({ ...preferences, expectedVersion: 1, commandId: expect.stringMatching(/^[a-zA-Z0-9_-]{1,64}$/) })
    expect(body).not.toHaveProperty('agents')
    expect(state.match.value?.version).toBe(2)
    expect(state.match.value?.mode).toBe('TEXT_ONLY')
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
  })

  it('玩家设置面板阻止棋盘操作；保存期间不重复提交、不自动推进', async () => {
    api.getMatch.mockResolvedValue(response(makeMatch(0)))
    const post = deferred<ApiResponse<GameMatch>>()
    api.changeMatchSettings.mockReturnValue(post.promise)
    mount(true, true)
    await flush()
    expect(state.canAct.value).toBe(false)
    const result = state.settings(preferences)
    expect(state.submitting.value).toBe(true)
    expect(await state.settings(preferences)).toBe(false)
    expect(await state.act({ type: 'PASS' })).toBe(false)
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.requestAiTurn).not.toHaveBeenCalled()
    expect(api.changeMatchSettings).toHaveBeenCalledTimes(1)
    post.resolve(response({ ...makeMatch(0, 2), ...preferences }))
    expect(await result).toBe(true)
    expect(state.submitting.value).toBe(false)
  })

  it('未确认设置隐藏后取消，恢复先查询并复用原命令编号', async () => {
    const post = deferred<ApiResponse<GameMatch>>()
    api.changeMatchSettings.mockReturnValueOnce(post.promise).mockResolvedValue(response({ ...makeMatch(1, 2), ...preferences }))
    mount(true, true)
    await flush()
    const first = state.settings(preferences)
    const command = api.changeMatchSettings.mock.calls[0]![1]
    const signal = api.changeMatchSettings.mock.calls[0]![2] as AbortSignal
    hide(true)
    expect(signal.aborted).toBe(true)
    post.resolve(response({ ...makeMatch(1, 2), ...preferences }))
    expect(await first).toBe(false)
    expect(state.match.value?.version).toBe(1)
    hide(false)
    await flush()
    expect(api.getMatch).toHaveBeenCalledTimes(2)
    expect(await state.settings(preferences)).toBe(true)
    expect(api.changeMatchSettings.mock.calls[1]![1]).toEqual(command)
  })

  it('设置超时保留错误，同版本同步后重试编号不变', async () => {
    api.changeMatchSettings.mockRejectedValueOnce({ code: 'ETIMEDOUT' })
    mount(true, true)
    await flush()
    expect(await state.settings(preferences)).toBe(false)
    expect(state.error.value).toContain('结果尚未确认')
    const command = api.changeMatchSettings.mock.calls[0]![1]
    expect(await state.settings(preferences)).toBe(false)
    await state.refresh()
    expect(await state.settings(preferences)).toBe(true)
    expect(api.changeMatchSettings.mock.calls[1]![1]).toEqual(command)
  })

  it('查询游标使用对局版本，设置事件不伪造动作', async () => {
    api.getMatch.mockResolvedValue(response({ ...pending(makeMatch(1, 103)), moves: [move(101)] }))
    api.getMatchUpdates.mockResolvedValue(response({ ...makeMatch(0, 104), moves: [move(101), move(104)] }))
    mount(true, true)
    await flush()
    await vi.advanceTimersByTimeAsync(2000)
    expect(api.getMatchUpdates).toHaveBeenCalledWith('match-a', 103, expect.any(AbortSignal), expect.objectContaining({ silent: true, timeout: 8000 }))
    expect(state.match.value?.moves.map((entry) => entry.seq)).toEqual([101, 104])
  })
})
