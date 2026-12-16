<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { NButton, NInput, NModal, NTag } from 'naive-ui'
import GameFeedback from '@/components/game/GameFeedback.vue'
import PlayerAvatar from '@/components/game/PlayerAvatar.vue'
import { friendBusyHint, friendPresenceLabel, friendPresenceTagType, useFriends } from '@/composables/useFriends'
import { roomCodeLabel } from '@/views/game/support'
import { useUserStore } from '@/stores/user'
import type { FriendRow, RoomMember, RoomView } from '@/types/lobby'
import '@/styles/game.scss'

const props = defineProps<{ show: boolean; room: RoomView }>()
const emit = defineEmits<{ 'update:show': [value: boolean] }>()

const router = useRouter()
const user = useUserStore()
const eligible = computed(() => !!user.token)
/** 弹窗只在打开时加载 overview，不常驻轮询；写操作后仍用返回的 overview 更新与校准红点。 */
const friends = useFriends({ eligible, poll: false })
const {
  overview, loading, error, refreshError, busyAny, refreshNow, retry, refreshBadge,
  isBusy, inviteFriend, cancelInvite,
} = friends

const filter = ref('')
const notice = ref('')
const rowErrors = ref<Record<number, string>>({})

/* ---------- 打开时加载；关闭后请求刷新红点 ---------- */
let opened = false
function resetTransient(): void {
  filter.value = ''
  notice.value = ''
  rowErrors.value = {}
}
watch(() => props.show, (show) => {
  if (show) {
    opened = true
    resetTransient()
    void refreshNow()
    return
  }
  if (opened) {
    opened = false
    refreshBadge()
  }
}, { immediate: true })
onBeforeUnmount(() => {
  if (opened) refreshBadge()
})

/* ---------- 房间/好友派生状态 ---------- */
const roomBlockedReason = computed(() => {
  if (props.room.status !== 'WAITING') return '倒计时/对局中不能邀请好友'
  if (props.room.seatsFilled >= props.room.players) return '房间已满，无法邀请'
  return ''
})
const roomStatusText = computed(() => {
  if (props.room.status === 'COUNTDOWN') return '即将开始'
  if (props.room.status === 'PLAYING') return '对局中'
  return '等待开局'
})
const friendsList = computed<FriendRow[]>(() => overview.value?.friends ?? [])
const hasFriends = computed(() => friendsList.value.length > 0)
const filteredFriends = computed<FriendRow[]>(() => {
  const query = filter.value.trim().toLowerCase()
  if (!query) return friendsList.value
  return friendsList.value.filter((friend) => friend.nickName.toLowerCase().includes(query) || String(friend.userId).includes(query))
})
/** 成员行只有姓名（RoomMember 不含 userId）：仅当名称确定相等时才标记「已在房内」，避免错误禁用。 */
const memberNames = computed(() => new Set(
  props.room.members
    .filter((member): member is RoomMember => !!member)
    .map((member) => member.name),
))
function isInRoom(friend: FriendRow): boolean {
  return memberNames.value.has(friend.nickName)
}
function isInvited(friend: FriendRow): boolean {
  return (overview.value?.sentInvites ?? []).some((item) => item.roomId === props.room.id && item.toUserId === friend.userId)
}
const inviteKey = (friend: FriendRow) => `invite:${props.room.id}:${friend.userId}`
const cancelKey = (friend: FriendRow) => `cancel-invite:${props.room.id}:${friend.userId}`

/* ---------- 行操作 ---------- */
function clearRowError(userId: number): void {
  if (!(userId in rowErrors.value)) return
  const next = { ...rowErrors.value }
  delete next[userId]
  rowErrors.value = next
}
async function onInvite(friend: FriendRow): Promise<void> {
  if (roomBlockedReason.value) return
  clearRowError(friend.userId)
  notice.value = ''
  const result = await inviteFriend(props.room.id, friend.userId)
  if (result.ok) {
    const hint = friendBusyHint(friend.presence)
    notice.value = hint ? `已向 ${friend.nickName} 发出邀请（${hint}）` : `已向 ${friend.nickName} 发出邀请`
    return
  }
  if (result.error === '') return
  rowErrors.value = { ...rowErrors.value, [friend.userId]: result.error }
}
async function onCancelInvite(friend: FriendRow): Promise<void> {
  clearRowError(friend.userId)
  notice.value = ''
  const result = await cancelInvite(props.room.id, friend.userId)
  if (result.ok) {
    notice.value = `已撤回对 ${friend.nickName} 的邀请`
    return
  }
  if (result.error === '') return
  rowErrors.value = { ...rowErrors.value, [friend.userId]: result.error }
}
function goFriends(): void {
  emit('update:show', false)
  void router.push('/game/friends')
}
/** 行操作进行中禁止 Esc/遮罩/关闭按钮关闭，避免请求结果落到已关闭的弹窗。 */
function onShowChange(value: boolean): void {
  if (!value && busyAny.value) return
  emit('update:show', value)
}
</script>

