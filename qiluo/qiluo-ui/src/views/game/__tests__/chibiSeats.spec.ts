// @vitest-environment happy-dom
import { afterEach, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import AeroplaneBoard from '@/components/game/AeroplaneBoard.vue'
import GomokuBoard from '@/components/game/GomokuBoard.vue'
import { assignSeatThemes, seatMood, seatOutcome, seatThinking } from '@/components/game/chibi/chibiThemes'
import type { GameSeat, GameState } from '@/types/game'

const cleanups: (() => void)[] = []

function seats(count: number, human = 0): GameSeat[] {
  return Array.from({ length: count }, (_, seat) => ({
    seat,
    name: `玩家${seat + 1}`,
    avatar: seat === 0 ? 'boat' : 'leaf',
    human: seat === human,
    personality: '',
  }))
}

function doudizhu(overrides: Partial<GameState> = {}): GameState {
  return { type: 'DOUDIZHU', turn: 0, phase: 'PLAY', winner: -1, finished: false, landlord: 0, ...overrides }
}

afterEach(() => cleanups.splice(0).forEach((cleanup) => cleanup()))

describe('席位主题与斗地主队伍胜负', () => {
  it('玩家固定海洋色，其余席位按座位顺序使用鸢尾、青碧、冰紫', () => {
    const three = assignSeatThemes(seats(3), 0)
    expect(three[0]).toBe('ocean')
    expect(three[1]).toBe('iris')
    expect(three[2]).toBe('lagoon')
    const four = assignSeatThemes(seats(4, 1), 1)
    expect(four[1]).toBe('ocean')
    expect(four[0]).toBe('iris')
    expect(four[2]).toBe('lagoon')
    expect(four[3]).toBe('ice')
    expect(assignSeatThemes([], 0)).toEqual({})
  })

  it('斗地主地主胜时农民全负，农民胜时两名农民同为赢家', () => {
    const landlordWin = doudizhu({ finished: true, winner: 0 })
    expect(seatOutcome(landlordWin, 0)).toBe('winner')
    expect(seatOutcome(landlordWin, 1)).toBe('loser')
    expect(seatOutcome(landlordWin, 2)).toBe('loser')
    const farmersWin = doudizhu({ finished: true, winner: 1 })
    expect(seatOutcome(farmersWin, 0)).toBe('loser')
    expect(seatOutcome(farmersWin, 1)).toBe('winner')
    expect(seatOutcome(farmersWin, 2)).toBe('winner')
    expect(seatOutcome(doudizhu({ finished: true, winner: -1 }), 0)).toBe('draw')
    expect(seatOutcome(doudizhu(), 1)).toBe('playing')
  })

  it('其他棋类按 winner 判胜，思考状态只落在非人类当前席位', () => {
    const gomoku = { type: 'GOMOKU', turn: 1, phase: 'PLAY', winner: 1, finished: true } as GameState
    expect(seatOutcome(gomoku, 1)).toBe('winner')
    expect(seatOutcome(gomoku, 0)).toBe('loser')
    const playing = doudizhu({ turn: 1 })
    expect(seatMood(playing, 1)).toBe('focus')
    expect(seatMood(playing, 0)).toBe('idle')
    expect(seatThinking(playing, 1, 0, false)).toBe(true)
    expect(seatThinking(playing, 0, 0, false)).toBe(false)
    expect(seatThinking(playing, 1, 0, true)).toBe(false)
    expect(seatMood(doudizhu({ finished: true, winner: 0 }), 1)).toBe('sad')
  })
})

describe('五子棋与飞行棋席位条', () => {
  it('五子棋渲染玩家与 AI 两张席位卡并共享主题分配', () => {
    const state: GameState = {
      type: 'GOMOKU', turn: 0, phase: 'PLAY', winner: -1, finished: false,
      board: Array.from({ length: 15 }, () => Array<number>(15).fill(0)),
    }
    const wrapper = mount(GomokuBoard, { props: { state, seats: seats(2), humanSeat: 0 } })
    cleanups.push(() => wrapper.unmount())
    expect(wrapper.findAll('.ql-gomoku-seat')).toHaveLength(2)
    expect(wrapper.findAll('.ql-chibi')).toHaveLength(2)
    expect(wrapper.get('.ql-gomoku-seat .ql-chibi').attributes('data-theme')).toBe('ocean')
    expect(wrapper.text()).toContain('玩家1')
    expect(wrapper.text()).toContain('玩家2')
  })

  it('飞行棋四个阵营席位都带主题形象，只读时不生成戳一戳按钮', () => {
    const state: GameState = {
      type: 'AEROPLANE', turn: 0, phase: 'ROLL', winner: -1, finished: false,
      pieces: [[], [], [], []], movablePieces: [], dice: 0,
    }
    const wrapper = mount(AeroplaneBoard, { props: { state, seats: seats(4), humanSeat: 0, readonly: true } })
    cleanups.push(() => wrapper.unmount())
    expect(wrapper.findAll('.ql-flight-seat')).toHaveLength(4)
    expect(wrapper.findAll('.ql-chibi')).toHaveLength(4)
    expect(new Set(wrapper.findAll('.ql-chibi').map((item) => item.attributes('data-theme'))).size).toBe(4)
    expect(wrapper.find('.ql-flight-seat .ql-chibi button').exists()).toBe(false)
  })
})
