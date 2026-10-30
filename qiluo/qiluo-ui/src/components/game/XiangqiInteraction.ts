import { computed, ref, watch } from 'vue'
import type { GameAction, GameSeat, GameState } from '@/types/game'
import { xiangqiCoordinate, xiangqiPieceLabel, xiangqiViewPoint, type XiangqiPoint } from './XiangqiArtwork'

/** 与 BoardStage 保持相同的公开输入；组件不拥有网络、轮询或游戏规则。 */
export interface XiangqiProps {
  state: GameState
  seats: GameSeat[]
  humanSeat: number
  disabled?: boolean
  busy?: boolean
  readonly?: boolean
  reducedMotion?: boolean
}

type XiangqiMove = GameAction & { type: 'XIANGQI_MOVE'; fromRow: number; fromCol: number; toRow: number; toCol: number }
const samePoint = (a: XiangqiPoint | undefined, b: XiangqiPoint) => a?.row === b.row && a.col === b.col

/** 仅校验公开候选的形状和边界，不推导走法、将军或胜负。 */
function isMove(action: GameAction): action is XiangqiMove {
  return action.type === 'XIANGQI_MOVE'
    && [action.fromRow, action.toRow].every((value) => Number.isInteger(value) && value! >= 0 && value! < 10)
    && [action.fromCol, action.toCol].every((value) => Number.isInteger(value) && value! >= 0 && value! < 9)
}

