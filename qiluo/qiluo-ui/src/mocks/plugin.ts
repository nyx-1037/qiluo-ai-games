import type { IncomingMessage, ServerResponse } from 'node:http'
import type { Plugin } from 'vite'
import { createGameMockService } from './service'
import { failure, MockError, type MockResponse } from './protocol'

/** 只用于 Vite 开发服务器，在代理之前截断所有 /dev-api 请求。 */
export default function gameMockPlugin(): Plugin {
  const disposers = new Set<() => void>()
  return {
    name: 'qiluo-game-mock',
    apply: 'serve',
    enforce: 'pre',
    configureServer(server) {
      const service = createGameMockService()
      const readers = new Set<() => void>()
      let closed = false
      const dispose = () => {
        if (closed) return
        closed = true
        service.dispose()
        readers.forEach((cancel) => cancel())
        readers.clear()
        server.httpServer?.off('close', dispose)
        disposers.delete(dispose)
      }
      disposers.add(dispose)
      server.httpServer?.once('close', dispose)

      function readJson(req: IncomingMessage): Promise<unknown> {
        if (req.method === 'GET' || req.method === 'HEAD') return Promise.resolve(undefined)
        return new Promise((resolve, reject) => {
          const chunks: Buffer[] = []
          let size = 0
          let settled = false
          const finish = (error?: Error, value?: unknown) => {
            if (settled) return
            settled = true
            clearTimeout(timer)
            req.off('data', onData)
            req.off('end', onEnd)
            req.off('error', onError)
            req.off('aborted', onAbort)
            readers.delete(cancel)
            if (error) { req.resume(); reject(error) } else resolve(value)
          }
          const onData = (chunk: Buffer | string) => {
            const bytes = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk)
            size += bytes.length
            if (size > 65536) finish(new MockError(413, '模拟请求不能超过六十四 KB'))
            else chunks.push(bytes)
          }
          const onEnd = () => {
            try {
              const raw = Buffer.concat(chunks).toString('utf8')
              finish(undefined, raw.trim() ? JSON.parse(raw) : undefined)
            } catch { finish(new MockError(400, '请求不是合法 JSON')) }
          }
          const onError = () => finish(new MockError(400, '模拟请求读取失败'))
          const onAbort = () => finish(new MockError(400, '模拟请求已取消'))
          const cancel = () => finish(new MockError(503, '模拟服务已关闭'))
          const timer = setTimeout(() => finish(new MockError(408, '模拟请求读取超时')), 10000)
          readers.add(cancel)
          req.on('data', onData)
          req.once('end', onEnd)
          req.once('error', onError)
          req.once('aborted', onAbort)
          if (req.aborted || closed) cancel()
        })
      }

      function send(res: ServerResponse, response: MockResponse) {
        if (res.destroyed || res.writableEnded) return
        res.statusCode = response.status
        res.setHeader('Content-Type', 'application/json; charset=utf-8')
        res.setHeader('Cache-Control', 'no-store')
        res.setHeader('X-Qiluo-Mock', 'simulated')
        res.end(JSON.stringify(response.body))
      }

      server.middlewares.use((req, res, next) => {
        const path = req.url ?? '/'
        const method = req.method ?? 'GET'
        const rawPath = path.split('?')[0]!
        const intercepted = rawPath === '/dev-api' || rawPath.startsWith('/dev-api/') || rawPath === '/__mock/scenario'
        if (!intercepted) { next(); return }
        // 未知路由优先返回404，即使携带无效请求体也不能透传或执行其他接口。
        if (!service.accepts(method, path)) {
          req.resume()
          send(res, service.handle({ method, path }))
          return
        }
        // 不调用 next，错误与未知接口同样不能落入真实代理。
        void readJson(req).then((body) => {
          if (req.aborted || res.destroyed) return
          send(res, service.handle({ method, path, authorization: req.headers.authorization, body }))
        }).catch((error: unknown) => send(res, failure(error)))
      })
    },
    closeBundle() {
      for (const dispose of disposers) dispose()
    },
  }
}
