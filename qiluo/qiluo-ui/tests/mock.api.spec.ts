// @vitest-environment happy-dom
// 使用真实 Axios 拦截器与内存适配器，所有请求禁止离开当前测试进程。
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import axios, { AxiosError, AxiosHeaders, CanceledError, type InternalAxiosRequestConfig } from 'axios'
import { changeMatchSettings, createMatch, gameData, getMatch, getMatchUpdates, getReplay, listAgents, listCatalog, requestAiTurn, saveAgent } from '../src/api/game'
import { saveGameQuota, saveModel, testModel } from '../src/api/gameModel'
import type { CreateMatch, GameAgent, GameMatch, MatchSettings } from '../src/types/game'
import { seedModels } from '../src/mocks/fixtures'

const io = vi.hoisted(() => ({ adapter: vi.fn(), getToken: vi.fn(), removeToken: vi.fn(), message: vi.fn(), assign: vi.fn() }))
vi.mock('@/utils/auth', () => ({ getToken: io.getToken, removeToken: io.removeToken }))
vi.mock('axios', async (original) => {
  const module = await original<typeof import('axios')>()
  const create = module.default.create.bind(module.default)
  return { ...module, default: Object.assign(Object.create(module.default), { create: (config: object) => create({ ...config, adapter: io.adapter }) }) }
})
const agent: GameAgent = { name: '搭档', avatar: 'orbit', personality: '均衡稳健', description: '', difficulty: 3 }
const match = (): GameMatch => ({
  id: 'saved', gameType: 'GOMOKU', ruleVersion: 'gomoku-free-15-v1', status: 'PLAYING', version: 4, humanSeat: 0,
  seats: [], state: { type: 'GOMOKU', phase: 'PLAY', turn: 0, finished: false, winner: -1 }, moves: [],
  // 冻结契约要求响应显式给出设置权限；该五子棋样本处于可设置边界。
  canConfigure: true,
  mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false, createdAt: '', updatedAt: '',
})
function reply(data: unknown, code = 200, msg = '成功') {
  io.adapter.mockImplementation(async (config: InternalAxiosRequestConfig) => ({ data: { code, msg, data }, status: 200, statusText: 'OK', headers: new AxiosHeaders(), config }))
}
const sent = () => io.adapter.mock.calls.at(-1)![0] as InternalAxiosRequestConfig
const body = () => JSON.parse(sent().data as string) as Record<string, unknown>
function httpFailure(status: number) {
  io.adapter.mockImplementation(async (config: InternalAxiosRequestConfig) => {
    throw new AxiosError('服务端拒绝', undefined, config, undefined, { status, statusText: '', data: {}, config, headers: new AxiosHeaders() })
  })
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.stubGlobal('location', { pathname: '/game/play/saved', search: '?tab=board', assign: io.assign })
  vi.stubGlobal('$message', { error: io.message })
  reply(match())
})
afterEach(() => { vi.unstubAllGlobals(); vi.restoreAllMocks() })

describe('游戏 API 真实拦截器', () => {
  it('只从认证存储读取当前凭证，匿名时不补造认证头', async () => {
    const value = crypto.randomUUID()
    io.getToken.mockReturnValueOnce(value)
    await getMatch('a/b')
    expect(sent().headers.Authorization).toBe(`Bearer ${value}`)
    expect(sent().url).toBe('/game/matches/a%2Fb')
    await getMatch('saved')
    expect(sent().headers.Authorization).toBeUndefined()
  })

  it.each(['http', 'business'])('%s 401 清理认证并保留续局跳转地址', async (kind) => {
    if (kind === 'http') httpFailure(401)
    else reply(null, 401, '登录过期')
    await expect(getMatch('saved')).rejects.toBeDefined()
    expect(io.removeToken).toHaveBeenCalledTimes(1)
    expect(io.assign).toHaveBeenCalledWith('/login?redirect=%2Fgame%2Fplay%2Fsaved%3Ftab%3Dboard')
    expect(io.message).toHaveBeenCalledWith('登录已过期，请重新登录后继续')
    expect(io.adapter).toHaveBeenCalledTimes(1)
  })

  it.each([500, 503])('HTTP %i 使用统一繁忙提示，不展示供应商内部错误', async (status) => {
    httpFailure(status)
    await expect(getMatch('saved')).rejects.toBeDefined()
    expect(io.message).toHaveBeenCalledWith('系统暂时繁忙，请稍后同步重试')
    expect(io.assign).not.toHaveBeenCalled()
  })

  it.each([429, 409, 4501])('业务 %i 不触发验证码或任务自动重试', async (code) => {
    reply(null, code, '请求未完成')
    await expect(requestAiTurn('saved', 4)).rejects.toBeDefined()
    expect(io.adapter).toHaveBeenCalledTimes(1)
    expect(sent().url).toBe('/game/matches/saved/ai-turns')
    expect(body()).toEqual({ expectedVersion: 4 })
  })

  it('主动取消不提示错误，信号中止后的响应也不返回成功', async () => {
    const controller = new AbortController()
    io.adapter.mockImplementation(async () => { throw new CanceledError('页面已离开') })
    await expect(getMatch('saved', controller.signal)).rejects.toSatisfy(axios.isCancel)
    expect(io.message).not.toHaveBeenCalled()
    io.adapter.mockImplementation(async (config: InternalAxiosRequestConfig) => {
      controller.abort()
      return { data: { code: 200, data: match() }, status: 200, statusText: 'OK', headers: new AxiosHeaders(), config }
    })
    await expect(getMatch('saved', controller.signal)).rejects.toSatisfy(axios.isCancel)
    expect(io.message).not.toHaveBeenCalled()
  })

  it.each(['ERR_NETWORK', 'ECONNABORTED'])('%s 提示先同步，不隐式重发写操作', async (code) => {
    io.adapter.mockRejectedValue(new AxiosError('错误', code))
    await expect(requestAiTurn('saved', 4)).rejects.toBeDefined()
    expect(io.message.mock.calls[0]![0]).toContain('同步')
    expect(io.adapter).toHaveBeenCalledTimes(1)
  })
})

