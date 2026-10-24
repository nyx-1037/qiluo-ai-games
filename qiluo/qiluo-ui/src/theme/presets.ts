// 多主题配色预设体系（结构对齐 GoogleDesignForQiLuo css.json 的 token 语义）
//
// 每套预设包含 light/dark 两组完整 token；骨架约定跨预设共享：
// 8px 圆角、零阴影、扁平表面（层次靠边框与色块）、DM Sans / JetBrains Mono。
// 预设只换颜色，不改形态。深浅两模式均为完整独立色板（非简单明暗翻转）。
//
// 消费方式：
// - naive-ui 覆盖 → theme/google.ts 的 createThemeOverrides(mode, size, { preset, custom })
// - CSS 变量     → applyThemeCssVars(tokens)（App.vue watchEffect 注入，深浅切换自动重算）
// - 图表配色     → getChartPalette(preset, isDark, custom)

export type ThemePresetKey = 'google' | 'minimal' | 'geek' | 'fresh' | 'custom'

/** 单模式完整颜色 token */
interface ThemeModeTokens {
  primary: string
  primaryHover: string
  primaryPressed: string
  primarySuppl: string
  error: string
  errorHover: string
  errorPressed: string
  errorSuppl: string
  success: string
  warning: string
  info: string
  bodyColor: string
  cardColor: string
  popoverColor: string
  modalColor: string
  tableColor: string
  inputColor: string
  actionColor: string
  hoverColor: string
  textBase: string
  text1: string
  text2: string
  text3: string
  border: string
  divider: string
  /** 输入框描边颜色值（不带 1px solid 前缀，边框宽度统一 1px） */
  inputBorder: string
  menuActive: string
  /** 菜单激活态前景色（menuActive 为深色块时取白，浅色块时取深） */
  menuActiveText: string
  sidebarBg: string
  sidebarBorder: string
  heroFrom: string
  heroTo: string
  accent: string
  accentForeground: string
  chart: [string, string, string, string, string]
}

interface ThemePreset {
  key: Exclude<ThemePresetKey, 'custom'>
  label: string
  description: string
  /** 设置面板预览圆点（页面底色 / 主色 / 强调色） */
  preview: [string, string, string]
  light: ThemeModeTokens
  dark: ThemeModeTokens
}

/** 自定义配色组：主色 + 语义三色（成功/警告/信息），由设置面板的颜色选择器写入 */
export interface CustomPalette {
  primary: string
  success: string
  warning: string
  info: string
}

// ---------------- 默认谷歌风（与 css.json 逐值一致） ----------------
const google: ThemePreset = {
  key: 'google',
  label: '默认谷歌风',
  description: 'GoogleDesign 规范原版',
  preview: ['#ffffff', '#4285f4', '#dbeafe'],
  light: {
    primary: '#4285f4',
    primaryHover: '#1a73e8',
    primaryPressed: '#1666d9',
    primarySuppl: '#1a73e8',
    error: '#ef4444',
    errorHover: '#dc2626',
    errorPressed: '#b91c1c',
    errorSuppl: '#dc2626',
    success: '#34a853',
    warning: '#fbbc05',
    info: '#1a73e8',
    bodyColor: '#ffffff',
    cardColor: '#ffffff',
    popoverColor: '#f9f9fa',
    modalColor: '#ffffff',
    tableColor: '#ffffff',
    inputColor: '#ffffff',
    actionColor: '#eff1f4',
    hoverColor: '#eff1f4',
    textBase: '#0e1115',
    text1: '#0e1115',
    text2: '#333942',
    text3: '#7f8d9f',
    border: '#ebebeb',
    divider: '#ebebeb',
    inputBorder: '#e2e3e4',
    menuActive: '#4285f4',
    menuActiveText: '#ffffff',
    sidebarBg: '#f0f6ff',
    sidebarBorder: '#e7eaef',
    heroFrom: '#dbeafe',
    heroTo: '#4285f4',
    accent: '#dbeafe',
    accentForeground: '#003e8f',
    chart: ['#4285f4', '#ea4335', '#fbbc05', '#0043ad', '#34a853'],
  },
  dark: {
    primary: '#fc2c50',
    primaryHover: '#ff5470',
    primaryPressed: '#d9234a',
    primarySuppl: '#ff5470',
    error: '#ef4444',
    errorHover: '#f87171',
    errorPressed: '#dc2626',
    errorSuppl: '#f87171',
    success: '#81c995',
    warning: '#fdd663',
    info: '#8ab4f8',
    bodyColor: '#161616',
    cardColor: '#1d1d1c',
    popoverColor: '#2e2e2e',
    modalColor: '#1d1d1c',
    tableColor: '#1d1d1c',
    inputColor: '#000000',
    actionColor: '#383838',
    hoverColor: '#383838',
    textBase: '#eff1f4',
    text1: '#eff1f4',
    text2: '#e5e5e5',
    text3: '#949494',
    border: '#404040',
    divider: '#404040',
    inputBorder: '#4a4a4a',
    menuActive: '#0065fd',
    menuActiveText: '#ffffff',
    sidebarBg: '#171717',
    sidebarBorder: '#404040',
    heroFrom: '#0d1b33',
    heroTo: '#10315e',
    accent: '#4a2026',
    accentForeground: '#fc2c50',
    chart: ['#2dccd3', '#f1204a', '#edbbe8', '#fbeb35', '#baf6f0'],
  },
}

