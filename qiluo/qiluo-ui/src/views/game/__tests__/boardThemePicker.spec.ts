// @vitest-environment happy-dom
import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { NSlider } from 'naive-ui'
import BoardThemePicker from '@/components/game/BoardThemePicker.vue'
import { BOARD_THEMES } from '@/components/game/boardThemes'

const cleanups: (() => void)[] = []
function mountPicker(props: Partial<InstanceType<typeof BoardThemePicker>['$props']> = {}) {
  const wrapper = mount(BoardThemePicker, { props: { modelValue: 'wood', ...props } })
  cleanups.push(() => wrapper.unmount())
  return wrapper
}
afterEach(() => { cleanups.splice(0).forEach((cleanup) => cleanup()) })

describe('棋盘材质选择器', () => {
  it('渲染三套主题 chip 并标记当前选中', () => {
    const wrapper = mountPicker({ modelValue: 'night' })
    const chips = wrapper.findAll('.ql-theme-chip')
    expect(chips).toHaveLength(BOARD_THEMES.length)
    expect(chips.map((chip) => chip.attributes('aria-pressed'))).toEqual(['false', 'false', 'true'])
    expect(chips[2]!.classes()).toContain('selected')
  })

  it('点击 chip 发出 update:modelValue 并带主题键', async () => {
    const wrapper = mountPicker({ modelValue: 'wood' })
    await wrapper.findAll('.ql-theme-chip')[1]!.trigger('click')
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual(['stone'])
  })

  it('禁用态不响应点击', async () => {
    const wrapper = mountPicker({ modelValue: 'wood', disabled: true })
    await wrapper.findAll('.ql-theme-chip')[1]!.trigger('click')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('每组 chip 展示三段色板', () => {
    const wrapper = mountPicker()
    expect(wrapper.findAll('.ql-theme-chip')[0]!.findAll('.ql-theme-swatch i')).toHaveLength(3)
  })

  it('showOpacity 时渲染背景透明度滑杆与百分比读数', () => {
    const wrapper = mountPicker({ showOpacity: true, opacity: 55 })
    expect(wrapper.find('.ql-theme-opacity').exists()).toBe(true)
    expect(wrapper.get('.ql-theme-opacity-value').text()).toBe('55%')
    expect(wrapper.findComponent(NSlider).exists()).toBe(true)
  })

  it('滑杆更新发出 update:opacity', () => {
    const wrapper = mountPicker({ showOpacity: true, opacity: 55 })
    wrapper.findComponent(NSlider).vm.$emit('update:value', 70)
    expect(wrapper.emitted('update:opacity')?.[0]).toEqual([70])
  })

  it('未开启 showOpacity 时不渲染滑杆', () => {
    const wrapper = mountPicker()
    expect(wrapper.find('.ql-theme-opacity').exists()).toBe(false)
  })
})