/** 只维护预选、视角和确认窗口；所有最终状态均来自父级快照。 */
export function useXiangqiInteraction(props: XiangqiProps, emitAction: (action: GameAction) => void) {
  const source = ref<XiangqiPoint>()
  const target = ref<XiangqiPoint>()
  const cursor = ref<XiangqiPoint>({ row: 9, col: 4 })
  const flipped = ref(props.humanSeat === 1)
  const resignOpen = ref(false)
  const awaiting = ref(false)
  const feedback = ref('')
  const view = computed(() => props.state.xiangqi)
  const valueAt = (point: XiangqiPoint) => props.state.board?.[point.row]?.[point.col] ?? 0
  const ready = computed(() => props.state.type === 'XIANGQI' && !!view.value
    && props.state.board?.length === 10
    && props.state.board.every((row) => row.length === 9 && row.every((piece) => Number.isInteger(piece) && Math.abs(piece) <= 7))
    && props.state.board.some((row) => row.some((piece) => piece !== 0)))
  const waiting = computed(() => !!props.busy || awaiting.value)
  const interactive = computed(() => ready.value && !props.disabled && !waiting.value && !props.readonly
    && !props.state.finished && [0, 1].includes(props.humanSeat) && props.state.turn === props.humanSeat)
  const legalMoves = computed(() => (view.value?.legalMoves ?? []).filter(isMove))
  const candidates = computed(() => source.value ? legalMoves.value.filter((action) =>
    action.fromRow === source.value!.row && action.fromCol === source.value!.col) : [])
  const pending = computed(() => candidates.value.find((action) => target.value
    && action.toRow === target.value.row && action.toCol === target.value.col))
  const selected = (point: XiangqiPoint) => samePoint(source.value, point)
  const previewed = (point: XiangqiPoint) => samePoint(target.value, point)
  const legalTarget = (point: XiangqiPoint) => candidates.value.some((action) => action.toRow === point.row && action.toCol === point.col)
  const canConfirm = computed(() => interactive.value && !resignOpen.value && !!pending.value)

  /** 取消只撤销本地预选，不修改服务端棋盘。 */
  function clearSelection() {
    source.value = undefined
    target.value = undefined
    feedback.value = ''
  }

  /** 首次选择己方棋子，再从当前服务端候选选择目标；点击不能直接提交。 */
  function choose(point: XiangqiPoint) {
    cursor.value = { ...point }
    if (!interactive.value || resignOpen.value) return
    feedback.value = ''
    if (source.value && legalTarget(point)) {
      target.value = { ...point }
      return
    }
    target.value = undefined
    const piece = valueAt(point)
    if (piece && (piece > 0 ? 0 : 1) === props.humanSeat) {
      source.value = { ...point }
    } else {
      feedback.value = source.value ? '该位置不在服务端可走位置中，请重新选择。' : '请先选择己方棋子。'
    }
  }

  /** 发送白名单字段，绝不复制候选上潜在的其他属性，也不乐观移动棋子。 */
  function confirm() {
    if (!canConfirm.value || !pending.value) return
    const { fromRow, fromCol, toRow, toCol } = pending.value
    awaiting.value = true
    emitAction({ type: 'XIANGQI_MOVE', fromRow, fromCol, toRow, toCol })
  }

  /** 认输独立于走子候选，但同样受回合和请求在途锁保护。 */
  function requestResign() {
    if (interactive.value) resignOpen.value = true
  }
  function confirmResign() {
    if (!interactive.value || !resignOpen.value) return
    resignOpen.value = false
    awaiting.value = true
    emitAction({ type: 'XIANGQI_RESIGN' })
  }

  /** 方向键按屏幕方向移动；返回服务端坐标供 DOM 焦点定位。 */
  function navigate(key: string) {
    const offsets: Record<string, [number, number]> = { ArrowUp: [-1, 0], ArrowDown: [1, 0], ArrowLeft: [0, -1], ArrowRight: [0, 1] }
    const offset = offsets[key]
    if (!offset) return undefined
    const point = xiangqiViewPoint(cursor.value, flipped.value)
    cursor.value = xiangqiViewPoint({ row: Math.max(0, Math.min(9, point.row + offset[0])), col: Math.max(0, Math.min(8, point.col + offset[1])) }, flipped.value)
    return cursor.value
  }

  /** 只有实际局面/身份改变才清预选；版本、对象身份和候选排列顺序不参与签名。 */
  watch(() => JSON.stringify([props.state.type, props.state.ruleVersion, props.state.board, props.state.turn,
    props.state.phase, props.state.finished, props.state.winner, view.value?.ply, props.humanSeat]), () => {
    clearSelection()
    resignOpen.value = false
    awaiting.value = false
  }, { flush: 'sync' })
  // 候选撤销时只撤销失效目标，保持仍可浏览的已选棋子。
  watch(pending, (move) => { if (!move) target.value = undefined }, { flush: 'sync' })
  // 父级负责请求生命周期；失败后 busy 解除，允许重新确认，不另设定时器。
  watch(() => props.busy, (busy, previous) => { if (previous && !busy) awaiting.value = false }, { flush: 'sync' })
  watch(() => props.state, () => { if (!props.busy) awaiting.value = false }, { flush: 'sync' })
  watch(() => props.humanSeat, (seat) => {
    flipped.value = seat === 1
    cursor.value = { row: seat === 1 ? 0 : 9, col: 4 }
  }, { immediate: true })
  watch(() => props.readonly, (readonly) => { if (readonly) resignOpen.value = false })

  const result = computed(() => props.state.winner === 0 ? '红方获胜' : props.state.winner === 1 ? '黑方获胜' : '对局已结束')
  const status = computed(() => {
    if (!ready.value) return props.busy ? '正在载入棋盘…' : '暂无完整棋盘数据，请等待状态同步。'
    if (props.readonly) return `${props.state.finished ? result.value : '回放棋盘'} · 只读，不能操作。`
    if (props.state.finished) return `${result.value} · ${view.value?.endReason || '结果由服务端确认'}`
    if (waiting.value) return '正在提交或同步状态，请稍候…'
    if (props.state.turn !== props.humanSeat) return '对手回合，请等待 AI 行棋。'
    if (props.disabled) return '当前操作已锁定，请等待状态同步。'
    if (!legalMoves.value.length) return '服务端暂未提供可走位置，请等待同步；本地不判定胜负。'
    return '轮到你行棋 · 选子 → 预览 → 确认'
  })
  const selectionText = computed(() => {
    if (feedback.value) return feedback.value
    if (!source.value) return '请选择己方棋子'
    const origin = `${xiangqiPieceLabel(valueAt(source.value))} ${xiangqiCoordinate(source.value)}`
    if (!target.value) return `${origin} · ${candidates.value.length ? '请选择可走位置' : '服务端暂无该棋子的可走位置'}`
    return `${origin} → ${xiangqiCoordinate(target.value)}${valueAt(target.value) ? ` · 将吃${xiangqiPieceLabel(valueAt(target.value))}` : ''}`
  })
  return { source, target, cursor, flipped, resignOpen, view, ready, waiting, interactive, candidates, canConfirm,
    valueAt, selected, previewed, legalTarget, clearSelection, choose, confirm, requestResign, confirmResign, navigate, status, selectionText }
}
