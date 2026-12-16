import type { GameAgent, GameModel } from '@/types/game'

/** 随机抽选只使用仍能开局的智能体，避免抽到已下线模型导致表单校验失败。 */
export function usableAgents(agents: readonly GameAgent[], models: readonly GameModel[]): GameAgent[] {
  const validModel = (id: number | null | undefined, kind: GameModel['kind']) => id == null
    || models.some((model) => model.id === id && model.kind === kind && model.enabled)
  return agents.filter((agent) => agent.id != null && agent.name.trim().length > 0
    && validModel(agent.textModelId, 'TEXT') && validModel(agent.decisionModelId, 'DECISION'))
}

/** 从池中不重复抽取 count 位；池不足时只返回现有数量，不修改原数组。 */
export function sampleAgents<T>(pool: readonly T[], count: number, random: () => number = Math.random): T[] {
  const limit = Math.max(0, Math.min(count, pool.length))
  const items = [...pool]
  for (let i = items.length - 1; i > 0; i -= 1) {
    const j = Math.floor(random() * (i + 1))
    const current = items[i]!
    items[i] = items[j]!
    items[j] = current
  }
  return items.slice(0, limit)
}
