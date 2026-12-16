import { describe, expect, it } from 'vitest'
import type { GameAgent, GameModel } from '@/types/game'
import { sampleAgents, usableAgents } from '../agentPool'

const agent = (id: number): GameAgent => ({
  id, name: `搭档 ${id}`, avatar: 'orbit', personality: '稳健', description: '', difficulty: 3,
  textModelId: null, decisionModelId: null,
})

const model = (id: number, kind: GameModel['kind'], enabled = true): GameModel => ({
  id, name: `模型 ${id}`, kind, provider: 'OPENAI', baseUrl: 'https://api.example.com/v1', model: 'demo',
  enabled, credentialType: 'ENCRYPTED', credential: '', structuredOutput: 'TEXT', thinkingType: 'NONE',
  reasoningEffort: '', thinkingEnabled: false, maxTokens: 512, contextTokens: 4096, timeoutSeconds: 10,
})

describe('开局随机抽选个人智能体', () => {
  it('按席位数量不重复抽取，且不修改原池', () => {
    const pool = Array.from({ length: 10 }, (_, index) => agent(index + 1))
    const picked = sampleAgents(pool, 5)
    expect(picked).toHaveLength(5)
    expect(new Set(picked.map((item) => item.id)).size).toBe(5)
    expect(pool.map((item) => item.id)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9, 10])
  })

  it('池不足时只返回现有数量，空池返回空数组', () => {
    expect(sampleAgents([agent(1), agent(2)], 5)).toHaveLength(2)
    expect(sampleAgents([], 3)).toEqual([])
    expect(sampleAgents([agent(1)], 0)).toEqual([])
  })

  it('注入固定随机源时结果可复现', () => {
    const pool = Array.from({ length: 10 }, (_, index) => agent(index + 1))
    const first = sampleAgents(pool, 3, () => 0.42)
    const second = sampleAgents(pool, 3, () => 0.42)
    expect(first.map((item) => item.id)).toEqual(second.map((item) => item.id))
  })

  it('过滤已下线模型或已失效的智能体', () => {
    const text = model(1, 'TEXT')
    const disabled = model(2, 'TEXT', false)
    const usable = { ...agent(1), textModelId: text.id }
    const missing = { ...agent(2), textModelId: disabled.id }
    const defaultModels = agent(3)
    expect(usableAgents([usable, missing, defaultModels], [text, disabled]).map((item) => item.id)).toEqual([1, 3])
  })
})
