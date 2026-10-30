// 游戏隔离单测，不装载应用代理，不启动后端或访问模型。
import { fileURLToPath } from 'node:url'
import path from 'node:path'
import vue from '@vitejs/plugin-vue'

const root = fileURLToPath(new URL('../../../../', import.meta.url))
export default {
  root,
  plugins: [vue()],
  resolve: { alias: { '@': path.join(root, 'src') } },
  test: {
    include: ['src/views/game/__tests__/*.spec.ts', 'tests/mock*.spec.ts'],
    environment: 'node',
    css: true,
    restoreMocks: true,
  },
}
