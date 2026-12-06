/** 大富翁环线默认格数；棋子动画只解释已确认位置，不参与规则判定。 */
export const MONOPOLY_TILES = 40

const normalize = (value: number, size: number) => ((Math.trunc(value) % size) + size) % size

/** 从 from 按格子顺序前进到 to，返回途经落点（不含起点、含终点）；原地不动返回空数组。 */
export function monopolyPath(from: number, to: number, size = MONOPOLY_TILES): number[] {
  const total = Math.max(1, Math.trunc(size) || MONOPOLY_TILES)
  const start = normalize(from, total)
  const end = normalize(to, total)
  const distance = (end - start + total) % total
  return Array.from({ length: distance }, (_, index) => (start + index + 1) % total)
}

/** 单步时长：起步略慢，随后逐步收紧到最短步长。 */
export function monopolyStepDuration(index: number, reducedMotion = false): number {
  if (reducedMotion) return 0
  return Math.max(70, 140 - Math.max(0, Math.trunc(index)) * 8)
}

/** 第 index 步开始前的累计延迟，供逐格动画排程；reducedMotion 时恒为 0。 */
export function monopolyStepDelay(index: number, reducedMotion = false): number {
  const steps = Math.max(0, Math.trunc(index))
  let delay = 0
  for (let step = 0; step < steps; step += 1) delay += monopolyStepDuration(step, reducedMotion)
  return delay
}
