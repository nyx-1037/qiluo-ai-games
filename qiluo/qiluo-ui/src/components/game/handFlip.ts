/** 手牌翻牌动效的纯函数：只产出类名与 CSS 变量，不读取任何 DOM 全局。 */
export type HandFlipState = 'idle' | 'dealing' | 'revealing' | 'revealed'

export const HAND_FLIP_DURATION_MS = 320
export const HAND_FLIP_STAGGER_MS = 45
export const HAND_FLIP_MAX_STAGGER = 8

/** 动画类名；reducedMotion、静止与已翻开的牌返回空串。 */
export function handFlipClass(state: HandFlipState, reducedMotion = false): string {
  if (reducedMotion || state === 'idle' || state === 'revealed') return ''
  return `ql-hand-flip ql-hand-flip--${state}`
}

/** 错峰延迟：按索引累加并封顶，避免长手牌末尾等待过久。 */
export function handFlipDelayMs(index: number, reducedMotion = false): number {
  if (reducedMotion || !Number.isFinite(index)) return 0
  return Math.max(0, Math.min(HAND_FLIP_MAX_STAGGER, Math.floor(index))) * HAND_FLIP_STAGGER_MS
}

export function handFlipDurationMs(state: HandFlipState, reducedMotion = false): number {
  return reducedMotion || state === 'idle' ? 0 : HAND_FLIP_DURATION_MS
}

/** 供 :style 绑定的动效变量；无动画时返回空对象。 */
export function handFlipStyle(index: number, state: HandFlipState, reducedMotion = false): Record<string, string> {
  if (reducedMotion || state === 'idle') return {}
  return {
    '--ql-hand-flip-delay': `${handFlipDelayMs(index)}ms`,
    '--ql-hand-flip-duration': `${handFlipDurationMs(state)}ms`,
  }
}
