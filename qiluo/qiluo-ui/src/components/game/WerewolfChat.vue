<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { NButton } from 'naive-ui'
import type { GameAction, GameSeat, GameState, WerewolfChatMessage, WerewolfRole } from '@/types/game'
import ChibiAvatar from './chibi/ChibiAvatar.vue'
import GeoScape from './GeoScape.vue'
import { assignSeatThemes, resolveChibiTheme, seatMood, seatThinking } from './chibi/chibiThemes'
import './Werewolf.scss'

const ROLE_NAMES: Record<WerewolfRole, string> = { WOLF: '狼人', SEER: '预言家', WITCH: '女巫', VILLAGER: '村民' }
const werewolfRoleName = (role: WerewolfRole) => ROLE_NAMES[role]

const props = withDefaults(defineProps<{
  state: GameState
  humanSeat: number
  seats?: GameSeat[]
  disabled?: boolean
  busy?: boolean
  readonly?: boolean
  reducedMotion?: boolean
}>(), { seats: () => [], reducedMotion: false })
const emit = defineEmits<{ action: [value: GameAction] }>()

const details = computed(() => props.state.werewolf)
const human = computed(() => details.value?.you)
const chat = computed(() => details.value?.chat ?? [])
const phase = computed(() => details.value?.phase ?? 'NIGHT')
const isNight = computed(() => phase.value === 'NIGHT')
const finished = computed(() => props.state.finished)
const humanAlive = computed(() => details.value?.alive?.[props.humanSeat] === true)
const interactive = computed(() => !props.disabled && !props.busy && !props.readonly && !finished.value && props.state.turn === props.humanSeat)
const seatThemes = computed(() => assignSeatThemes(props.seats, props.humanSeat))
const aliveSeats = computed(() => details.value?.players.filter((player) => player.alive).map((player) => player.seat) ?? [])
const targets = computed(() => aliveSeats.value.filter((seat) => seat !== props.humanSeat))
const wolfTargets = computed(() => targets.value.filter((seat) => !(human.value?.teammates ?? []).includes(seat)))
const currentSpeaker = computed(() => props.state.turn)
const humanRole = computed(() => human.value?.role)
const canSpeak = computed(() => interactive.value && phase.value === 'DISCUSSION')
const canVote = computed(() => interactive.value && phase.value === 'VOTE')
const canNight = computed(() => interactive.value && phase.value === 'NIGHT')
const nightTargets = computed(() => humanRole.value === 'WOLF' ? wolfTargets.value : targets.value)
const canUseAntidote = computed(() => humanRole.value === 'WITCH' && human.value?.witch.antidote === true && human.value?.witchVictim != null)
const canUsePoison = computed(() => humanRole.value === 'WITCH' && human.value?.witch.poison === true)
const typingSeat = computed(() => {
  if (props.readonly || finished.value || phase.value !== 'DISCUSSION') return undefined
  const seat = currentSpeaker.value
  if (seat < 0 || seat === props.humanSeat) return undefined
  return details.value?.players.find((player) => player.seat === seat)?.alive ? seat : undefined
})
const phaseLabel = computed(() => ({ NIGHT: '夜晚', DISCUSSION: '白天', VOTE: '投票', FINISHED: '终局' } as Record<string, string>)[phase.value] ?? '回合')
const phaseHint = computed(() => phase.value === 'NIGHT' ? '天黑请闭眼' : phase.value === 'DISCUSSION' ? '按座位顺序发言' : phase.value === 'VOTE' ? '投票放逐' : '本局已结束')
const aliveCount = computed(() => aliveSeats.value.length)
const totalCount = computed(() => details.value?.players.length ?? 0)
const nightHint = computed(() => {
  if (humanRole.value === 'WOLF') return '与狼队友一起选择今晚要袭击的人；只能选择存活的非狼人。'
  if (humanRole.value === 'SEER') return '选择一名存活玩家查验身份；结果只对你可见。'
  if (humanRole.value === 'WITCH') return '今晚有人被袭击。你可以使用解药救人，或使用毒药带走一名玩家。'
  return '你没有夜间技能，闭眼等待天亮。'
})
type Row = { key: string; day?: number; message?: WerewolfChatMessage }
const rows = computed<Row[]>(() => {
  const list: Row[] = []
  let day = 0
  for (const message of chat.value) {
    if (message.day !== day) {
      day = message.day
      list.push({ key: `day-${day}`, day })
    }
    list.push({ key: `message-${message.id}`, message })
  }
  return list
})

