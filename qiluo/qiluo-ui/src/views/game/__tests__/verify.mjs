// 独立验证游戏与 Mock 的真实类型，不依赖注释位置截取源码，不启动任何服务。
import { createRequire } from 'node:module'
import { fileURLToPath } from 'node:url'
import path from 'node:path'

const root = fileURLToPath(new URL('../../../../', import.meta.url))
const dependencies = path.join(root, 'node_modules')
const require = createRequire(path.join(dependencies, '__verify__.cjs'))
const ts = require('typescript')
const core = require('@vue/language-core')
const { proxyCreateProgram } = require('@volar/typescript/lib/node/proxyCreateProgram')
const normalize = (value) => value.replaceAll('\\', '/')
const src = normalize(path.join(root, 'src'))
const options = {
  noEmit: true, strict: true, skipLibCheck: true, noUncheckedIndexedAccess: true,
  allowNonTsExtensions: true, target: ts.ScriptTarget.ES2023,
  module: ts.ModuleKind.ESNext, moduleResolution: ts.ModuleResolutionKind.Bundler,
  jsx: ts.JsxEmit.Preserve, resolveJsonModule: true, esModuleInterop: true,
  allowImportingTsExtensions: true,
  paths: { '@/*': [`${src}/*`] },
}
const parsed = core.createParsedCommandLineByJson(ts, ts.sys, normalize(root), {}, undefined, true)
const createProgram = proxyCreateProgram(ts, ts.createProgram, () => [core.createVueLanguagePlugin(ts, options, parsed.vueOptions, (id) => id)])
const roots = [
  ...ts.sys.readDirectory(`${src}/components/game`, ['.ts', '.vue']),
  ...ts.sys.readDirectory(`${src}/views/game`, ['.ts', '.vue']),
  ...ts.sys.readDirectory(`${src}/views/system/gameModel`, ['.ts', '.vue']),
  ...ts.sys.readDirectory(`${src}/views/monitor/gameAi`, ['.ts', '.vue']),
  ...ts.sys.readDirectory(`${src}/mocks`, ['.ts']),
  ...ts.sys.readDirectory(`${src}/types`, ['.d.ts']),
  ...ts.sys.readDirectory(normalize(path.join(root, 'tests')), ['.ts'], [], ['mock*.spec.ts']),
  `${src}/types/game.ts`, `${src}/api/game.ts`, `${src}/api/gameModel.ts`, `${src}/composables/useGameMatch.ts`,
  normalize(path.join(root, 'env.d.ts')),
]
const program = createProgram({ rootNames: roots, options, host: ts.createCompilerHost(options) })
const diagnostics = ts.getPreEmitDiagnostics(program)
if (diagnostics.length) {
  console.error(ts.formatDiagnosticsWithColorAndContext(diagnostics, { getCurrentDirectory: () => root, getCanonicalFileName: (name) => name, getNewLine: () => '\n' }))
  process.exitCode = 1
} else console.log(`游戏 Vue / TypeScript 与 Mock 测试类型：${roots.length} 个入口通过。此结果不代表浏览器或视觉验收。`)
