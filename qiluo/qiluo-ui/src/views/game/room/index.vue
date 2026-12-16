<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, onBeforeRouteLeave, useRouter } from 'vue-router'
import { NButton, NInput, NModal, NSwitch, NTag } from 'naive-ui'
import { gameData, listCatalog } from '@/api/game'
import ConnectionBanner from '@/components/game/ConnectionBanner.vue'
import GameFeedback from '@/components/game/GameFeedback.vue'
import GameRulesCard from '@/components/game/GameRulesCard.vue'
import RoomInviteDialog from '@/components/game/RoomInviteDialog.vue'
import RoomSeatCard from '@/components/game/RoomSeatCard.vue'
import { useRoom } from '@/composables/useRoom'
import { formatSeconds, lobbyPath, noteLeftMatchedRoom, roomCodeLabel, roomPath, useGameRoute } from '../support'
import type { ComponentPublicInstance } from 'vue'
import type { GameCatalog } from '@/types/game'
import type { RoomMember } from '@/types/lobby'
import '@/styles/game.scss'

const router = useRouter()
const { value: routeRoomId, eligible } = useGameRoute('id')
const roomId = computed(() => routeRoomId.value)
const {
  room, loading, fatal, fatalCode, fatalTitle, fatalDetail, lastRoom, lastGameType, connection, notices, actionBusy, actionError, autoSeconds,
  setReady, setAiFill, cancelAutoStart, start, leave, rejoin, retry, refreshNow,
} = useRoom(roomId, eligible)

/* ---------- 目录只用于规则卡与“是否计分”，失败不影响房间操作 ---------- */
const catalog = ref<GameCatalog | null>(null)
watch(() => room.value?.gameType, async (type) => {
  if (!type || catalog.value?.type === type) return
  try {
    const games = gameData(await listCatalog())
    catalog.value = games.find((game) => game.type === type) ?? null
  } catch {
    catalog.value = null
  }
}, { immediate: true })
const rated = computed(() => catalog.value?.multiplayer?.rated ?? null)

/* ---------- 邀请 ---------- */
const copyState = ref<'idle' | 'done' | 'failed'>('idle')
let copyTimer: ReturnType<typeof setTimeout> | undefined
const inviteText = computed(() => {
  if (!room.value) return ''
  const origin = typeof location !== 'undefined' ? location.origin : ''
  return `【七洛】邀请你加入「${room.value.gameName}」房间\n房间号：${room.value.code}\n打开“联机大厅”，点“加入房间”输入房间号即可。${origin}/game/lobby?code=${room.value.code}\n需先开通游戏空间才能加入。`
})
async function copyInvite() {
  try {
    if (!navigator.clipboard) throw new Error('clipboard unavailable')
    await navigator.clipboard.writeText(inviteText.value)
    copyState.value = 'done'
  } catch {
    copyState.value = 'failed'
  }
  if (copyTimer !== undefined) clearTimeout(copyTimer)
  copyTimer = setTimeout(() => { copyState.value = 'idle'; copyTimer = undefined }, copyState.value === 'done' ? 2000 : 8000)
}

/* ---------- 邀请好友入房（房间头入口 + 弹窗） ---------- */
const inviteOpen = ref(false)
const inviteButtonRef = ref<ComponentPublicInstance | null>(null)
/** 仅房内成员且房间等待开局、未满员时可邀请好友；否则按钮禁用并给出可见原因。 */
const canInviteFriend = computed(() => {
  const current = room.value
  return !!current && current.amMember && current.status === 'WAITING' && current.seatsFilled < current.players
})
const inviteBlockedReason = computed(() => {
  const current = room.value
  if (!current || !current.amMember) return ''
  if (current.status !== 'WAITING') return '倒计时/对局中不能邀请好友'
  if (current.seatsFilled >= current.players) return '房间已满，无法邀请'
  return ''
})
/** 弹窗关闭：立即同步房间（轮询照常）并把焦点还给「邀请好友」触发按钮。 */
function onInviteDialogShow(value: boolean): void {
  if (inviteOpen.value === value) return
  inviteOpen.value = value
  if (value) return
  refreshNow()
  void nextTick(() => {
    const element = (inviteButtonRef.value as unknown as { $el?: HTMLElement } | null)?.$el
    if (element && !element.hasAttribute('disabled')) element.focus()
  })
}

