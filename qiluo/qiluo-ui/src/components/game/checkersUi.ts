import { computed, ref, watch } from 'vue'
import type { BoardPoint, GameAction, GameSeat, GameState } from '@/types/game'

/** 跳棋洞位/格点坐标，与服务端路径元素同形。 */
export type CheckersPoint = BoardPoint

/** 与 BoardStage 保持相同的公开输入；组件不拥有网络、轮询或游戏规则。 */
export interface CheckersProps {
  state: GameState
  seats: GameSeat[]
  humanSeat: number
  disabled?: boolean
  busy?: boolean
  readonly?: boolean
  reducedMotion?: boolean
}

/** 走子候选：路径已由服务端裁决，组件只做形状与边界校验。 */
export type CheckersMove = GameAction & { type: 'CHECKERS_MOVE'; path: CheckersPoint[] }

export const pointKey = (point: CheckersPoint) => `${point.row},${point.col}`
export const pathKey = (path: CheckersPoint[]) => path.map(pointKey).join('|')
export const samePoint = (left: CheckersPoint | undefined, right: CheckersPoint | undefined) =>
  !!left && !!right && left.row === right.row && left.col === right.col

/** 坐标标签：列字母在前、行号在后，与服务端记谱一致。 */
export const checkersPointLabel = (point: CheckersPoint) => `${String.fromCharCode(65 + point.col)}${point.row + 1}`
export const pathLabel = (path: CheckersPoint[]) => path.map(checkersPointLabel).join(' → ')

/** 只校验公开候选的形状和边界，不推导走法、吃子、升王或胜负。 */
export function isMove(action: GameAction, size: number): action is CheckersMove {
  if (action.type !== 'CHECKERS_MOVE' || !Array.isArray(action.path) || action.path.length < 2) return false
  return action.path.every((point) => !!point && Number.isInteger(point.row) && Number.isInteger(point.col)
    && point.row >= 0 && point.row < size && point.col >= 0 && point.col < size)
}

export function legalPaths(actions: GameAction[], size: number): CheckersPoint[][] {
  return actions.filter((action) => isMove(action, size)).map((action) => action.path)
}

export function pathStartsWith(path: CheckersPoint[], prefix: CheckersPoint[]) {
  return prefix.length <= path.length && prefix.every((point, index) => samePoint(path[index], point))
}

/** 当前草稿之后仍被服务端路径覆盖的落点集合；草稿为空时返回全部可选起点。 */
export function nextStepKeys(paths: CheckersPoint[][], draft: CheckersPoint[]) {
  const keys = new Set<string>()
  for (const path of paths) {
    if (!pathStartsWith(path, draft) || path.length <= draft.length) continue
    keys.add(pointKey(path[draft.length]!))
  }
  return keys
}

/** 草稿恰好等于某条服务端路径时才允许确认。 */
export function draftIsComplete(paths: CheckersPoint[][], draft: CheckersPoint[]) {
  return draft.length >= 2 && paths.some((path) => path.length === draft.length && pathStartsWith(path, draft))
}

/** 视角翻转只影响绘制与焦点移动，绝不改写提交坐标。 */
export function displayPoint(point: CheckersPoint, size: number, flipped: boolean): CheckersPoint {
  return flipped ? { row: size - 1 - point.row, col: size - 1 - point.col } : { row: point.row, col: point.col }
}

/** 以「格」为单位输出折线点串，供 viewBox 为 size×size 的叠加层使用。 */
export function pathPolyline(path: CheckersPoint[], size: number, flipped = false) {
  return path.map((point) => {
    const display = displayPoint(point, size, flipped)
    return `${display.col + 0.5},${display.row + 0.5}`
  }).join(' ')
}

/** 1/2 为普通子，3/4 为王棋；颜色编号等于所属席位加一。 */
export const pieceColor = (value: number) => (value > 2 ? value - 2 : value)
export const isKing = (value: number) => value > 2

