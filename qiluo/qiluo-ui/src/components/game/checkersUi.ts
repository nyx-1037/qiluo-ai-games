export interface CheckersPoint {
  row: number
  col: number
}

export const pointKey = (point: CheckersPoint) => `${point.row},${point.col}`

export const pathKey = (path: CheckersPoint[]) => path.map(pointKey).join('|')

export const samePoint = (left: CheckersPoint | undefined, right: CheckersPoint | undefined) =>
  !!left && !!right && left.row === right.row && left.col === right.col

export function pathStartsWith(path: CheckersPoint[], prefix: CheckersPoint[]) {
  return prefix.length <= path.length && prefix.every((point, index) => point.row === path[index]!.row && point.col === path[index]!.col)
}

export function legalPaths(actions: { path?: CheckersPoint[] }[]) {
  return actions.map((action) => action.path ?? []).filter((path) => path.length >= 2)
}

export function nextStepKeys(paths: CheckersPoint[][], draft: CheckersPoint[]) {
  const keys = new Set<string>()
  for (const path of paths) {
    if (!pathStartsWith(path, draft) || path.length <= draft.length) continue
    keys.add(pointKey(path[draft.length]!))
  }
  return keys
}

export function capturesOf(path: CheckersPoint[]) {
  const captures: CheckersPoint[] = []
  for (let index = 1; index < path.length; index += 1) {
    const from = path[index - 1]!
    const to = path[index]!
    if (Math.abs(to.row - from.row) === 2) captures.push({ row: (from.row + to.row) / 2, col: (from.col + to.col) / 2 })
  }
  return captures
}

export function draftIsComplete(paths: CheckersPoint[][], draft: CheckersPoint[]) {
  return draft.length >= 2 && paths.some((path) => pathStartsWith(path, draft) && path.length === draft.length)
}

/** 坐标标签：列字母在前、行号在后，与服务端记谱一致。 */
export const checkersPointLabel = (point: CheckersPoint) => `${String.fromCharCode(65 + point.col)}${point.row + 1}`

/** 中国跳棋六角星盘静态几何：17×17 网格中的 121 个有效洞位与双方起始三角，仅用于棋盘绘制。 */
const CN_STAR_SIZE = 17
const CN_STAR_CENTER = 8

function buildStarGeometry() {
  const valid = Array.from({ length: CN_STAR_SIZE }, () => Array<boolean>(CN_STAR_SIZE).fill(false))
  const hole = (q: number, r: number) => {
    const row = r + CN_STAR_CENTER
    const col = q + CN_STAR_CENTER
    if (row < 0 || row >= CN_STAR_SIZE || col < 0 || col >= CN_STAR_SIZE) return
    valid[row]![col] = true
  }
  for (let q = -4; q <= 4; q += 1) {
    for (let r = -4; r <= 4; r += 1) if (Math.abs(q + r) <= 4) hole(q, r)
  }
  const arm: [number, number][] = []
  for (let q = 5; q <= 8; q += 1) {
    for (let r = -4; r <= 4 - q; r += 1) arm.push([q, r])
  }
  let current = arm
  for (let index = 0; index < 6; index += 1) {
    for (const point of current) hole(point[0], point[1])
    current = current.map((point) => [-point[1], point[0] + point[1]])
  }
  const startA = arm.map((point) => ({ row: point[1] + CN_STAR_CENTER, col: point[0] + CN_STAR_CENTER }))
  const startB = startA.map((point) => ({ row: CN_STAR_SIZE - 1 - point.row, col: CN_STAR_SIZE - 1 - point.col }))
  return { valid, startA, startB }
}

const CN_STAR = buildStarGeometry()

export function checkersZones() {
  return {
    startA: CN_STAR.startA.map((point) => ({ ...point })),
    startB: CN_STAR.startB.map((point) => ({ ...point })),
  }
}

export function checkersHoles(): CheckersPoint[] {
  const holes: CheckersPoint[] = []
  for (let row = 0; row < CN_STAR_SIZE; row += 1) {
    for (let col = 0; col < CN_STAR_SIZE; col += 1) if (CN_STAR.valid[row]![col]) holes.push({ row, col })
  }
  return holes
}
