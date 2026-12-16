// 界面偏好设置：localStorage 持久化（'ql-settings'），沿用 stores/app.ts 的手写模式（无 persist 插件）
// 消费方：App.vue（uiSize → 主题工厂 / data-size）、layout（tagsView / sidebarLogo / footerVisible）等
import { STORAGE_KEYS } from '@/constants/common'
import type { ThemeSize } from '@/theme/google'
import { DEFAULT_BOARD_THEME, isBoardThemeKey, type BoardThemeKey } from '@/components/game/boardThemes'

export type UiSize = ThemeSize

export const AVATAR_SCALE_MIN = 0.8
export const AVATAR_SCALE_MAX = 3

export function clampAvatarScale(value: number): number {
  if (!Number.isFinite(value)) return 1
  return Math.min(AVATAR_SCALE_MAX, Math.max(AVATAR_SCALE_MIN, Math.round(value * 100) / 100))
}

export const BACKDROP_OPACITY_MIN = 0
export const BACKDROP_OPACITY_MAX = 100
export const DEFAULT_BACKDROP_OPACITY = 55

export function clampBackdropOpacity(value: number): number {
  if (!Number.isFinite(value)) return DEFAULT_BACKDROP_OPACITY
  return Math.min(BACKDROP_OPACITY_MAX, Math.max(BACKDROP_OPACITY_MIN, Math.round(value)))
}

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
  /** 关闭打字机、呼吸灯与过渡动效；首次默认跟随系统 */
  reducedMotion: boolean
  /** 模型输出旁显示请求/响应调试入口 */
  debugMode: boolean
  /** 棋盘席位显示 Q 版虚拟形象；关闭后保留席位文字与牌桌信息 */
  virtualAvatars: boolean
  /** 虚拟形象整体缩放（0.8–3.0），与席位容器自适应尺寸相乘 */
  avatarScale: number
  /** 棋盘等距几何背景透明度（0–100，默认 55） */
  backdropOpacity: number
  /** 棋盘材质主题（全局统一：wood / stone / night） */
  boardTheme: BoardThemeKey
}

function systemReducedMotion(): boolean {
  try {
    return typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches === true
  } catch {
    return false
  }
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
  reducedMotion: false,
  debugMode: false,
  virtualAvatars: true,
  avatarScale: 1,
  backdropOpacity: DEFAULT_BACKDROP_OPACITY,
  boardTheme: DEFAULT_BOARD_THEME,
}

// 初始化：读 localStorage JSON 与默认值浅合并（逐键类型校验，脏数据 / 解析失败回落默认值）
function loadInitial(): SettingsState {
  const merged: SettingsState = { ...defaults, reducedMotion: systemReducedMotion() }
  try {
    const raw = localStorage.getItem(SETTINGS_KEY)
    if (!raw) return merged
    const saved = JSON.parse(raw) as Record<string, unknown>
    if (typeof saved.reducedMotion === 'boolean') merged.reducedMotion = saved.reducedMotion
    if (typeof saved.debugMode === 'boolean') merged.debugMode = saved.debugMode
    if (typeof saved.virtualAvatars === 'boolean') merged.virtualAvatars = saved.virtualAvatars
    if (typeof saved.avatarScale === 'number' && Number.isFinite(saved.avatarScale)) {
      merged.avatarScale = clampAvatarScale(saved.avatarScale)
    }
    if (typeof saved.backdropOpacity === 'number' && Number.isFinite(saved.backdropOpacity)) {
      merged.backdropOpacity = clampBackdropOpacity(saved.backdropOpacity)
    }
    if (isBoardThemeKey(saved.boardTheme)) merged.boardTheme = saved.boardTheme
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
    state[key] = (key === 'avatarScale'
      ? clampAvatarScale(Number(value))
      : key === 'backdropOpacity'
        ? clampBackdropOpacity(Number(value))
        : value) as SettingsState[K]
    persist()
  }

  /** 恢复全部默认值并写回；减少动画重新跟随系统偏好 */
  function resetDefaults() {
    Object.assign(state, defaults, { reducedMotion: systemReducedMotion() })
    persist()
  }

  return { ...toRefs(state), changeSetting, resetDefaults }
})
