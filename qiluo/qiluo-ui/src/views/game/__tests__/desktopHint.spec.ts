import { describe, expect, it } from 'vitest'
import { shouldShowDesktopHint } from '@/components/game/desktopHint'

describe('移动端桌面提示判定', () => {
  it('只在移动端、未强制桌面且本会话未提示时显示', () => {
    expect(shouldShowDesktopHint(true, false, false)).toBe(true)
    expect(shouldShowDesktopHint(true, true, false)).toBe(false)
    expect(shouldShowDesktopHint(true, false, true)).toBe(false)
    expect(shouldShowDesktopHint(false, false, false)).toBe(false)
  })
})
