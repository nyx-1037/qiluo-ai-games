<script setup lang="ts">
import { computed, nextTick, onMounted, ref, useId, watch } from 'vue'
import type { GameAction, GameSeat, GameState, WerewolfChatMessage, WerewolfRole } from '@/types/game'
import AgentAvatar from './AgentAvatar.vue'
import './Werewolf.scss'

/** 纯展示：只渲染服务端投影并发出动作意图，不实现狼人杀规则，也不访问接口或本地存储。 */
const props = defineProps<{ state: GameState; seats: GameSeat[]; humanSeat: number; disabled?: boolean; busy?: boolean; readonly?: boolean; reducedMotion?: boolean }>()
const emit = defineEmits<{ action: [value: GameAction] }>()

const speechLimit = 240
const roleNames: Record<WerewolfRole, string> = { WOLF: '狼人', SEER: '预言家', WITCH: '女巫', VILLAGER: '村民' }
const phaseNames: Record<string, string> = { NIGHT: '夜晚', DISCUSSION: '白天发言', VOTE: '投票', FINISHED: '终局' }
const stepNames: Record<string, string> = { WOLF: '狼人袭击', SEER: '预言家查验', WITCH: '女巫用药' }
const inputId = useId()

const view = computed(() => props.state.werewolf)
const you = computed(() => view.value?.you)
const phase = computed(() => view.value?.phase)
const day = computed(() => view.value?.day ?? 1)
const phaseName = computed(() => phaseNames[phase.value ?? ''] ?? '等待同步')
const stepName = computed(() => stepNames[view.value?.step ?? ''] ?? '')
const aliveCount = computed(() => (view.value?.players ?? []).filter((player) => player.alive).length)
const totalCount = computed(() => view.value?.players.length ?? 0)
const finished = computed(() => props.state.finished || phase.value === 'FINISHED')
const myTurn = computed(() => props.state.turn === props.humanSeat)
/** 行动区只在本人回合、服务端给出合法动作且未终局时出现。 */
const canAct = computed(() => myTurn.value && (view.value?.actions.length ?? 0) > 0 && !finished.value)
const interactive = computed(() => canAct.value && !props.disabled && !props.busy && !props.readonly)

type Row = { key: string; day?: number; message?: WerewolfChatMessage }
const rows = computed<Row[]>(() => {
  const list: Row[] = []
  let current: number | undefined
  for (const message of view.value?.chat ?? []) {
    if (message.day !== current) {
      current = message.day
      list.push({ key: `day-${current}`, day: current })
    }
    list.push({ key: `message-${message.id}`, message })
  }
  return list
})

/** 合法目标与字段组合全部来自服务端动作数组，本地不推导任何规则。 */
const actions = computed(() => view.value?.actions ?? [])
const speakTargets = computed(() => [...new Set(actions.value.filter((action) => action.type === 'WEREWOLF_SPEAK' && action.targetSeat != null)
  .map((action) => action.targetSeat!))])
const voteActions = computed(() => actions.value.filter((action) => action.type === 'WEREWOLF_VOTE' && action.targetSeat != null))
const nightActions = computed(() => actions.value.filter((action) => action.type === 'WEREWOLF_NIGHT'))
const nightTargets = computed(() => nightActions.value.filter((action) => action.targetSeat != null))
const saveAction = computed(() => nightActions.value.find((action) => action.save === true))
const poisonActions = computed(() => nightActions.value.filter((action) => action.poisonTarget != null))
const passAction = computed(() => nightActions.value.find((action) => action.save !== true && action.poisonTarget == null && action.targetSeat == null))
const nightTitle = computed(() => {
  const role = you.value?.role
  if (role === 'WOLF') return '狼人请睁眼 · 选择袭击目标'
  if (role === 'SEER') return '预言家请睁眼 · 选择查验目标'
  if (role === 'WITCH') return '女巫请睁眼 · 解药或毒药'
  return '天黑请闭眼'
})

const draft = ref('')
const focusSeat = ref<number>()
const stream = ref<HTMLElement>()
const stick = ref(true)

function seatOf(seat?: number) {
  return seat == null ? undefined : props.seats.find((item) => item.seat === seat)
}
function seatName(seat?: number) {
  if (seat == null) return '系统'
  return seatOf(seat)?.name || `${seat + 1} 号`
}
function avatarOf(seat?: number) {
  return seatOf(seat)?.avatar || 'orbit'
}
function votesOf(seat?: number) {
  return view.value?.players.find((player) => player.seat === seat)?.votes ?? 0
}
function isSystem(message: WerewolfChatMessage) {
  return message.kind === 'NIGHT' || message.kind === 'SYSTEM' || message.kind === 'REVEAL'
}
function deathSeat(message: WerewolfChatMessage) {
  return message.seat ?? message.targetSeat
}
function roleClass(role: WerewolfRole) {
  return `is-${role.toLowerCase()}`
}
const turnLabel = computed(() => {
  const seat = props.state.turn
  const name = seatOf(seat)?.name
  return name ? `${seat + 1} 号 ${name}` : `${seat + 1} 号`
})
const resultText = computed(() => {
  const team = view.value?.winnerTeam
  const teamName = team === 'WOLVES' ? '狼人阵营获胜' : team === 'VILLAGE' ? '好人阵营获胜' : ''
  return [teamName, view.value?.winReason].filter(Boolean).join(' · ') || '本局已结束'
})

