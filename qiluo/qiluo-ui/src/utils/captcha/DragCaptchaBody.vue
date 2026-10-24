<script setup lang="ts">
// 拖拽类验证码交互体（SLIDER 拼图 / ROTATE 旋转 / CONCAT 滑动还原三变体共用）
// 交互与轨迹完全同构：按住滑块横拖，提交 (末点.x-首点.x)/bgImageWidth 百分比，后端 ±2% 容差
// （CONCAT 后端容差 5%）；差异仅在渲染层与位移映射：
// - SLIDER：拼图块 translateX，提交坐标 = 显示像素 / 缩放比（原始坐标）
// - ROTATE：后端预旋转 360°-目标×360°/bgW 的长条画布居中覆盖，前端旋转角 = 360°×拖动进度；
//   提交坐标线性映射整幅背景宽（进度×bgW，保证随机目标点必可达），命中时累计角度 ≡ 360°
// - CONCAT：按 data.randomY 裁剪顶部错位带为滑动层（同图 background-position-x 右移 + repeat 环绕），
//   右移 randomX 时错位缝复位；提交坐标映射同 SLIDER（randomX ∈ [bgW/8, bgW-bgW/5]，滑条可达）
// 后端 1.5.2 默认未装配轨迹形态校验（BasicCaptchaTrackValidator），位移拆分 / y 抖动仅作轨迹拟真防御
import type { CaptchaType, ImageCaptchaVO } from '@/types/api'

const props = defineProps<{
  vo: ImageCaptchaVO
  type: CaptchaType
  state: 'idle' | 'success' | 'fail'
  checking: boolean
  generating: boolean
}>()

const emit = defineEmits<{
  submit: [pointJSON: string]
  localFail: [text: string]
}>()

// 轨迹点（tianai ImageCaptchaTrack.Track：x/y/t 为浮点）
interface TrackPoint {
  x: number
  y: number
  t: number
  type: 'down' | 'move' | 'up'
}

const BTN_WIDTH = 40
// 拆分阈值：相邻轨迹点位移上限（预留后端若启用 50px 限制时的余量）
const MAX_STEP = 40

const wrapRef = ref<HTMLDivElement | null>(null)
const dragX = ref(0) // 滑块显示位移（px）
const displayW = ref(0) // 画布显示宽度（px）

// ---- 拖动过程数据（非响应式，避免渲染抖动） ----
let trail: TrackPoint[] = []
let startClientX = 0
let startClientY = 0
let startTime = 0
let lastRawX = 0
let lastRawY = 0
let dragging = false

// 显示宽 → 原始像素换算比例
const scale = computed(() => {
  const bgW = props.vo.backgroundImageWidth ?? 0
  return bgW > 0 && displayW.value > 0 ? displayW.value / bgW : 1
})

// 滑块位移上限：SLIDER 受拼图宽约束（拼图不出背景右缘）；ROTATE/CONCAT 仅受按钮宽度约束
const maxDragX = computed(() => {
  const byBtn = displayW.value - BTN_WIDTH
  if (props.type === 'SLIDER') {
    const pieceW = (props.vo.templateImageWidth ?? 0) * scale.value
    return Math.max(0, Math.min(byBtn, displayW.value - pieceW))
  }
  return Math.max(0, byBtn)
})

// 显示位移 → 提交用原始横坐标
// ROTATE：滑条全程线性映射整幅背景宽；SLIDER/CONCAT：按缩放比换算
function rawDxOf(dxPx: number) {
  const bgW = props.vo.backgroundImageWidth ?? 0
  if (props.type === 'ROTATE') {
    return maxDragX.value > 0 ? (dxPx / maxDragX.value) * bgW : 0
  }
  return dxPx / scale.value
}

// ROTATE 当前旋转角 = 360° × 拖动进度（与后端预旋转方向互补，命中时累计 ≡ 360°）
const rotateDeg = computed(() => {
  if (props.type !== 'ROTATE' || maxDragX.value <= 0) return 0
  return (dragX.value / maxDragX.value) * 360
})

// CONCAT 上带（错位滑动层）高度占比：randomY 为切缝原始纵坐标，上带高 = H - randomY
const concatBandPercent = computed(() => {
  const H = props.vo.backgroundImageHeight ?? 0
  const randomY = props.vo.data?.randomY
  if (props.type !== 'CONCAT' || !H || randomY == null || randomY <= 0 || randomY >= H) return null
  return ((H - randomY) / H) * 100
})