/* ---------- 成员与状态行 ---------- */
const readyPresent = computed(() => (room.value?.members ?? []).filter((member): member is RoomMember => !!member && (member.ready || member.host) && member.online !== false).length)
const defaultSeatName = computed(() => room.value?.gameName ?? '')
const stateLine = computed(() => {
  const current = room.value
  if (!current) return ''
  if (!current.amMember) return '你不在这间房间里。'
  if (!current.amHost) {
    return current.myReady ? '已准备，等待房主开局。' : '打开“准备”表示参加下一局；未准备的成员不会被带入。'
  }
  if (current.canStart) {
    const blocked = current.startBlockedNames.length ? `；未准备：${current.startBlockedNames.join('、')}，不会被带入` : ''
    return `开局将带入 ${readyPresent.value} 人${blocked}。`
  }
  if (current.startBlockedCode === 'MEMBER_NOT_READY') return `等待 ${current.startBlockedNames.join('、')} 准备。`
  return '至少需要 2 名已准备的真人，或开启 AI 补位。'
})
const lineupText = computed(() => {
  const current = room.value
  if (!current) return ''
  const aiSeats = current.aiFill ? Math.max(0, current.players - readyPresent.value) : 0
  return current.aiFill ? `${readyPresent.value} 名真人 + ${aiSeats} 个 AI 补位` : `${readyPresent.value} 名真人`
})
const ratedText = computed(() => {
  if (rated.value === null) return '计分规则未知'
  if (!rated.value) return '不计分'
  return readyPresent.value >= 2 ? '天梯计分' : '单人练习 · 不计分'
})
const startLabel = computed(() => room.value?.amHost && readyPresent.value <= 1 && room.value.aiFill ? '单人练习 · 不计分' : '开始对局')
const canRejoin = computed(() => !!lastRoom.value && lastRoom.value.reason !== 'DISSOLVED')
const canRecreate = computed(() => !canRejoin.value && (!!lastRoom.value || fatalCode.value === 404))

/* ---------- 站内离开确认 ---------- */
const allowLeave = ref(false)
const leaveOpen = ref(false)
const pendingPath = ref('')
function askLeave(path = '') {
  pendingPath.value = path
  leaveOpen.value = true
}
const leaveDescription = computed(() => {
  const current = room.value
  const parts: string[] = []
  if (!current) return '离开这间房间？'
  if (current.status === 'COUNTDOWN') parts.push('退出会自动取消本桌自动开局。')
  if (current.amHost && current.seatsFilled <= 1) parts.push('你是最后一名在场的成员，离开后房间将解散。')
  else if (current.amHost) parts.push('你是房主。离开后房主将转给最早加入的在场成员。')
  else parts.push(`离开后需要重新加入才能回到这间房间，可用房间号 ${roomCodeLabel(current.code)}。`)
  if (current.status === 'WAITING' && current.seatsFilled > 1) parts.push('其他成员会回到等待状态。')
  parts.push('这个操作不会影响你的对局记录。')
  return parts.join('')
})
const leaveLabel = computed(() => room.value?.amHost && room.value.seatsFilled <= 1 ? '离开并解散' : '离开房间')
async function confirmLeave() {
  if (actionBusy.value === 'leave') return
  const ok = await leave()
  if (!ok) return
  allowLeave.value = true
  leaveOpen.value = false
  // 只有回大厅时才记录“退出匹配房”；去其他页面不生成重新入队提示。
  const target = pendingPath.value || lobbyPath(room.value?.gameType)
  const hint = pendingPath.value ? null : noteLeftMatchedRoom(room.value?.id ?? '')
  await router.push(hint ? lobbyPath(hint.gameType) : target)
}
onBeforeRouteLeave((to) => {
  if (allowLeave.value || !room.value || room.value.status === 'PLAYING' || !room.value.amMember) return true
  askLeave(to.fullPath)
  return false
})

