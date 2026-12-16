// 游戏隔离单测，不装载应用代理，不启动后端或访问模型。
import { fileURLToPath } from 'node:url'
import path from 'node:path'
import vue from '@vitejs/plugin-vue'
import AutoImport from 'unplugin-auto-import/vite'

const root = fileURLToPath(new URL('../../../../', import.meta.url))
export default {
  root,
  plugins: [
    vue(),
    // 与应用一致：store/页面依赖 vue、vue-router、pinia 的自动导入。
    AutoImport({ imports: ['vue', 'vue-router', 'pinia'], dts: false }),
  ],
  resolve: { alias: { '@': path.join(root, 'src') } },
  test: {
    include: ['src/views/game/__tests__/*.spec.ts', 'tests/mock*.spec.ts'],
    environment: 'node',
    css: true,
    restoreMocks: true,
  },
}
