import { h, type FunctionalComponent } from 'vue'

/** 坐标始终采用服务端行列；翻转仅用于视觉投影，不改变动作坐标。 */
export interface XiangqiPoint { row: number; col: number }
export const xiangqiRows = Array.from({ length: 10 }, (_, row) => row)
export const xiangqiCols = Array.from({ length: 9 }, (_, col) => col)
export const xiangqiPoints = xiangqiRows.flatMap((row) => xiangqiCols.map((col) => ({ row, col, key: `${row}-${col}` })))

/** 此映射是自身的逆运算，同时用于屏幕到棋盘和棋盘到屏幕的转换。 */
export function xiangqiViewPoint(point: XiangqiPoint, flipped: boolean): XiangqiPoint {
  return flipped ? { row: 9 - point.row, col: 8 - point.col } : { ...point }
}

/** SVG 采用 54 单位交点间距，为边缘棋子和移动端点击区域留下半格余量。 */
export function xiangqiPosition(point: XiangqiPoint, flipped: boolean) {
  const view = xiangqiViewPoint(point, flipped)
  return { x: 54 + view.col * 54, y: 54 + view.row * 54 }
}

/** 坐标标签不随视角重编号，确认栏与服务端动作始终指向同一交点。 */
export function xiangqiCoordinate(point: XiangqiPoint) {
  return `${String.fromCharCode(65 + point.col)}${point.row + 1}`
}

/** 红黑使用各自的传统刻字，避免仅依赖颜色区分阵营。 */
export function xiangqiGlyph(piece: number) {
  const glyphs = piece > 0 ? ['', '帅', '仕', '相', '马', '车', '炮', '兵'] : ['', '将', '士', '象', '馬', '車', '砲', '卒']
  return glyphs[Math.abs(piece)] ?? ''
}

export function xiangqiPieceLabel(piece: number) {
  return piece ? `${piece > 0 ? '红' : '黑'}${xiangqiGlyph(piece)}` : '空位'
}

/** 兵、炮初始定位花线；边线只画朝内一侧，不越出棋盘。 */
export const xiangqiMarks = [
  ...[2, 7].flatMap((row) => [1, 7].map((col) => ({ row, col }))),
  ...[3, 6].flatMap((row) => [0, 2, 4, 6, 8].map((col) => ({ row, col }))),
].map((point) => {
  const { x, y } = xiangqiPosition(point, false)
  const sides = point.col === 0 ? [1] : point.col === 8 ? [-1] : [-1, 1]
  const d = sides.flatMap((side) => [-1, 1].map((vertical) =>
    `M${x + side * 4} ${y + vertical * 12}v${-vertical * 8}h${side * 8}`)).join(' ')
  return { key: `${point.row}-${point.col}`, d }
})

/** 原创 SVG 棋子：偏移底圈表达轻厚度，双圈与刻字保持正面，不倾斜操作平面。 */
export const XiangqiPiece: FunctionalComponent<{ piece: number; x?: number; y?: number }> = (props) => h('g', {
  class: ['xq-piece', props.piece > 0 ? 'xq-red' : 'xq-black'],
  transform: `translate(${props.x ?? 0} ${props.y ?? 0})`,
  'aria-hidden': 'true',
}, [
  h('circle', { cy: 3, r: 23, class: 'xq-piece-base' }),
  h('circle', { r: 23, class: 'xq-piece-face' }),
  h('circle', { r: 19, class: 'xq-piece-ring' }),
  h('text', { y: 2.5, class: 'xq-piece-engraving' }, xiangqiGlyph(props.piece)),
  h('text', { y: 1 }, xiangqiGlyph(props.piece)),
])
// 声明运行时 props，避免坐标作为未知 HTML 属性透传到 SVG 根节点。
XiangqiPiece.props = ['piece', 'x', 'y']
