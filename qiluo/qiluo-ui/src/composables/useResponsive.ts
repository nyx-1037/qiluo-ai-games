// 响应式断点 composable（模块级单例：窗口宽度仅监听一次，多消费方共享同一响应式值）
// - isMobile：窗口宽度 < 768；强制桌面模式（settings.forceDesktop）下恒为 false，
//   使布局/页面在同一开关下统一回到桌面版式
// - 消费方：App.vue（html.is-mobile 类挂载）、layout（侧栏抽屉化/头部精简）等
import { computed, ref } from 'vue'
import { useSettingsStore } from '@/stores/settings'

const MOBILE_BREAKPOINT = 768

const width = ref(typeof window !== 'undefined' ? window.innerWidth : MOBILE_BREAKPOINT)

if (typeof window !== 'undefined') {
  window.addEventListener(
    'resize',
    () => {
      width.value = window.innerWidth
    },
    { passive: true },
  )
}

export function useResponsive() {
  const settingsStore = useSettingsStore()
  const isMobile = computed(() => !settingsStore.forceDesktop && width.value < MOBILE_BREAKPOINT)
  return { width, isMobile }
}