/* ---------- 开局与重新加入 ---------- */
async function onStart() {
  const matchId = await start()
  if (!matchId) return
  allowLeave.value = true
  await router.push(`/game/play/${encodeURIComponent(matchId)}`)
}
const goLobby = () => { allowLeave.value = true; void router.push(lobbyPath()) }
const goPlaza = () => { allowLeave.value = true; void router.push('/game/plaza') }
function onRecreate() {
  allowLeave.value = true
  void router.push({ path: lobbyPath(lastGameType.value || undefined), query: { create: '1' } })
}
async function onRejoin() {
  if (!lastRoom.value) return
  const id = await rejoin(lastRoom.value.code)
  if (!id) return
  allowLeave.value = true
  await router.replace(roomPath(id))
}

watch(() => room.value?.matchId, (matchId) => {
  if (!matchId || allowLeave.value) return
  allowLeave.value = true
  void router.replace(`/game/play/${encodeURIComponent(matchId)}`)
})

onBeforeUnmount(() => { if (copyTimer !== undefined) clearTimeout(copyTimer) })
</script>

<template>
  <main class="ql-game-page ql-room-page">
    <header class="ql-room-head ql-panel">
      <n-button v-if="room" quaternary @click="askLeave()">← 离开房间</n-button>
      <div v-if="room" class="ql-room-title">
        <h1>{{ room.gameName }}</h1>
        <n-tag size="small">{{ room.visibility === 'PUBLIC' ? '公开' : '仅房间号' }}</n-tag>
        <span v-if="room.variantLabel" class="ql-chip">{{ room.variantLabel }}</span>
        <n-tag size="small" :type="room.status === 'PLAYING' ? 'info' : room.status === 'COUNTDOWN' ? 'warning' : 'default'">
          {{ room.status === 'PLAYING' ? '对局中' : room.status === 'COUNTDOWN' ? '即将开始' : '等待开局' }}
        </n-tag>
      </div>
      <div v-if="room" class="ql-room-code">
        <span class="ql-muted">房间号</span>
        <strong class="mono">{{ roomCodeLabel(room.code) }}</strong>
        <n-button size="small" @click="copyInvite">复制邀请</n-button>
        <n-button
          v-if="room.amMember" ref="inviteButtonRef" size="small" :disabled="!canInviteFriend"
          :aria-describedby="inviteBlockedReason ? 'room-invite-blocked' : undefined"
          @click="inviteOpen = true"
        >邀请好友</n-button>
        <span v-if="inviteBlockedReason" id="room-invite-blocked" class="ql-muted ql-room-invite-reason">{{ inviteBlockedReason }}</span>
        <span v-if="copyState === 'done'" role="status" class="ql-muted">已复制</span>
        <span v-else-if="copyState === 'failed'" role="alert" class="ql-error-text">复制失败，请手动选择房间号</span>
      </div>
    </header>

    <n-input v-if="copyState === 'failed'" :value="inviteText" type="textarea" readonly class="ql-room-invite" aria-label="邀请文本，请手动复制" />

    <connection-banner v-if="connection" :kind="connection.kind" :retry-in-seconds="connection.retryInSeconds" note="恢复后自动同步；持续断开超过房间离线阈值会被移出" />

    <div v-if="notices.length" class="ql-room-notices" role="status" aria-live="polite">
      <p v-for="notice in notices" :key="notice.id">{{ notice.text }}</p>
    </div>

    <section v-if="room && room.status === 'COUNTDOWN' && autoSeconds != null" class="ql-room-countdown ql-panel">
      <div>
        <strong>自动开局</strong>
        <span role="status" aria-live="polite" class="ql-muted">{{ autoSeconds <= 3 ? '即将开始' : '倒计时中' }}</span>
        <span class="mono" role="timer" aria-label="自动开局剩余秒数">{{ autoSeconds }} 秒后自动开始</span>
      </div>
      <div class="ql-actions">
        <n-button v-if="room.amHost" :loading="actionBusy === 'cancel'" @click="cancelAutoStart">取消自动开局</n-button>
        <n-button v-if="room.amHost" type="primary" :loading="actionBusy === 'start'" @click="onStart">立即开始</n-button>
        <n-button quaternary @click="askLeave()">退出</n-button>
      </div>
    </section>

    <game-feedback v-if="!room && !fatal" :loading="true" />
    <section v-else-if="fatal" class="ql-room-fatal ql-panel" role="status">
      <h2>{{ fatalTitle }}</h2>
      <p>{{ fatalDetail }}</p>
      <p v-if="lastRoom" class="ql-muted">房间号 {{ roomCodeLabel(lastRoom.code) }}。</p>
      <p v-if="actionError" role="alert" class="ql-error-text">{{ actionError }}</p>
      <div class="ql-actions">
        <n-button v-if="canRejoin" type="primary" :loading="actionBusy === 'rejoin'" @click="onRejoin">重新加入（{{ lastRoom ? roomCodeLabel(lastRoom.code) : '' }}）</n-button>
        <n-button v-else-if="canRecreate" type="primary" @click="onRecreate">重新创建</n-button>
        <n-button @click="goLobby">返回大厅</n-button>
        <n-button v-if="fatalCode === 403" @click="goPlaza">返回游戏广场</n-button>
        <n-button v-if="fatalCode !== 404 && fatalCode !== 403 && !lastRoom" @click="retry">重新加载</n-button>
      </div>
    </section>

    <template v-else-if="room">
      <div class="ql-room-layout">
        <section class="ql-room-seats" aria-label="成员席位">
          <room-seat-card
            v-for="(member, index) in room.members" :key="member ? `seat-${member.seat}` : `empty-${index}`"
            :member="member" :seat="index + 1" :ai-fill="room.aiFill"
          />
        </section>
        <aside class="ql-room-side">
          <section class="ql-room-info ql-panel">
            <h2>房间信息</h2>
            <dl>
              <div><dt>人数上限</dt><dd>{{ room.players }}</dd></div>
              <div><dt>规则变体</dt><dd>{{ room.variantLabel || '无' }}</dd></div>
              <div><dt>开局阵容</dt><dd>{{ lineupText }}</dd></div>
              <div><dt>计分</dt><dd>{{ ratedText }}</dd></div>
            </dl>
            <div class="ql-room-switch">
              <div><strong>AI 补位</strong><p class="ql-muted">{{ room.amHost ? '空位由本地策略补齐，不消耗额度；切换即生效' : '由房主设置' }}</p></div>
              <n-switch :value="room.aiFill" :disabled="!room.amHost || !!actionBusy" :loading="actionBusy === 'aiFill'" @update:value="setAiFill" />
            </div>
          </section>
          <game-rules-card v-if="catalog" :catalog="catalog" />
        </aside>
      </div>

      <div class="ql-room-bar ql-panel">
        <div class="ql-room-bar__state">
          <p>{{ stateLine }}</p>
          <p v-if="actionError" role="alert" class="ql-error-text">{{ actionError }}</p>
        </div>
        <div class="ql-actions">
          <n-button :loading="actionBusy === 'leave'" @click="askLeave()">离开房间</n-button>
          <template v-if="!room.amHost">
            <n-switch :value="room.myReady" :disabled="!!actionBusy" :loading="actionBusy === 'ready'" @update:value="setReady">
              <template #checked>已准备</template><template #unchecked>准备</template>
            </n-switch>
          </template>
          <n-button v-if="room.amHost" type="primary" :loading="actionBusy === 'start'" :disabled="!room.canStart" @click="onStart">{{ startLabel }}</n-button>
        </div>
      </div>
    </template>

    <n-modal :show="leaveOpen" preset="card" :title="'离开房间？'" class="ql-game-dialog ql-dialog-small" :mask-closable="actionBusy !== 'leave'" @update:show="value => { if (!value && actionBusy !== 'leave') leaveOpen = false }">
      <p>{{ leaveDescription }}</p>
      <div class="ql-actions ql-end">
        <n-button :disabled="actionBusy === 'leave'" @click="leaveOpen = false">留下</n-button>
        <n-button type="error" :loading="actionBusy === 'leave'" @click="confirmLeave">{{ leaveLabel }}</n-button>
      </div>
    </n-modal>

    <room-invite-dialog v-if="inviteOpen && room" :show="inviteOpen" :room="room" @update:show="onInviteDialogShow" />

    <footer class="ql-footnote">
      <span>{{ defaultSeatName }} · 轮询失败不会把你判为离线，恢复后自动同步。</span>
      <n-button text @click="refreshNow()">刷新房间</n-button>
    </footer>
    <router-link class="ql-back" :to="lobbyPath()">← 返回联机大厅</router-link>
  </main>
