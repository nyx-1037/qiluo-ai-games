import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createRenderer, defineComponent, h, nextTick, ref } from 'vue'
import { useMatchSession } from '@/composables/useMatchSession'
import type { SessionSummary } from '@/types/lobby'
import type { ApiResponse } from '@/types/api'

const api = vi.hoisted(() => ({ listSessions: vi.fn() }))
vi.mock('@/api/lobby', async (importOriginal) => ({
  ...await importOriginal<typeof import('@/api/lobby')>(), ...api,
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
const session = (matchId: string, extra: Partial<SessionSummary> = {}): SessionSummary => ({
  matchId, gameType: 'GOMOKU', gameName: '五子棋', arena: 'MULTI', status: 'PLAYING',
  mySeat: 0, myTurn: false, hosted: false, version: 3, opponentCount: 1, title: null, chapter: null,
  updatedAt: '2026-12-13T09:00:00', ...extra,
})
const response = (data: SessionSummary[]): ApiResponse<SessionSummary[]> => ({ code: 200, msg: '', data })
let state: ReturnType<typeof useMatchSession>
let unmount: (() => void) | undefined
let visibility: EventTarget & { hidden: boolean }
const flush = async () => { await nextTick(); await Promise.resolve(); await nextTick() }
function mount() {
  const screen = defineComponent({ setup() { state = useMatchSession(); return () => h('div') } })
  const app = renderer.createApp({ render: () => h(screen) })
  app.mount(node())
  unmount = () => app.unmount()
}
function hide(value: boolean) { visibility.hidden = value; visibility.dispatchEvent(new Event('visibilitychange')) }

beforeEach(() => {
  vi.useFakeTimers()
  vi.resetAllMocks()
  visibility = Object.assign(new EventTarget(), { hidden: false })
  vi.stubGlobal('document', visibility)
  api.listSessions.mockResolvedValue(response([session('multi-turn', { myTurn: true }), session('solo', { arena: 'SOLO' }), session('story', { gameType: 'ADVENTURE', title: '雾港来信', mySeat: null, myTurn: null })]))
})
afterEach(() => {
  unmount?.()
  unmount = undefined
  expect(vi.getTimerCount()).toBe(0)
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('进行中对局会话', () => {
  it('一次读取我全部进行中的对局并保持服务端排序', async () => {
    mount()
    await flush()
    expect(api.listSessions).toHaveBeenCalledTimes(1)
    expect(state.sessions.value.map((item) => item.matchId)).toEqual(['multi-turn', 'solo', 'story'])
    expect(state.error.value).toBe('')
    await vi.advanceTimersByTimeAsync(30000)
    expect(api.listSessions).toHaveBeenCalledTimes(1)
  })

  it('读取失败保留错误并可重试，成功后替换列表', async () => {
    api.listSessions.mockRejectedValueOnce({ response: { status: 500 } })
    mount()
    await flush()
    expect(state.error.value).toContain('系统暂时繁忙')
    expect(state.sessions.value).toEqual([])
    api.listSessions.mockResolvedValue(response([session('multi-turn', { myTurn: true })]))
    await state.reload()
    expect(state.error.value).toBe('')
    expect(state.sessions.value.map((item) => item.matchId)).toEqual(['multi-turn'])
  })

  it('页面隐藏时停止，恢复可见立即刷新一次', async () => {
    mount()
    await flush()
    hide(true)
    await vi.advanceTimersByTimeAsync(30000)
    expect(api.listSessions).toHaveBeenCalledTimes(1)
    hide(false)
    await flush()
    expect(api.listSessions).toHaveBeenCalledTimes(2)
  })

  it('卸载后取消在途请求并拒收迟到结果', async () => {
    let resolve!: (value: ApiResponse<SessionSummary[]>) => void
    api.listSessions.mockReturnValue(new Promise<ApiResponse<SessionSummary[]>>((done) => { resolve = done }))
    mount()
    await flush()
    const signal = api.listSessions.mock.calls[0]![0] as AbortSignal
    unmount?.()
    unmount = undefined
    expect(signal.aborted).toBe(true)
    resolve(response([session('late')]))
    await flush()
    expect(state.sessions.value).toEqual([])
  })
})
