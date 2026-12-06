// Q 版头像主题表：variant 与 AgentAvatar 现有取值保持一致，配色全部由 --ql-* 语义色派生，不含颜色字面量。
export type ChibiVariant = 'orbit' | 'spark' | 'calm'
export type ChibiMood = 'idle' | 'think' | 'win' | 'lose'
export type ChibiHair = 'bob' | 'tuft' | 'long'
export type ChibiCrest = 'antenna' | 'bolt' | 'halo'
export type ChibiEye = 'round' | 'spark' | 'calm'

export interface ChibiPalette {
  /** 主色：头发与上衣 */
  main: string
  /** 浅色：发丝高光与装饰 */
  light: string
  /** 深色：描边与头饰 */
  deep: string
  /** 点缀：领口、星光与腮红 */
  accent: string
  /** 底板：头像卡片背景 */
  glow: string
}

export interface ChibiShape {
  hair: ChibiHair
  crest: ChibiCrest
  eye: ChibiEye
  /** 头部静态倾角（度） */
  headTilt: number
  /** 嘴角弧度系数，1 为标准微笑 */
  smile: number
}

export interface ChibiTheme {
  variant: ChibiVariant
  label: string
  palette: ChibiPalette
  shape: ChibiShape
}

export const CHIBI_VARIANTS = ['orbit', 'spark', 'calm'] as const satisfies readonly ChibiVariant[]
export const CHIBI_MOODS = ['idle', 'think', 'win', 'lose'] as const satisfies readonly ChibiMood[]
export const DEFAULT_CHIBI_VARIANT: ChibiVariant = 'orbit'

export const chibiThemes: Record<ChibiVariant, ChibiTheme> = {
  orbit: {
    variant: 'orbit',
    label: '轨道',
    palette: {
      main: 'var(--ql-primary)',
      light: 'color-mix(in srgb, var(--ql-primary) 38%, var(--ql-bg))',
      deep: 'color-mix(in srgb, var(--ql-primary) 66%, var(--ql-text))',
      accent: 'color-mix(in srgb, var(--ql-primary) 52%, var(--ql-bg))',
      glow: 'color-mix(in srgb, var(--ql-primary) 10%, var(--ql-bg))',
    },
    shape: { hair: 'bob', crest: 'antenna', eye: 'round', headTilt: 0, smile: 1 },
  },
  spark: {
    variant: 'spark',
    label: '火花',
    palette: {
      main: 'color-mix(in srgb, var(--ql-warning) 76%, var(--ql-text))',
      light: 'color-mix(in srgb, var(--ql-warning) 42%, var(--ql-bg))',
      deep: 'color-mix(in srgb, var(--ql-warning) 58%, var(--ql-text))',
      accent: 'var(--ql-warning)',
      glow: 'color-mix(in srgb, var(--ql-warning) 14%, var(--ql-bg))',
    },
    shape: { hair: 'tuft', crest: 'bolt', eye: 'spark', headTilt: -3, smile: 1.4 },
  },
  calm: {
    variant: 'calm',
    label: '沉静',
    palette: {
      main: 'color-mix(in srgb, var(--ql-success) 80%, var(--ql-text))',
      light: 'color-mix(in srgb, var(--ql-success) 38%, var(--ql-bg))',
      deep: 'color-mix(in srgb, var(--ql-success) 62%, var(--ql-text))',
      accent: 'color-mix(in srgb, var(--ql-success) 52%, var(--ql-bg))',
      glow: 'color-mix(in srgb, var(--ql-success) 10%, var(--ql-bg))',
    },
    shape: { hair: 'long', crest: 'halo', eye: 'calm', headTilt: 2, smile: 0.6 },
  },
}

export function isChibiVariant(value: unknown): value is ChibiVariant {
  return typeof value === 'string' && (CHIBI_VARIANTS as readonly string[]).includes(value)
}

export function isChibiMood(value: unknown): value is ChibiMood {
  return typeof value === 'string' && (CHIBI_MOODS as readonly string[]).includes(value)
}

/** 按 variant 取主题；未知取值一律回落到默认主题，避免头像缺色。 */
export function resolveChibiTheme(variant?: string | null): ChibiTheme {
  return isChibiVariant(variant) ? chibiThemes[variant] : chibiThemes[DEFAULT_CHIBI_VARIANT]
}

/** 主题配色变量，供组件根节点 :style 绑定。 */
export function chibiThemeStyle(theme: ChibiTheme): Record<string, string> {
  return {
    '--ql-chibi-main': theme.palette.main,
    '--ql-chibi-light': theme.palette.light,
    '--ql-chibi-deep': theme.palette.deep,
    '--ql-chibi-accent': theme.palette.accent,
    '--ql-chibi-glow': theme.palette.glow,
  }
}