</template>

<style scoped>
.ql-room-page { display: grid; gap: 12px; }
.ql-room-head { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 10px 16px; }
.ql-room-title { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; flex: 1; min-width: 0; }
.ql-room-title h1 { font-size: 18px; }
.ql-room-code { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.ql-room-code strong { font-size: 20px; letter-spacing: 2px; }
.ql-room-invite-reason { font-size: 11px; }
.ql-room-invite { margin-bottom: 12px; }
.ql-room-notices { display: grid; gap: 4px; padding: 10px 14px; border-left: 3px solid var(--ql-primary); background: var(--ql-game-soft); border-radius: 4px; }
.ql-room-notices p { font-size: 12px; }
.ql-room-countdown { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; padding: 12px 16px; background: var(--ql-game-warm); }
.ql-room-countdown > div { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.ql-room-countdown .mono { font-size: 18px; }
.ql-room-fatal { padding: 20px; display: grid; gap: 10px; }
.ql-room-layout { display: grid; grid-template-columns: minmax(0, 1fr); gap: 16px; align-items: start; }
.ql-room-seats { display: grid; grid-template-columns: minmax(0, 1fr); gap: 10px; }
.ql-room-side { display: grid; gap: 12px; }
.ql-room-info { padding: 16px; display: grid; gap: 12px; }
.ql-room-info dl { display: grid; gap: 8px; margin: 0; }
.ql-room-info dl > div { display: flex; justify-content: space-between; gap: 12px; font-size: 13px; }
.ql-room-info dt { color: var(--ql-text-secondary); }
.ql-room-info dd { margin: 0; text-align: right; }
.ql-room-switch { display: flex; align-items: center; justify-content: space-between; gap: 12px; border-top: 1px solid var(--ql-border); padding-top: 12px; }
.ql-room-switch p { font-size: 11px; }
.ql-room-bar { position: sticky; bottom: max(8px, env(safe-area-inset-bottom)); z-index: 5; display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; padding: 14px 16px; }
.ql-room-bar__state { min-width: 0; flex: 1 1 260px; }
.ql-room-bar__state p { font-size: 12px; }
@container ql-game (min-width: 550px) {
  .ql-room-seats { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@container ql-game (min-width: 900px) {
  .ql-room-layout { grid-template-columns: minmax(0, 1fr) 300px; }
  .ql-room-seats { grid-template-columns: repeat(4, minmax(0, 1fr)); }
}
</style>
