/** 移动端首次进入对局时提示桌面横屏体验；一次会话只提示一次。 */
export const DESKTOP_HINT_KEY = 'ql-desktop-hint-dismissed'

export function shouldShowDesktopHint(isMobile: boolean, forceDesktop: boolean, dismissed: boolean) {
  return isMobile && !forceDesktop && !dismissed
}

export function desktopHintDismissed(): boolean {
  try {
    return typeof sessionStorage !== 'undefined' && sessionStorage.getItem(DESKTOP_HINT_KEY) === '1'
  } catch {
    return false
  }
}

export function dismissDesktopHint() {
  try {
    sessionStorage.setItem(DESKTOP_HINT_KEY, '1')
  } catch {
    // 隐私模式下 sessionStorage 不可写，提示仍可正常关闭。
  }
}
