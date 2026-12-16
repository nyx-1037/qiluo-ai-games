// @vitest-environment happy-dom
import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import CheckersBoard from '@/components/game/CheckersBoard.vue'
import { initialCheckers, publicCheckers } from '@/mocks/checkers'
import type { GameAction, GameState } from '@/types/game'

const state = (variant: 'CN' | 'INTL'): GameState => publicCheckers(initialCheckers(variant, 0, 0).state, 0)

function board(variant: 'CN' | 'INTL', overrides: Record<string, unknown> = {}) {
  return mount(CheckersBoard, {
    props: { state: state(variant), humanSeat: 0, ...overrides },
    attachTo: document.body,
  })
}

describe('跳棋棋盘交互', () => {
  it('中国跳棋渲染 121 个洞，选子后点落点并确认连跳', async () => {
    const wrapper = board('CN')
    expect(wrapper.findAll('.ql-cn-cell')).toHaveLength(289)
    expect(wrapper.findAll('.ql-cn-hole')).toHaveLength(121)
    const moves = (wrapper.props('state') as GameState).checkers!.legalMoves
    const move = moves.find((item) => item.path?.length === 2) ?? moves[0]!
    const start = move.path![0]!
    const target = move.path![1]!
    const startCell = `${start.row}-${start.col}`
    const targetCell = `${target.row}-${target.col}`
    await wrapper.get(`[data-cell="${startCell}"]`).trigger('click')
    expect(wrapper.findAll('.ql-cn-target').length).toBeGreaterThan(0)
    await wrapper.get(`[data-cell="${targetCell}"]`).trigger('click')
    const confirm = wrapper.get('[data-action="confirm"]')
    expect(confirm.attributes('disabled')).toBeUndefined()
    await confirm.trigger('click')
    const action = wrapper.emitted('action')?.[0]?.[0] as GameAction
    expect(action.type).toBe('CHECKERS_MOVE')
    expect(action.path?.[0]).toEqual(start)
    wrapper.unmount()
  })

  it('国际跳棋渲染 32 个深色格，选子后点落点并确认', async () => {
    const wrapper = board('INTL')
    expect(wrapper.findAll('.ql-dr-playable')).toHaveLength(32)
    const moves = (wrapper.props('state') as GameState).checkers!.legalMoves
    const move = moves.find((item) => item.path?.length === 2) ?? moves[0]!
    const start = move.path![0]!
    const target = move.path![1]!
    const startCell = `${start.row}-${start.col}`
    const targetCell = `${target.row}-${target.col}`
    await wrapper.get(`[data-cell="${startCell}"]`).trigger('click')
    expect(wrapper.findAll('.ql-dr-target').length).toBeGreaterThan(0)
    await wrapper.get(`[data-cell="${targetCell}"]`).trigger('click')
    const confirm = wrapper.get('[data-action="confirm"]')
    expect(confirm.attributes('disabled')).toBeUndefined()
    await confirm.trigger('click')
    const action = wrapper.emitted('action')?.[0]?.[0] as GameAction
    expect(action.type).toBe('CHECKERS_MOVE')
    expect(action.path?.[0]).toEqual(start)
    wrapper.unmount()
  })

  it('只读时隐藏操作栏，减少动画时挂载降级类', () => {
    const readonly = board('CN', { readonly: true })
    expect(readonly.find('.ql-board-controls').exists()).toBe(false)
    expect(readonly.findAll('.ql-cn-hole')).toHaveLength(121)
    readonly.unmount()
    const reduced = board('INTL', { reducedMotion: true })
    expect(reduced.get('.ql-checkers').classes()).toContain('is-reduced')
    reduced.unmount()
  })
})
