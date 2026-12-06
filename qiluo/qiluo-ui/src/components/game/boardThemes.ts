// 棋盘主题：只覆盖 --ql-game-* 语义变量，颜色全部由 --ql-* 派生，供外层容器 :style 绑定。
export interface BoardTheme {
  value: string
  label: string
  description: string
}

export const boardThemes: BoardTheme[] = [
  { value: 'classic', label: '经典原木', description: '暖色盘面配细线网格，沿用当前主题的默认观感。' },
  { value: 'stone', label: '青石冷玉', description: '青灰盘面与哑光格线，长时间对局不刺眼。' },
  { value: 'night', label: '夜空星局', description: '主色浸染的深色盘面，夜间沉浸感更强。' },
]

const BOARD_THEME_STYLES: Record<string, Record<string, string>> = {
  classic: {
    '--ql-game-board': 'color-mix(in srgb, var(--ql-warning) 14%, var(--ql-bg))',
    '--ql-game-line': 'color-mix(in srgb, var(--ql-text-secondary) 40%, var(--ql-bg))',
    '--ql-game-soft': 'color-mix(in srgb, var(--ql-warning) 9%, var(--ql-bg))',
    '--ql-game-warm': 'color-mix(in srgb, var(--ql-warning) 22%, var(--ql-bg))',
  },
  stone: {
    '--ql-game-board': 'color-mix(in srgb, var(--ql-text-secondary) 12%, var(--ql-bg))',
    '--ql-game-line': 'color-mix(in srgb, var(--ql-text-secondary) 52%, var(--ql-bg))',
    '--ql-game-soft': 'color-mix(in srgb, var(--ql-success) 9%, var(--ql-bg))',
    '--ql-game-warm': 'color-mix(in srgb, var(--ql-text-secondary) 20%, var(--ql-bg))',
  },
  night: {
    '--ql-game-board': 'color-mix(in srgb, var(--ql-primary) 16%, var(--ql-bg))',
    '--ql-game-line': 'color-mix(in srgb, var(--ql-primary) 46%, var(--ql-bg))',
    '--ql-game-soft': 'color-mix(in srgb, var(--ql-primary) 12%, var(--ql-bg))',
    '--ql-game-warm': 'color-mix(in srgb, var(--ql-primary) 24%, var(--ql-bg))',
  },
}

/** 返回一组 --ql-game-* 变量覆盖；未知取值返回空对象，保持页面默认主题。 */
export function boardThemeStyle(value: string): Record<string, string> {
  const style = BOARD_THEME_STYLES[value]
  return style ? { ...style } : {}
}
