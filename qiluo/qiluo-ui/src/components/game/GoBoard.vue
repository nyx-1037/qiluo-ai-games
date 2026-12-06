<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { GameAction } from '@/types/game'
import { goColumnLetter, goCoordinate, goStarPoints, useGoInteraction, type GoProps } from './GoInteraction'
import './Go.scss'

/** 纯 UI：只展示服务端投影并发出动作意图，不访问 API、localStorage 或实现围棋规则。 */
const props = defineProps<GoProps>()
const emit = defineEmits<{ action: [value: GameAction] }>()
const { view, size, cursor, resignOpen, feedback, ready, waiting, interactive, legalPoints, showLegal,
  valueAt, isLegal, isLast, isKo, territoryAt, seatName, place, pass, requestResign, confirmResign,
  cancelResign, navigate, status } = useGoInteraction(props, (action) => emit('action', action))
const boardEl = ref<HTMLElement>()
const resignButton = ref<HTMLButtonElement>()
const cancelResignButton = ref<HTMLButtonElement>()

/** 棋盘几何：屏幕坐标与命中层共用同一套步长，viewBox 自适应路数。 */
const unit = 40
const margin = 40
const span = computed(() => (size.value + 1) * unit)
const position = (index: number) => margin + index * unit
const indexes = computed(() => Array.from({ length: size.value }, (_, index) => index))
const stars = computed(() => goStarPoints(size.value))
const cells = computed(() => indexes.value.flatMap((row) => indexes.value.map((col) => ({
  row, col, key: `${row}-${col}`, x: position(col), y: position(row),
}))))
const stones = computed(() => cells.value.filter((cell) => valueAt(cell) !== 0)
  .map((cell) => ({ ...cell, stone: valueAt(cell) })))
const territories = computed(() => cells.value.filter((cell) => territoryAt(cell) !== 0)
  .map((cell) => ({ ...cell, owner: territoryAt(cell) })))
const legalMarks = computed(() => (showLegal.value
  ? cells.value.filter((cell) => valueAt(cell) === 0 && isLegal(cell)) : []))
const lastPoint = computed(() => {
  const last = view.value?.lastMove
  return last ? { x: position(last.col), y: position(last.row) } : undefined
})
const koPoint = computed(() => {
  const ko = view.value?.koPoint
  return ko && valueAt(ko) === 0 ? { x: position(ko.col), y: position(ko.row) } : undefined
})
/** 窄屏下每个交点至少保留 28px 等效热区，超出部分由横向滚动承载。 */
const surfaceStyle = computed(() => ({ minWidth: `${(size.value + 1) * 28}px` }))
const gridStyle = computed(() => ({
  inset: `${100 / (size.value + 1)}%`,
  gridTemplateColumns: `repeat(${size.value}, minmax(0, 1fr))`,
  gridTemplateRows: `repeat(${size.value}, minmax(0, 1fr))`,
}))

const captures = computed(() => [view.value?.captures?.[0] ?? 0, view.value?.captures?.[1] ?? 0])
const notation = computed(() => view.value?.notation || '')
const endReason = computed(() => (props.state.finished ? view.value?.endReason || '' : ''))
/** 终局数子文案在脚本内格式化，模板不依赖可选链收窄。 */
const scoreText = computed(() => {
  const score = view.value?.score
  return score ? { black: score.black.toFixed(1), white: score.white.toFixed(1), komi: score.komi.toFixed(1), result: score.result } : undefined
})
const caption = computed(() => `${props.readonly ? '回放视角' : props.humanSeat === 0 ? '你执黑棋' : props.humanSeat === 1 ? '你执白棋' : '观战视角'} · ${size.value} 路`)
const turnLabel = computed(() => (props.state.finished ? '终局' : props.state.turn === 0 ? '黑棋行棋' : props.state.turn === 1 ? '白棋行棋' : '等待同步'))
const hint = computed(() => {
  if (!interactive.value) return '等待服务端同步'
  return legalPoints.value.length ? `可落点 ${legalPoints.value.length} 处 · 点击高亮交点直接提交` : '服务端暂未提供合法落点'
})

