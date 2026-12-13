<script setup lang="ts">
import { computed } from 'vue'
import type { GameMatch } from '@/types/game'
import './ModelActivity.scss'

/** 只展示服务端已写入的任务阶段、来源与最近动作来源，不发起任何请求。 */
const props = withDefaults(defineProps<{ match: GameMatch; elapsed?: number }>(), { elapsed: 0 })

const PHASES: Record<string, string> = {
  QUEUED: '等待执行',
  ANALYZING: '文本分析中',
  DECIDING: '决策选择中',
  COMPLETED: '本回合已完成',
  FALLBACK: '本地策略接管',
  CANCELLED: '任务已取消',
}
const PENDING = ['QUEUED', 'ANALYZING', 'DECIDING']
const SOURCES: Record<string, string> = {
  LOCAL: '本地策略',
  RULE_DIRECT: '规则直达',
  HYBRID: '混合通道',
  TEXT_ONLY: '仅文本通道',
  DECISION_ONLY: '仅决策通道',
  HUMAN: '人类操作',
}
const RECENT_LIMIT = 8

const job = computed(() => props.match.job ?? null)
const pending = computed(() => !!job.value && PENDING.includes(job.value.phase))
const phaseLabel = computed(() => (job.value ? PHASES[job.value.phase] ?? job.value.phase : ''))
const seconds = computed(() => {
  if (!job.value) return 0
  const ms = pending.value ? Math.max(props.elapsed, job.value.elapsedMs) : job.value.elapsedMs
  return Math.max(0, Math.floor(ms / 1000))
})
const recent = computed(() => props.match.moves.slice(-RECENT_LIMIT).reverse())
const sourceLabel = (source: string) => SOURCES[source] ?? ''
const sourceText = (source: string) => source || '未记录来源'
const seatName = (seat: number) => props.match.seats.find((item) => item.seat === seat)?.name ?? `席位 ${seat + 1}`
const time = (value: string) => {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })
}
</script>

<template>
  <section class="ql-model-activity" aria-label="模型活动">
    <header class="ql-model-activity__heading">
      <div>
        <span class="ql-eyebrow">MODEL / ACTIVITY</span>
        <h3>模型活动</h3>
      </div>
      <span v-if="pending" class="ql-model-activity__live"><i />进行中</span>
    </header>
    <div class="ql-model-activity__job" aria-live="polite">
      <template v-if="job">
        <div class="ql-model-activity__job-line">
          <strong>{{ phaseLabel }}</strong>
          <span class="mono">{{ seconds }}s</span>
        </div>
        <div class="ql-model-activity__badges">
          <span class="ql-model-badge" :data-source="job.source">{{ sourceText(job.source) }}</span>
          <span v-if="sourceLabel(job.source)" class="ql-model-activity__hint">{{ sourceLabel(job.source) }}</span>
        </div>
        <p class="ql-model-activity__message">{{ job.message || '仅展示公开回合反馈，不展示私有推理。' }}</p>
      </template>
      <p v-else class="ql-model-activity__idle" role="status">等待行动</p>
    </div>
    <div class="ql-model-activity__moves">
      <div class="ql-section-heading">
        <h4>最近动作来源</h4>
        <span class="ql-count">{{ match.moves.length }}</span>
      </div>
      <p v-if="!recent.length" class="ql-muted">还没有动作记录。</p>
      <ol v-else class="ql-model-activity__list">
        <li v-for="move in recent" :key="move.seq">
          <div class="ql-model-activity__move-head">
            <strong>{{ seatName(move.seat) }}</strong>
            <span class="ql-model-badge" :data-source="move.source">{{ sourceText(move.source) }}</span>
          </div>
          <p>{{ move.text }}</p>
          <span class="ql-muted">
            <time :datetime="move.createdAt">{{ time(move.createdAt) }}</time>
            <template v-if="sourceLabel(move.source)"> · {{ sourceLabel(move.source) }}</template>
            <template v-if="move.hosted"> · 托管</template>
          </span>
        </li>
      </ol>
    </div>
    <p class="ql-model-activity__note">来源仅表示决策通道，不代表胜率。</p>
  </section>
</template>
