// @vitest-environment happy-dom
import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import GeoScape, { type GeoScapeVariant } from '@/components/game/GeoScape.vue'

const VARIANTS: GeoScapeVariant[] = ['plaza', 'gomoku', 'xiangqi', 'go', 'checkers', 'draughts', 'aeroplane', 'doudizhu', 'monopoly', 'werewolf', 'adventure', 'history']

describe('几何美学背景', () => {
  it('默认渲染广场变体并保持装饰语义', () => {
    const wrapper = mount(GeoScape)
    const root = wrapper.get('.ql-board-scape')
    expect(root.attributes('aria-hidden')).toBe('true')
    expect(root.attributes('data-geo')).toBe('plaza')
    expect(root.classes()).toContain('ql-geo-scape')
    expect(wrapper.find('svg.ql-geo-svg').exists()).toBe(true)
    wrapper.unmount()
  })

  it.each(VARIANTS)('渲染 %s 变体', (variant) => {
    const wrapper = mount(GeoScape, { props: { variant } })
    const root = wrapper.get('.ql-board-scape')
    expect(root.attributes('data-geo')).toBe(variant)
    // 每个变体都必须输出可见几何图形，避免出现空背景。
    expect(wrapper.findAll('svg.ql-geo-svg > *').length).toBeGreaterThan(0)
    wrapper.unmount()
  })

  it('广场横幅使用宽幅画布，棋盘背景使用统一画布', () => {
    const plaza = mount(GeoScape, { props: { variant: 'plaza' } })
    expect(plaza.get('svg.ql-geo-svg').attributes('viewBox')).toBe('0 0 1200 200')
    plaza.unmount()

    const go = mount(GeoScape, { props: { variant: 'go' } })
    expect(go.get('svg.ql-geo-svg').attributes('viewBox')).toBe('0 0 800 520')
    go.unmount()
  })

  it('狼人杀变体包含月牙遮罩与山形剪影', () => {
    const wrapper = mount(GeoScape, { props: { variant: 'werewolf' } })
    expect(wrapper.find('mask').exists()).toBe(true)
    expect(wrapper.find('.geo-primary').exists()).toBe(true)
    wrapper.unmount()
  })
})