// ---------------- 极简风格（zinc 单色系，主色近墨） ----------------
const minimal: ThemePreset = {
  key: 'minimal',
  label: '极简风格',
  description: '黑白灰单色，克制安静',
  preview: ['#fafafa', '#18181b', '#e4e4e7'],
  light: {
    primary: '#18181b',
    primaryHover: '#3f3f46',
    primaryPressed: '#27272a',
    primarySuppl: '#3f3f46',
    error: '#dc2626',
    errorHover: '#b91c1c',
    errorPressed: '#991b1b',
    errorSuppl: '#b91c1c',
    success: '#16a34a',
    warning: '#ca8a04',
    info: '#52525b',
    bodyColor: '#ffffff',
    cardColor: '#ffffff',
    popoverColor: '#fafafa',
    modalColor: '#ffffff',
    tableColor: '#ffffff',
    inputColor: '#ffffff',
    actionColor: '#f4f4f5',
    hoverColor: '#f4f4f5',
    textBase: '#09090b',
    text1: '#09090b',
    text2: '#3f3f46',
    text3: '#a1a1aa',
    border: '#e4e4e7',
    divider: '#e4e4e7',
    inputBorder: '#d4d4d8',
    menuActive: '#18181b',
    menuActiveText: '#ffffff',
    sidebarBg: '#fafafa',
    sidebarBorder: '#e4e4e7',
    heroFrom: '#71717a',
    heroTo: '#18181b',
    accent: '#f4f4f5',
    accentForeground: '#18181b',
    chart: ['#18181b', '#71717a', '#a1a1aa', '#d4d4d8', '#3f3f46'],
  },
  dark: {
    primary: '#fafafa',
    primaryHover: '#e4e4e7',
    primaryPressed: '#d4d4d8',
    primarySuppl: '#e4e4e7',
    error: '#f87171',
    errorHover: '#fca5a5',
    errorPressed: '#ef4444',
    errorSuppl: '#fca5a5',
    success: '#4ade80',
    warning: '#facc15',
    info: '#a1a1aa',
    bodyColor: '#0a0a0a',
    cardColor: '#111113',
    popoverColor: '#1c1c1f',
    modalColor: '#111113',
    tableColor: '#111113',
    inputColor: '#000000',
    actionColor: '#26262a',
    hoverColor: '#26262a',
    textBase: '#fafafa',
    text1: '#fafafa',
    text2: '#d4d4d8',
    text3: '#71717a',
    border: '#27272a',
    divider: '#27272a',
    inputBorder: '#3f3f46',
    menuActive: '#fafafa',
    menuActiveText: '#18181b',
    sidebarBg: '#0d0d0f',
    sidebarBorder: '#27272a',
    heroFrom: '#27272a',
    heroTo: '#09090b',
    accent: '#26262a',
    accentForeground: '#fafafa',
    chart: ['#fafafa', '#a1a1aa', '#71717a', '#52525b', '#e4e4e7'],
  },
}

