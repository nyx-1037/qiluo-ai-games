// @vitest-environment happy-dom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { STORAGE_KEYS } from '@/constants/common'
import { useSettingsStore } from '@/stores/settings'

const media = (matches: boolean) => {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    value: vi.fn(() => ({ matches, addEventListener: vi.fn(), removeEventListener: vi.fn() })),
  })
}

beforeEach(() => {
  localStorage.clear()
  setActivePinia(createPinia())
})

describe('界面设置持久化', () => {
  it('无保存值时减少动画跟随系统偏好，调试模式默认关闭，虚拟形象默认开启', () => {
    media(true)
    const store = useSettingsStore()
    expect(store.reducedMotion).toBe(true)
    expect(store.debugMode).toBe(false)
    expect(store.virtualAvatars).toBe(true)
    expect(store.avatarScale).toBe(1)
  })

  it('保存值优先于系统偏好', () => {
    media(true)
    localStorage.setItem(STORAGE_KEYS.SETTINGS, JSON.stringify({ reducedMotion: false, debugMode: true, virtualAvatars: false, avatarScale: 0.9 }))
    const store = useSettingsStore()
    expect(store.reducedMotion).toBe(false)
    expect(store.debugMode).toBe(true)
    expect(store.virtualAvatars).toBe(false)
    expect(store.avatarScale).toBe(0.9)
  })

  it('修改设置立即写回 localStorage，重置后调试关闭并重新跟随系统', () => {
    media(false)
    const store = useSettingsStore()
    store.changeSetting('reducedMotion', true)
    store.changeSetting('debugMode', true)
    store.changeSetting('virtualAvatars', false)
    store.changeSetting('avatarScale', 1.15)
    expect(JSON.parse(localStorage.getItem(STORAGE_KEYS.SETTINGS) ?? '{}')).toMatchObject({ reducedMotion: true, debugMode: true, virtualAvatars: false, avatarScale: 1.15 })
    media(true)
    store.resetDefaults()
    expect(store.debugMode).toBe(false)
    expect(store.reducedMotion).toBe(true)
    expect(store.virtualAvatars).toBe(true)
    expect(store.avatarScale).toBe(1)
  })

  it('虚拟形象支持 300% 并钳制越界保存值', () => {
    localStorage.setItem(STORAGE_KEYS.SETTINGS, JSON.stringify({ avatarScale: 3 }))
    expect(useSettingsStore().avatarScale).toBe(3)
    localStorage.setItem(STORAGE_KEYS.SETTINGS, JSON.stringify({ avatarScale: 4 }))
    setActivePinia(createPinia())
    expect(useSettingsStore().avatarScale).toBe(3)
    localStorage.setItem(STORAGE_KEYS.SETTINGS, JSON.stringify({ avatarScale: 0.2 }))
    setActivePinia(createPinia())
    expect(useSettingsStore().avatarScale).toBe(0.8)
  })

  it('changeSetting 对头像缩放同样钳制并持久化', () => {
    const store = useSettingsStore()
    store.changeSetting('avatarScale', 5)
    expect(store.avatarScale).toBe(3)
    expect(JSON.parse(localStorage.getItem(STORAGE_KEYS.SETTINGS) ?? '{}')).toMatchObject({ avatarScale: 3 })
    store.resetDefaults()
    expect(store.avatarScale).toBe(1)
  })

  it('棋盘材质默认木纹，合法保存值优先，非法值回落默认', () => {
    expect(useSettingsStore().boardTheme).toBe('wood')
    localStorage.setItem(STORAGE_KEYS.SETTINGS, JSON.stringify({ boardTheme: 'night' }))
    setActivePinia(createPinia())
    expect(useSettingsStore().boardTheme).toBe('night')
    localStorage.setItem(STORAGE_KEYS.SETTINGS, JSON.stringify({ boardTheme: 'gold' }))
    setActivePinia(createPinia())
    expect(useSettingsStore().boardTheme).toBe('wood')
  })

  it('棋盘材质可写回并随重置恢复默认', () => {
    const store = useSettingsStore()
    store.changeSetting('boardTheme', 'stone')
    expect(JSON.parse(localStorage.getItem(STORAGE_KEYS.SETTINGS) ?? '{}')).toMatchObject({ boardTheme: 'stone' })
    store.resetDefaults()
    expect(store.boardTheme).toBe('wood')
  })
})

describe('棋盘背景透明度', () => {
  it('默认 55，合法保存值优先，越界与非法值回落', () => {
    expect(useSettingsStore().backdropOpacity).toBe(55)
    localStorage.setItem(STORAGE_KEYS.SETTINGS, JSON.stringify({ backdropOpacity: 80 }))
    setActivePinia(createPinia())
    expect(useSettingsStore().backdropOpacity).toBe(80)
    localStorage.setItem(STORAGE_KEYS.SETTINGS, JSON.stringify({ backdropOpacity: 150 }))
    setActivePinia(createPinia())
    expect(useSettingsStore().backdropOpacity).toBe(100)
    localStorage.setItem(STORAGE_KEYS.SETTINGS, JSON.stringify({ backdropOpacity: -20 }))
    setActivePinia(createPinia())
    expect(useSettingsStore().backdropOpacity).toBe(0)
    localStorage.setItem(STORAGE_KEYS.SETTINGS, JSON.stringify({ backdropOpacity: 'dim' }))
    setActivePinia(createPinia())
    expect(useSettingsStore().backdropOpacity).toBe(55)
  })

  it('changeSetting 对透明度取整并钳制，重置恢复默认', () => {
    const store = useSettingsStore()
    store.changeSetting('backdropOpacity', 55.6)
    expect(store.backdropOpacity).toBe(56)
    expect(JSON.parse(localStorage.getItem(STORAGE_KEYS.SETTINGS) ?? '{}')).toMatchObject({ backdropOpacity: 56 })
    store.changeSetting('backdropOpacity', 130)
    expect(store.backdropOpacity).toBe(100)
    store.resetDefaults()
    expect(store.backdropOpacity).toBe(55)
  })
})
