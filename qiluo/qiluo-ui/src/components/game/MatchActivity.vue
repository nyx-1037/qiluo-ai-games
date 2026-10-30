<script setup lang="ts">
import { computed } from 'vue'
import type { GameMatch } from '@/types/game'
import AgentAvatar from './AgentAvatar.vue'
const props = defineProps<{ match: GameMatch; elapsed: number }>()
const phases: Record<string, string> = { QUEUED: '等待执行', ANALYZING: '文本分析中', DECIDING: '决策选择中', COMPLETED: '本回合已完成', FALLBACK: '本地策略接管', CANCELLED: '任务已取消' }
const recent = computed(() => props.match.moves.slice(-60).reverse())
const stages = computed(() => [{ phase: 'QUEUED', label: '排队' }, ...(props.match.mode !== 'DECISION_ONLY' ? [{ phase: 'ANALYZING', label: '文本分析' }] : []), ...(props.match.mode !== 'TEXT_ONLY' ? [{ phase: 'DECIDING', label: '决策选择' }] : []), { phase: 'COMPLETED', label: '执行完成' }])
const time = (value: string) => {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })
}
</script>

<template>
  <div class="ql-activity">
    <section class="ql-activity-block"><h3>对局席位</h3><div v-for="seat in match.seats" :key="seat.seat" class="ql-participant" :class="{ current: match.state.turn === seat.seat && match.status === 'PLAYING' }"><agent-avatar :variant="seat.avatar" :size="36" /><div><strong>{{ seat.name }} <span v-if="seat.human" class="ql-muted">（我）</span></strong><p>{{ seat.personality || (seat.human ? '人类玩家' : 'AI 搭档') }}</p></div><span v-if="match.state.turn === seat.seat && match.status === 'PLAYING'" class="ql-status-dot" /></div></section>
    <section v-if="match.job" class="ql-activity-block" aria-live="polite"><h3>AI 回合状态</h3><div class="ql-job-status"><span class="ql-status-dot" /><strong>{{ phases[match.job.phase] || match.job.phase }}</strong><span class="mono">{{ Math.max(0, Math.floor((['QUEUED','ANALYZING','DECIDING'].includes(match.job.phase) ? elapsed : match.job.elapsedMs) / 1000)) }}s</span></div><div class="ql-actions"><span v-for="stage in stages" :key="stage.phase" class="ql-chip" :aria-current="match.job.phase === stage.phase ? 'step' : undefined">{{ match.job.phase === stage.phase ? '● ' : '' }}{{ stage.label }}</span></div><p>{{ match.job.message || '仅展示公开回合反馈，不展示私有手牌推理。' }}</p><div v-if="match.job.source" class="ql-source">实际来源 · {{ match.job.source }}</div></section>
    <section class="ql-activity-block"><div class="ql-section-heading"><h3>操作记录</h3><span class="ql-count">{{ match.moves.length }}</span></div><p v-if="!recent.length" class="ql-muted">对局刚刚开始，第一步由你们书写。</p><ol v-else class="ql-move-list"><li v-for="move in recent" :key="move.seq"><span class="ql-move-number mono">{{ String(move.seq).padStart(2, '0') }}</span><div><strong>{{ match.seats.find(seat => seat.seat === move.seat)?.name || `席位 ${move.seat + 1}` }}</strong><p>{{ move.text }}</p><span class="ql-muted"><time :datetime="move.createdAt">{{ time(move.createdAt) }}</time> · {{ move.source || '未记录来源' }}</span></div></li></ol><p v-if="match.moves.length > 60" class="ql-muted">显示最近 60 步，结束后可查看完整回放。</p></section>
  </div>
</template>