// ---------------- 极客风格（GitHub Dark 色系 + 终端绿） ----------------
const geek: ThemePreset = {
  key: 'geek',
  label: '极客风格',
  description: 'GitHub 色系终端绿',
  preview: ['#0d1117', '#3fb950', '#58a6ff'],
  light: {
    primary: '#1a7f37',
    primaryHover: '#238636',
    primaryPressed: '#116329',
    primarySuppl: '#238636',
    error: '#cf222e',
    errorHover: '#a40e26',
    errorPressed: '#82071e',
    errorSuppl: '#a40e26',
    success: '#1a7f37',
    warning: '#9a6700',
    info: '#0969da',
    bodyColor: '#ffffff',
    cardColor: '#ffffff',
    popoverColor: '#f6f8fa',
    modalColor: '#ffffff',
    tableColor: '#ffffff',
    inputColor: '#ffffff',
    actionColor: '#f6f8fa',
    hoverColor: '#f6f8fa',
    textBase: '#1f2328',
    text1: '#1f2328',
    text2: '#424a53',
    text3: '#656d76',
    border: '#d0d7de',
    divider: '#d8dee4',
    inputBorder: '#d0d7de',
    menuActive: '#1a7f37',
    menuActiveText: '#ffffff',
    sidebarBg: '#f6f8fa',
    sidebarBorder: '#d0d7de',
    heroFrom: '#dafbe1',
    heroTo: '#1a7f37',
    accent: '#dafbe1',
    accentForeground: '#116329',
    chart: ['#1a7f37', '#0969da', '#9a6700', '#8250df', '#cf222e'],
  },
  dark: {
    primary: '#3fb950',
    primaryHover: '#4ac26b',
    primaryPressed: '#2ea043',
    primarySuppl: '#4ac26b',
    error: '#f85149',
    errorHover: '#ff7b72',
    errorPressed: '#da3633',
    errorSuppl: '#ff7b72',
    success: '#3fb950',
    warning: '#d29922',
    info: '#58a6ff',
    bodyColor: '#0d1117',
    cardColor: '#161b22',
    popoverColor: '#21262d',
    modalColor: '#161b22',
    tableColor: '#161b22',
    inputColor: '#0d1117',
    actionColor: '#21262d',
    hoverColor: '#21262d',
    textBase: '#c9d1d9',
    text1: '#c9d1d9',
    text2: '#b6c2cf',
    text3: '#8b949e',
    border: '#30363d',
    divider: '#30363d',
    inputBorder: '#30363d',
    menuActive: '#238636',
    menuActiveText: '#ffffff',
    sidebarBg: '#0d1117',
    sidebarBorder: '#30363d',
    heroFrom: '#0a1f10',
    heroTo: '#123d1f',
    accent: '#143d28',
    accentForeground: '#56d364',
    chart: ['#3fb950', '#58a6ff', '#d29922', '#bc8cff', '#f85149'],
  },
}

