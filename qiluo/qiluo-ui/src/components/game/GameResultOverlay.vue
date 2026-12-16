<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import type { ResultOutcome } from './gameResult'
import { ResultFx } from './gameResultFx'
import './GameResultOverlay.scss'

const props = withDefaults(defineProps<{
  outcome: ResultOutcome
  title?: string
  subtitle?: string
  reducedMotion?: boolean
  duration?: number
}>(), {
  title: '',
  subtitle: '',
  reducedMotion: false,
  duration: 0,
})

const emit = defineEmits<{ done: [] }>()

const DEFAULT_DURATION: Record<ResultOutcome, number> = { victory: 4400, defeat: 2800, draw: 3200 }
const FADE_MS = 360
const canvasEl = ref<HTMLCanvasElement>()
const leaving = ref(false)
const label = computed(() => props.title || (props.outcome === 'victory' ? '游戏胜利' : props.outcome === 'defeat' ? 'GAME OVER' : '平局'))
const kicker = computed(() => props.outcome === 'victory' ? 'VICTORY' : props.outcome === 'defeat' ? 'DEFEAT' : 'DRAW')

let fx: ResultFx | null = null
let closeTimer: ReturnType<typeof setTimeout> | undefined
let fadeTimer: ReturnType<typeof setTimeout> | undefined
let closing = false

function dismiss() {
  if (closing) return
  closing = true
  leaving.value = true
  if (closeTimer) {
    clearTimeout(closeTimer)
    closeTimer = undefined
  }
  fadeTimer = setTimeout(() => emit('done'), props.reducedMotion ? 0 : FADE_MS)
}

function arm(ms: number) {
  closeTimer = setTimeout(() => {
    closeTimer = undefined
    if (document.hidden) {
      arm(1200)
      return
    }
    dismiss()
  }, ms)
}

function onKey(event: KeyboardEvent) {
  if (event.key !== 'Escape') return
  event.preventDefault()
  event.stopPropagation()
  dismiss()
}

onMounted(() => {
  if (canvasEl.value) fx = ResultFx.start(canvasEl.value, props.outcome, { animate: !props.reducedMotion })
  arm(props.duration || DEFAULT_DURATION[props.outcome])
  window.addEventListener('keydown', onKey, true)
  window.addEventListener('pointerdown', dismiss)
})

onBeforeUnmount(() => {
  closing = true
  if (closeTimer) clearTimeout(closeTimer)
  if (fadeTimer) clearTimeout(fadeTimer)
  closeTimer = undefined
  fadeTimer = undefined
  fx?.stop()
  fx = null
  window.removeEventListener('keydown', onKey, true)
  window.removeEventListener('pointerdown', dismiss)
})
</script>

<template>
  <div
    class="ql-result-fx"
    :class="[`ql-result-fx--${outcome}`, { 'is-leaving': leaving, 'ql-reduced-motion': reducedMotion }]"
    :data-outcome="outcome"
    :data-motion="reducedMotion ? 'off' : 'on'"
    aria-hidden="true"
  >
    <canvas ref="canvasEl" class="ql-result-fx__canvas" />
    <div class="ql-result-fx__copy">
      <span class="ql-result-fx__kicker">{{ kicker }}</span>
      <strong class="ql-result-fx__title">{{ label }}</strong>
      <p v-if="subtitle" class="ql-result-fx__subtitle">{{ subtitle }}</p>
    </div>
    <span class="ql-result-fx__hint">点击任意处继续</span>
  </div>
</template>
