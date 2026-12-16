// @vitest-environment happy-dom
import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import GoBoard from '@/components/game/GoBoard.vue'
import { initialGo, publicGo } from '@/mocks/go'
import type { GameState } from '@/types/game'

const state = (size: 9 | 13 | 19 = 9): GameState => publicGo(initialGo(size, 0, 0).state, 0)

function board(overrides: Record<string, unknown> = {}) {
  return mount(GoBoard, {
    props: { state: state(), humanSeat: 0, ...overrides },
    attachTo: document.body,
  })
}

describe('围棋棋盘交互', () => {
  it('9 路渲染 81 个交点，预选后确认才提交', async () => {
    const wrapper = board()
    expect(wrapper.findAll('.ql-go-point')).toHaveLength(81)
    expect(wrapper.get('[data-cell="4-4"]').attributes('tabindex')).toBe('0')
    await wrapper.get('[data-cell="3-3"]').trigger('click')
    expect(wrapper.get('[data-cell="3-3"]').attributes('aria-pressed')).toBe('true')
    expect(wrapper.find('.ql-go-stone.preview').exists()).toBe(true)
    await wrapper.get('[data-action="confirm"]').trigger('click')
    expect(wrapper.emitted('action')?.[0]?.[0]).toEqual({ type: 'GO_PLACE', row: 3, col: 3 })
    wrapper.unmount()
  })

  it('虚着只提交 GO_PASS，认输需要二次确认', async () => {
    const wrapper = board()
    await wrapper.get('[data-action="pass"]').trigger('click')
    expect(wrapper.emitted('action')?.[0]?.[0]).toEqual({ type: 'GO_PASS' })
    await wrapper.get('[data-action="resign"]').trigger('click')
    expect(wrapper.find('.ql-go-resign').exists()).toBe(true)
    await wrapper.get('[data-action="confirm-resign"]').trigger('click')
    expect(wrapper.emitted('action')?.[1]?.[0]).toEqual({ type: 'GO_RESIGN' })
    wrapper.unmount()
  })

  it('回调放只读时隐藏操作栏，减少动画时挂载降级类', () => {
    const readonly = board({ readonly: true })
    expect(readonly.find('.ql-board-controls').exists()).toBe(false)
    expect(readonly.findAll('.ql-go-point')).toHaveLength(81)
    readonly.unmount()
    const reduced = board({ reducedMotion: true })
    expect(reduced.get('.ql-go').classes()).toContain('is-reduced')
    reduced.unmount()
  })

  it('19 路渲染 361 个交点并支持放大棋盘', async () => {
    const wrapper = board({ state: state(19) })
    expect(wrapper.findAll('.ql-go-point')).toHaveLength(361)
    expect(wrapper.get('.ql-go').classes()).toContain('ql-go--19')
    const zoom = wrapper.findAll('button').find((button) => button.text() === '放大棋盘')
    expect(zoom).toBeTruthy()
    await zoom!.trigger('click')
    expect(wrapper.get('.ql-go').classes()).toContain('is-zoomed')
    wrapper.unmount()
  })
})
