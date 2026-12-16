// 棋盘材质主题：全局统一的三套材质语言，由 .ql-board-skin[data-board-theme] 消费。
// swatch 仅用于选择器 mini 色板预览；实际颜色由 board-material.scss 从 --ql-* 语义 token 派生。
export const BOARD_THEME_KEYS = ['wood', 'stone', 'night'] as const
export type BoardThemeKey = (typeof BOARD_THEME_KEYS)[number]

export interface BoardThemeDef {
  key: BoardThemeKey
  label: string
  description: string
  /** 选择器 mini 色板：[盘面, 格线, 强调色] */
  swatch: [string, string, string]
}

export const BOARD_THEMES: BoardThemeDef[] = [
  { key: 'wood', label: '木纹经典', description: '暖木色盘面与几何镶边，温润耐看。', swatch: ['#c89b5a', '#8a6a35', '#b08a3e'] },
  { key: 'stone', label: '青石冷玉', description: '青灰石面与几何银线，冷静克制。', swatch: ['#7d8a8f', '#5a666b', '#9aa7ad'] },
  { key: 'night', label: '夜空星局', description: '深蓝星夜与几何光环，专注沉浸。', swatch: ['#1d2b4a', '#3b4d78', '#8fa8d8'] },
]

export const DEFAULT_BOARD_THEME: BoardThemeKey = 'wood'

export function isBoardThemeKey(value: unknown): value is BoardThemeKey {
  return typeof value === 'string' && (BOARD_THEME_KEYS as readonly string[]).includes(value)
}

export function boardThemeLabel(key: BoardThemeKey): string {
  return BOARD_THEMES.find((theme) => theme.key === key)?.label ?? key
}