const concatLayerStyle = computed(() => {
  if (concatBandPercent.value == null) return {}
  return {
    height: `${concatBandPercent.value}%`,
    backgroundImage: `url("${props.vo.backgroundImage ?? ''}")`,
    backgroundPositionX: `${dragX.value}px`,
  }
})

const pieceStyle = computed(() => ({
  left: `${dragX.value}px`,
  width: `${(props.vo.templateImageWidth ?? 0) * scale.value}px`,
}))

const rotateStyle = computed(() => ({
  left: `${Math.max(0, (displayW.value - (props.vo.templateImageWidth ?? 0) * scale.value) / 2)}px`,
  transform: `rotate(${rotateDeg.value}deg)`,
}))

const barText = computed(() => {
  if (props.state === 'success') return '验证通过'
  if (props.checking) return '校验中…'
  const tips: Partial<Record<CaptchaType, string>> = {
    SLIDER: '按住滑块，拖动完成拼图',
    ROTATE: '按住滑块，拖动旋转复位',
    CONCAT: '按住滑块，拖动还原图片',
  }
  return tips[props.type] ?? '按住滑块，拖动完成验证'
})

// ---- 轨迹采集 ----
// y 与上一点完全相同时加 ±0.5px 抖动，位移超过 MAX_STEP 拆分中间点（轨迹拟真防御）
function appendTrail(rawX: number, rawY: number) {
  const t = Date.now() - startTime
  const dx = rawX - lastRawX
  const dy = rawY - lastRawY
  const steps = Math.max(1, Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)) / MAX_STEP))
  for (let i = 1; i <= steps; i++) {
    const x = lastRawX + (dx * i) / steps
    let y = lastRawY + (dy * i) / steps
    if (y === lastRawY) y += Math.random() - 0.5
    trail.push({ x, y, t, type: 'move' })
  }
  lastRawX = rawX
  lastRawY = rawY
}

function resetDrag() {
  dragging = false
  dragX.value = 0
  trail = []
}

function onPointerDown(e: PointerEvent) {
  if (!props.vo.backgroundImage || props.state === 'success' || props.checking || props.generating) return
  e.preventDefault()
  // 合成指针 / 降级环境下 setPointerCapture 会抛 NotFoundError，忽略即可：
  // capture 失败时 pointer 事件仍按默认冒泡路径派发，拖动功能不受影响
  try {
    ;(e.currentTarget as HTMLElement).setPointerCapture(e.pointerId)
  } catch {
    // NotFoundError：无活跃指针，忽略
  }
  dragging = true
  startClientX = e.clientX
  startClientY = e.clientY
  startTime = Date.now()
  lastRawX = 0
  lastRawY = 0
  trail = [{ x: 0, y: 0, t: 0, type: 'down' }]
}

function onPointerMove(e: PointerEvent) {
  if (!dragging) return
  const dxPx = Math.min(Math.max(0, e.clientX - startClientX), maxDragX.value)
  dragX.value = dxPx
  appendTrail(rawDxOf(dxPx), (e.clientY - startClientY) / scale.value)
}

function onPointerUp(e: PointerEvent) {
  if (!dragging) return
  const dxPx = Math.min(Math.max(0, e.clientX - startClientX), maxDragX.value)
  dragX.value = dxPx
  appendTrail(rawDxOf(dxPx), (e.clientY - startClientY) / scale.value)
  trail.push({ x: lastRawX, y: lastRawY, t: Date.now() - startTime, type: 'up' })
  dragging = false
  verify()
}

function onPointerCancel() {
  if (dragging) resetDrag()
}

// ---- 校验 ----
function verify() {
  const vo = props.vo
  const stopTime = Date.now()
  // 拖拽时长 <300ms 视为脚本行为，直接本地判失败（省一次必然失败的请求）
  if (stopTime - startTime < 300) {
    emit('localFail', '滑动太快，请重试')
    return
  }
  const pointJSON = JSON.stringify({
    bgImageWidth: vo.backgroundImageWidth,
    bgImageHeight: vo.backgroundImageHeight,
    templateImageWidth: vo.templateImageWidth ?? 0,
    templateImageHeight: vo.templateImageHeight ?? 0,
    startTime,
    stopTime,
    left: Math.round(lastRawX),
    top: Math.round(lastRawY),
    trackList: trail,
  })
  emit('submit', pointJSON)
}