/** 标签同时说明坐标、棋子、是否可落子与劫点，便于读屏与测试断言。 */
function label(cell: { row: number; col: number }) {
  const value = valueAt(cell)
  if (value) return `${goCoordinate(cell)} ${value === 1 ? '黑子' : '白子'}${isLast(cell) ? '，最后一手' : ''}`
  const parts = [`${goCoordinate(cell)} 空点`]
  if (showLegal.value && isLegal(cell)) parts.push('可落子')
  if (isKo(cell)) parts.push('打劫禁着')
  const owner = territoryAt(cell)
  if (owner) parts.push(owner === 1 ? '黑方领地' : '白方领地')
  return parts.join('，')
}

/** 原生按钮负责 Enter/空格；方向键仅移动焦点。 */
function keyboard(event: KeyboardEvent) {
  const point = navigate(event.key)
  if (!point) return
  event.preventDefault()
  boardEl.value?.querySelector<HTMLButtonElement>(`[data-cell="${point.row}-${point.col}"]`)?.focus()
}
// 等 DOM 更新解除触发按钮的 disabled 后再还焦；确认区不使用全局弹窗或事件。
watch(resignOpen, (open) => {
  if (open) cancelResignButton.value?.focus()
  else if (interactive.value) resignButton.value?.focus()
}, { flush: 'post' })
</script>