/** 只维护路径草稿、焦点与在途锁；最终局面始终来自父级快照。 */
export function useCheckersInteraction(props: CheckersProps, emitAction: (action: GameAction) => void) {
  const draft = ref<CheckersPoint[]>([])
  const awaiting = ref(false)
  const feedback = ref('')

  const view = computed(() => props.state.checkers)
  const size = computed(() => view.value?.size ?? 0)
  const variant = computed(() => (view.value?.variant === 'INTL' ? 'INTL' : 'CN'))
  /** 国际跳棋席位零的棋子从上方出发，翻转后落在屏幕下方。 */
  const flipped = computed(() => variant.value === 'INTL' && props.humanSeat === 0)
  const valueAt = (point: CheckersPoint) => props.state.board?.[point.row]?.[point.col] ?? 0
  const ready = computed(() => {
    if (props.state.type !== 'CHECKERS' || !view.value || !props.state.board) return false
    const board = props.state.board
    if (!Number.isInteger(size.value) || size.value < 2 || size.value > 20) return false
    if (board.length !== size.value) return false
    const shaped = board.every((row) => Array.isArray(row) && row.length === size.value
      && row.every((value) => Number.isInteger(value) && value >= -1 && value <= 4))
    return shaped && board.some((row) => row.some((value) => value !== -1))
  })
  const waiting = computed(() => !!props.busy || awaiting.value)
  const interactive = computed(() => ready.value && !props.disabled && !waiting.value && !props.readonly
    && !props.state.finished && [0, 1].includes(props.humanSeat) && props.state.turn === props.humanSeat)
  const paths = computed(() => legalPaths(view.value?.legalMoves ?? [], size.value))
  const selected = computed(() => draft.value[0])
  const targets = computed(() => nextStepKeys(paths.value, draft.value))
  const draftKeys = computed(() => new Set(draft.value.map(pointKey)))
  const canConfirm = computed(() => interactive.value && draftIsComplete(paths.value, draft.value))
  const isTarget = (point: CheckersPoint) => targets.value.has(pointKey(point))
  const isDraftPoint = (point: CheckersPoint) => draftKeys.value.has(pointKey(point))
  const isSelected = (point: CheckersPoint) => samePoint(selected.value, point)
  const isOwn = (value: number) => value > 0 && pieceColor(value) === props.humanSeat + 1

  /** 中国跳棋以非 -1 的洞位为可停靠点，国际跳棋只有深色格可落子。 */
  const playable = (point: CheckersPoint) => {
    if (point.row < 0 || point.row >= size.value || point.col < 0 || point.col >= size.value) return false
    return variant.value === 'INTL' ? (point.row + point.col) % 2 === 1 : valueAt(point) !== -1
  }
  function firstPlayable(): CheckersPoint {
    for (let row = 0; row < size.value; row += 1) {
      for (let col = 0; col < size.value; col += 1) if (playable({ row, col })) return { row, col }
    }
    return { row: 0, col: 0 }
  }
  const cursor = ref<CheckersPoint>(firstPlayable())

  /** 取消只丢弃本地草稿，不修改服务端棋盘。 */
  function clear() {
    draft.value = []
    feedback.value = ''
  }

  /** 先选己方棋子，再沿服务端路径逐跳延长；点击本身绝不提交。 */
  function choose(point: CheckersPoint) {
    cursor.value = { row: point.row, col: point.col }
    if (!interactive.value) return
    feedback.value = ''
    if (isOwn(valueAt(point))) {
      if (!paths.value.some((path) => samePoint(path[0], point))) {
        clear()
        feedback.value = '该棋子当前没有服务端给出的合法走法。'
        return
      }
      draft.value = [{ row: point.row, col: point.col }]
      return
    }
    if (!draft.value.length) {
      feedback.value = '请先选择己方棋子。'
      return
    }
    if (!isTarget(point)) {
      feedback.value = '该位置不在服务端给出的可落点中，请选择高亮落点。'
      return
    }
    draft.value = [...draft.value, { row: point.row, col: point.col }]
  }

  /** 发送白名单字段，绝不复制候选上的其他属性，也不乐观移动棋子。 */
  function confirm() {
    if (!canConfirm.value) return
    awaiting.value = true
    emitAction({ type: 'CHECKERS_MOVE', path: draft.value.map((point) => ({ row: point.row, col: point.col })) })
  }

  /** 方向键按屏幕方向移动到下一个可停靠点；返回服务端坐标供 DOM 焦点定位。 */
  function navigate(key: string) {
    const offsets: Record<string, [number, number]> = { ArrowUp: [-1, 0], ArrowDown: [1, 0], ArrowLeft: [0, -1], ArrowRight: [0, 1] }
    const offset = offsets[key]
    if (!offset || !ready.value) return undefined
    const origin = displayPoint(cursor.value, size.value, flipped.value)
    let row = origin.row + offset[0]
    let col = origin.col + offset[1]
    while (row >= 0 && row < size.value && col >= 0 && col < size.value) {
      const point = displayPoint({ row, col }, size.value, flipped.value)
      if (playable(point)) {
        cursor.value = point
        return point
      }
      row += offset[0]
      col += offset[1]
    }
    return undefined
  }

  /** 只有实际局面/身份改变才清草稿；版本、对象身份和候选排列顺序不参与签名。 */
  watch(() => JSON.stringify([props.state.type, props.state.ruleVersion, props.state.board, props.state.turn,
    props.state.phase, props.state.finished, props.state.winner, view.value?.ply, props.humanSeat]), () => {
    clear()
    awaiting.value = false
  }, { flush: 'sync' })
  // 父级负责请求生命周期；失败后 busy 解除即可重新确认，不另设定时器。
  watch(() => props.busy, (busy, previous) => { if (previous && !busy) awaiting.value = false }, { flush: 'sync' })
  watch(() => props.state, () => { if (!props.busy) awaiting.value = false }, { flush: 'sync' })
  // 候选被服务端撤回时丢弃失效草稿，避免确认过期路径。
  watch(() => JSON.stringify(paths.value), () => {
    if (draft.value.length && !paths.value.some((path) => pathStartsWith(path, draft.value))) clear()
  }, { flush: 'sync' })

  const result = computed(() => {
    const winner = props.state.winner
    if (winner === props.humanSeat && [0, 1].includes(winner)) return '你获胜'
    if (winner === 1 - props.humanSeat && [0, 1].includes(winner)) return '对手获胜'
    return '对局已结束'
  })
  const status = computed(() => {
    if (!ready.value) return props.busy ? '正在载入棋盘…' : '暂无完整棋盘数据，请等待状态同步。'
    if (props.readonly) return `${props.state.finished ? result.value : '回放棋盘'} · 只读，不能操作。`
    if (props.state.finished) return `${result.value} · ${view.value?.endReason || '结果由服务端确认'}`
    if (waiting.value) return '正在提交或同步状态，请稍候…'
    if (props.state.turn !== props.humanSeat) return '对手回合，请等待 AI 行棋。'
    if (props.disabled) return '当前操作已锁定，请等待状态同步。'
    if (!paths.value.length) return '服务端暂未提供合法走法，请等待同步；本地不判定胜负。'
    return '轮到你行棋 · 选子 → 逐跳选落点 → 确认走子'
  })
  const selectionText = computed(() => {
    if (feedback.value) return feedback.value
    if (!draft.value.length) return '请选择己方棋子'
    const label = pathLabel(draft.value)
    return canConfirm.value ? `${label} · 可确认，共 ${draft.value.length - 1} 步` : `${label} · 请继续选择高亮落点`
  })

  return { draft, cursor, view, size, variant, flipped, ready, waiting, interactive, paths, selected, targets,
    canConfirm, valueAt, isOwn, playable, isTarget, isDraftPoint, isSelected, clear, choose, confirm, navigate,
    result, status, selectionText }
}