// ---------------- 小清新风格（薄荷青柠，柔和低饱和表面） ----------------
const fresh: ThemePreset = {
  key: 'fresh',
  label: '小清新风格',
  description: '薄荷青柠柔和色调',
  preview: ['#eef8f3', '#14b8a6', '#38bdf8'],
  light: {
    primary: '#14b8a6',
    primaryHover: '#0d9488',
    primaryPressed: '#0f766e',
    primarySuppl: '#0d9488',
    error: '#f43f5e',
    errorHover: '#e11d48',
    errorPressed: '#be123c',
    errorSuppl: '#e11d48',
    success: '#22c55e',
    warning: '#f59e0b',
    info: '#0ea5e9',
    bodyColor: '#fbfdfc',
    cardColor: '#ffffff',
    popoverColor: '#f4faf7',
    modalColor: '#ffffff',
    tableColor: '#ffffff',
    inputColor: '#ffffff',
    actionColor: '#edf6f1',
    hoverColor: '#edf6f1',
    textBase: '#13241d',
    text1: '#13241d',
    text2: '#3d5247',
    text3: '#8aa39a',
    border: '#dcebe2',
    divider: '#dcebe2',
    inputBorder: '#cfe3d8',
    menuActive: '#14b8a6',
    menuActiveText: '#ffffff',
    sidebarBg: '#eef8f3',
    sidebarBorder: '#dcebe2',
    heroFrom: '#ccf3e5',
    heroTo: '#14b8a6',
    accent: '#d5f4ec',
    accentForeground: '#0f766e',
    chart: ['#14b8a6', '#38bdf8', '#fb923c', '#a78bfa', '#fbbf24'],
  },
  dark: {
    primary: '#2dd4bf',
    primaryHover: '#5eead4',
    primaryPressed: '#14b8a6',
    primarySuppl: '#5eead4',
    error: '#fb7185',
    errorHover: '#fda4af',
    errorPressed: '#e11d48',
    errorSuppl: '#fda4af',
    success: '#4ade80',
    warning: '#fbbf24',
    info: '#38bdf8',
    bodyColor: '#0f1a17',
    cardColor: '#15231f',
    popoverColor: '#1d2f29',
    modalColor: '#15231f',
    tableColor: '#15231f',
    inputColor: '#0c1512',
    actionColor: '#22352e',
    hoverColor: '#22352e',
    textBase: '#e6f2ec',
    text1: '#e6f2ec',
    text2: '#cfe3d9',
    text3: '#8fa89d',
    border: '#2c4038',
    divider: '#2c4038',
    inputBorder: '#3a5348',
    menuActive: '#0d9488',
    menuActiveText: '#ffffff',
    sidebarBg: '#101d19',
    sidebarBorder: '#2c4038',
    heroFrom: '#0e2a24',
    heroTo: '#115e52',
    accent: '#1d3f38',
    accentForeground: '#5eead4',
    chart: ['#2dd4bf', '#38bdf8', '#fbbf24', '#c4b5fd', '#fda4af'],
  },
}

export const themePresets: ThemePreset[] = [google, minimal, geek, fresh]

// ---------------- 颜色工具 ----------------

function hexToRgb(hex: string): [number, number, number] {
  let value = hex.replace('#', '')
  if (value.length === 3) {
    value = value
      .split('')
      .map((c) => c + c)
      .join('')
  }
  const num = Number.parseInt(value, 16)
  return [(num >> 16) & 255, (num >> 8) & 255, num & 255]
}

function rgbToHex(r: number, g: number, b: number): string {
  const clamp = (v: number) => Math.max(0, Math.min(255, Math.round(v)))
  return `#${[r, g, b].map((v) => clamp(v).toString(16).padStart(2, '0')).join('')}`
}

/** 明暗调整：amount > 0 向白混合（变亮），< 0 向黑混合（变暗），范围 -1 ~ 1 */
export function shade(hex: string, amount: number): string {
  const [r, g, b] = hexToRgb(hex)
  const target = amount >= 0 ? 255 : 0
  const ratio = Math.abs(amount)
  return rgbToHex(r + (target - r) * ratio, g + (target - g) * ratio, b + (target - b) * ratio)
}

/** 相对亮度（0 暗 ~ 1 亮），用于决定色块上的前景文字取深还是浅 */
function hexLuminance(hex: string): number {
  const [r = 0, g = 0, b = 0] = hexToRgb(hex)
  return 0.2126 * (r / 255) + 0.7152 * (g / 255) + 0.0722 * (b / 255)
}

