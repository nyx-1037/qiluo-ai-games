# qiluo-ui

七洛管理系统轻量框架的前端应用（Vue 3.5 + TypeScript + Naive UI + Pinia + Vue Router）。

## 开发

```sh
npm i
npm run dev        # 开发服务器 http://localhost:5173，/dev-api 代理到后端 http://localhost:8080
npm run dev:mock   # 本地模拟模式（无需后端 / 数据库 / 模型）http://127.0.0.1:5173
```

## 构建与检查

```sh
npm run type-check # vue-tsc 类型检查
npm run build      # 先类型检查再 vite 构建，产物在 dist/
npm run preview    # 本地预览构建产物
```

## 结构约定

- `src/api/` 接口封装（login / system / monitor / dashboard / game / gameModel / adventure / lobby / friend），统一走 `src/utils/request` 的 Axios 实例
- 前端不做静态业务路由：`router.beforeEach` 拉取 `/getRouters` 动态注入，按钮级权限用 `v-hasPermi` 指令
- 组件由 `unplugin-vue-components` 按需自动引入（Naive UI），无需手动 import
- 主题 token 定义在 `src/theme/presets.ts`，页面颜色一律消费 `--ql-*` CSS 变量，不得内联字面量
- 验证码为自绘组件 `src/utils/captcha/CaptchaPanel.vue`，按 `captcha.type` 分发拖拽三变体与文字点选（按 tianai-captcha 1.5.2 契约实现）