function onScroll() {
  const element = stream.value
  if (element) stick.value = element.scrollTop + element.clientHeight >= element.scrollHeight - 32
}
function toBottom() {
  if (stream.value) stream.value.scrollTop = stream.value.scrollHeight
}
/** 超过上限的文本在提交前截断；空文本不携带 message，交由服务端兜底。 */
function send() {
  if (!interactive.value || phase.value !== 'DISCUSSION') return
  const message = draft.value.trim().slice(0, speechLimit)
  emit('action', { type: 'WEREWOLF_SPEAK', ...(message ? { message } : {}), ...(focusSeat.value != null ? { targetSeat: focusSeat.value } : {}) })
  draft.value = ''
  focusSeat.value = undefined
}
function onEnter(event: KeyboardEvent) {
  if (event.isComposing) return
  event.preventDefault()
  send()
}
function vote(action: GameAction) {
  if (!interactive.value || action.targetSeat == null) return
  emit('action', { type: 'WEREWOLF_VOTE', targetSeat: action.targetSeat })
}
/** 夜间动作原样透传服务端给出的字段组合。 */
function night(action?: GameAction) {
  if (!interactive.value || !action) return
  emit('action', { ...action })
}

watch(() => view.value?.chat.length, async () => {
  await nextTick()
  if (stick.value) toBottom()
})
watch(() => `${props.state.turn}:${phase.value}:${day.value}`, () => {
  draft.value = ''
  focusSeat.value = undefined
})
onMounted(() => { void nextTick(toBottom) })
</script>

