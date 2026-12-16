// @vitest-environment happy-dom
import { afterEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ChibiAvatar from '@/components/game/chibi/ChibiAvatar.vue'
import { useSettingsStore } from '@/stores/settings'

const cleanups: (() => void)[] = []

function mountAvatar(props: Partial<InstanceType<typeof ChibiAvatar>['$props']> = {}) {
  const wrapper = mount(ChibiAvatar, { props })
  cleanups.push(() => wrapper.unmount())
  return wrapper
}

afterEach(() => {
  cleanups.splice(0).forEach((cleanup) => cleanup())
  vi.restoreAllMocks()
  vi.useRealTimers()
})

describe('ChibiAvatar 高保真分层形象', () => {
  it('渲染九层矢量素材与可交互按钮', () => {
    const wrapper = mountAvatar()
    expect(wrapper.findAll('[data-layer]')).toHaveLength(9)
    expect(wrapper.findAll('img')).toHaveLength(9)
    expect(wrapper.get('.ql-chibi').attributes('data-theme')).toBe('ocean')
    expect(wrapper.get('img').attributes('src')).toContain('/chibi/ocean/hair-left.svg')
    expect(wrapper.get('button').attributes('aria-label')).toBe('戳一戳鲸鱼女仆')
    expect(wrapper.get('.ql-chibi').attributes('aria-hidden')).toBeUndefined()
  })

  it('非交互形态不引入嵌套按钮并隐藏装饰内容', () => {
    const wrapper = mountAvatar({ interactive: false })
    expect(wrapper.find('button').exists()).toBe(false)
    expect(wrapper.get('.ql-chibi__hit').element.tagName).toBe('SPAN')
    expect(wrapper.get('.ql-chibi').attributes('aria-hidden')).toBe('true')
  })

  it('主题变量注入、未知主题回退 ocean', () => {
    const iris = mountAvatar({ theme: 'iris' })
    expect(iris.get('.ql-chibi').attributes('data-theme')).toBe('iris')
    expect((iris.get('.ql-chibi').element as HTMLElement).style.getPropertyValue('--chibi-main')).toBe('#6C5CE7')
    const fallback = mountAvatar({ theme: 'boat' })
    expect(fallback.get('.ql-chibi').attributes('data-theme')).toBe('ocean')
    expect((fallback.get('.ql-chibi').element as HTMLElement).style.getPropertyValue('--chibi-main')).toBe('#2E6FD8')
  })

  it('胜负、难过与思考状态切换对应视觉层', () => {
    const winner = mountAvatar({ mood: 'winner' })
    expect(winner.get('.ql-chibi').classes()).toContain('ql-chibi--winner')
    expect(winner.find('.ql-chibi__sparkles').exists()).toBe(true)
    const sad = mountAvatar({ mood: 'sad' })
    expect(sad.find('.ql-chibi__face-fx').exists()).toBe(true)
    expect(sad.find('.ql-chibi__tear').exists()).toBe(true)
    const thinking = mountAvatar({ mood: 'focus', thinking: true })
    expect(thinking.get('.ql-chibi').classes()).toContain('is-thinking')
    expect(thinking.findAll('.ql-chibi__thought i')).toHaveLength(3)
  })

  it('点击戳一戳显示气泡并完整清理计时器', async () => {
    vi.useFakeTimers()
    const wrapper = mount(ChibiAvatar, { props: { theme: 'lagoon' } })
    await wrapper.get('button').trigger('click')
    expect(wrapper.get('.ql-chibi').classes()).toContain('is-poking')
    expect(wrapper.get('.ql-chibi').attributes('data-action')).toBeTruthy()
    expect(wrapper.get('.ql-chibi__bubble').attributes('role')).toBe('status')
    expect(wrapper.get('.ql-chibi__bubble').text().length).toBeGreaterThan(0)
    expect(wrapper.emitted('poke')).toHaveLength(1)
    vi.advanceTimersByTime(1900)
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.ql-chibi__bubble').exists()).toBe(false)
    wrapper.unmount()
    expect(vi.getTimerCount()).toBe(0)
  })

  it('待机一段时间后会随机播放小动作', async () => {
    vi.useFakeTimers()
    vi.spyOn(Math, 'random').mockReturnValue(0)
    const wrapper = mount(ChibiAvatar)
    vi.advanceTimersByTime(4300)
    await wrapper.vm.$nextTick()
    expect(wrapper.get('.ql-chibi').attributes('data-action')).toBe('wave')
    expect(wrapper.get('.ql-chibi').classes()).toContain('is-action-wave')
    wrapper.unmount()
    expect(vi.getTimerCount()).toBe(0)
  })

  it('减少动画模式仍可静态回应，并带降级类', async () => {
    const wrapper = mountAvatar({ reducedMotion: true })
    expect(wrapper.get('.ql-chibi').classes()).toContain('is-reduced')
    await wrapper.get('button').trigger('click')
    expect(wrapper.get('.ql-chibi').attributes('data-action')).toBeUndefined()
    expect(wrapper.get('.ql-chibi__bubble').exists()).toBe(true)
    expect(wrapper.emitted('poke')).toHaveLength(1)
  })

  it('设置关闭虚拟形象时不渲染任何层，重新开启后恢复', async () => {
    localStorage.clear()
    setActivePinia(createPinia())
    const settings = useSettingsStore()
    settings.changeSetting('virtualAvatars', false)
    const wrapper = mount(ChibiAvatar)
    expect(wrapper.find('.ql-chibi').exists()).toBe(false)
    settings.changeSetting('virtualAvatars', true)
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.ql-chibi').exists()).toBe(true)
    wrapper.unmount()
  })
})