const speech = ref('')
const voteTarget = ref<number>()
const nightTarget = ref<number>()
const witchSave = ref(false)
const poisonTarget = ref<number>()
const stream = ref<HTMLElement>()
const stick = ref(true)
const unread = ref(false)

function seatName(seat?: number) {
  if (seat == null) return '系统'
  return props.seats.find((item) => item.seat === seat)?.name ?? `座位 ${seat + 1}`
}
function playerFor(seat?: number) {
  return seat == null ? undefined : details.value?.players.find((player) => player.seat === seat)
}
function roleFor(seat?: number) {
  return playerFor(seat)?.role
}
function themeFor(seat?: number) {
  return seat == null ? 'ocean' : resolveChibiTheme(seatThemes.value[seat], seat)
}
function moodFor(seat?: number) {
  return seat == null ? 'idle' : seatMood(props.state, seat)
}
function thinkingFor(seat?: number) {
  return seat != null && seatThinking(props.state, seat, props.humanSeat, !!props.readonly)
}
function roleChip(seat?: number) {
  const role = roleFor(seat)
  return role ? werewolfRoleName(role) : ''
}
function roleChipClass(role?: WerewolfRole) {
  if (role === 'WOLF') return 'wolf'
  if (role === 'SEER') return 'seer'
  if (role === 'WITCH') return 'witch'
  return 'villager'
}
function roleClassFor(seat?: number) {
  return roleChipClass(roleFor(seat))
}
function isSelf(message: WerewolfChatMessage) {
  return message.seat === props.humanSeat
}
function formatTime(at?: string) {
  if (!at) return ''
  const date = new Date(at)
  return Number.isNaN(date.getTime()) ? '' : date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
}
function scrollToBottom(smooth = true) {
  const element = stream.value
  if (!element) return
  if (props.reducedMotion || !smooth || typeof element.scrollTo !== 'function') element.scrollTop = element.scrollHeight
  else element.scrollTo({ top: element.scrollHeight, behavior: 'smooth' })
  stick.value = true
  unread.value = false
}
function onScroll() {
  const element = stream.value
  if (!element) return
  stick.value = element.scrollTop + element.clientHeight >= element.scrollHeight - 32
  if (stick.value) unread.value = false
}
function send() {
  if (!canSpeak.value) return
  const message = speech.value.trim()
  emit('action', { type: 'WEREWOLF_SPEAK', ...(message ? { message } : {}) })
  speech.value = ''
}
function skip() {
  if (!canSpeak.value) return
  speech.value = ''
  emit('action', { type: 'WEREWOLF_SPEAK' })
}
function onEnter(event: KeyboardEvent) {
  if (event.isComposing) return
  event.preventDefault()
  send()
}
function castVote() {
  if (!canVote.value || voteTarget.value == null) return
  emit('action', { type: 'WEREWOLF_VOTE', targetSeat: voteTarget.value })
  voteTarget.value = undefined
}
function confirmNight() {
  if (!canNight.value) return
  if (humanRole.value === 'WOLF' || humanRole.value === 'SEER') {
    if (nightTarget.value == null) return
    emit('action', { type: 'WEREWOLF_NIGHT', targetSeat: nightTarget.value })
    nightTarget.value = undefined
    return
  }
  if (humanRole.value === 'WITCH') {
    emit('action', {
      type: 'WEREWOLF_NIGHT',
      ...(witchSave.value && canUseAntidote.value ? { save: true } : { save: false }),
      ...(poisonTarget.value != null ? { poisonTarget: poisonTarget.value } : {}),
    })
    witchSave.value = false
    poisonTarget.value = undefined
    return
  }
  emit('action', { type: 'WEREWOLF_NIGHT' })
}
function resetInputs() {
  speech.value = ''
  voteTarget.value = undefined
  nightTarget.value = undefined
  witchSave.value = false
  poisonTarget.value = undefined
}
watch(() => chat.value.length, async () => {
  await nextTick()
  if (stick.value) scrollToBottom()
  else unread.value = true
})
watch(() => `${props.state.turn}:${phase.value}`, resetInputs)
onMounted(() => { void nextTick(() => scrollToBottom(false)) })
onBeforeUnmount(() => { unread.value = false })
</script>

