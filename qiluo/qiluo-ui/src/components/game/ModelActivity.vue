<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, ref, watch } from 'vue'
import { NButton } from 'naive-ui'
import type { AiMode, GameJob } from '@/types/game'
import type { AdventureContent } from '@/types/adventure'
import './ModelActivity.scss'

const props = defineProps<{
  job?: GameJob | null
  elapsed?: number
  narrative?: AdventureContent | null
  reducedMotion?: boolean
  debug?: boolean
  debugTarget?: HTMLElement | string
  canConfigure?: boolean
  matchMode?: AiMode
  matchReasoningEffort?: string
  matchThinkingEnabled?: boolean
}>()
const emit = defineEmits<{ configure: [] }>()

const effortLabels: Record<string, string> = { none: '不推理', minimal: '极简', low: '轻量', medium: '均衡', high: '深入' }
const effortText = (level: string) => {
  const label = effortLabels[level]
  return label ? `${label}（${level}）` : level
}
const pendingPhases = ['QUEUED', 'ANALYZING', 'DECIDING']
const phaseLabels: Record<string, string> = {
  QUEUED: '等待执行',
  ANALYZING: '文本模型分析',
  DECIDING: '决策模型选择',
  COMPLETED: '本回合已完成',
  FALLBACK: '本地策略接管',
  CANCELLED: '任务已取消',
}
const waiting = computed(() => !!props.job && pendingPhases.includes(props.job.phase))
const adventureMode = computed(() => props.narrative !== undefined)
const narrativeText = computed(() => props.narrative?.source === 'MODEL' ? props.narrative.text : '')
const seconds = computed(() => {
  if (!props.job) return 0
  const ms = waiting.value ? Math.max(props.elapsed ?? 0, props.job.elapsedMs) : props.job.elapsedMs
  return Math.max(0, Math.floor(ms / 1000))
})
const phaseLabel = computed(() => (props.job ? phaseLabels[props.job.phase] ?? props.job.phase : ''))
const showAdjust = computed(() => !adventureMode.value && !!props.matchMode && props.matchMode !== 'DECISION_ONLY')
const matchThought = computed(() => {
  const list: string[] = []
  if (props.matchReasoningEffort) list.push(`推理强度 · ${effortText(props.matchReasoningEffort)}`)
  if (props.matchThinkingEnabled) list.push('思考 · 开')
  if (!props.matchReasoningEffort && !props.matchThinkingEnabled) return '跟随模型'
  return list.join(' · ')
})

/** 公开正文打字机：仅对已保存的模型正文做逐字展示，减少动画时直接完整显示。 */
const shown = ref(0)
let timer: ReturnType<typeof setInterval> | undefined
const displayNarrative = computed(() => narrativeText.value.slice(0, shown.value))
function stopTyping() {
  if (timer) clearInterval(timer)
  timer = undefined
}
function replayNarrative() {
  stopTyping()
  const full = narrativeText.value
  if (!full || props.reducedMotion) { shown.value = full.length; return }
  if (shown.value > full.length || !full.startsWith(full.slice(0, shown.value))) shown.value = 0
  if (shown.value >= full.length) return
  timer = setInterval(() => {
    if (shown.value >= full.length) { stopTyping(); return }
    shown.value = Math.min(full.length, shown.value + Math.max(1, Math.ceil((full.length - shown.value) / 60)))
  }, 24)
}
watch([narrativeText, () => props.reducedMotion], replayNarrative, { immediate: true })
onActivated(() => { if (props.reducedMotion) shown.value = narrativeText.value.length })
onDeactivated(stopTyping)
onBeforeUnmount(stopTyping)
</script>

<template>
  <section class="ql-model-activity" aria-label="模型活动">
    <header class="ql-model-heading">
      <div><span class="ql-eyebrow">MODEL / LIVE</span><h3>模型活动</h3></div>
      <div class="ql-model-heading-tools"><span v-if="waiting" class="ql-model-live"><i />思考中</span></div>
    </header>
    <template v-if="adventureMode">
      <article class="ql-model-call">
        <div class="ql-model-call-heading">
          <strong>文本模型 · 公开正文</strong>
          <div class="ql-model-call-tools"><span v-if="job" data-testid="model-narrative-latency" class="mono">{{ job.elapsedMs }} ms</span></div>
        </div>
        <p v-if="narrativeText" class="ql-model-output ql-model-narrative" data-testid="model-narrative-output">{{ displayNarrative }}</p>
        <p v-else-if="waiting" class="ql-model-waiting" data-testid="model-narrative-waiting" role="status"><i class="ql-model-breath" />正在生成公开正文</p>
        <p v-else class="ql-model-idle">{{ job?.message || '尚未生成模型正文。' }}</p>
      </article>
    </template>
    <article v-else-if="job" class="ql-model-call" :class="{ 'ql-model-direct': job.source === 'LOCAL' }">
      <div class="ql-model-call-heading">
        <strong>{{ phaseLabel }}</strong>
        <div class="ql-model-call-tools"><span class="mono">{{ seconds }}s</span></div>
      </div>
      <p class="ql-model-output">{{ job.message || '本回合暂无公开模型摘要。' }}</p>
      <p class="ql-model-idle">{{ job.source === 'LOCAL' ? '本回合由本地策略直接完成，不消耗模型额度。' : '仅展示公开回合反馈；模型思考过程与私有推理不在对局页展示。' }}</p>
    </article>
    <p v-else class="ql-model-idle">模型参与回合后，这里会显示等待状态、公开摘要与响应延迟。</p>
    <div v-if="showAdjust" class="ql-model-settings">
      <span>本局思考 · {{ matchThought }}</span>
      <n-button text size="tiny" :disabled="!canConfigure" :title="canConfigure ? '在回合边界调整推理强度与思考开关' : '仅在回合边界可调整：请等待当前移动、拍卖、交易或债务结算完成'" @click="emit('configure')">调整</n-button>
    </div>
  </section>
</template>
