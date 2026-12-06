/** 3D 骰子朝向与节奏；只把已确认点数转到正面，不生成点数。 */
export const DICE_ROLL_MS = 1150

/** 面 1..6 依次对应正面、背面、右、左、上、下；数值为把该面转到正面所需的立方体旋转角度（度）。 */
const ROTATIONS: readonly { x: number; y: number }[] = [
  { x: 0, y: 0 },
  { x: 0, y: 180 },
  { x: 0, y: -90 },
  { x: 0, y: 90 },
  { x: -90, y: 0 },
  { x: 90, y: 0 },
]

/** 归一到 1..6 的合法面；非法输入只做夹紧，不随机。 */
export function diceFace(value: number): number {
  const face = Math.trunc(Number(value))
  return Number.isFinite(face) ? Math.min(6, Math.max(1, face)) : 1
}

export function diceRotation(value: number): { x: number; y: number } {
  const rotation = ROTATIONS[diceFace(value) - 1]!
  return { x: rotation.x, y: rotation.y }
}

/** 翻滚动画时长；reducedMotion 时为 0，调用方据此直接定格。 */
export function diceMotionDuration(reducedMotion = false): number {
  return reducedMotion ? 0 : DICE_ROLL_MS
}
