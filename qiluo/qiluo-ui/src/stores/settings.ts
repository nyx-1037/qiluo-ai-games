// 界面偏好设置：localStorage 持久化（'ql-settings'），沿用 stores/app.ts 的手写模式（无 persist 插件）
// 消费方：App.vue（uiSize → 主题工厂 / data-size）、layout（tagsView / sidebarLogo / footerVisible）等
import { STORAGE_KEYS } from '@/constants/common'
import type { ThemeSize } from '@/theme/google'

export type UiSize = ThemeSize

/** 配色预设键（custom 为用户自定义主色，派生 token 见 theme/presets.ts） */
export type ThemePresetKey = 'google' | 'minimal' | 'geek' | 'fresh' | 'custom'
const THEME_PRESET_KEYS: ThemePresetKey[] = ['google', 'minimal', 'geek', 'fresh', 'custom']

interface SettingsState {
  tagsView: boolean
  sidebarLogo: boolean
  sidebarInverse: boolean
  sidebarCollapsed: boolean
  footerVisible: boolean
  footerContent: string
  dynamicTitle: boolean
  uiSize: UiSize
  themePreset: ThemePresetKey
  customPrimary: string
  customSuccess: string
  customWarning: string
  customInfo: string
  /** 移动端强制桌面布局（宽窗口版式 + viewport 放宽） */
  forceDesktop: boolean
}

const SETTINGS_KEY = STORAGE_KEYS.SETTINGS

const defaults: SettingsState = {
  tagsView: true,
  sidebarLogo: true,
  sidebarInverse: false,
  sidebarCollapsed: false,
  footerVisible: false,
  footerContent: '',
  dynamicTitle: false,
  uiSize: 'medium',
  themePreset: 'google',
  customPrimary: '#4285f4',
  // 默认取谷歌风预设的语义三色，保证未自定义时与预设视觉一致
  customSuccess: '#34a853',
  customWarning: '#fbbc05',
  customInfo: '#1a73e8',
  forceDesktop: false,
}

// 初始化：读 localStorage JSON 与默认值浅合并（逐键类型校验，脏数据 / 解析失败回落默认值）
function loadInitial(): SettingsState {
  const merged: SettingsState = { ...defaults }
  try {
    const raw = localStorage.getItem(SETTINGS_KEY)
    if (!raw) return merged
    const saved = JSON.parse(raw) as Record<string, unknown>
    if (typeof saved.tagsView === 'boolean') merged.tagsView = saved.tagsView
    if (typeof saved.sidebarLogo === 'boolean') merged.sidebarLogo = saved.sidebarLogo
    if (typeof saved.sidebarInverse === 'boolean') merged.sidebarInverse = saved.sidebarInverse
    if (typeof saved.sidebarCollapsed === 'boolean') merged.sidebarCollapsed = saved.sidebarCollapsed
    if (typeof saved.forceDesktop === 'boolean') merged.forceDesktop = saved.forceDesktop
    if (typeof saved.footerVisible === 'boolean') merged.footerVisible = saved.footerVisible
    if (typeof saved.footerContent === 'string') merged.footerContent = saved.footerContent
    if (typeof saved.dynamicTitle === 'boolean') merged.dynamicTitle = saved.dynamicTitle
    if (typeof saved.uiSize === 'string' && ['small', 'medium', 'large'].includes(saved.uiSize)) {
      merged.uiSize = saved.uiSize as UiSize
    }
    if (typeof saved.themePreset === 'string' && THEME_PRESET_KEYS.includes(saved.themePreset as ThemePresetKey)) {
      merged.themePreset = saved.themePreset as ThemePresetKey
    }
    if (typeof saved.customPrimary === 'string' && /^#[0-9a-fA-F]{6}$/.test(saved.customPrimary)) {
      merged.customPrimary = saved.customPrimary
    }
    for (const key of ['customSuccess', 'customWarning', 'customInfo'] as const) {
      const value = saved[key]
      if (typeof value === 'string' && /^#[0-9a-fA-F]{6}$/.test(value)) {
        merged[key] = value
      }
    }
  } catch {
    // JSON 解析失败：整体回落默认值
  }
  return merged
}

export const useSettingsStore = defineStore('settings', () => {
  const state = reactive<SettingsState>(loadInitial())

  function persist() {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify({ ...state }))
  }

  /** 修改单项设置并同步写回 localStorage */
  function changeSetting<K extends keyof SettingsState>(key: K, value: SettingsState[K]) {
    state[key] = value
    persist()
  }

  /** 恢复全部默认值并写回 */
  function resetDefaults() {
    Object.assign(state, defaults)
    persist()
  }

  return { ...toRefs(state), changeSetting, resetDefaults }
})
