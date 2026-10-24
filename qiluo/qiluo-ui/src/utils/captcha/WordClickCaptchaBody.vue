<script setup lang="ts">
// 文字点选验证码交互体（WORD_IMAGE_CLICK）
// 契约（1.5.2 StandardWordClickImageCaptchaGenerator）：背景图上叠加 6 个随机汉字
// （4 个目标 + 2 个干扰），templateImage 为提示条图（4 个目标字按序渲染，含干扰线）；
// 用户依次点击 4 个字，每次点击 push { x, y, t, type:'click' }，第 4 次点击后提交；
// 后端取轨迹中 type=click（忽略大小写）的点按序比对 x/y 百分比（容差约 ±半格宽），
// left/top 与滑动时长不参与校验，无轨迹形态限制
import type { ImageCaptchaVO } from '@/types/api'

const props = defineProps<{
  vo: ImageCaptchaVO
  state: 'idle' | 'success' | 'fail'
  checking: boolean
  generating: boolean
}>()

const emit = defineEmits<{
  submit: [pointJSON: string]
}>()

// 目标字数（1.5.2 checkClickCount 固定 4）
const TARGET_CLICKS = 4

const wrapRef = ref<HTMLDivElement | null>(null)
const displayW = ref(0) // 画布显示宽度（px）

// 已点击的点：显示坐标（标记定位）+ 原始坐标（提交换算）
interface ClickPoint {
  x: number
  y: number
  rawX: number
  rawY: number
  t: number
}
const clicks = ref<ClickPoint[]>([])
let startTime = 0

// 显示宽 → 原始像素换算比例
const scale = computed(() => {
  const bgW = props.vo.backgroundImageWidth ?? 0
  return bgW > 0 && displayW.value > 0 ? displayW.value / bgW : 1
})

// 点击满 4 次 / 校验中 / 已通过 / 生成中时锁定
const locked = computed(
  () => props.state === 'success' || props.checking || props.generating || clicks.value.length >= TARGET_CLICKS,
)

function onClick(e: PointerEvent) {
  if (locked.value || !props.vo.backgroundImage) return
  e.preventDefault()
  const rect = wrapRef.value?.getBoundingClientRect()
  if (!rect) return
  const x = e.clientX - rect.left
  const y = e.clientY - rect.top
  if (clicks.value.length === 0) startTime = Date.now()
  clicks.value.push({
    x,
    y,
    rawX: x / scale.value,
    rawY: y / scale.value,
    t: Date.now() - startTime,
  })
  if (clicks.value.length >= TARGET_CLICKS) {
    const pointJSON = JSON.stringify({
      bgImageWidth: props.vo.backgroundImageWidth,
      bgImageHeight: props.vo.backgroundImageHeight,
      templateImageWidth: props.vo.templateImageWidth ?? 0,
      templateImageHeight: props.vo.templateImageHeight ?? 0,
      startTime,
      stopTime: Date.now(),
      left: 0,
      top: 0,
      trackList: clicks.value.map((c) => ({ x: c.rawX, y: c.rawY, t: c.t, type: 'click' })),
    })
    emit('submit', pointJSON)
  }
}

// 换图复位（失败后 600ms 自动 regenerate，vo 变更即清空标记）
watch(
  () => props.vo,
  () => {
    clicks.value = []
    startTime = 0
  },
)

// ---- 生命周期 ----
let resizeObserver: ResizeObserver | null = null

onMounted(() => {
  resizeObserver = new ResizeObserver(() => {
    displayW.value = wrapRef.value?.clientWidth ?? 0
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
  <div class="word-click-captcha">
    <!-- 提示条：后端渲染的 4 个目标字（按点击顺序） -->
    <img v-if="vo.templateImage" class="click-tip" :src="vo.templateImage" draggable="false" alt="点选提示" />

    <!-- 点选区 -->
    <div ref="wrapRef" class="captcha-canvas" @pointerdown="onClick">
      <img class="captcha-bg" :src="vo.backgroundImage" draggable="false" alt="验证码背景" />
      <span
        v-for="(c, i) in clicks"
        :key="i"
        class="click-mark mono"
        :style="{ left: `${c.x - 10}px`, top: `${c.y - 10}px` }"
      >
        {{ i + 1 }}
      </span>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.word-click-captcha {
  width: 100%;
}

// 提示条：等比缩放居中（原始尺寸随字体渲染而定，限高避免挤压点选区）
.click-tip {
  display: block;
  max-width: 100%;
  max-height: 56px;
  margin: 0 auto 8px;
  border: 1px solid var(--ql-border);
  border-radius: var(--ql-radius);
  background: var(--ql-accent);
}

.captcha-canvas {
  position: relative;
  width: 100%;
  min-height: 120px;
  overflow: hidden;
  border: 1px solid var(--ql-border);
  border-radius: var(--ql-radius);
  background: var(--ql-accent);
  cursor: pointer;
  touch-action: none;
}

.captcha-bg {
  display: block;
  width: 100%;
}

// 点击序号标记：主题色圆点 + 白色序号（跟随 --ql-primary 主题切换）
.click-mark {
  position: absolute;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  font-size: 11px;
  font-weight: 700;
  color: #fff;
  pointer-events: none;
  border: 2px solid #fff;
  border-radius: 50%;
  background: var(--ql-primary, #4285f4);
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
