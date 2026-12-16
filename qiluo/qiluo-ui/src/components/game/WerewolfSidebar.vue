<script setup lang="ts">
import { computed } from 'vue'
import type { GameSeat, GameState, WerewolfRole } from '@/types/game'
import ChibiAvatar from './chibi/ChibiAvatar.vue'
import { assignSeatThemes, resolveChibiTheme, seatMood, seatThinking } from './chibi/chibiThemes'
import './Werewolf.scss'

const ROLE_NAMES: Record<WerewolfRole, string> = { WOLF: '狼人', SEER: '预言家', WITCH: '女巫', VILLAGER: '村民' }
const werewolfRoleName = (role: WerewolfRole) => ROLE_NAMES[role]

const props = withDefaults(defineProps<{
  state: GameState
  humanSeat: number
  seats: GameSeat[]
  reducedMotion?: boolean
}>(), { reducedMotion: false })

const details = computed(() => props.state.werewolf)
const human = computed(() => details.value?.you)
const aliveCount = computed(() => details.value?.players.filter((player) => player.alive).length ?? 0)
const seatThemes = computed(() => assignSeatThemes(props.seats, props.humanSeat))
const phases = [
  { value: 'NIGHT', label: '夜晚' },
  { value: 'DISCUSSION', label: '白天' },
  { value: 'VOTE', label: '投票' },
  { value: 'FINISHED', label: '终局' },
]

function seatName(seat?: number) {
  if (seat == null) return '系统'
  return props.seats.find((item) => item.seat === seat)?.name ?? `座位 ${seat + 1}`
}
function themeFor(seat: number) {
  return resolveChibiTheme(seatThemes.value[seat], seat)
}
function moodFor(seat: number) {
  return seatMood(props.state, seat)
}
function thinkingFor(seat: number) {
  return seatThinking(props.state, seat, props.humanSeat, false)
}
function roleChipClass(role?: WerewolfRole) {
  if (role === 'WOLF') return 'wolf'
  if (role === 'SEER') return 'seer'
  if (role === 'WITCH') return 'witch'
  return 'villager'
}
function roleTitle(role?: WerewolfRole) {
  if (role === 'WOLF') return '隐藏身份，夜晚袭击好人'
  if (role === 'SEER') return '查验身份，带领好人'
  if (role === 'WITCH') return '解药与毒药各一次'
  return '没有夜间技能'
}
function roleTip(role?: WerewolfRole) {
  if (role === 'WOLF') return '与狼队友协同，白天伪装成好人，投票放逐好人。'
  if (role === 'SEER') return '每晚查验一名存活玩家是狼人还是好人，结果只对你可见。'
  if (role === 'WITCH') return '解药可以救下今晚被袭击的人，毒药可以带走一名玩家；各只能使用一次。'
  return '通过白天发言与投票找出狼人；你的判断同样重要。'
}
</script>

<template>
  <div class="ww-side">
    <section class="ww-side-block">
      <h3>你的身份</h3>
      <div v-if="human" class="ww-human-card" :class="roleChipClass(human.role)">
        <div class="ww-human-role"><span class="ww-role-chip" :class="roleChipClass(human.role)">{{ werewolfRoleName(human.role) }}</span><strong>{{ roleTitle(human.role) }}</strong></div>
        <p>{{ roleTip(human.role) }}</p>
        <div v-if="human.role === 'WOLF'"><span class="ww-muted">狼队友</span><p>{{ human.teammates.length ? human.teammates.map(seatName).join('、') : '只有你一人' }}</p></div>
        <div v-if="human.role === 'SEER'"><span class="ww-muted">查验记录</span><ul v-if="human.seerChecks.length" class="ww-checks"><li v-for="check in human.seerChecks" :key="`${check.day}-${check.seat}`">第 {{ check.day }} 天 · {{ seatName(check.seat) }}：{{ check.wolf ? '狼人' : '好人' }}</li></ul><p v-else>尚未查验</p></div>
        <div v-if="human.role === 'WITCH'"><span class="ww-muted">药水</span><p>解药：{{ human.witch.antidote ? '可用' : '已用' }} · 毒药：{{ human.witch.poison ? '可用' : '已用' }}</p><p v-if="human.witchVictim != null">今晚被袭击：{{ seatName(human.witchVictim) }}</p></div>
      </div>
      <p v-else class="ww-muted">身份信息不可用</p>
    </section>
    <section class="ww-side-block">
      <h3>玩家席位 <span class="ql-count">{{ aliveCount }}/{{ details?.players.length ?? 0 }}</span></h3>
      <div v-for="player in details?.players ?? []" :key="player.seat" class="ww-player" :class="{ current: state.turn === player.seat && !state.finished, dead: !player.alive }">
        <chibi-avatar :theme="themeFor(player.seat)" :mood="moodFor(player.seat)" :thinking="thinkingFor(player.seat)" :interactive="false" :reduced-motion="reducedMotion" :label="seatName(player.seat)" />
        <div class="ww-player-meta"><strong>{{ seatName(player.seat) }}<span v-if="player.seat === humanSeat" class="ww-muted">（我）</span></strong><span v-if="player.role" class="ww-role-chip" :class="roleChipClass(player.role)">{{ werewolfRoleName(player.role) }}</span><small>{{ player.alive ? (state.turn === player.seat && details?.phase === 'DISCUSSION' ? '发言中' : '存活') : '已出局' }}</small></div>
        <span v-if="player.votes" class="ww-votes">{{ player.votes }} 票</span>
        <span v-if="state.turn === player.seat && !state.finished" class="ql-status-dot" />
      </div>
    </section>
    <section class="ww-side-block">
      <h3>进程</h3>
      <div class="ww-timeline"><span v-for="step in phases" :key="step.value" class="ww-timeline-step" :class="{ current: step.value === details?.phase }">{{ step.label }}</span></div>
      <p class="ww-muted">狼人全部出局好人胜；存活狼人不少于好人时狼人胜。出局后可继续观战。</p>
    </section>
  </div>
</template>
