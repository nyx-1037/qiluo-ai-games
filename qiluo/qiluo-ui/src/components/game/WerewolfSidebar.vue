<script setup lang="ts">
import { computed, ref, useId } from 'vue'
import type { GameSeat, GameState, WerewolfRole } from '@/types/game'
import AgentAvatar from './AgentAvatar.vue'
import './Werewolf.scss'

/** 只展示公开投影：身份仅在服务端公开后出现，本组件不推导任何规则。 */
const props = defineProps<{ state: GameState; seats: GameSeat[]; humanSeat: number; reducedMotion?: boolean }>()

const roleNames: Record<WerewolfRole, string> = { WOLF: '狼人', SEER: '预言家', WITCH: '女巫', VILLAGER: '村民' }
const phaseNames: Record<string, string> = { NIGHT: '夜晚', DISCUSSION: '白天发言', VOTE: '投票', FINISHED: '终局' }
const stepNames: Record<string, string> = { WOLF: '狼人袭击', SEER: '预言家查验', WITCH: '女巫用药' }
const bodyId = useId()
const expanded = ref(false)

const view = computed(() => props.state.werewolf)
const players = computed(() => view.value?.players ?? [])
const aliveCount = computed(() => players.value.filter((player) => player.alive).length)
const day = computed(() => view.value?.day ?? 1)
const phaseName = computed(() => phaseNames[view.value?.phase ?? ''] ?? '等待同步')
const stepName = computed(() => stepNames[view.value?.step ?? ''] ?? '')
const activeSeat = computed(() => (props.state.finished ? -1 : props.state.turn))

/** 顺序进度只按当前行动席位在服务端顺序中的位置标记，不推断已完成的动作。 */
function progress(order: number[], current: number) {
  const index = current >= 0 ? order.indexOf(current) : -1
  return order.map((seat, position) => ({ seat, done: index >= 0 && position < index, current: position === index }))
}
const speechOrder = computed(() => progress(view.value?.speechOrder ?? [], view.value?.phase === 'DISCUSSION' ? activeSeat.value : -1))
const voteOrder = computed(() => progress(view.value?.voteOrder ?? [], view.value?.phase === 'VOTE' ? activeSeat.value : -1))

function seatOf(seat: number) {
  return props.seats.find((item) => item.seat === seat)
}
function seatName(seat: number) {
  return seatOf(seat)?.name || `${seat + 1} 号`
}
function avatarOf(seat: number) {
  return seatOf(seat)?.avatar || 'orbit'
}
function roleClass(role: WerewolfRole) {
  return `is-${role.toLowerCase()}`
}
</script>

<template>
  <aside class="ql-ww-side" :class="{ collapsed: !expanded, 'ww-reduced': reducedMotion }" aria-label="狼人杀席位与进程">
    <button type="button" class="ql-ww-side-toggle" :aria-expanded="expanded" :aria-controls="bodyId" @click="expanded = !expanded">
      席位与进程 · 第 {{ day }} 天 · {{ phaseName }}
    </button>
    <div :id="bodyId" class="ql-ww-side-body">
      <section class="ql-ww-side-block">
        <h3>进程 <span class="ql-ww-muted">{{ phaseName }}{{ stepName ? ` · ${stepName}` : '' }}</span></h3>
        <p class="ql-ww-muted">第 {{ day }} 天 · 存活 {{ aliveCount }} / {{ players.length }}</p>
        <div v-if="speechOrder.length" class="ql-ww-order" aria-label="发言顺序">
          <span v-for="item in speechOrder" :key="`speech-${item.seat}`" class="ql-ww-order-item" :class="{ done: item.done, current: item.current }"
            :aria-label="`发言顺序 ${seatName(item.seat)}${item.current ? '，当前' : item.done ? '，已发言' : ''}`">{{ item.seat + 1 }} 号</span>
        </div>
        <div v-if="voteOrder.length" class="ql-ww-order" aria-label="投票顺序">
          <span v-for="item in voteOrder" :key="`vote-${item.seat}`" class="ql-ww-order-item" :class="{ done: item.done, current: item.current }"
            :aria-label="`投票顺序 ${seatName(item.seat)}${item.current ? '，当前' : item.done ? '，已投票' : ''}`">{{ item.seat + 1 }} 号</span>
        </div>
      </section>
      <section class="ql-ww-side-block">
        <h3>玩家席位 <span class="ql-ww-muted">{{ aliveCount }}/{{ players.length }}</span></h3>
        <div v-for="player in players" :key="player.seat" class="ql-ww-seat" :class="{ current: player.seat === activeSeat, out: !player.alive }">
          <agent-avatar :variant="avatarOf(player.seat)" :size="32" />
          <div class="ql-ww-seat-meta">
            <strong>{{ seatName(player.seat) }}<span v-if="player.seat === humanSeat">（我）</span></strong>
            <small>{{ !player.alive ? '已出局' : player.seat === activeSeat ? '行动中' : '存活' }}</small>
          </div>
          <span v-if="player.role" class="ql-ww-chip" :class="roleClass(player.role)">{{ roleNames[player.role] }}</span>
          <span v-if="player.votes" class="ql-ww-votes">{{ player.votes }} 票</span>
        </div>
        <p v-if="!players.length" class="ql-ww-muted">暂无席位数据，请等待状态同步。</p>
      </section>
    </div>
  </aside>
</template>
