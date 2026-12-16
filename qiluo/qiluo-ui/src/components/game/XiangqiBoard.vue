<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { GameAction } from '@/types/game'
import { useXiangqiInteraction, type XiangqiProps } from './XiangqiInteraction'
import { XiangqiPiece, xiangqiCols, xiangqiRows, xiangqiPoints, xiangqiMarks, xiangqiPosition,
  xiangqiViewPoint, xiangqiCoordinate, xiangqiPieceLabel } from './XiangqiArtwork'
import ChibiAvatar from './chibi/ChibiAvatar.vue'
import { assignSeatThemes, seatMood, seatThinking } from './chibi/chibiThemes'
import './Xiangqi.scss'

/** 纯 UI：只展示公开投影并发出已确认的意图，不访问 API 或实现象棋规则。 */
const props = defineProps<XiangqiProps>()
const emit = defineEmits<{ action: [value: GameAction] }>()
const { source, target, cursor, flipped, resignOpen, view, ready, waiting, interactive, candidates, canConfirm,
  valueAt, selected, previewed, legalTarget, clearSelection, choose, confirm, requestResign, confirmResign,
  navigate, status, selectionText } = useXiangqiInteraction(props, (action) => emit('action', action))
const boardEl = ref<HTMLElement>()
const resignButton = ref<HTMLButtonElement>()
const cancelResignButton = ref<HTMLButtonElement>()

/** 按屏幕顺序输出按钮，但 key、焦点和动作始终绑定稳定的服务端交点。 */
const cells = computed(() => xiangqiPoints.map((screen) => {
  const point = xiangqiViewPoint(screen, flipped.value)
  return { ...point, key: `${point.row}-${point.col}`, ...xiangqiPosition(point, flipped.value) }
}))
const lastPath = computed(() => {
  const move = view.value?.lastMove
  if (!move) return undefined
  return { from: xiangqiPosition({ row: move.fromRow, col: move.fromCol }, flipped.value),
    to: xiangqiPosition({ row: move.toRow, col: move.toCol }, flipped.value) }
})
const lastLabel = computed(() => {
  const move = view.value?.lastMove
  return move ? `${xiangqiCoordinate({ row: move.fromRow, col: move.fromCol })} → ${xiangqiCoordinate({ row: move.toRow, col: move.toCol })}` : '尚无行棋记录'
})
const bottomSeat = computed(() => flipped.value ? 1 : 0)
const seatThemes = computed(() => assignSeatThemes(props.seats, props.humanSeat))
const themeFor = (seat: number) => seatThemes.value[seat] ?? 'ocean'
const moodFor = (seat: number) => seatMood(props.state, seat)
const thinkingFor = (seat: number) => seatThinking(props.state, seat, props.humanSeat, !!props.readonly)
const seatName = (seat: number) => props.seats.find((item) => item.seat === seat)?.name || (seat === props.humanSeat ? '你' : '对手')
const seatLabel = (seat: number) => `${seat === 0 ? '红方' : '黑方'} · ${seatName(seat)}`
const checkLabel = computed(() => view.value?.check && [0, 1].includes(view.value.checkedSeat)
  ? `${view.value.checkedSeat === 0 ? '红方' : '黑方'}被将军` : '')
const captured = computed(() => {
  const counts = new Map<number, number>()
  for (const piece of view.value?.captured ?? []) if (piece) counts.set(piece, (counts.get(piece) ?? 0) + 1)
  return [...counts].map(([piece, count]) => ({ piece, count, label: xiangqiPieceLabel(piece) }))
})

/** 放大镜始终正向显示当前视角下的 3×3 邻域；虚影仅代表尚未提交的预览。 */
const loupe = computed(() => {
  const center = target.value ?? source.value
  if (!center) return []
  const screen = xiangqiViewPoint(center, flipped.value)
  return [-1, 0, 1].flatMap((row) => [-1, 0, 1].map((col) => ({ row: screen.row + row, col: screen.col + col })))
    .filter((point) => point.row >= 0 && point.row < 10 && point.col >= 0 && point.col < 9)
    .map((point) => {
      const actual = xiangqiViewPoint(point, flipped.value)
      return { ...actual, key: `${actual.row}-${actual.col}`, x: 81 + (point.col - screen.col) * 54,
        y: 81 + (point.row - screen.row) * 54, piece: valueAt(actual) }
    })
})

