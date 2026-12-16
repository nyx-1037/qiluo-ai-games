import { createApp } from 'vue'
import { createPinia } from 'pinia'

import App from './App.vue'
import router from './router'
import { hasPermi, hasRole } from './directives/permission'

import './styles/global.scss'
import './styles/board-material.scss'

const app = createApp(App)

app.use(createPinia())
app.use(router)

// 权限指令
app.directive('hasPermi', hasPermi)
app.directive('hasRole', hasRole)

app.mount('#app')

// 首屏资源加载层：自出现起至少展示 1 秒，再淡出移除（index.html 渲染 + __QL_START 记录起点）
const appLoader = document.getElementById('app-loader')
if (appLoader) {
  const start = (window as { __QL_START?: number }).__QL_START ?? Date.now()
  const remain = Math.max(0, 1000 - (Date.now() - start))
  window.setTimeout(() => {
    appLoader.classList.add('done')
    window.setTimeout(() => appLoader.remove(), 300)
  }, remain)
}
