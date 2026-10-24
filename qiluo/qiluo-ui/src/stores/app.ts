// 应用全局状态：主题切换（light / dark，localStorage 持久化）
import { STORAGE_KEYS } from '@/constants/common'

export const useAppStore = defineStore('app', () => {
  const THEME_KEY = STORAGE_KEYS.THEME

  const theme = ref<'light' | 'dark'>(
    localStorage.getItem(THEME_KEY) === 'dark' ? 'dark' : 'light',
  )

  const isDark = computed(() => theme.value === 'dark')

  function applyTheme() {
    document.documentElement.classList.toggle('dark', isDark.value)
  }

  function toggleTheme() {
    theme.value = isDark.value ? 'light' : 'dark'
    localStorage.setItem(THEME_KEY, theme.value)
    applyTheme()
  }

  // 初始化时同步一次（处理刷新后 class 丢失）
  applyTheme()

  return { theme, isDark, toggleTheme }
})
