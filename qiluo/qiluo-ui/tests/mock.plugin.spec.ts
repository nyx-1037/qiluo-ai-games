import { EventEmitter } from 'node:events'
import { PassThrough } from 'node:stream'
import type { IncomingMessage, ServerResponse } from 'node:http'
import type { Connect, UserConfigFnPromise, ViteDevServer } from 'vite'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import viteConfig from '../vite.config'
import gameMockPlugin from '../src/mocks/plugin'
import { seedAgents, seedModels } from '../src/mocks/fixtures'
import { modelInput } from '../src/mocks/validation'
import { success } from '../src/mocks/protocol'
import type { GameMatch } from '../src/types/game'

interface Reply { status: number; body: Record<string, unknown>; headers: Record<string, string>; passed: boolean }
let plugin: ReturnType<typeof gameMockPlugin>
let middleware: Connect.NextHandleFunction
let serverEvents: EventEmitter

/** 仅模拟 Node 请求流和 Vite 中间件容器，不监听端口、不启动后端。 */
function begin(method: string, path: string, token?: string) {
  const stream = new PassThrough()
  const req = Object.assign(stream, { method, url: path, headers: { authorization: token ? `Bearer ${token}` : undefined }, aborted: false })
  const headers: Record<string, string> = {}
  const reply = new Promise<Reply>((resolve) => {
    const res = {
      statusCode: 200, destroyed: false, writableEnded: false,
      setHeader: (key: string, value: string) => { headers[key] = value },
      end: (body: string) => { res.writableEnded = true; resolve({ status: res.statusCode, body: JSON.parse(body), headers, passed: false }) },
    }
    middleware(req as unknown as IncomingMessage, res as unknown as ServerResponse, () => resolve({ status: 0, body: {}, headers, passed: true }))
  })
  return { req, reply }
}
async function send(method: string, path: string, body?: unknown, token?: string) {
  const request = begin(method, path, token)
  request.req.end(body === undefined ? '' : JSON.stringify(body))
  return request.reply
}
async function login() { return String((await send('POST', '/dev-api/login', { username: 'mock-player', password: 'mock123' })).body.token) }
const close = () => (plugin.closeBundle as () => void)()
beforeEach(() => {
  vi.useFakeTimers()
  serverEvents = new EventEmitter()
  plugin = gameMockPlugin()
  const server = { httpServer: serverEvents, middlewares: { use: (handler: Connect.NextHandleFunction) => { middleware = handler } } }
  ;(plugin.configureServer as (server: ViteDevServer) => unknown)(server as unknown as ViteDevServer)
})
afterEach(() => { close(); expect(vi.getTimerCount()).toBe(0); vi.useRealTimers() })

