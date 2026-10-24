import { fileURLToPath, URL } from 'node:url'

import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import AutoImport from 'unplugin-auto-import/vite'
import Components from 'unplugin-vue-components/vite'
import { NaiveUiResolver } from 'unplugin-vue-components/resolvers'

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    vue(),
    // vue / vue-router / pinia API 自动导入
    AutoImport({
      imports: ['vue', 'vue-router', 'pinia'],
      resolvers: [NaiveUiResolver()],
      dts: 'src/types/auto-imports.d.ts',
    }),
    // naive-ui 组件按需自动注册
    Components({
      resolvers: [NaiveUiResolver()],
      dts: 'src/types/components.d.ts',
    }),
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    // 对齐后端 VUE_APP_BASE_API 协议：前端统一加 /dev-api 前缀，转发时去掉前缀
    proxy: {
      '/dev-api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/dev-api/, ''),
      },
    },
  },
  build: {
    rollupOptions: {
      output: {
        // 第三方大库单独分包，利于长效缓存
        manualChunks(id: string) {
          if (/[\\/]node_modules[\\/](echarts|zrender)[\\/]/.test(id)) {
            return 'vendor-echarts'
          }
          if (
            /[\\/]node_modules[\\/](naive-ui|seemly|vueuc|vooks|vdirs|treemate|css-render|@css-render|date-fns|@emotion)[\\/]/
              .test(id)
          ) {
            return 'vendor-naive'
          }
          return undefined
        },
      },
    },
  },
})