<template>
  <section class="ql-ww" :class="{ 'is-night': phase === 'NIGHT', 'ww-reduced': reducedMotion }" aria-label="AI 狼人杀">
    <template v-if="view">
      <header class="ql-ww-head">
        <div class="ql-ww-head-title">
          <strong>第 {{ day }} 天 · {{ phaseName }}</strong>
          <span>{{ stepName ? `${stepName} · ` : '' }}存活 {{ aliveCount }} / {{ totalCount }}</span>
        </div>
        <span v-if="you" class="ql-ww-chip" :class="roleClass(you.role)">{{ roleNames[you.role] }}</span>
      </header>
      <details v-if="you" class="ql-ww-private" open>
        <summary>你的身份 · {{ roleNames[you.role] }}</summary>
        <div class="ql-ww-private-body">
          <p v-if="you.role === 'WOLF'">狼队友：{{ you.teammates.length ? you.teammates.map((seat) => seatName(seat)).join('、') : '只有你一人' }}</p>
          <template v-if="you.role === 'SEER'">
            <p v-if="!you.seerChecks.length" class="ql-muted">尚未查验</p>
            <ul v-else>
              <li v-for="check in you.seerChecks" :key="`${check.day}-${check.seat}`">第 {{ check.day }} 天 · {{ seatName(check.seat) }}：{{ check.wolf ? '狼人' : '好人' }}</li>
            </ul>
          </template>
          <template v-if="you.role === 'WITCH'">
            <p>解药：{{ you.witch.antidote ? '可用' : '已用' }} · 毒药：{{ you.witch.poison ? '可用' : '已用' }}</p>
            <p v-if="you.witchVictim != null">今晚有人被袭击：{{ seatName(you.witchVictim) }}</p>
          </template>
        </div>
      </details>
      <div ref="stream" class="ql-ww-stream" role="log" aria-live="polite" @scroll="onScroll">
        <template v-for="row in rows" :key="row.key">
          <div v-if="row.day !== undefined" class="ql-ww-day"><span>第 {{ row.day }} 天</span></div>
          <template v-else-if="row.message">
            <div v-if="isSystem(row.message)" class="ql-ww-center"><span class="ql-ww-system">{{ row.message.text }}</span></div>
            <div v-else-if="row.message.kind === 'DEATH'" class="ql-ww-center">
              <div class="ql-ww-death" role="status">
                <strong v-if="deathSeat(row.message) != null">{{ seatName(deathSeat(row.message)) }} 出局</strong>
                <p>{{ row.message.text }}</p>
              </div>
            </div>
            <div v-else-if="row.message.kind === 'VOTE'" class="ql-ww-center">
              <span class="ql-ww-vote">
                <strong>{{ seatName(row.message.seat) }}</strong><span class="ql-ww-vote-arrow" aria-hidden="true">→</span><strong>{{ seatName(row.message.targetSeat) }}</strong>
                <span v-if="row.message.text" class="ql-ww-vote-text">{{ row.message.text }}</span>
              </span>
            </div>
            <div v-else class="ql-ww-row" :class="{ self: row.message.seat === humanSeat }">
              <agent-avatar class="ql-ww-avatar" :variant="avatarOf(row.message.seat)" :size="36" />
              <div class="ql-ww-body">
                <div class="ql-ww-meta"><strong>{{ seatName(row.message.seat) }}</strong></div>
                <div class="ql-ww-bubble">{{ row.message.text }}</div>
              </div>
            </div>
          </template>
        </template>
      </div>
      <footer class="ql-ww-composer">
        <p v-if="finished" class="ql-ww-hint" role="status">{{ resultText }}</p>
        <p v-else-if="!canAct" class="ql-ww-hint" role="status">{{ myTurn ? '服务端暂未提供合法动作，请等待状态同步。' : `等待 ${turnLabel} 行动` }}</p>
        <div v-else-if="phase === 'DISCUSSION'" class="ql-ww-panel">
          <label class="ql-ww-label" :for="inputId">你的发言</label>
          <textarea :id="inputId" v-model="draft" class="ql-ww-input" :maxlength="speechLimit" rows="3" :disabled="!interactive"
            placeholder="以你的身份发言；留空则交由服务端兜底" @keydown.enter.exact="onEnter"></textarea>
          <div v-if="speakTargets.length" class="ql-ww-targets" role="group" aria-label="选择关注对象">
            <button v-for="seat in speakTargets" :key="seat" type="button" class="ql-ww-target" data-action="speak-target" :data-seat="seat"
              :aria-pressed="focusSeat === seat" :aria-label="`关注 ${seatName(seat)}`" :disabled="!interactive"
              @click="focusSeat = focusSeat === seat ? undefined : seat">{{ seatName(seat) }}</button>
          </div>
          <div class="ql-ww-bar">
            <span class="ql-ww-count">{{ draft.length }}/{{ speechLimit }}</span>
            <button type="button" class="ql-ww-button ql-ww-primary" data-action="speak"
              :aria-label="draft.trim() ? '发送发言' : '不发言，交由服务端兜底'" :disabled="!interactive" @click="send">发送</button>
          </div>
        </div>
        <div v-else-if="phase === 'VOTE'" class="ql-ww-panel">
          <p class="ql-ww-note">选择要放逐的席位，提交后由服务端结算。</p>
          <div class="ql-ww-targets" role="group" aria-label="选择投票目标">
            <button v-for="action in voteActions" :key="action.targetSeat" type="button" class="ql-ww-target" data-action="vote" :data-seat="action.targetSeat"
              :aria-label="`投票给 ${seatName(action.targetSeat)}`" :disabled="!interactive" @click="vote(action)">
              {{ seatName(action.targetSeat) }}<span>{{ votesOf(action.targetSeat) }} 票</span>
            </button>
          </div>
        </div>
        <div v-else-if="phase === 'NIGHT'" class="ql-ww-panel">
          <p class="ql-ww-note">{{ nightTitle }}</p>
          <div v-if="nightTargets.length" class="ql-ww-targets" role="group" :aria-label="you?.role === 'SEER' ? '选择查验目标' : '选择袭击目标'">
            <button v-for="action in nightTargets" :key="action.targetSeat" type="button" class="ql-ww-target" data-action="night-target" :data-seat="action.targetSeat"
              :aria-label="`${you?.role === 'SEER' ? '查验' : '袭击'} ${seatName(action.targetSeat)}`" :disabled="!interactive" @click="night(action)">
              {{ seatName(action.targetSeat) }}
            </button>
          </div>
          <div v-if="saveAction" class="ql-ww-targets">
            <button type="button" class="ql-ww-target" data-action="night-save" aria-label="使用解药救下今晚被袭击的人" :disabled="!interactive" @click="night(saveAction)">使用解药</button>
          </div>
          <div v-if="poisonActions.length" class="ql-ww-targets" role="group" aria-label="选择毒药目标">
            <button v-for="action in poisonActions" :key="action.poisonTarget" type="button" class="ql-ww-target" data-action="night-poison" :data-seat="action.poisonTarget"
              :aria-label="`对 ${seatName(action.poisonTarget)} 使用毒药`" :disabled="!interactive" @click="night(action)">毒 {{ seatName(action.poisonTarget) }}</button>
          </div>
          <div v-if="passAction" class="ql-ww-bar">
            <button type="button" class="ql-ww-button" data-action="night-pass" aria-label="什么都不做，结束夜晚行动" :disabled="!interactive" @click="night(passAction)">什么都不做</button>
          </div>
        </div>
        <p v-else class="ql-ww-hint" role="status">等待服务端同步阶段。</p>
      </footer>
    </template>
    <p v-else class="ql-ww-hint" role="status">暂无狼人杀对局数据，请等待状态同步。</p>
  </section>
</template>