describe('Vite 开发插件', () => {
  it('mock模式显式定义API前缀，普通开发不覆盖环境配置且禁止mock构建', async () => {
    const configure = viteConfig as UserConfigFnPromise
    const mock = await configure({ command: 'serve', mode: 'mock' })
    expect(mock.define?.['import.meta.env.VITE_APP_BASE_API']).toBe(JSON.stringify('/dev-api'))
    expect((await configure({ command: 'serve', mode: 'development' })).define).toBeUndefined()
    await expect(configure({ command: 'build', mode: 'mock' })).rejects.toThrow('不能用于生产构建')
  })
  it('仅开发提前注册，API从不进入下游，静态页面正常透传', async () => {
    expect(plugin).toMatchObject({ name: 'qiluo-game-mock', apply: 'serve', enforce: 'pre' })
    expect((await send('GET', '/src/main.ts')).passed).toBe(true)
    expect((await send('GET', '/game/plaza')).passed).toBe(true)
    expect((await send('GET', '/dev-api-other')).passed).toBe(true)
    const unknown = await send('GET', '/dev-api/unknown?next=/login')
    expect(unknown).toMatchObject({ status: 404, passed: false, body: { code: 404, simulated: true } })
    expect(unknown.headers).toMatchObject({ 'X-Qiluo-Mock': 'simulated', 'Cache-Control': 'no-store', 'Content-Type': 'application/json; charset=utf-8' })
    expect((await send('GET', '/dev-api')).status).toBe(404)
    expect((await send('GET', '/dev-api/site/config')).body.captchaEnabled).toBe(false)
  })
  it('未知路径携带畸形JSON仍404，点段不归一化到合法接口', async () => {
    const unknown = begin('POST', '/dev-api/unknown')
    unknown.req.end('{')
    expect((await unknown.reply).status).toBe(404)
    for (const path of ['/dev-api/../getInfo', '/dev-api/game/../models', '/dev-api/./site/config', '/dev-api/%2e%2e/getInfo']) expect((await send('GET', path)).status).toBe(404)
  })
  it('真实流读取登录、场景、开局和续局；根路径场景入口可用', async () => {
    const token = await login()
    expect((await send('POST', '/__mock/scenario', { scenario: 'near-win' }, token)).body).toMatchObject({ data: { scenario: 'near-win', scope: 'mock-player' } })
    const created = await send('POST', '/dev-api/game/matches', {
      commandId: 'stream-create', gameType: 'GOMOKU', agents: seedAgents().slice(0, 1), firstPlayer: 'HUMAN', mode: 'HYBRID', reasoningEffort: '', thinkingEnabled: false,
    }, token)
    expect(created.status).toBe(200)
    const match = created.body.data as GameMatch
    expect(match).toMatchObject({ simulated: true, ruleVersion: 'gomoku-free-15-v1' })
    const restored = await send('GET', `/dev-api/game/matches/${match.id}/updates?afterSeq=0`, undefined, token)
    expect(restored.body.data).toEqual(match)
    expect((await send('GET', '/__mock/scenario', undefined, token)).status).toBe(404)
    expect((await send('POST', '/__mock/scenario', { scenario: 'unknown' }, token)).status).toBe(400)
    expect((await send('POST', '/__mock/scenario', { reset: true }, token)).body).toMatchObject({ data: { scenario: 'normal', reset: true } })
    expect((await send('GET', `/dev-api/game/matches/${match.id}`, undefined, token)).status).toBe(404)
  })
  it('畸形JSON、过大请求与读取超时均明确失败', async () => {
    const malformed = begin('POST', '/dev-api/login')
    malformed.req.end('{')
    expect((await malformed.reply).status).toBe(400)
    const oversized = begin('POST', '/dev-api/login')
    oversized.req.end(' '.repeat(65537))
    expect((await oversized.reply).status).toBe(413)
    const slow = begin('POST', '/dev-api/login')
    vi.advanceTimersByTime(10000)
    expect((await slow.reply).status).toBe(408)
    slow.req.end()
  })
  it('关闭中断未完成读取，移除监听且可重复清理', async () => {
    const unfinished = begin('POST', '/dev-api/login')
    expect(vi.getTimerCount()).toBe(1)
    serverEvents.emit('close')
    expect((await unfinished.reply).status).toBe(503)
    expect(serverEvents.listenerCount('close')).toBe(0)
    expect(unfinished.req.listenerCount('data')).toBe(0)
    expect(vi.getTimerCount()).toBe(0)
    unfinished.req.end(); close()
  })
  it('客户端主动中断请求清理读取定时器', async () => {
    const unfinished = begin('POST', '/dev-api/login')
    unfinished.req.aborted = true
    unfinished.req.emit('aborted')
    expect((await unfinished.reply).status).toBe(400)
    expect(vi.getTimerCount()).toBe(0)
    unfinished.req.end()
  })
  it('协议附加字段为副本，模型错误输入400且拒绝带凭证端点', () => {
    const extra = { permissions: ['game:match:play'] }
    const response = success(null, extra)
    ;(response.body.permissions as string[]).push('*:*:*')
    expect(extra.permissions).toEqual(['game:match:play'])
    for (const baseUrl of ['非法地址', 'https://user:demo@simulated.invalid/v1', 'https://simulated.invalid/v1?credential=demo']) expect(() => modelInput({ ...seedModels()[0], baseUrl })).toThrow(expect.objectContaining({ status: 400 }))
  })
})
