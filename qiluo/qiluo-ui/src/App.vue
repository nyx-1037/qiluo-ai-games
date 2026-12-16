<script setup lang="ts">
import { darkTheme, dateZhCN, zhCN } from 'naive-ui'

import NaiveApiMount from '@/components/NaiveApiMount.vue'
import RateLimitCaptchaModal from '@/components/RateLimitCaptchaModal.vue'
import { useAppStore } from '@/stores/app'
import { useSettingsStore } from '@/stores/settings'
import { useSiteStore } from '@/stores/site'
import { useResponsive } from '@/composables/useResponsive'
import { createThemeOverrides } from '@/theme/google'
import { applyThemeCssVars, getThemeTokens, type CustomPalette } from '@/theme/presets'

const appStore = useAppStore()
const settingsStore = useSettingsStore()
const siteStore = useSiteStore()

// 自定义配色组（preset='custom' 时派生主色族 + 语义三色）
const customPalette = computed<CustomPalette>(() => ({
  primary: settingsStore.customPrimary,
  success: settingsStore.customSuccess,
  warning: settingsStore.customWarning,
  info: settingsStore.customInfo,
}))

// 主题覆盖由工厂按 mode × uiSize × 配色预设实时生成（每次返回全新对象）
const themeOverrides = computed(() =>
  createThemeOverrides(appStore.isDark ? 'dark' : 'light', settingsStore.uiSize, {
    preset: settingsStore.themePreset,
    custom: customPalette.value,
  }),
)

// 同步字号档位到 <html data-size>（global.scss 三档 body 字号规则消费）
watchEffect(() => {
  document.documentElement.dataset.size = settingsStore.uiSize
})

// 配色预设 → <html> 的 --ql-* 颜色变量：所有消费 var(--ql-*) 的组件/页面零改动获得动态配色；
// 深浅切换与预设/自定义配色组变更都会触发重算（global.scss 静态值仅作首帧回落兜底）
watchEffect(() => {
  const tokens = getThemeTokens(settingsStore.themePreset, appStore.isDark, customPalette.value)
  applyThemeCssVars(tokens)
})

// 响应式：挂 html.is-mobile 供全局移动端样式消费（布局/表格/弹窗按此切换版式）
const { isMobile } = useResponsive()
watchEffect(() => {
  document.documentElement.classList.toggle('is-mobile', isMobile.value)
})

// 强制桌面模式：html.force-desktop（body min-width）+ viewport 放宽到 1200，
// 真机上浏览器按 1200px 布局窗口渲染，等效桌面版式（is-mobile 类同时被 useResponsive 抑制）
watchEffect(() => {
  const forced = settingsStore.forceDesktop
  const meta = document.querySelector('meta[name="viewport"]')
  meta?.setAttribute('content', forced ? 'width=1200' : 'width=device-width, initial-scale=1.0')
  document.documentElement.classList.toggle('force-desktop', forced)
})

// 站点公开配置（站点名/标题/注册入口）进程内拉取一次；失败回落内置默认
siteStore.load()

// 减少动画为全局开关：布局、弹窗、对局页共用同一份持久化状态
watchEffect(() => {
  document.documentElement.classList.toggle('ql-reduced-motion', settingsStore.reducedMotion)
})

// 虚拟形象缩放：与各席位容器自适应基准尺寸相乘，设置改动即时生效
watchEffect(() => {
  document.documentElement.style.setProperty('--ql-avatar-scale', String(settingsStore.avatarScale))
})

// 棋盘等距几何背景透明度：全局 CSS 变量，背景层统一消费
watchEffect(() => {
  document.documentElement.style.setProperty('--bt-backdrop-opacity', String(settingsStore.backdropOpacity / 100))
})
</script>

<template>
  <n-config-provider
    :theme="appStore.isDark ? darkTheme : null"
    :theme-overrides="themeOverrides"
    :locale="zhCN"
    :date-locale="dateZhCN"
  >
    <n-message-provider>
      <n-dialog-provider>
        <n-notification-provider>
          <!-- 在 provider 后代内挂载全局 $message/$dialog（根组件 setup 中 inject 会因 provider 未就绪而抛错白屏） -->
          <NaiveApiMount />
          <RateLimitCaptchaModal />
          <router-view />
        </n-notification-provider>
      </n-dialog-provider>
    </n-message-provider>
  </n-config-provider>
</template>