<template>
  <section class="ww" :class="{ 'is-night': isNight, 'is-reduced': reducedMotion, 'is-finished': finished }" aria-label="狼人杀聊天对局">
    <geo-scape variant="werewolf" />
    <header class="ww-head">
      <div class="ww-phase-icon" :class="{ moon: isNight }" aria-hidden="true">
        <svg v-if="isNight" viewBox="0 0 24 24" fill="currentColor"><path d="M14.5 3.2A9 9 0 1 0 21 15.1 7.2 7.2 0 0 1 14.5 3.2Z" /></svg>
        <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="12" r="4.2" /><path d="M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.2 5.2l1.4 1.4M17.4 17.4l1.4 1.4M18.8 5.2l-1.4 1.4M6.6 17.4l-1.4 1.4" /></svg>
      </div>
      <div class="ww-head-title"><strong>第 {{ details?.day ?? 1 }} 天 · {{ phaseLabel }}</strong><span>{{ phaseHint }} · 存活 {{ aliveCount }} / {{ totalCount }}</span></div>
      <div class="ww-head-chips"><span v-if="human" class="ww-role-chip" :class="roleChipClass(human.role)">{{ werewolfRoleName(human.role) }}</span></div>
    </header>
    <div ref="stream" class="ww-stream" role="log" aria-live="polite" @scroll="onScroll">
      <template v-for="row in rows" :key="row.key">
        <div v-if="row.day" class="ww-day"><span>第 {{ row.day }} 天</span></div>
        <template v-else-if="row.message">
          <div v-if="row.message.kind === 'SYSTEM' || row.message.kind === 'NIGHT' || row.message.kind === 'REVEAL'" class="ww-system-row"><span class="ww-system">{{ row.message.text }}</span></div>
          <div v-else-if="row.message.kind === 'VOTE'" class="ww-system-row"><span class="ww-vote-card"><strong>{{ seatName(row.message.seat) }}</strong><span class="arrow" aria-hidden="true">→</span><strong>{{ seatName(row.message.targetSeat) }}</strong></span></div>
          <div v-else-if="row.message.kind === 'DEATH'" class="ww-system-row"><div class="ww-death" role="status"><strong>{{ seatName(row.message.targetSeat) }} 出局</strong><p>{{ row.message.text }}</p></div></div>
          <div v-else class="ww-row" :class="{ self: isSelf(row.message) }">
            <chibi-avatar class="ww-avatar" :theme="themeFor(row.message.seat)" :mood="moodFor(row.message.seat)" :thinking="false" :interactive="false" :reduced-motion="reducedMotion" :label="seatName(row.message.seat)" />
            <div class="ww-body">
              <div class="ww-meta"><strong>{{ seatName(row.message.seat) }}</strong><span v-if="roleChip(row.message.seat)" class="ww-role-chip" :class="roleClassFor(row.message.seat)">{{ roleChip(row.message.seat) }}</span><time v-if="row.message.at">{{ formatTime(row.message.at) }}</time></div>
              <div class="ww-bubble">{{ row.message.text }}</div>
            </div>
          </div>
        </template>
      </template>
      <div v-if="typingSeat != null" class="ww-typing"><chibi-avatar class="ww-avatar" :theme="themeFor(typingSeat)" :mood="moodFor(typingSeat)" :thinking="thinkingFor(typingSeat)" :interactive="false" :reduced-motion="reducedMotion" :label="`${seatName(typingSeat)}正在输入`" /><span>{{ seatName(typingSeat) }} 正在输入</span><span class="ww-dots" aria-hidden="true"><i /><i /><i /></span></div>
    </div>
    <button v-if="unread" type="button" class="ww-unread" @click="scrollToBottom()">有新消息 ↓</button>
    <footer class="ww-composer">
      <template v-if="!readonly && !finished">
        <template v-if="phase === 'DISCUSSION'">
          <template v-if="canSpeak">
            <textarea v-model="speech" maxlength="200" placeholder="以你的身份发言；Enter 发送，Shift+Enter 换行" aria-label="你的发言" @keydown.enter.exact="onEnter" />
            <div class="ww-composer-bar"><span>{{ speech.length }}/200</span><div class="ww-actions"><n-button data-action="skip" quaternary :disabled="busy" @click="skip">跳过发言</n-button><n-button data-action="send" type="primary" :disabled="!speech.trim() || busy" :loading="busy" @click="send">发送</n-button></div></div>
          </template>
          <div v-else class="ww-hint">等待 {{ seatName(currentSpeaker) }} 发言…</div>
        </template>
        <template v-else-if="phase === 'VOTE'">
          <template v-if="canVote">
            <div class="ww-targets" aria-label="选择投票目标"><button v-for="seat in targets" :key="seat" type="button" class="ww-target" :data-seat="seat" :class="{ selected: voteTarget === seat }" :aria-pressed="voteTarget === seat" :disabled="busy" @click="voteTarget = seat">{{ seatName(seat) }}<span>{{ playerFor(seat)?.votes ?? 0 }} 票</span></button></div>
            <div class="ww-composer-bar"><span>票高者出局；平票无人出局</span><n-button data-action="vote" type="primary" :disabled="voteTarget == null || busy" :loading="busy" @click="castVote">确认投票</n-button></div>
          </template>
          <div v-else class="ww-hint">投票进行中 · 等待 {{ seatName(currentSpeaker) }}</div>
        </template>
        <template v-else-if="phase === 'NIGHT'">
          <div v-if="canNight" class="ww-night-panel">
            <h3>{{ humanRole === 'WOLF' ? '狼人请睁眼' : humanRole === 'SEER' ? '预言家请睁眼' : humanRole === 'WITCH' ? '女巫请睁眼' : '天黑请闭眼' }}</h3>
            <p class="ww-night-note">{{ nightHint }}</p>
            <template v-if="humanRole === 'WOLF' || humanRole === 'SEER'">
              <div class="ww-targets" :aria-label="humanRole === 'WOLF' ? '选择袭击目标' : '选择查验目标'"><button v-for="seat in nightTargets" :key="seat" type="button" class="ww-target" :data-seat="seat" :class="{ selected: nightTarget === seat }" :aria-pressed="nightTarget === seat" :disabled="busy" @click="nightTarget = seat">{{ seatName(seat) }}</button></div>
              <div class="ww-composer-bar"><span>{{ humanRole === 'WOLF' ? '选择今晚的袭击目标' : '选择查验目标' }}</span><n-button data-action="night" type="primary" :disabled="nightTarget == null || busy" :loading="busy" @click="confirmNight">{{ humanRole === 'SEER' ? '确认查验' : '确认袭击' }}</n-button></div>
            </template>
            <template v-else-if="humanRole === 'WITCH'">
              <p v-if="human?.witchVictim != null">今晚 <strong>{{ seatName(human.witchVictim) }}</strong> 被袭击。</p>
              <label v-if="canUseAntidote" class="ww-check"><input v-model="witchSave" type="checkbox" /> 使用解药救人</label>
              <div v-if="canUsePoison" class="ww-targets" aria-label="选择毒药目标"><button v-for="seat in targets" :key="seat" type="button" class="ww-target" :data-seat="seat" :class="{ selected: poisonTarget === seat }" :aria-pressed="poisonTarget === seat" :disabled="busy" @click="poisonTarget = poisonTarget === seat ? undefined : seat">毒 {{ seatName(seat) }}</button></div>
              <div class="ww-composer-bar"><span>解药与毒药各一次；也可以都不使用</span><n-button data-action="night" type="primary" :disabled="busy" :loading="busy" @click="confirmNight">确认夜晚行动</n-button></div>
            </template>
            <div v-else class="ww-composer-bar"><span>村民没有夜间技能</span><n-button data-action="night" type="primary" :disabled="busy" :loading="busy" @click="confirmNight">闭眼等待天亮</n-button></div>
          </div>
          <div v-else class="ww-hint">{{ humanAlive ? '夜晚正在结算…' : '你已出局 · 正在观战' }}</div>
        </template>
      </template>
      <div v-else-if="readonly" class="ww-hint">回放模式 · 聊天记录只读</div>
      <div v-else class="ww-hint">本局已结束</div>
    </footer>
  </section>
</template>