/** 原生按钮负责 Enter/空格；方向键仅移动焦点，Escape 撤销预选。 */
function keyboard(event: KeyboardEvent) {
  if (event.key === 'Escape' && interactive.value && !resignOpen.value && source.value) {
    event.preventDefault()
    event.stopPropagation()
    clearSelection()
    return
  }
  const point = navigate(event.key)
  if (!point) return
  event.preventDefault()
  boardEl.value?.querySelector<HTMLButtonElement>(`[data-cell="${point.row}-${point.col}"]`)?.focus()
}
function cancelResign() {
  resignOpen.value = false
}
// 等 DOM 更新解除触发按钮的 disabled 后再还焦；确认区不使用全局弹窗或事件。
watch(resignOpen, (open) => {
  if (open) cancelResignButton.value?.focus()
  else if (interactive.value) resignButton.value?.focus()
}, { flush: 'post' })
</script>

<template>
  <section class="ql-xiangqi" :class="{ 'xq-reduced-motion': reducedMotion }" aria-label="中国象棋棋盘" :aria-busy="waiting">
    <header class="ql-board-caption xq-caption">
      <div><strong>中国象棋</strong><span>{{ readonly ? '回放视角' : humanSeat === 0 ? '你执红棋' : humanSeat === 1 ? '你执黑棋' : '观战视角' }}</span></div>
      <button type="button" class="xq-button" data-action="flip" :disabled="!ready" :aria-pressed="flipped" @click="flipped = !flipped">翻转棋盘</button>
    </header>
    <p class="xq-status" role="status">{{ status }}</p>
    <template v-if="ready">
      <p v-if="checkLabel" class="xq-check" role="alert">将军 · {{ checkLabel }}<span v-if="!state.finished && !readonly">，请从服务端可走位置中应将。</span></p>
      <div class="xq-seat" :class="{ current: state.turn === 1 - bottomSeat && !state.finished }">
        <chibi-avatar :theme="themeFor(1 - bottomSeat)" :mood="moodFor(1 - bottomSeat)" :thinking="thinkingFor(1 - bottomSeat)" :interactive="!readonly" :reduced-motion="reducedMotion" :label="`戳一戳${seatName(1 - bottomSeat)}`" />
        <span>{{ seatLabel(1 - bottomSeat) }}</span>
      </div>
      <div class="xq-board-wrap ql-bt-lattice">
        <span class="ql-bt-stud xq-stud xq-stud--tl" aria-hidden="true" />
        <span class="ql-bt-stud xq-stud xq-stud--tr" aria-hidden="true" />
        <span class="ql-bt-stud xq-stud xq-stud--bl" aria-hidden="true" />
        <span class="ql-bt-stud xq-stud xq-stud--br" aria-hidden="true" />
        <div ref="boardEl" class="xq-surface" @keydown="keyboard">
        <!-- 九条竖线、十条横线、断河内线与双九宫均为原创矢量，不旋转棋字。 -->
        <svg viewBox="0 0 540 594" class="xq-board-svg" aria-hidden="true">
          <rect x="2" y="2" width="536" height="590" rx="8" class="xq-frame" />
          <rect x="40" y="40" width="460" height="514" rx="2" class="xq-outline" />
          <!-- 几何美学：角部扇形、河界色带与中央菱形徽记，全部位于格线之下。 -->
          <g class="xq-geo" aria-hidden="true">
            <rect x="44" y="44" width="452" height="506" rx="5" class="xq-geo-border" />
            <path d="M54 270 H486 V324 H54 Z" class="xq-geo-river" />
            <circle cx="270" cy="297" r="24" class="xq-geo-medallion" />
            <path d="M270 279 L288 297 L270 315 L252 297 Z" class="xq-geo-diamond" />
            <path d="M206 297 L214 289 L222 297 L214 305 Z M318 297 L326 289 L334 297 L326 305 Z" class="xq-geo-diamond xq-geo-diamond--sm" />
            <path d="M54 70 V54 H70 M486 70 V54 H470 M54 524 V540 H70 M486 524 V540 H470" class="xq-geo-corner" />
            <path d="M54 132 A78 78 0 0 1 132 54 L54 54 Z" class="xq-geo-fan" />
            <path d="M486 132 A78 78 0 0 0 408 54 L486 54 Z" class="xq-geo-fan" />
            <path d="M408 540 A78 78 0 0 0 486 462 L486 540 Z" class="xq-geo-fan" />
            <path d="M54 462 A78 78 0 0 0 132 540 L54 540 Z" class="xq-geo-fan" />
          </g>
          <g class="xq-lines">
            <path v-for="row in xiangqiRows" :key="`row-${row}`" :d="`M54 ${54 + row * 54}H486`" />
            <path v-for="col in xiangqiCols" :key="`col-${col}`" :d="col === 0 || col === 8 ? `M${54 + col * 54} 54V540` : `M${54 + col * 54} 54V270M${54 + col * 54} 324V540`" />
            <path d="M216 54L324 162M324 54L216 162M216 432L324 540M324 432L216 540" />
            <path v-for="mark in xiangqiMarks" :key="mark.key" :d="mark.d" />
          </g>
          <g class="xq-river"><text x="162" y="298">楚河</text><text x="378" y="298">汉界</text></g>
          <g class="xq-coordinates">
            <text v-for="col in xiangqiCols" :key="`top-${col}`" :x="54 + col * 54" y="22">{{ String.fromCharCode(65 + (flipped ? 8 - col : col)) }}</text>
            <text v-for="col in xiangqiCols" :key="`bottom-${col}`" :x="54 + col * 54" y="578">{{ String.fromCharCode(65 + (flipped ? 8 - col : col)) }}</text>
            <text v-for="row in xiangqiRows" :key="row" x="21" :y="54 + row * 54">{{ flipped ? 10 - row : row + 1 }}</text>
          </g>
          <g v-if="lastPath" class="xq-last-path">
            <path :d="`M${lastPath.from.x} ${lastPath.from.y}L${lastPath.to.x} ${lastPath.to.y}`" />
            <rect :x="lastPath.from.x - 5" :y="lastPath.from.y - 5" width="10" height="10" />
            <circle :cx="lastPath.to.x" :cy="lastPath.to.y" r="26" />
          </g>
          <g v-for="cell in cells" :key="cell.key">
            <xiangqi-piece v-if="valueAt(cell)" :piece="valueAt(cell)" :x="cell.x" :y="cell.y" />
            <circle v-if="interactive && !resignOpen && legalTarget(cell)" :cx="cell.x" :cy="cell.y" :r="valueAt(cell) ? 26 : 8" class="xq-legal" />
            <rect v-if="selected(cell)" :x="cell.x - 26" :y="cell.y - 26" width="52" height="52" rx="6" class="xq-selected" />
            <g v-if="previewed(cell)" class="xq-target">
              <circle :cx="cell.x" :cy="cell.y" r="26" />
              <text :x="cell.x + 20" :y="cell.y - 20">预</text>
            </g>
            <circle v-if="checkLabel && Math.abs(valueAt(cell)) === 1 && (valueAt(cell) > 0 ? 0 : 1) === view?.checkedSeat" :cx="cell.x" :cy="cell.y" r="27" class="xq-checked" />
          </g>
        </svg>
        <div class="xq-hit-grid" role="group" aria-label="方向键移动，空格或回车选子及预选目标，然后确认走子">
          <button v-for="cell in cells" :key="cell.key" type="button" class="xq-point" :data-cell="cell.key"
            :tabindex="cursor.row === cell.row && cursor.col === cell.col ? 0 : -1"
            :aria-label="`${xiangqiCoordinate(cell)}，${xiangqiPieceLabel(valueAt(cell))}${interactive && legalTarget(cell) ? '，可走位置' : ''}${previewed(cell) ? '，已预选目标' : ''}`"
            :aria-disabled="!interactive || resignOpen" :aria-pressed="selected(cell) || previewed(cell)"
            @click="choose(cell)" @focus="cursor = { row: cell.row, col: cell.col }" />
        </div>
        </div>
        <span class="ql-bt-plaque xq-plaque" aria-hidden="true">七洛 · 象棋</span>
      </div>
      <div class="xq-seat" :class="{ current: state.turn === bottomSeat && !state.finished }">
        <chibi-avatar :theme="themeFor(bottomSeat)" :mood="moodFor(bottomSeat)" :thinking="thinkingFor(bottomSeat)" :interactive="!readonly" :reduced-motion="reducedMotion" :label="`戳一戳${seatName(bottomSeat)}`" />
        <span>{{ seatLabel(bottomSeat) }}</span>
      </div>
      <div class="xq-record ql-panel">
        <p><strong>上一步</strong> {{ view?.notation || lastLabel }}<span v-if="view?.lastMove" class="ql-muted"> · {{ lastLabel }}</span></p>
        <p class="ql-muted">已行 {{ view?.ply ?? 0 }} 手<span v-if="state.finished && view?.endReason"> · {{ view.endReason }}</span></p>
        <div class="xq-captured" aria-label="已吃棋子">
          <strong>已吃棋子</strong><span v-if="!captured.length" class="ql-muted">暂无吃子</span>
          <span v-for="item in captured" :key="item.piece" :class="item.piece > 0 ? 'xq-red' : 'xq-black'">{{ item.label }} × {{ item.count }}</span>
        </div>
      </div>
      <!-- 大号候选按钮与放大镜提供小屏替代操作路径，点击仍只做预选。 -->
      <details v-if="source && interactive && !resignOpen && candidates.length" class="xq-targets" open>
        <summary>放大选点 · {{ candidates.length }} 个可走位置</summary>
        <div>
          <button v-for="move in candidates" :key="`${move.fromRow}-${move.fromCol}-${move.toRow}-${move.toCol}`" type="button" class="xq-button"
            :aria-pressed="previewed({ row: move.toRow, col: move.toCol })" @click="choose({ row: move.toRow, col: move.toCol })">
            {{ xiangqiCoordinate({ row: move.toRow, col: move.toCol }) }} · {{ valueAt({ row: move.toRow, col: move.toCol }) ? '吃' : '' }}{{ xiangqiPieceLabel(valueAt({ row: move.toRow, col: move.toCol })) }}
          </button>
        </div>
      </details>
      <div v-if="!readonly && !state.finished" class="ql-board-controls xq-controls">
        <div class="ql-point-preview">
          <svg v-if="source" viewBox="0 0 162 162" class="ql-point-loupe xq-loupe" role="img" :aria-label="`${selectionText}，周围放大预览，尚未提交`">
            <rect width="162" height="162" class="xq-loupe-bg" />
            <g v-for="cell in loupe" :key="cell.key">
              <path :d="`M${cell.x - 27} ${cell.y}h54M${cell.x} ${cell.y - 27}v54`" class="xq-lines" />
              <xiangqi-piece v-if="cell.piece" :piece="cell.piece" :x="cell.x" :y="cell.y" />
            </g>
            <xiangqi-piece v-if="target && !valueAt(target)" :piece="valueAt(source)" :x="81" :y="81" class="xq-ghost" />
            <rect x="55" y="55" width="52" height="52" rx="6" class="xq-selected" />
          </svg>
          <div aria-live="polite"><strong>{{ selectionText }}</strong><p class="ql-muted">先选子，再选目标；预览不会移动棋子。</p></div>
        </div>
        <div class="ql-actions">
          <button type="button" class="xq-button" :disabled="!source || !interactive || resignOpen" @click="clearSelection">取消预选</button>
          <button type="button" class="xq-button xq-primary" data-action="confirm" :disabled="!canConfirm" @click="confirm">{{ waiting ? '等待确认…' : '确认走子' }}</button>
          <button ref="resignButton" type="button" class="xq-button xq-danger" data-action="resign" :disabled="!interactive || resignOpen" @click="requestResign">认输</button>
        </div>
        <div v-if="resignOpen" class="xq-resign" role="alertdialog" aria-label="确认认输" @keydown.esc.stop.prevent="cancelResign">
          <p>确定认输吗？确认后将向服务端提交认输，本局结果由服务端确认。</p>
          <div class="ql-actions">
            <button ref="cancelResignButton" type="button" class="xq-button" @click="cancelResign">继续对局</button>
            <button type="button" class="xq-button xq-danger" data-action="confirm-resign" :disabled="!interactive" @click="confirmResign">确认认输</button>
          </div>
        </div>
      </div>
    </template>
  </section>
</template>
