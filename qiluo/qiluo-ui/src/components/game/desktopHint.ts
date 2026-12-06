/** 窄屏提示桌面体验；localStorage 只存一个布尔标记，不存任何对局数据。 */
export const DESKTOP_HINT_STORAGE_KEY = 'ql-desktop-hint-dismissed'
export const DESKTOP_HINT_MAX_WIDTH = 768

/** 纯函数：视口宽度小于阈值时提示；宽度无效（0、负数、NaN）时不提示。 */
export function shouldShowDesktopHint(width: number): boolean {
  return Number.isFinite(width) && width > 0 && width < DESKTOP_HINT_MAX_WIDTH
}

function storage(): Storage | undefined {
  try {
    return typeof localStorage === 'undefined' ? undefined : localStorage
  } catch {
    return undefined
  }
}

export function desktopHintDismissed(storageKey: string = DESKTOP_HINT_STORAGE_KEY): boolean {
  try {
    return storage()?.getItem(storageKey) === '1'
  } catch {
    return false
  }
}

export function dismissDesktopHint(storageKey: string = DESKTOP_HINT_STORAGE_KEY): void {
  try {
    storage()?.setItem(storageKey, '1')
  } catch {
    // 隐私模式下 localStorage 不可写，提示仍可正常关闭。
  }
}