describe('输入白名单与缺省归一化', () => {
  it('设置仅提交 DTO 字段，省略 agents 保留原席位，返回完整规范化 GameMatch', async () => {
    const { reasoningEffort: omitted, ...saved } = match()
    void omitted
    reply(saved)
    const data = { commandId: 'settings-command', expectedVersion: 4, mode: 'TEXT_ONLY', thinkingEnabled: false, simulated: true, state: { winner: 0 } } as unknown as MatchSettings
    const result = await changeMatchSettings('saved', data)
    expect(sent().method).toBe('post')
    expect(sent().url).toBe('/game/matches/saved/settings')
    expect(body()).toEqual({ commandId: 'settings-command', expectedVersion: 4, mode: 'TEXT_ONLY', reasoningEffort: '', thinkingEnabled: false })
    expect(gameData(result)).toEqual(match())
  })

  it('开局和智能体只发送契约字段，不回传响应投影和模拟标记', async () => {
    const { description: omitted, ...raw } = agent
    void omitted
    const dirty = { ...raw, simulated: true, owner: 99 } as unknown as GameAgent
    const input = { commandId: 'create-command', gameType: 'GOMOKU', agents: [dirty], firstPlayer: 'HUMAN', mode: 'HYBRID', thinkingEnabled: false, simulated: true, version: 99 } as unknown as CreateMatch
    await createMatch(input)
    expect(body()).toEqual({ commandId: 'create-command', gameType: 'GOMOKU', agents: [{ ...agent, textModelId: null, decisionModelId: null }], firstPlayer: 'HUMAN', mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false, variant: '' })
    reply(raw)
    expect(gameData(await saveAgent(dirty))).toEqual({ ...agent, textModelId: null, decisionModelId: null })
    expect(body()).toEqual({ ...agent, textModelId: null, decisionModelId: null })
    reply([raw])
    expect(gameData(await listAgents())[0]!.description).toBe('')
  })

  it('更新使用版本游标，回放保留全部事件与策略而不是 moves 映射', async () => {
    await getMatchUpdates('saved', 104)
    expect(sent().params).toEqual({ afterSeq: 104 })
    const value = { match: match(), frames: [], events: [], decisions: [{ seq: 104, detail: { text: { actionId: 'A0', summary: '公开摘要' } } }] }
    reply(value)
    expect(gameData(await getReplay('saved'))).toEqual(value)
  })

  it('模型能力完整发送但不回传 configured 和模拟字段，固定测试没有自定义载荷', async () => {
    const model = { ...seedModels()[0]!, configured: true, simulated: true }
    await saveModel(model)
    expect(body()).toMatchObject({ defaultModel: true, temperature: 0.7, thinkingBudget: 0, reasoningEfforts: ['minimal', 'low', 'high'] })
    expect(body()).not.toHaveProperty('configured')
    expect(body()).not.toHaveProperty('simulated')
    await testModel(1)
    expect(sent().url).toBe('/system/gameModel/1/test')
    expect(sent().data).toBeUndefined()
  })

  it('额度发送六项契约字段，不接受前端额外的豁免标记', async () => {
    const quota = { dailyCalls: 100000, dailyTokens: 1000000000, rpm: 600, concurrency: 8, usedCalls: 0, usedTokens: 0 }
    await saveGameQuota({ ...quota, bypass: true } as typeof quota)
    expect(body()).toEqual(quota)
  })

  it('缺少 data 不能静默标为空结果成功', async () => {
    reply(undefined)
    expect(() => gameData({ code: 200, msg: '成功', data: undefined })).toThrow('完整数据')
    expect(() => gameData({ code: 200, msg: '成功', data: null })).toThrow('完整数据')
    expect(await listCatalog()).toEqual({ code: 200, msg: '成功', data: undefined })
  })
})