<template>
  <section class="ql-go" :class="{ 'go-reduced-motion': reducedMotion }" aria-label="围棋棋盘" :aria-busy="waiting">
    <header class="ql-board-caption go-caption">
      <div><strong>围棋</strong><span>{{ caption }}</span></div>
      <span class="ql-chip">{{ turnLabel }}</span>
    </header>
    <p class="go-status" role="status">{{ status }}</p>
    <template v-if="ready">
      <div class="go-scroll">
        <div ref="boardEl" class="go-surface" :style="surfaceStyle" @keydown="keyboard">
          <!-- 网格、星位、坐标、棋子与标记均为矢量绘制；颜色全部来自样式表变量。 -->
          <svg class="go-svg" :viewBox="`0 0 ${span} ${span}`" aria-hidden="true">
            <defs>
              <radialGradient id="ql-go-black" cx="35%" cy="30%" r="80%">
                <stop offset="0" class="go-stop go-black-hi" />
                <stop offset=".6" class="go-stop go-black-mid" />
                <stop offset="1" class="go-stop go-black-lo" />
              </radialGradient>
              <radialGradient id="ql-go-white" cx="35%" cy="30%" r="80%">
                <stop offset="0" class="go-stop go-white-hi" />
                <stop offset=".6" class="go-stop go-white-mid" />
                <stop offset="1" class="go-stop go-white-lo" />
              </radialGradient>
            </defs>
            <rect class="go-face" x="0" y="0" :width="span" :height="span" rx="6" />
            <g class="go-lines">
              <path v-for="index in indexes" :key="`h-${index}`" :d="`M${margin} ${position(index)}H${position(size - 1)}`" />
              <path v-for="index in indexes" :key="`v-${index}`" :d="`M${position(index)} ${margin}V${position(size - 1)}`" />
            </g>
            <g class="go-hoshi">
              <circle v-for="point in stars" :key="`${point.row}-${point.col}`" :cx="position(point.col)" :cy="position(point.row)" r="3.2" />
            </g>
            <g class="go-coords">
              <text v-for="col in indexes" :key="`c-${col}`" :x="position(col)" :y="margin / 2 + 3">{{ goColumnLetter(col) }}</text>
              <text v-for="row in indexes" :key="`r-${row}`" :x="margin / 2" :y="position(row) + 3">{{ row + 1 }}</text>
            </g>
            <g class="go-stones">
              <g v-for="cell in stones" :key="cell.key">
                <circle class="go-shadow" :cx="cell.x + 1.5" :cy="cell.y + 2.5" r="18" />
                <circle class="go-stone" :class="[cell.stone === 1 ? 'black' : 'white', { 'go-animate': !reducedMotion }]"
                  :cx="cell.x" :cy="cell.y" r="18" :fill="cell.stone === 1 ? 'url(#ql-go-black)' : 'url(#ql-go-white)'" />
              </g>
            </g>
            <g class="go-marks">
              <rect v-for="cell in territories" :key="`t-${cell.key}`" class="go-territory" :class="cell.owner === 1 ? 'black' : 'white'"
                :x="cell.x - 5" :y="cell.y - 5" width="10" height="10" />
              <circle v-if="lastPoint" class="go-last" :class="{ 'go-animate': !reducedMotion }" :cx="lastPoint.x" :cy="lastPoint.y" r="5" />
              <rect v-if="koPoint" class="go-ko" :x="koPoint.x - 9" :y="koPoint.y - 9" width="18" height="18" rx="3" />
              <circle v-for="cell in legalMarks" :key="`l-${cell.key}`" class="go-legal" :cx="cell.x" :cy="cell.y" r="6" />
            </g>
          </svg>
          <div class="go-hit-grid" :style="gridStyle" role="group" aria-label="方向键移动焦点，回车或空格落子">
            <button v-for="cell in cells" :key="cell.key" type="button" class="go-point" :data-cell="cell.key"
              :data-legal="showLegal && isLegal(cell) ? 'true' : undefined"
              :tabindex="cursor.row === cell.row && cursor.col === cell.col ? 0 : -1"
              :aria-label="label(cell)" :aria-disabled="!interactive || resignOpen || valueAt(cell) !== 0"
              @click="place(cell)" @focus="cursor = { row: cell.row, col: cell.col }" />
          </div>
        </div>
      </div>
      <div class="go-meta">
        <span>黑方 · {{ seatName(0) }} 提子 <strong>{{ captures[0] }}</strong></span>
        <span>白方 · {{ seatName(1) }} 提子 <strong>{{ captures[1] }}</strong></span>
        <span>手数 <strong>{{ view?.moveNumber ?? 0 }}</strong></span>
        <span>连续虚着 <strong>{{ view?.passes ?? 0 }}</strong></span>
        <span v-if="notation" class="go-notation">棋谱 <strong>{{ notation }}</strong></span>
        <span v-if="endReason">终局 · {{ endReason }}</span>
      </div>
      <div v-if="scoreText" class="go-score" role="status">
        <strong>黑 {{ scoreText.black }}</strong>
        <span>白 {{ scoreText.white }}</span>
        <span>贴目 {{ scoreText.komi }}</span>
        <span class="go-result">{{ scoreText.result }}</span>
      </div>
      <p v-if="feedback" class="go-feedback" role="alert">{{ feedback }}</p>
      <div v-if="!readonly && !state.finished" class="ql-board-controls go-controls">
        <div class="go-hint" aria-live="polite">
          <strong>{{ hint }}</strong>
          <p class="ql-muted">落子、提子、劫与终局数子均由服务端裁决。</p>
        </div>
        <div class="ql-actions">
          <button type="button" class="go-button" data-action="pass" :disabled="!interactive || resignOpen" @click="pass">虚着</button>
          <button ref="resignButton" type="button" class="go-button go-danger" data-action="resign" :disabled="!interactive || resignOpen" @click="requestResign">认输</button>
        </div>
        <div v-if="resignOpen" class="go-resign" role="alertdialog" aria-label="确认认输" @keydown.esc.stop.prevent="cancelResign">
          <p>确定认输吗？确认后将向服务端提交认输，本局结果由服务端确认。</p>
          <div class="ql-actions">
            <button ref="cancelResignButton" type="button" class="go-button" data-action="cancel-resign" @click="cancelResign">继续对局</button>
            <button type="button" class="go-button go-danger" data-action="confirm-resign" :disabled="!interactive" @click="confirmResign">确认认输</button>
          </div>
        </div>
      </div>
    </template>
  </section>
</template>
