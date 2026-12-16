<script setup lang="ts">
import { computed } from 'vue'
import type { GameMatch, GameMove, GameSeat } from '@/types/game'
import type { SeatControl } from '@/types/lobby'
import ChibiAvatar from './chibi/ChibiAvatar.vue'
import { assignSeatThemes, seatMood, seatThinking } from './chibi/chibiThemes'
import ModelActivity from './ModelActivity.vue'
const props = defineProps<{ match: GameMatch; elapsed: number; now?: number; reducedMotion?: boolean; debug?: boolean; debugTarget?: HTMLElement | string; canConfigure?: boolean }>()
const emit = defineEmits<{ configure: [] }>()
const phases: Record<string, string> = { QUEUED: '等待执行', ANALYZING: '文本分析中', DECIDING: '决策选择中', COMPLETED: '本回合已完成', FALLBACK: '本地策略接管', CANCELLED: '任务已取消' }
const sourceNames: Record<string, string> = { HUMAN: '玩家', MODEL: '模型', LOCAL: '本地策略', SYSTEM: '系统代管', TIMEOUT: '超时代走' }
const seatThemes = computed(() => assignSeatThemes(props.match.seats, props.match.humanSeat))
const autopilot = computed(() => props.match.autopilot?.enabled === true)
const multi = computed(() => props.match.arena === 'MULTI')
const themeFor = (seat: number) => seatThemes.value[seat] ?? 'ocean'
const moodFor = (seat: number) => props.match.status === 'ABANDONED' ? 'idle' : seatMood(props.match.state, seat)
const thinkingFor = (seat: number) => {
  if (props.match.status !== 'PLAYING') return false
  if (autopilot.value && seat === props.match.humanSeat) {
    return props.match.state.turn === seat && !!props.match.job
      && ['QUEUED', 'ANALYZING', 'DECIDING'].includes(props.match.job.phase)
  }
  return seatThinking(props.match.state, seat, props.match.humanSeat)
}
const recent = computed(() => props.match.moves.slice(-60).reverse())
const stages = computed(() => [{ phase: 'QUEUED', label: '排队' }, ...(props.match.mode !== 'DECISION_ONLY' ? [{ phase: 'ANALYZING', label: '文本分析' }] : []), ...(props.match.mode !== 'TEXT_ONLY' ? [{ phase: 'DECIDING', label: '决策选择' }] : []), { phase: 'COMPLETED', label: '执行完成' }])
const time = (value: string) => {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })
}
const controlOf = (seat: GameSeat): SeatControl => seat.control ?? (seat.human ? 'HUMAN' : 'AI')
const isMe = (seat: GameSeat) => seat.seat === props.match.humanSeat
const isPlayer = (seat: GameSeat) => controlOf(seat) !== 'AI'
// 离线秒数直接以服务端 offlineSince 为锚点：刷新后不回退，也不在渲染期写 Map。
function offlineSeconds(seat: GameSeat): number | null {
  if (seat.online !== false || seat.offlineSince == null) return null
  const now = props.now || Date.now()
  return Math.max(0, Math.floor((now - seat.offlineSince) / 1000))
}
// 每席位只计算一次离线秒数，避免模板重复调用。
const seatRows = computed(() => props.match.seats.map((seat) => ({ seat, offline: offlineSeconds(seat) })))
function roleText(seat: GameSeat): string {
  if (isMe(seat)) return autopilot.value ? '你 · 托管中' : '你'
  if (seat.hosted === true || controlOf(seat) === 'SYSTEM') return '系统代管'
  if (controlOf(seat) === 'HUMAN') return '真人玩家'
  return 'AI 搭档'
}
function moveSource(move: GameMove): string {
  if (move.source === 'SYSTEM') return '系统代管'
  if (move.source === 'TIMEOUT') return '超时代走'
  if (move.hosted) return `托管 · ${sourceNames[move.source] ?? move.source ?? '未记录来源'}`
  return sourceNames[move.source] ?? move.source ?? '未记录来源'
}
</script>