<template>
  <n-modal
    :show="show"
    preset="card"
    :title="`邀请好友加入「${room.gameName}」`"
    class="ql-game-dialog ql-friends-invite-dialog"
    :mask-closable="!busyAny"
    :close-on-esc="!busyAny"
    :closable="!busyAny"
    @update:show="onShowChange"
  >
    <div class="ql-friends-invite">
      <p class="ql-friends-invite__meta">
        <span>房间号 <strong class="mono">{{ roomCodeLabel(room.code) }}</strong></span>
        <span class="ql-muted">· {{ roomStatusText }}</span>
      </p>
      <p v-if="roomBlockedReason" class="ql-friends-invite__blocked" role="status">{{ roomBlockedReason }}</p>

      <label class="ql-sr-only" for="friends-invite-filter">筛选好友：昵称或用户ID</label>
      <n-input
        v-model:value="filter"
        placeholder="筛选好友：昵称或用户ID"
        :maxlength="64"
        clearable
        :input-props="{ id: 'friends-invite-filter', 'aria-label': '筛选好友：昵称或用户ID' }"
      />

      <p v-if="notice" class="ql-muted" role="status">{{ notice }}</p>

      <game-feedback v-if="!overview && error" :error="error" @retry="retry" />
      <game-feedback v-else-if="!overview" :loading="true" />
      <template v-else>
        <p v-if="refreshError" role="alert" class="ql-friends-invite__refresh-error">
          <span class="ql-error-text">刷新失败：{{ refreshError }}</span>
          <n-button size="small" :loading="loading" @click="retry">重试</n-button>
        </p>
        <div v-if="!hasFriends" class="ql-friends-invite__empty">
          <p class="ql-muted">还没有好友，先去好友页添加</p>
          <n-button @click="goFriends">前往好友页</n-button>
        </div>
        <p v-else-if="!filteredFriends.length" class="ql-muted">没有匹配的好友，换个关键词试试</p>
        <ul v-else class="ql-friends-invite__list" aria-label="好友列表">
          <li v-for="friend in filteredFriends" :key="friend.userId" class="ql-friends-invite__row">
            <player-avatar :name="friend.nickName" :avatar="friend.avatar" :size="36" />
            <div class="ql-friends-invite__who">
              <strong class="ql-truncate">{{ friend.nickName }}</strong>
              <div class="ql-friends-invite__state">
                <n-tag size="small" :type="friendPresenceTagType(friend.presence)">{{ friendPresenceLabel(friend.presence) }}</n-tag>
                <span v-if="!isInRoom(friend) && !isInvited(friend) && friendBusyHint(friend.presence)" class="ql-muted">{{ friendBusyHint(friend.presence) }}</span>
              </div>
            </div>
            <div class="ql-friends-invite__action">
              <span v-if="isInRoom(friend)" class="ql-chip" aria-disabled="true">已在房内</span>
              <template v-else-if="isInvited(friend)">
                <span class="ql-muted">已邀请，等待回应</span>
                <n-button
                  size="small" :loading="isBusy(cancelKey(friend))" :aria-label="`撤回对 ${friend.nickName} 的邀请`"
                  @click="onCancelInvite(friend)"
                >撤回</n-button>
              </template>
              <n-button
                v-else size="small" type="primary" :loading="isBusy(inviteKey(friend))" :disabled="!!roomBlockedReason"
                :aria-label="`邀请 ${friend.nickName} 加入房间`" @click="onInvite(friend)"
              >邀请</n-button>
            </div>
            <p v-if="rowErrors[friend.userId]" role="alert" class="ql-error-text ql-friends-invite__error">{{ rowErrors[friend.userId] }}</p>
          </li>
        </ul>
      </template>
    </div>
  </n-modal>
</template>

<style scoped>
:global(.ql-game-dialog.ql-friends-invite-dialog) { width: min(520px, calc(100vw - 24px)) !important; }
.ql-friends-invite { display: grid; gap: 10px; min-width: 0; }
.ql-friends-invite__meta { display: flex; flex-wrap: wrap; align-items: baseline; gap: 6px; font-size: 12px; margin: 0 !important; }
.ql-friends-invite__meta strong { font-size: 14px; letter-spacing: 1px; }
.ql-friends-invite__blocked { margin: 0 !important; padding: 8px 10px; border-radius: 6px; background: var(--ql-game-warm); font-size: 12px; }
.ql-friends-invite__refresh-error { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px; margin: 0 !important; font-size: 12px; }
.ql-friends-invite__list { list-style: none; margin: 0; padding: 0; display: grid; gap: 0; max-height: min(420px, 55vh); overflow-y: auto; overscroll-behavior: contain; }
.ql-friends-invite__row { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; padding: 10px 0; border-top: 1px solid var(--ql-border); min-width: 0; }
.ql-friends-invite__list > .ql-friends-invite__row:first-child { border-top: 0; }
.ql-friends-invite__who { flex: 1 1 140px; min-width: 0; display: grid; gap: 4px; }
.ql-friends-invite__who strong { font-size: 13px; }
.ql-friends-invite__state { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; }
.ql-friends-invite__state .ql-muted { font-size: 11px; }
.ql-friends-invite__action { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: 6px; }
.ql-friends-invite__action .ql-muted { font-size: 11px; }
.ql-friends-invite__error { flex-basis: 100%; margin: 0 !important; font-size: 12px; }
.ql-friends-invite__empty { display: grid; gap: 10px; justify-items: start; padding: 6px 0; }
.ql-friends-invite__empty p { margin: 0 !important; }
.ql-sr-only { position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; border: 0; }
@media (pointer: coarse) {
  .ql-friends-invite :is(button, .n-button) { min-height: 44px; min-width: 44px; }
}
</style>
