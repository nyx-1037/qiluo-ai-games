import { computed, ref, watch } from 'vue'
import type { BoardPoint, GameAction, GameSeat, GameState } from '@/types/game'

/** 与 BoardStage 保持相同的公开输入；组件不拥有网络、轮询或围棋规则。 */
export interface GoProps {
  state: GameState
  seats: GameSeat[]
  humanSeat: number
  disabled?: boolean
  busy?: boolean
  readonly?: boolean
  reducedMotion?: boolean
}

const SIZES: readonly number[] = [9, 13, 19]
const OFFSETS: Record<string, [number, number]> = { ArrowUp: [-1, 0], ArrowDown: [1, 0], ArrowLeft: [0, -1], ArrowRight: [0, 1] }

/** 列字母跳过 I，与服务端棋谱坐标保持一致。 */
export const goColumnLetter = (col: number) => String.fromCharCode(65 + col + (col >= 8 ? 1 : 0))
export const goCoordinate = (point: BoardPoint) => `${goColumnLetter(point.col)}${point.row + 1}`

/** 星位只是棋盘绘制几何，不参与任何规则判断。 */
export function goStarPoints(size: number): BoardPoint[] {
  if (size === 9) return [[2, 2], [2, 6], [4, 4], [6, 2], [6, 6]].map(([row, col]) => ({ row: row!, col: col! }))
  if (size === 13) return [[3, 3], [3, 9], [6, 6], [9, 3], [9, 9]].map(([row, col]) => ({ row: row!, col: col! }))
  return [3, 9, 15].flatMap((row) => [3, 9, 15].map((col) => ({ row, col })))
}

/** 仅校验公开候选的形状和边界，不推导气、提子、劫或胜负。 */
function inBoard(point: BoardPoint | null | undefined, size: number): point is BoardPoint {
  return !!point && Number.isInteger(point.row) && Number.isInteger(point.col)
    && point.row >= 0 && point.row < size && point.col >= 0 && point.col < size
}