<template>
  <div class="ql-activity">
    <section class="ql-activity-block"><h3>对局席位</h3><div v-for="row in seatRows" :key="row.seat.seat" class="ql-participant" :class="{ current: match.state.turn === row.seat.seat && match.status === 'PLAYING' }"><chibi-avatar :theme="themeFor(row.seat.seat)" :mood="moodFor(row.seat.seat)" :thinking="thinkingFor(row.seat.seat)" :reduced-motion="reducedMotion" :label="`戳一戳${row.seat.name}`" /><div><strong>{{ row.seat.name }} <span v-if="isMe(row.seat)" class="ql-muted">（我{{ autopilot && multi && row.seat.seat === match.humanSeat ? ' · 托管中' : '' }}）</span></strong><p v-if="row.seat.personality">{{ row.seat.personality }}<span v-if="multi" class="ql-muted"> · {{ roleText(row.seat) }}</span></p><p v-else>{{ multi ? roleText(row.seat) : (row.seat.human ? '人类玩家' : 'AI 搭档') }}</p><p v-if="row.offline !== null" class="ql-muted">离线 {{ row.offline }} 秒</p><p v-else-if="row.seat.online === false" class="ql-muted">离线</p></div><span v-if="isPlayer(row.seat) && multi && (row.seat.online === true || row.seat.online === false)" class="ql-status-dot" role="img" :style="row.seat.online === false ? { background: 'var(--ql-danger)' } : undefined" :aria-label="row.seat.online === false ? '离线' : '在线'" /><span v-if="match.state.turn === row.seat.seat && match.status === 'PLAYING'" class="ql-status-dot" /></div></section>
    <section v-if="match.job" class="ql-activity-block" aria-live="polite"><h3>{{ match.job.autopilot ? '托管回合状态' : 'AI 回合状态' }}</h3><div class="ql-job-status"><span class="ql-status-dot" /><strong>{{ phases[match.job.phase] || match.job.phase }}</strong><span class="mono">{{ Math.max(0, Math.floor((['QUEUED','ANALYZING','DECIDING'].includes(match.job.phase) ? elapsed : match.job.elapsedMs) / 1000)) }}s</span></div><div class="ql-actions"><span v-for="stage in stages" :key="stage.phase" class="ql-chip" :aria-current="match.job.phase === stage.phase ? 'step' : undefined">{{ match.job.phase === stage.phase ? '● ' : '' }}{{ stage.label }}</span></div><p>{{ match.job.message || '仅展示公开回合反馈，不展示私有手牌推理。' }}</p><div v-if="match.job.source" class="ql-source">实际来源 · {{ match.job.source }}<span v-if="match.job.autopilot"> · 托管代打</span></div></section>
    <model-activity v-if="!multi" :job="match.job" :elapsed="elapsed" :reduced-motion="reducedMotion" :debug="debug" :debug-target="debugTarget" :can-configure="canConfigure" :match-mode="match.mode" :match-reasoning-effort="match.reasoningEffort" :match-thinking-enabled="match.thinkingEnabled" @configure="emit('configure')" />
    <section class="ql-activity-block"><div class="ql-section-heading"><h3>操作记录</h3><span class="ql-count">{{ match.moves.length }}</span></div><p v-if="!recent.length" class="ql-muted">对局刚刚开始，第一步由你们书写。</p><ol v-else class="ql-move-list"><li v-for="move in recent" :key="move.seq"><span class="ql-move-number mono">{{ String(move.seq).padStart(2, '0') }}</span><div><strong>{{ match.seats.find(seat => seat.seat === move.seat)?.name || `席位 ${move.seat + 1}` }}</strong><p>{{ move.text }}</p><span class="ql-muted"><time :datetime="move.createdAt">{{ time(move.createdAt) }}</time> · {{ moveSource(move) }}</span></div></li></ol><p v-if="match.moves.length > 60" class="ql-muted">显示最近 60 步，结束后可查看完整回放。</p></section>
  </div>
</template>
