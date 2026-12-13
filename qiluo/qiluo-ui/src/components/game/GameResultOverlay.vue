<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { ResultOutcome } from './gameResult'
import { startResultFx, stopResultFx, type ResultFxHandle } from './gameResultFx'
import './GameResultOverlay.scss'

/** 纯展示结算浮层：文案与结果类型全部来自 props，不判定胜负、不请求接口。 */
const props = withDefaults(defineProps<{
  show: boolean
  outcome: ResultOutcome
  title: string
  detail?: string
  reducedMotion?: boolean
  /** 小标题可由调用方覆盖（例如“结算 · 未完成”）。 */
  eyebrow?: string
  /** 次要按钮文案；多人局使用“再匹配”。 */
  againLabel?: string
  /** 对手离场的胜利不播放庆祝特效。 */
  celebrate?: boolean
}>(), {
  detail: '',
  reducedMotion: false,
  eyebrow: '',
  againLabel: '再来一局',
  celebrate: true,
})

const emit = defineEmits<{ close: []; again: [] }>()

const EYEBROWS: Record<ResultOutcome, string> = {
  win: '结算 · 胜利',
  loss: '结算 · 失败',
  draw: '结算 · 平局',
  abandoned: '结算 · 已放弃',
}

const canvas = ref<HTMLCanvasElement>()
const fxEnabled = computed(() => props.show && props.outcome === 'win' && props.celebrate && !props.reducedMotion)
const eyebrow = computed(() => props.eyebrow || EYEBROWS[props.outcome])
let fx: ResultFxHandle | null = null

function stopFx() {
  stopResultFx(fx)
  fx = null
}

function startFx() {
  stopFx()
  if (!fxEnabled.value) return
  fx = startResultFx(canvas.value, props.outcome, { reducedMotion: props.reducedMotion })
}

onMounted(startFx)
watch(fxEnabled, (enabled) => { if (enabled) startFx(); else stopFx() }, { flush: 'post' })
onBeforeUnmount(stopFx)
</script>

<template>
  <Transition :css="!reducedMotion" name="ql-result-overlay">
    <div
      v-if="show"
      class="ql-result-overlay"
      :class="[`ql-result-overlay--${outcome}`, { 'ql-reduced-motion': reducedMotion }]"
      :data-outcome="outcome"
      :data-motion="reducedMotion ? 'off' : 'on'"
      role="dialog"
      :aria-label="title"
    >
      <canvas v-if="fxEnabled" ref="canvas" class="ql-result-overlay__fx" aria-hidden="true" />
      <div class="ql-result-overlay__card">
        <span class="ql-result-overlay__eyebrow">{{ eyebrow }}</span>
        <h2 class="ql-result-overlay__title">{{ title }}</h2>
        <p v-if="detail" class="ql-result-overlay__detail">{{ detail }}</p>
        <div class="ql-result-overlay__actions">
          <button type="button" class="ql-result-overlay__button" data-action="close" aria-label="关闭结算浮层，查看棋盘" @click="emit('close')">查看棋盘</button>
          <button type="button" class="ql-result-overlay__button ql-result-overlay__button--primary" data-action="again" :aria-label="againLabel" @click="emit('again')">{{ againLabel }}</button>
        </div>
      </div>
    </div>
  </Transition>
</template>