/** 只维护光标、确认窗口与本地提示；所有局面与合法性均来自父级快照。 */
export function useGoInteraction(props: GoProps, emitAction: (action: GameAction) => void) {
  const view = computed(() => props.state.go)
  const size = computed(() => view.value?.size ?? 9)
  const board = computed(() => props.state.board ?? [])
  const cursor = ref<BoardPoint>({ row: Math.floor((size.value - 1) / 2), col: Math.floor((size.value - 1) / 2) })
  const resignOpen = ref(false)
  const awaiting = ref(false)
  const feedback = ref('')

  const ready = computed(() => props.state.type === 'GO' && !!view.value && SIZES.includes(size.value)
    && board.value.length === size.value
    && board.value.every((row) => row.length === size.value && row.every((stone) => stone === 0 || stone === 1 || stone === 2)))
  const myTurn = computed(() => !props.state.finished && (props.humanSeat === 0 || props.humanSeat === 1)
    && props.state.turn === props.humanSeat)
  const waiting = computed(() => !!props.busy || awaiting.value)
  const interactive = computed(() => ready.value && myTurn.value && !props.disabled && !props.readonly && !waiting.value)
  const legalPoints = computed(() => (view.value?.legalPoints ?? []).filter((point) => inBoard(point, size.value)))
  const legalKeys = computed(() => new Set(legalPoints.value.map((point) => `${point.row}-${point.col}`)))
  const showLegal = computed(() => ready.value && myTurn.value && legalPoints.value.length > 0)

  const valueAt = (point: BoardPoint) => board.value[point.row]?.[point.col] ?? 0
  const isLegal = (point: BoardPoint) => legalKeys.value.has(`${point.row}-${point.col}`)
  const isLast = (point: BoardPoint) => view.value?.lastMove?.row === point.row && view.value?.lastMove?.col === point.col
  const isKo = (point: BoardPoint) => valueAt(point) === 0
    && view.value?.koPoint?.row === point.row && view.value?.koPoint?.col === point.col
  const territoryAt = (point: BoardPoint) => (valueAt(point) === 0 ? view.value?.territory?.[point.row]?.[point.col] ?? 0 : 0)
  const seatName = (seat: number) => props.seats.find((item) => item.seat === seat)?.name
    || (seat === props.humanSeat ? '你' : '对手')

  /** 点击合法点直接提交意图；不在服务端候选内只给本地提示，绝不自行补算规则。 */
  function place(point: BoardPoint) {
    cursor.value = { row: point.row, col: point.col }
    if (!interactive.value || resignOpen.value) return
    if (valueAt(point) !== 0) {
      feedback.value = '该点已有棋子，请选择空点。'
      return
    }
    if (!isLegal(point)) {
      feedback.value = isKo(point) ? '该点为打劫禁着，服务端未列入合法落点。' : '该点不在服务端给出的合法落点中，本地不判定规则。'
      return
    }
    feedback.value = ''
    awaiting.value = true
    emitAction({ type: 'GO_PLACE', row: point.row, col: point.col })
  }

  function pass() {
    if (!interactive.value || resignOpen.value) return
    feedback.value = ''
    awaiting.value = true
    emitAction({ type: 'GO_PASS' })
  }

  /** 认输独立于落点候选，但同样受回合和请求在途锁保护。 */
  function requestResign() {
    if (interactive.value) resignOpen.value = true
  }
  function confirmResign() {
    if (!interactive.value || !resignOpen.value) return
    resignOpen.value = false
    awaiting.value = true
    emitAction({ type: 'GO_RESIGN' })
  }
  function cancelResign() {
    resignOpen.value = false
  }

  /** 方向键按屏幕方向移动；返回服务端坐标供 DOM 焦点定位。 */
  function navigate(key: string) {
    const offset = OFFSETS[key]
    if (!offset) return undefined
    cursor.value = {
      row: Math.min(size.value - 1, Math.max(0, cursor.value.row + offset[0])),
      col: Math.min(size.value - 1, Math.max(0, cursor.value.col + offset[1])),
    }
    return cursor.value
  }

  /** 只有实际局面/身份改变才清本地提示；版本和候选排列顺序不参与签名。 */
  watch(() => JSON.stringify([props.state.type, props.state.ruleVersion, props.state.board, props.state.turn,
    props.state.phase, props.state.finished, props.state.winner, view.value?.moveNumber, view.value?.lastMove,
    view.value?.legalPoints?.length, props.humanSeat]), () => {
    feedback.value = ''
    resignOpen.value = false
    awaiting.value = false
  }, { flush: 'sync' })
  // 父级负责请求生命周期；失败后 busy 解除，允许重新提交，不另设定时器。
  watch(() => props.busy, (busy, previous) => { if (previous && !busy) awaiting.value = false }, { flush: 'sync' })
  watch(() => props.state, () => { if (!props.busy) awaiting.value = false }, { flush: 'sync' })
  watch(() => props.readonly, (readonly) => { if (readonly) resignOpen.value = false })
  watch(size, (next) => {
    cursor.value = { row: Math.floor((next - 1) / 2), col: Math.floor((next - 1) / 2) }
  })

  const result = computed(() => (props.state.winner === 0 ? '黑方获胜' : props.state.winner === 1 ? '白方获胜' : '对局已结束'))
  const status = computed(() => {
    if (!ready.value) return props.busy ? '正在载入棋盘…' : '暂无完整棋盘数据，请等待状态同步。'
    if (props.readonly) return `${props.state.finished ? result.value : '回放棋盘'} · 只读，不能操作。`
    if (props.state.finished) return `${result.value} · ${view.value?.endReason || '结果由服务端确认'}`
    if (waiting.value) return '正在提交或同步状态，请稍候…'
    if (props.state.turn !== props.humanSeat) return '对手回合，请等待 AI 行棋。'
    if (props.disabled) return '当前操作已锁定，请等待状态同步。'
    if (!legalPoints.value.length) return '服务端暂未提供合法落点，请等待同步；本地不判定规则。'
    return `轮到你落子 · 共 ${legalPoints.value.length} 个服务端合法落点`
  })

  return { view, size, board, cursor, resignOpen, awaiting, feedback, ready, myTurn, waiting, interactive,
    legalPoints, showLegal, valueAt, isLegal, isLast, isKo, territoryAt, seatName, place, pass, requestResign,
    confirmResign, cancelResign, navigate, result, status }
}