// 换图 / 失败时复位拖动
watch(
  () => props.vo,
  () => resetDrag(),
)
watch(
  () => props.state,
  (s) => {
    if (s === 'fail') resetDrag()
  },
)

// ---- 生命周期 ----
let resizeObserver: ResizeObserver | null = null

onMounted(() => {
  resizeObserver = new ResizeObserver(() => {
    displayW.value = wrapRef.value?.clientWidth ?? 0
    // 尺寸变化时复位未完成的拖动，避免错位
    if (!dragging) dragX.value = 0
  })
  if (wrapRef.value) {
    resizeObserver.observe(wrapRef.value)
    displayW.value = wrapRef.value.clientWidth
  }
})

onUnmounted(() => {
  resizeObserver?.disconnect()
})
</script>

<template>
  <div class="drag-captcha">
    <!-- 画布区：背景 + 类型化移动层 -->
    <div ref="wrapRef" class="captcha-canvas">
      <img class="captcha-bg" :src="vo.backgroundImage" draggable="false" alt="验证码背景" />
      <!-- SLIDER：拼图块水平位移 -->
      <img
        v-if="type === 'SLIDER' && vo.templateImage"
        class="captcha-piece"
        :src="vo.templateImage"
        :style="pieceStyle"
        draggable="false"
        alt=""
      />
      <!-- ROTATE：预旋转长条画布居中覆盖，绕背景中心旋转 -->
      <img
        v-else-if="type === 'ROTATE' && vo.templateImage"
        class="captcha-piece"
        :src="vo.templateImage"
        :style="rotateStyle"
        draggable="false"
        alt=""
      />
      <!-- CONCAT：顶部错位带滑动层（同图右移 + 环绕），底带静止 -->
      <div v-else-if="type === 'CONCAT'" class="concat-layer" :style="concatLayerStyle" />
    </div>

    <!-- 滑动条 -->
    <div class="slider-track" :class="state">
      <button
        type="button"
        class="slider-btn"
        :disabled="state === 'success' || generating || checking"
        :style="{ left: `${dragX}px` }"
        @pointerdown="onPointerDown"
        @pointermove="onPointerMove"
        @pointerup="onPointerUp"
        @pointercancel="onPointerCancel"
      >
        <span class="btn-arrow mono">»</span>
      </button>
      <span class="slider-tip">{{ barText }}</span>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.drag-captcha {
  width: 100%;
}

// ---- 画布区 ----
.captcha-canvas {
  position: relative;
  width: 100%;
  min-height: 120px;
  overflow: hidden;
  border: 1px solid var(--ql-border);
  border-radius: var(--ql-radius);
  background: var(--ql-accent);
}

.captcha-bg {
  display: block;
  width: 100%;
}

.captcha-piece {
  position: absolute;
  top: 0;
  height: 100%;
  pointer-events: none;
}

// CONCAT：顶部错位带滑动层，尺寸/位移全走内联样式
// background-size 100% auto 保证与底图同尺寸对齐，repeat 提供右移环绕
.concat-layer {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  pointer-events: none;
  background-repeat: repeat;
  background-size: 100% auto;
}

// ---- 滑动条 ----
.slider-track {
  position: relative;
  display: flex;
  align-items: center;
  height: 36px;
  margin-top: 8px;
  overflow: hidden;
  border: 1px solid var(--ql-border);
  border-radius: var(--ql-radius);
  background: var(--ql-accent);
}

.slider-btn {
  position: absolute;
  top: 0;
  left: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 100%;
  color: #fff;
  cursor: grab;
  border: none;
  border-radius: var(--ql-radius);
  background: var(--ql-primary, #4285f4);
  touch-action: none;

  &:active {
    cursor: grabbing;
  }

  &:disabled {
    cursor: default;
    opacity: 0.85;
  }
}

.btn-arrow {
  font-size: 16px;
  font-weight: 700;
  letter-spacing: -2px;
}

.slider-tip {
  flex: 1;
  text-align: center;
  font-size: 12px;
  color: var(--ql-text-muted);
  pointer-events: none;
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
