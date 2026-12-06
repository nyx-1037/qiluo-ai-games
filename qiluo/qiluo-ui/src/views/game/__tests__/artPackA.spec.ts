// @vitest-environment happy-dom
import { beforeEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import ChibiAvatar from '@/components/game/chibi/ChibiAvatar.vue'
import BoardThemePicker from '@/components/game/BoardThemePicker.vue'
import GameRulesCard from '@/components/game/GameRulesCard.vue'
import DesktopHint from '@/components/game/DesktopHint.vue'
import IsoScape from '@/components/game/IsoScape.vue'
import GameArtwork from '@/components/game/GameArtwork.vue'
import { CHIBI_MOODS, CHIBI_VARIANTS, DEFAULT_CHIBI_VARIANT, resolveChibiTheme } from '@/components/game/chibi/chibiThemes'
import { boardThemes, boardThemeStyle } from '@/components/game/boardThemes'
import { DESKTOP_HINT_STORAGE_KEY, shouldShowDesktopHint } from '@/components/game/desktopHint'
import { HAND_FLIP_STAGGER_MS, handFlipClass, handFlipDelayMs, handFlipDurationMs, handFlipStyle } from '@/components/game/handFlip'
import type { GameType } from '@/types/game'

/** 纯展示美术包：只断言 DOM、公开 emit 与纯函数结果，不请求接口、不实现任何规则。 */
const COLOR_LITERAL = /#[0-9a-f]{3,8}\b|\brgba?\(|\bhsla?\(|\boklch\(/i
const GAME_TYPES: GameType[] = ['GOMOKU', 'DOUDIZHU', 'AEROPLANE', 'MONOPOLY', 'XIANGQI', 'GO', 'CHECKERS', 'WEREWOLF']
/** 默认分支（飞行棋 / 大富翁）独有的路径签名，用于确认其它类型不再落到默认分支。 */
const DEFAULT_BRANCH_PATH = 'path[d="M48 36H160V154H38V76H120V114H80"]'

function setWidth(width: number) {
  Object.defineProperty(window, 'innerWidth', { configurable: true, writable: true, value: width })
}

beforeEach(() => {
  localStorage.clear()
  setWidth(1280)
})

describe('ChibiAvatar 主题与动效', () => {
  it.each([...CHIBI_VARIANTS])('已知 variant %s 渲染 Q 版角色且带主题类', (variant) => {
    const wrapper = mount(ChibiAvatar, { props: { variant } })
    expect(wrapper.attributes('data-variant')).toBe(variant)
    expect(wrapper.classes()).toContain(`ql-chibi--${variant}`)
    expect(wrapper.attributes('aria-hidden')).toBe('true')
    expect(wrapper.findAll('.ql-chibi__face')).toHaveLength(1)
    expect(wrapper.findAll('.ql-chibi__eye, .ql-chibi__eye-line').length).toBeGreaterThan(0)
    expect(wrapper.find('.ql-chibi__mouth').exists()).toBe(true)
    expect(wrapper.html()).not.toMatch(COLOR_LITERAL)
  })

  it('未知 variant 走默认主题兜底', () => {
    const wrapper = mount(ChibiAvatar, { props: { variant: 'not-a-variant' } })
    expect(wrapper.attributes('data-variant')).toBe(DEFAULT_CHIBI_VARIANT)
    expect(wrapper.classes()).toContain(`ql-chibi--${DEFAULT_CHIBI_VARIANT}`)
    expect(resolveChibiTheme('not-a-variant').variant).toBe(DEFAULT_CHIBI_VARIANT)
    expect(resolveChibiTheme(undefined).variant).toBe(DEFAULT_CHIBI_VARIANT)
    expect(resolveChibiTheme(null).variant).toBe(DEFAULT_CHIBI_VARIANT)
  })

  it.each([...CHIBI_MOODS])('心情 %s 有对应表情', (mood) => {
    const wrapper = mount(ChibiAvatar, { props: { variant: 'orbit', mood } })
    expect(wrapper.attributes('data-mood')).toBe(mood)
    expect(wrapper.classes()).toContain(`ql-chibi--${mood}`)
    expect(wrapper.find('.ql-chibi__twinkle').exists()).toBe(mood === 'win')
    expect(wrapper.find('.ql-chibi__think').exists()).toBe(mood === 'think')
    expect(wrapper.find('.ql-chibi__tear-drop').exists()).toBe(mood === 'lose')
  })

  it('默认输出呼吸与眨眼动效，reducedMotion 时不输出任何动画类', () => {
    const animated = mount(ChibiAvatar, { props: { variant: 'spark' } })
    expect(animated.find('.ql-chibi__breathe').exists()).toBe(true)
    expect(animated.find('.ql-chibi__sway').exists()).toBe(true)
    expect(animated.find('.ql-chibi__blink').exists()).toBe(true)
    expect(animated.classes()).toContain('is-animated')

    const reduced = mount(ChibiAvatar, { props: { variant: 'spark', reducedMotion: true } })
    expect(reduced.find('.ql-chibi__breathe').exists()).toBe(false)
    expect(reduced.find('.ql-chibi__sway').exists()).toBe(false)
    expect(reduced.find('.ql-chibi__blink').exists()).toBe(false)
    expect(reduced.classes()).toContain('is-reduced')
    expect(reduced.classes()).not.toContain('is-animated')
  })
})

describe('boardThemes 语义变量', () => {
  it('每个主题都覆盖 --ql-game-* 变量且不含颜色字面量', () => {
    expect(boardThemes.length).toBeGreaterThan(1)
    for (const theme of boardThemes) {
      expect(theme.value).toBeTruthy()
      expect(theme.label).toBeTruthy()
      expect(theme.description).toBeTruthy()
      const style = boardThemeStyle(theme.value)
      const keys = Object.keys(style)
      expect(keys.length).toBeGreaterThan(0)
      expect(keys).toContain('--ql-game-board')
      for (const key of keys) {
        expect(key.startsWith('--ql-game-')).toBe(true)
        expect(style[key]).toMatch(/var\(--ql-/)
        expect(style[key]).not.toMatch(COLOR_LITERAL)
      }
    }
  })

  it('未知取值返回空对象，不覆盖页面默认主题', () => {
    expect(boardThemeStyle('unknown-theme')).toEqual({})
    expect(boardThemeStyle('')).toEqual({})
  })
})

describe('BoardThemePicker 选中反馈', () => {
  it('选中后发出 update:modelValue，并带色块预览与无障碍名称', async () => {
    const wrapper = mount(BoardThemePicker, { props: { modelValue: boardThemes[0]!.value } })
    expect(wrapper.attributes('role')).toBe('radiogroup')
    expect(wrapper.attributes('aria-label')).toBe('棋盘主题')
    const radios = wrapper.findAll('input[type="radio"]')
    expect(radios).toHaveLength(boardThemes.length)
    expect(wrapper.findAll('.ql-board-theme__swatch i')).toHaveLength(boardThemes.length * 3)
    expect(radios[0]!.attributes('aria-label')).toContain(boardThemes[0]!.label)
    expect((radios[0]!.element as HTMLInputElement).checked).toBe(true)
    expect((radios[1]!.element as HTMLInputElement).checked).toBe(false)

    await radios[1]!.trigger('change')
    expect(wrapper.emitted('update:modelValue')).toEqual([[boardThemes[1]!.value]])
  })

  it('禁用时不发出选中值', async () => {
    const wrapper = mount(BoardThemePicker, { props: { modelValue: boardThemes[0]!.value, disabled: true } })
    const radios = wrapper.findAll('input[type="radio"]')
    expect((radios[1]!.element as HTMLInputElement).disabled).toBe(true)
    await radios[1]!.trigger('change')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })
})

describe('GameRulesCard 折叠规则卡', () => {
  const rules = ['黑先白后交替落子。', '子被包围即提子。']

  it('默认折叠，点击摘要展开再收起', async () => {
    const wrapper = mount(GameRulesCard, { props: { title: '围棋', rules } })
    expect((wrapper.get('details').element as HTMLDetailsElement).open).toBe(false)
    expect(wrapper.get('.ql-rules-card__hint').text()).toBe('展开')
    await wrapper.get('summary').trigger('click')
    expect((wrapper.get('details').element as HTMLDetailsElement).open).toBe(true)
    expect(wrapper.get('.ql-rules-card__hint').text()).toBe('收起')
    await wrapper.get('summary').trigger('click')
    expect((wrapper.get('details').element as HTMLDetailsElement).open).toBe(false)
  })

  it('defaultOpen 为真时初始展开并展示元信息', () => {
    const wrapper = mount(GameRulesCard, {
      props: { title: '围棋', rules, ruleVersion: 'v1.2', players: '2 人', duration: '20 分钟', defaultOpen: true },
    })
    expect((wrapper.get('details').element as HTMLDetailsElement).open).toBe(true)
    expect(wrapper.findAll('li')).toHaveLength(2)
    expect(wrapper.text()).toContain('围棋')
    expect(wrapper.text()).toContain('2 人')
    expect(wrapper.text()).toContain('20 分钟')
    expect(wrapper.text()).toContain('v1.2')
  })

  it('规则为空时不渲染', () => {
    const wrapper = mount(GameRulesCard, { props: { title: '围棋', rules: [] } })
    expect(wrapper.find('details').exists()).toBe(false)
    expect(wrapper.find('summary').exists()).toBe(false)
  })
})

describe('desktopHint 边界与存储', () => {
  it('shouldShowDesktopHint 以 768 为边界', () => {
    expect(shouldShowDesktopHint(767)).toBe(true)
    expect(shouldShowDesktopHint(768)).toBe(false)
    expect(shouldShowDesktopHint(360)).toBe(true)
    expect(shouldShowDesktopHint(1440)).toBe(false)
    expect(shouldShowDesktopHint(0)).toBe(false)
    expect(shouldShowDesktopHint(-1)).toBe(false)
    expect(shouldShowDesktopHint(Number.NaN)).toBe(false)
  })

  it('窄屏提示桌面浏览器，关闭后写入 localStorage 并隐藏', async () => {
    setWidth(480)
    const wrapper = mount(DesktopHint)
    await wrapper.vm.$nextTick()
    expect(wrapper.get('.ql-desktop-hint').text()).toContain('建议使用桌面浏览器或全屏对局')
    expect(localStorage.getItem(DESKTOP_HINT_STORAGE_KEY)).toBeNull()
    await wrapper.get('.ql-desktop-hint__close').trigger('click')
    expect(localStorage.getItem(DESKTOP_HINT_STORAGE_KEY)).toBe('1')
    expect(wrapper.find('.ql-desktop-hint').exists()).toBe(false)
  })

  it('宽屏、已关闭或自定义 storageKey 时不重复提示', async () => {
    const wide = mount(DesktopHint)
    await wide.vm.$nextTick()
    expect(wide.find('.ql-desktop-hint').exists()).toBe(false)

    setWidth(480)
    localStorage.setItem(DESKTOP_HINT_STORAGE_KEY, '1')
    const dismissed = mount(DesktopHint)
    await dismissed.vm.$nextTick()
    expect(dismissed.find('.ql-desktop-hint').exists()).toBe(false)

    const custom = mount(DesktopHint, { props: { storageKey: 'ql-test-hint' } })
    await custom.vm.$nextTick()
    expect(custom.find('.ql-desktop-hint').exists()).toBe(true)
    await custom.get('.ql-desktop-hint__close').trigger('click')
    expect(localStorage.getItem('ql-test-hint')).toBe('1')
    expect(localStorage.getItem(DESKTOP_HINT_STORAGE_KEY)).toBe('1')
  })

  it('视口变宽后提示自动消失', async () => {
    setWidth(480)
    const wrapper = mount(DesktopHint, { attachTo: document.body })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.ql-desktop-hint').exists()).toBe(true)
    setWidth(1280)
    window.dispatchEvent(new Event('resize'))
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.ql-desktop-hint').exists()).toBe(false)
    wrapper.unmount()
  })
})

describe('handFlip 纯函数', () => {
  it('reducedMotion 时不返回动画类、时长与样式', () => {
    expect(handFlipClass('dealing', true)).toBe('')
    expect(handFlipClass('revealing', true)).toBe('')
    expect(handFlipDelayMs(3, true)).toBe(0)
    expect(handFlipDurationMs('dealing', true)).toBe(0)
    expect(handFlipStyle(3, 'dealing', true)).toEqual({})
  })

  it('正常返回类名与错峰变量，静止与已翻开不返回动画', () => {
    expect(handFlipClass('dealing')).toBe('ql-hand-flip ql-hand-flip--dealing')
    expect(handFlipClass('revealing')).toBe('ql-hand-flip ql-hand-flip--revealing')
    expect(handFlipClass('idle')).toBe('')
    expect(handFlipClass('revealed')).toBe('')
    expect(handFlipDelayMs(2)).toBe(2 * HAND_FLIP_STAGGER_MS)
    expect(handFlipDelayMs(99)).toBe(8 * HAND_FLIP_STAGGER_MS)
    expect(handFlipDurationMs('dealing')).toBeGreaterThan(0)
    expect(handFlipStyle(2, 'dealing')).toEqual({
      '--ql-hand-flip-delay': `${2 * HAND_FLIP_STAGGER_MS}ms`,
      '--ql-hand-flip-duration': `${handFlipDurationMs('dealing')}ms`,
    })
    expect(handFlipStyle(2, 'idle')).toEqual({})
  })
})

describe('IsoScape 装饰场景', () => {
  it.each(['dawn', 'dusk', 'night'] as const)('%s 场景对辅助技术隐藏且不拦截指针', (variant) => {
    const wrapper = mount(IsoScape, { props: { variant } })
    expect(wrapper.attributes('aria-hidden')).toBe('true')
    expect(wrapper.attributes('data-variant')).toBe(variant)
    expect(wrapper.classes()).toContain(`ql-iso-scape--${variant}`)
    expect(wrapper.attributes('style')).toContain('pointer-events: none')
    expect(wrapper.find('.ql-iso-scape__top').exists()).toBe(true)
    expect(wrapper.findAll('.ql-iso-scape__house')).toHaveLength(2)
    expect(wrapper.find('.ql-iso-scape__star').exists()).toBe(variant === 'night')
    expect(wrapper.find('.ql-iso-scape__sun').exists()).toBe(variant !== 'night')
  })

  it('reducedMotion 时不输出任何动画类', () => {
    const animated = mount(IsoScape, { props: { variant: 'night' } })
    expect(animated.find('.ql-iso-scape__drift').exists()).toBe(true)
    expect(animated.find('.ql-iso-scape__twinkle').exists()).toBe(true)
    expect(animated.find('.ql-iso-scape__shimmer').exists()).toBe(true)
    expect(animated.find('.ql-iso-scape__wave').exists()).toBe(true)

    const reduced = mount(IsoScape, { props: { variant: 'night', reducedMotion: true } })
    expect(reduced.find('.ql-iso-scape__drift').exists()).toBe(false)
    expect(reduced.find('.ql-iso-scape__twinkle').exists()).toBe(false)
    expect(reduced.find('.ql-iso-scape__shimmer').exists()).toBe(false)
    expect(reduced.find('.ql-iso-scape__wave').exists()).toBe(false)
    expect(reduced.classes()).toContain('is-reduced')
  })
})

describe('GameArtwork 八种游戏插画', () => {
  it.each(GAME_TYPES)('%s 渲染插画并带无障碍名称', (type) => {
    const wrapper = mount(GameArtwork, { props: { type } })
    expect(wrapper.attributes('viewBox')).toBe('0 0 360 220')
    expect(wrapper.attributes('aria-label')).toContain('插画')
    expect(wrapper.findAll('g').length).toBeGreaterThan(0)
    expect(wrapper.html()).not.toMatch(COLOR_LITERAL)
  })

  it.each(['GOMOKU', 'DOUDIZHU', 'XIANGQI', 'GO', 'CHECKERS', 'WEREWOLF'] as GameType[])('%s 不再落到默认分支', (type) => {
    expect(mount(GameArtwork, { props: { type } }).find(DEFAULT_BRANCH_PATH).exists()).toBe(false)
  })

  it('三款新游戏各有专属插画内容', () => {
    expect(mount(GameArtwork, { props: { type: 'WEREWOLF' } }).text()).toContain('今晚谁在说谎？')
    expect(mount(GameArtwork, { props: { type: 'CHECKERS' } }).find('path[d="M128 12L150 50H190L168 86L190 122H150L128 160L106 122H66L88 86L66 50H106Z"]').exists()).toBe(true)
    const go = mount(GameArtwork, { props: { type: 'GO' } })
    expect(go.find('rect[width="214"]').exists()).toBe(true)
    expect(go.findAll('g[stroke-width=".8"] path')).toHaveLength(9)
  })
})
