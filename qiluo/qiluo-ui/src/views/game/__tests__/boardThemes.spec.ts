import { describe, expect, it } from 'vitest'
import { BOARD_THEMES, BOARD_THEME_KEYS, DEFAULT_BOARD_THEME, boardThemeLabel, isBoardThemeKey } from '@/components/game/boardThemes'

describe('棋盘材质主题注册表', () => {
  it('三套主题键唯一且与常量一致', () => {
    expect(BOARD_THEMES.map((theme) => theme.key)).toEqual([...BOARD_THEME_KEYS])
    expect(new Set(BOARD_THEME_KEYS).size).toBe(BOARD_THEME_KEYS.length)
  })

  it('每套主题都有名称、说明与三段色板', () => {
    for (const theme of BOARD_THEMES) {
      expect(theme.label.trim()).not.toBe('')
      expect(theme.description.trim()).not.toBe('')
      expect(theme.swatch).toHaveLength(3)
      for (const color of theme.swatch) expect(color).toMatch(/^#/)
    }
  })

  it('守卫只接受合法主题键，默认值合法', () => {
    expect(isBoardThemeKey('wood')).toBe(true)
    expect(isBoardThemeKey('night')).toBe(true)
    expect(isBoardThemeKey('gold')).toBe(false)
    expect(isBoardThemeKey('')).toBe(false)
    expect(isBoardThemeKey(null)).toBe(false)
    expect(isBoardThemeKey(0)).toBe(false)
    expect(isBoardThemeKey(DEFAULT_BOARD_THEME)).toBe(true)
  })

  it('标签查询命中已注册主题', () => {
    expect(boardThemeLabel('wood')).toBe('木纹经典')
    expect(boardThemeLabel('stone')).toBe('青石冷玉')
    expect(boardThemeLabel('night')).toBe('夜空星局')
  })
})