// ---------------- 自定义配色组派生 ----------------

/** 以预设为基础，把主色族（primary/menuActive/hero/accent）与语义三色（success/warning/info）替换为自定义配色组的派生 token */
function buildCustomModeTokens(base: ThemeModeTokens, palette: CustomPalette, isDark: boolean): ThemeModeTokens {
  const hover = isDark ? shade(palette.primary, 0.18) : shade(palette.primary, -0.1)
  const pressed = isDark ? shade(palette.primary, -0.05) : shade(palette.primary, -0.2)
  return {
    ...base,
    primary: palette.primary,
    primaryHover: hover,
    primaryPressed: pressed,
    primarySuppl: hover,
    menuActive: palette.primary,
    menuActiveText: hexLuminance(palette.primary) > 0.6 ? '#18181b' : '#ffffff',
    heroTo: palette.primary,
    heroFrom: isDark ? shade(palette.primary, -0.72) : shade(palette.primary, 0.72),
    accent: isDark ? shade(palette.primary, -0.68) : shade(palette.primary, 0.84),
    accentForeground: isDark ? shade(palette.primary, 0.38) : shade(palette.primary, -0.32),
    success: palette.success,
    warning: palette.warning,
    info: palette.info,
    // 图表五色收敛为配色组语义：主色/成功/警告/信息 + 基底第5色补位
    chart: [palette.primary, palette.success, palette.warning, palette.info, base.chart[4]!] as ThemeModeTokens['chart'],
  }
}

// ---------------- 统一出口 ----------------

/** 取指定预设与模式下的完整 token；custom 以谷歌风为基底派生自定义配色组 */
export function getThemeTokens(preset: ThemePresetKey, isDark: boolean, custom?: CustomPalette): ThemeModeTokens {
  // 未知预设键回落谷歌风（noUncheckedIndexedAccess 下用非空断言：首元素为模块常量必然存在）
  const target = themePresets.find((p) => p.key === preset) ?? themePresets[0]!
  if (preset === 'custom' && custom) {
    return buildCustomModeTokens(isDark ? target.dark : target.light, custom, isDark)
  }
  return isDark ? target.dark : target.light
}

/** 图表五色（含自定义配色组派生） */
export function getChartPalette(preset: ThemePresetKey, isDark: boolean, custom?: CustomPalette): string[] {
  return [...getThemeTokens(preset, isDark, custom).chart]
}

/**
 * 将 token 写入 <html> 的 --ql-* 颜色 CSS 变量（global.scss 中的静态定义为回落兜底）。
 * 仅注入颜色类变量；radius/spacing/字号等结构 token 跨预设共享，保持 global.scss 权威。
 */
export function applyThemeCssVars(tokens: ThemeModeTokens): void {
  const root = document.documentElement
  const vars: Record<string, string> = {
    '--ql-primary': tokens.primary,
    '--ql-primary-hover': tokens.primaryHover,
    '--ql-accent': tokens.accent,
    '--ql-accent-foreground': tokens.accentForeground,
    '--ql-bg': tokens.cardColor,
    '--ql-bg-body': tokens.bodyColor,
    '--ql-bg-muted': tokens.actionColor,
    '--ql-border': tokens.border,
    '--ql-text': tokens.text1,
    '--ql-text-secondary': tokens.text2,
    '--ql-text-muted': tokens.text3,
    '--ql-danger': tokens.error,
    '--ql-success': tokens.success,
    '--ql-warning': tokens.warning,
    '--ql-sidebar-bg': tokens.sidebarBg,
    '--ql-sidebar-border': tokens.sidebarBorder,
    '--ql-hero-from': tokens.heroFrom,
    '--ql-hero-to': tokens.heroTo,
    '--ql-ring': tokens.primary,
    '--ql-input': tokens.inputBorder,
    '--ql-popover': tokens.popoverColor,
  }
  for (const [key, value] of Object.entries(vars)) {
    root.style.setProperty(key, value)
  }
}
