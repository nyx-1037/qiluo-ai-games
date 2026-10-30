import { describe, expect, it } from 'vitest'
import { applyAction, chooseAiAction, initialPosition, publicState } from '../src/mocks/engine'
import { applyXiangqi, initialXiangqi, xiangqiCheck, xiangqiMoves } from '../src/mocks/xiangqi'

const move = (fromRow: number, fromCol: number, toRow: number, toCol: number) => ({ type: 'XIANGQI_MOVE' as const, fromRow, fromCol, toRow, toCol })

describe('象棋模拟协议与界面局面', () => {
  it('三十二子、四十四个初始合法着法，红方先行', () => {
    const state = initialXiangqi()
    expect(state.board).toHaveLength(10)
    expect(state.board!.every(row => row.length === 9)).toBe(true)
    expect(state.board!.flat().filter(Boolean)).toHaveLength(32)
    expect(state.turn).toBe(0)
    expect(state.xiangqi!.legalMoves).toHaveLength(44)
    expect(publicState(state, 1).xiangqi!.legalMoves).toEqual([])
    expect(publicState(state, 0).xiangqi!.legalMoves).toHaveLength(44)
  })
  it('炮二平五、黑马二进三，输入状态不被修改', () => {
    const state = initialXiangqi(), original = structuredClone(state)
    const red = applyXiangqi(state, move(7, 7, 7, 4))
    expect(red.state.xiangqi!.notation).toBe('炮二平五')
    expect(red.state.board![7]![4]).toBe(6)
    const black = applyXiangqi(red.state, move(0, 1, 2, 2))
    expect(black.state.xiangqi!.notation).toBe('马2进3')
    expect(black.state.turn).toBe(0)
    expect(state).toEqual(original)
  })
  it('拒绝浮点、越界、额外字段和移动敌方棋子', () => {
    const state = initialXiangqi(), original = structuredClone(state)
    for (const action of [move(7, 7, 7.5, 4), move(7, 7, 7, 9), { ...move(7, 7, 7, 4), winner: 0 }, move(0, 1, 2, 2)]) {
      expect(() => applyXiangqi(state, action)).toThrow()
      expect(state).toEqual(original)
    }
  })
  it('马腿、象眼与兵不过河不能横行', () => {
    const state = initialXiangqi()
    state.board![8]![1] = 7
    state.board![8]![3] = 7
    const actions = xiangqiMoves(state.board!, 0)
    expect(actions).not.toContainEqual(move(9, 1, 7, 2))
    expect(actions).not.toContainEqual(move(9, 2, 7, 4))
    expect(actions).not.toContainEqual(move(6, 0, 6, 1))
    state.board![6]![0] = 0
    state.board![4]![0] = 7
    expect(xiangqiMoves(state.board!, 0)).toContainEqual(move(4, 0, 4, 1))
  })
  it('炮需要恰好一个炮架才能吃子', () => {
    const state = initialXiangqi()
    state.board![4]![1] = -5
    expect(xiangqiMoves(state.board!, 0)).not.toContainEqual(move(7, 1, 4, 1))
    state.board![5]![1] = 7
    const next = applyXiangqi(state, move(7, 1, 4, 1)).state
    expect(next.xiangqi!.captured).toContain(-5)
    state.board![6]![1] = 7
    expect(xiangqiMoves(state.board!, 0)).not.toContainEqual(move(7, 1, 4, 1))
  })
  it('不能移开唯一遮挡造成将帅照面', () => {
    const state = initialXiangqi()
    state.board = Array.from({ length: 10 }, () => Array<number>(9).fill(0))
    state.board[0]![4] = -1
    state.board[9]![4] = 1
    state.board[5]![4] = 5
    expect(xiangqiCheck(state.board, 0)).toBe(false)
    expect(xiangqiMoves(state.board, 0)).not.toContainEqual(move(5, 4, 5, 5))
  })
  it('认输后不可继续走棋，认输不属于AI候选', () => {
    const state = initialXiangqi()
    expect(state.xiangqi!.legalMoves.every(action => action.type === 'XIANGQI_MOVE')).toBe(true)
    const next = applyXiangqi(state, { type: 'XIANGQI_RESIGN' }).state
    expect(next).toMatchObject({ finished: true, winner: 1, phase: 'FINISHED' })
    expect(next.xiangqi!.legalMoves).toEqual([])
    expect(() => applyXiangqi(next, move(7, 7, 7, 4))).toThrow()
  })
  it('经统一模拟入口完成玩家与AI一步，状态始终为公开象棋协议', () => {
    const initial = initialPosition('XIANGQI', 2, 0, 0, 'normal', () => 0.5)
    const next = applyAction(initial, move(7, 7, 7, 4), () => 0.5)
    const action = chooseAiAction(next.position)
    expect(next.position.state.xiangqi!.legalMoves).toContainEqual(action)
    const final = applyAction(next.position, action, () => 0.5).position.state
    expect(final.turn).toBe(0)
    expect(final.xiangqi!.ply).toBe(2)
    expect(xiangqiCheck(final.board!, 1)).toBe(false)
  })
})
