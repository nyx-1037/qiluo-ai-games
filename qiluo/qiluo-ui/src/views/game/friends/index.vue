<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { NButton, NInput, NModal, NSkeleton, NTag } from 'naive-ui'
import GameFeedback from '@/components/game/GameFeedback.vue'
import PlayerAvatar from '@/components/game/PlayerAvatar.vue'
import {
  MAX_FRIENDS, useFriends, friendPresenceLabel, friendPresenceTagType,
} from '@/composables/useFriends'
import { dateLabel, roomCodeLabel, roomPath, useGameRoute } from '../support'
import type { ComponentPublicInstance } from 'vue'
import type { FriendInviteRow, FriendRow, FriendSearchRow, FriendUserRow } from '@/types/lobby'
import '@/styles/game.scss'

const router = useRouter()
const { eligible } = useGameRoute()
const friends = useFriends({ eligible })
const {
  overview, loading, error, refreshError, updatedAt, refreshing,
  keyword, searchItems, searchLoading, searchError, searchHint, searchTruncated, searched,
  refreshNow, retry, submitSearch, retrySearch, isBusy,
  sendFriendRequest, acceptFriendRequest, rejectFriendRequest, cancelFriendRequest, deleteFriend,
  acceptInvite, rejectInvite, friendsList,
} = friends

/* ---------- 派生数据：分区计数与本地筛选 ---------- */
const incomingList = computed<FriendUserRow[]>(() => overview.value?.incoming ?? [])
const outgoingList = computed<FriendUserRow[]>(() => overview.value?.outgoing ?? [])
const inviteList = computed<FriendInviteRow[]>(() => overview.value?.invites ?? [])
const incomingCount = computed(() => overview.value?.summary.incomingRequests ?? 0)
const inviteCount = computed(() => overview.value?.summary.invites ?? 0)
/** 红点/摘要只计收到的好友申请 + 收到的房间邀请；summary.pending 不参与红点。 */
const pendingTotal = computed(() => incomingCount.value + inviteCount.value)
const firstPendingSection = computed(() => (inviteCount.value > 0 ? 'friends-invites' : incomingCount.value > 0 ? 'friends-incoming' : 'friends-search'))

const friendFilter = ref('')
const filteredFriends = computed<FriendRow[]>(() => {
  const query = friendFilter.value.trim().toLowerCase()
  if (!query) return friendsList.value
  return friendsList.value.filter((friend) => friend.nickName.toLowerCase().includes(query) || String(friend.userId).includes(query))
})

/* ---------- 时间标签 ---------- */
const pad2 = (value: number) => String(value).padStart(2, '0')
function clockLabel(timestamp: number): string {
  if (!timestamp) return '—'
  const date = new Date(timestamp)
  return `${pad2(date.getMonth() + 1)}-${pad2(date.getDate())} ${pad2(date.getHours())}:${pad2(date.getMinutes())}`
}
const updatedClockLabel = computed(() => clockLabel(updatedAt.value))
const updatedTimeLabel = computed(() => {
  if (!updatedAt.value) return ''
  const date = new Date(updatedAt.value)
  return `${pad2(date.getHours())}:${pad2(date.getMinutes())}`
})

/* ---------- 页面播报与行内错误 ---------- */
const announcement = ref('')
const rowErrors = reactive<Record<string, string>>({})
function announce(message: string): void {
  announcement.value = message
}
function setRowError(key: string, message: string): void {
  rowErrors[key] = message
}
function clearRowError(key: string): void {
  if (key in rowErrors) delete rowErrors[key]
}

/* ---------- 复制用户 ID ---------- */
const copyStates = reactive<Record<string, 'done' | 'failed' | undefined>>({})
const copyTimers = new Map<string, ReturnType<typeof setTimeout>>()
async function copyUserId(userId: number, key: string): Promise<void> {
  try {
    if (!navigator.clipboard) throw new Error('clipboard unavailable')
    await navigator.clipboard.writeText(String(userId))
    copyStates[key] = 'done'
  } catch {
    copyStates[key] = 'failed'
  }
  const previous = copyTimers.get(key)
  if (previous !== undefined) clearTimeout(previous)
  copyTimers.set(key, setTimeout(() => {
    copyStates[key] = undefined
    copyTimers.delete(key)
  }, copyStates[key] === 'done' ? 2000 : 8000))
}

/* ---------- 空态/锚点滚动 ---------- */
const searchInputRef = ref<InstanceType<typeof NInput> | null>(null)
function scrollToSection(id: string): void {
  if (typeof document === 'undefined') return
  const element = document.getElementById(id)
  if (!element) return
  if (typeof element.scrollIntoView === 'function') element.scrollIntoView({ block: 'start', behavior: 'smooth' })
  if (element instanceof HTMLElement) element.focus({ preventScroll: true })
}
function focusSearch(): void {
  scrollToSection('friends-search')
  searchInputRef.value?.focus()
}

/* ---------- 搜索结果行操作 ---------- */
async function onSearchApply(row: FriendSearchRow): Promise<void> {
  const key = `search-${row.userId}`
  clearRowError(key)
  const result = await sendFriendRequest(row.userId)
  if (result.ok || !result.error) return
  setRowError(key, result.error)
  // 409（已是好友 / 对方已向我发出申请）后刷新总览与搜索结果，让行状态与服务端一致。
  if (result.status === 409) {
    void refreshNow()
    retrySearch()
  }
}
async function onSearchWithdraw(row: FriendSearchRow): Promise<void> {
  const key = `search-${row.userId}`
  clearRowError(key)
  const result = await cancelFriendRequest(row.userId)
  if (result.ok || !result.error) return
  setRowError(key, result.error)
  if (result.status === 404 || result.status === 409) {
    void refreshNow()
    retrySearch()
  }
}

const highlightUserId = ref<number | null>(null)
let highlightTimer: ReturnType<typeof setTimeout> | undefined
/** 「待我处理」：滚动并聚焦到对应的收到申请卡「同意」按钮；找不到时定位到申请区并聚焦区块。 */
async function locateIncoming(userId: number): Promise<void> {
  const exists = incomingList.value.some((item) => item.userId === userId)
  await nextTick()
  if (typeof document === 'undefined') return
  const target = document.getElementById(exists ? `friend-incoming-${userId}` : 'friends-incoming')
  if (!target) return
  if (typeof target.scrollIntoView === 'function') target.scrollIntoView({ block: 'center', behavior: 'smooth' })
  if (!exists) {
    if (target instanceof HTMLElement) target.focus({ preventScroll: true })
    return
  }
  highlightUserId.value = userId
  const acceptButton = target.querySelector<HTMLButtonElement>('button[data-role="accept-friend"]')
  acceptButton?.focus()
  if (highlightTimer !== undefined) clearTimeout(highlightTimer)
  highlightTimer = setTimeout(() => {
    highlightUserId.value = null
    highlightTimer = undefined
  }, 2500)
}

/* ---------- 房间邀请卡：接受/拒绝与失效处理 ---------- */
const inviteNotices = reactive<Record<string, string>>({})
function removeInviteLocally(roomId: string): void {
  if (!overview.value) return
  overview.value = { ...overview.value, invites: overview.value.invites.filter((item) => item.roomId !== roomId) }
}
async function onAcceptInvite(invite: FriendInviteRow): Promise<void> {
  const key = `invite-${invite.roomId}`
  clearRowError(key)
  delete inviteNotices[invite.roomId]
  const result = await acceptInvite(invite.roomId)
  if (result.ok && result.room) {
    inviteNotices[invite.roomId] = '已接受邀请，正在进入房间'
    await router.push(roomPath(result.room.id))
    return
  }
  if (result.error === '') return
  if (result.inviteGone) {
    removeInviteLocally(invite.roomId)
    announce(`邀请已失效：${result.error}`)
    void refreshNow()
    return
  }
  setRowError(key, result.error)
}
async function onRejectInvite(invite: FriendInviteRow): Promise<void> {
  const key = `invite-${invite.roomId}`
  clearRowError(key)
  delete inviteNotices[invite.roomId]
  const result = await rejectInvite(invite.roomId)
  if (result.ok) {
    announce('已拒绝邀请')
    return
  }
  if (result.error === '') return
  if (result.inviteGone) {
    removeInviteLocally(invite.roomId)
    announce('邀请已失效')
    void refreshNow()
    return
  }
  setRowError(key, result.error)
}

/* ---------- 好友申请：同意/拒绝/撤回 ---------- */
async function onAcceptRequest(item: FriendUserRow): Promise<void> {
  const key = `incoming-${item.userId}`
  clearRowError(key)
  const result = await acceptFriendRequest(item.userId)
  if (result.ok) {
    announce(`已同意 ${item.nickName} 的好友申请`)
    return
  }
  if (result.error === '') return
  setRowError(key, result.error)
  if (result.status === 404 || result.status === 409) void refreshNow()
}
async function onRejectRequest(item: FriendUserRow): Promise<void> {
  const key = `incoming-${item.userId}`
  clearRowError(key)
  const result = await rejectFriendRequest(item.userId)
  if (result.ok) {
    announce(`已拒绝 ${item.nickName} 的好友申请`)
    return
  }
  if (result.error === '') return
  setRowError(key, result.error)
  if (result.status === 404 || result.status === 409) void refreshNow()
}
async function onWithdrawRequest(item: FriendUserRow): Promise<void> {
  const key = `outgoing-${item.userId}`
  clearRowError(key)
  const result = await cancelFriendRequest(item.userId)
  if (result.ok) {
    announce('已撤回好友申请')
    return
  }
  if (result.error === '') return
  setRowError(key, result.error)
  if (result.status === 404 || result.status === 409) void refreshNow()
}

/* ---------- 删除好友二次确认（默认焦点取消；成功后焦点落到我的好友区块标题） ---------- */
const deleteTarget = ref<FriendRow | null>(null)
const deleteError = ref('')
const deleteCancelRef = ref<ComponentPublicInstance | null>(null)
const friendsHeadingRef = ref<HTMLElement | null>(null)
let deleteTrigger: HTMLElement | null = null
const deleting = computed(() => deleteTarget.value !== null && isBusy(`delete:${deleteTarget.value.userId}`))

function focusElement(target: unknown): void {
  if (target instanceof HTMLElement) {
    target.focus({ preventScroll: true })
    return
  }
  const focusable = target as { focus?: () => void } | null
  if (focusable && typeof focusable.focus === 'function') focusable.focus()
}
function focusDeleteCancel(): void {
  focusElement((deleteCancelRef.value as unknown as { $el?: HTMLElement } | null)?.$el)
}
function askDelete(friend: FriendRow): void {
  deleteTrigger = document.activeElement instanceof HTMLElement ? document.activeElement : null
  deleteTarget.value = friend
  deleteError.value = ''
  // 打开后默认焦点落到「取消」，避免回车直接触发不可撤销的删除。
  void nextTick(focusDeleteCancel)
}
watch(deleteTarget, async (target) => {
  if (!target) return
  await nextTick()
  focusDeleteCancel()
  await nextTick()
  focusDeleteCancel()
})
function closeDeleteModal(): void {
  if (deleting.value) return
  deleteTarget.value = null
  deleteError.value = ''
  void nextTick(() => { if (deleteTrigger) deleteTrigger.focus() })
  deleteTrigger = null
}
async function confirmDelete(): Promise<void> {
  const target = deleteTarget.value
  if (!target) return
  deleteError.value = ''
  const result = await deleteFriend(target.userId)
  if (result.ok) {
    deleteTarget.value = null
    deleteError.value = ''
    deleteTrigger = null
    announce(`已删除好友 ${target.nickName}`)
    await nextTick()
    friendsHeadingRef.value?.focus({ preventScroll: true })
    return
  }
  if (result.error !== '') deleteError.value = result.error
}

onBeforeUnmount(() => {
  copyTimers.forEach((timer) => clearTimeout(timer))
  copyTimers.clear()
  if (highlightTimer !== undefined) clearTimeout(highlightTimer)
})
</script>

<template>
  <main class="ql-game-page ql-friends-page">
    <header class="ql-page-heading">
      <div>
        <div class="ql-eyebrow">QILUO / FRIENDS</div>
        <h1>好友</h1>
        <p>和七洛玩家互加好友，邀请好友进房间。</p>
      </div>
      <div class="ql-actions">
        <span v-if="updatedTimeLabel" class="ql-muted">上次更新 {{ updatedTimeLabel }}</span>
        <n-button :loading="refreshing" @click="refreshNow">刷新</n-button>
      </div>
    </header>

    <p class="ql-sr-only" role="status" aria-live="polite">{{ announcement }}</p>

    <section v-if="overview && pendingTotal > 0" class="ql-friends-summary ql-panel" aria-label="待处理摘要">
      <p>
        待处理 <strong>{{ pendingTotal }}</strong> 项：
        <button v-if="incomingCount > 0" type="button" class="ql-friends-anchor" @click="scrollToSection('friends-incoming')">{{ incomingCount }} 条好友申请</button>
        <span v-if="incomingCount > 0 && inviteCount > 0" aria-hidden="true"> · </span>
        <button v-if="inviteCount > 0" type="button" class="ql-friends-anchor" @click="scrollToSection('friends-invites')">{{ inviteCount }} 个房间邀请</button>
      </p>
      <n-button size="small" @click="scrollToSection(firstPendingSection)">查看</n-button>
    </section>

    <section v-if="overview && refreshError" class="ql-friends-refresh-error ql-panel" role="alert">
      <p>刷新失败：{{ refreshError }}。当前显示 {{ updatedClockLabel }} 的数据。</p>
      <n-button size="small" :loading="refreshing" @click="retry">重试</n-button>
    </section>

    <game-feedback v-if="!overview && error" :error="error" @retry="retry" />
    <game-feedback v-else-if="!overview" :loading="true" />
    <template v-else>
      <!-- ① 搜索添加 -->
      <section id="friends-search" class="ql-friends-section ql-panel" aria-labelledby="friends-search-title" tabindex="-1">
        <div class="ql-section-heading">
          <h2 id="friends-search-title">搜索添加</h2>
        </div>
        <n-input
          ref="searchInputRef"
          v-model:value="keyword"
          placeholder="输入昵称或用户ID"
          :maxlength="64"
          clearable
          :input-props="{ 'aria-label': '输入昵称或用户ID搜索玩家', enterkeyhint: 'search' }"
          @keyup.enter="submitSearch"
        />
        <p v-if="searchHint" role="status" class="ql-muted">{{ searchHint }}</p>
        <p v-else-if="!keyword.trim() && !searched" class="ql-muted">输入昵称或用户ID搜索已启用账号</p>
        <p v-if="searchTruncated" role="status" class="ql-muted">结果较多，只显示前 20 位，请输入更精确的昵称或用户ID</p>
        <div v-if="searchError" class="ql-friends-search-error" role="alert">
          <span class="ql-error-text">{{ searchError }}</span>
          <n-button size="small" @click="retrySearch">重试</n-button>
        </div>
        <div v-else-if="searchLoading" class="ql-friends-loading" role="status" aria-busy="true" aria-label="正在搜索玩家">
          <n-skeleton text :repeat="2" />
          <n-skeleton text :repeat="2" />
        </div>
        <template v-else-if="searched">
          <p v-if="!searchItems.length" class="ql-muted">没有找到匹配的玩家，试试更完整的昵称或用户ID</p>
          <ul v-else class="ql-friends-list" aria-label="搜索结果">
            <li v-for="row in searchItems" :key="row.userId" class="ql-friends-row">
              <player-avatar :name="row.nickName" :avatar="row.avatar" :size="40" />
              <div class="ql-friends-who">
                <strong class="ql-truncate">{{ row.nickName }}</strong>
                <span class="ql-muted">ID {{ row.userId }}</span>
              </div>
              <div class="ql-friends-row__actions">
                <n-button
                  size="small" :aria-label="`复制 ${row.nickName} 的用户ID ${row.userId}`"
                  @click="copyUserId(row.userId, `search-${row.userId}`)"
                >{{ copyStates[`search-${row.userId}`] === 'done' ? '已复制' : '复制' }}</n-button>
                <n-button
                  v-if="row.relation === 'NONE'" size="small" type="primary"
                  :loading="isBusy(`request:${row.userId}`)" :aria-label="`向 ${row.nickName} 发送好友申请`"
                  @click="onSearchApply(row)"
                >申请</n-button>
                <template v-else-if="row.relation === 'OUTGOING'">
                  <span class="ql-chip">已申请</span>
                  <n-button
                    size="small" :loading="isBusy(`withdraw:${row.userId}`)" :aria-label="`撤回向 ${row.nickName} 的好友申请`"
                    @click="onSearchWithdraw(row)"
                  >撤回</n-button>
                </template>
                <n-button
                  v-else-if="row.relation === 'INCOMING'" size="small" :aria-label="`处理 ${row.nickName} 的好友申请`"
                  @click="locateIncoming(row.userId)"
                >待我处理</n-button>
                <n-button v-else size="small" disabled :aria-label="`${row.nickName} 已是好友`">已是好友</n-button>
              </div>
              <p v-if="copyStates[`search-${row.userId}`] === 'failed'" role="alert" class="ql-error-text ql-friends-row__note">复制失败，请手动选择用户ID</p>
              <p v-if="rowErrors[`search-${row.userId}`]" role="alert" class="ql-error-text ql-friends-row__note">{{ rowErrors[`search-${row.userId}`] }}</p>
            </li>
          </ul>
        </template>
      </section>

      <!-- ② 收到的房间邀请 -->
      <section id="friends-invites" class="ql-friends-section ql-panel" aria-labelledby="friends-invites-title" tabindex="-1">
        <div class="ql-section-heading">
          <h2 id="friends-invites-title">收到的房间邀请 <span class="ql-count">{{ inviteList.length }}</span></h2>
        </div>
        <p v-if="!inviteList.length" class="ql-muted">没有收到房间邀请</p>
        <ul v-else class="ql-friends-list" aria-label="收到的房间邀请">
          <li v-for="invite in inviteList" :key="invite.roomId" class="ql-friends-row">
            <player-avatar :name="invite.fromNickName" :avatar="invite.fromAvatar" :size="40" />
            <div class="ql-friends-who">
              <strong class="ql-truncate">{{ invite.fromNickName }}</strong>
              <p>邀请你加入「{{ invite.gameName }}」· 房间号 <strong class="mono">{{ roomCodeLabel(invite.roomCode) }}</strong></p>
              <span class="ql-muted">{{ dateLabel(invite.createdAt) }}</span>
            </div>
            <div class="ql-friends-row__actions">
              <n-button
                size="small" :loading="isBusy(`reject-invite:${invite.roomId}`)" :disabled="isBusy(`accept-invite:${invite.roomId}`)"
                :aria-label="`拒绝 ${invite.fromNickName} 的房间邀请`" @click="onRejectInvite(invite)"
              >拒绝</n-button>
              <n-button
                size="small" type="primary" :loading="isBusy(`accept-invite:${invite.roomId}`)" :disabled="isBusy(`reject-invite:${invite.roomId}`)"
                :aria-label="`接受 ${invite.fromNickName} 的邀请并加入房间`" @click="onAcceptInvite(invite)"
              >接受并加入</n-button>
            </div>
            <p v-if="inviteNotices[invite.roomId]" role="status" class="ql-muted ql-friends-row__note">{{ inviteNotices[invite.roomId] }}</p>
            <p v-if="rowErrors[`invite-${invite.roomId}`]" role="alert" class="ql-error-text ql-friends-row__note">{{ rowErrors[`invite-${invite.roomId}`] }}</p>
          </li>
        </ul>
      </section>

      <!-- ③ 收到的好友申请 -->
      <section id="friends-incoming" class="ql-friends-section ql-panel" aria-labelledby="friends-incoming-title" tabindex="-1">
        <div class="ql-section-heading">
          <h2 id="friends-incoming-title">收到的好友申请 <span class="ql-count">{{ incomingList.length }}</span></h2>
        </div>
        <p v-if="!incomingList.length" class="ql-muted">没有收到好友申请</p>
        <ul v-else class="ql-friends-list" aria-label="收到的好友申请">
          <li
            v-for="item in incomingList" :key="item.userId" :id="`friend-incoming-${item.userId}`"
            class="ql-friends-row" :class="{ highlight: highlightUserId === item.userId }"
          >
            <player-avatar :name="item.nickName" :avatar="item.avatar" :size="40" />
            <div class="ql-friends-who">
              <strong class="ql-truncate">{{ item.nickName }}</strong>
              <span class="ql-muted">ID {{ item.userId }} · {{ dateLabel(item.createdAt) }}</span>
            </div>
            <div class="ql-friends-row__actions">
              <n-button
                size="small" :loading="isBusy(`reject:${item.userId}`)" :disabled="isBusy(`accept:${item.userId}`)"
                :aria-label="`拒绝 ${item.nickName} 的好友申请`" @click="onRejectRequest(item)"
              >拒绝</n-button>
              <n-button
                size="small" type="primary" data-role="accept-friend" :loading="isBusy(`accept:${item.userId}`)" :disabled="isBusy(`reject:${item.userId}`)"
                :aria-label="`同意 ${item.nickName} 的好友申请`" @click="onAcceptRequest(item)"
              >同意</n-button>
            </div>
            <p v-if="rowErrors[`incoming-${item.userId}`]" role="alert" class="ql-error-text ql-friends-row__note">{{ rowErrors[`incoming-${item.userId}`] }}</p>
          </li>
        </ul>
      </section>

      <!-- ④ 我的好友 -->
      <section id="friends-mine" class="ql-friends-section ql-panel" aria-labelledby="friends-mine-title" tabindex="-1">
        <div class="ql-section-heading">
          <h2 id="friends-mine-title" ref="friendsHeadingRef" tabindex="-1">我的好友 <span class="ql-count">{{ friendsList.length }}/{{ MAX_FRIENDS }}</span></h2>
        </div>
        <p class="ql-muted">按成为好友时间倒序 · 状态仅表示联机活动状态，不代表是否登录</p>
        <n-input
          v-model:value="friendFilter"
          placeholder="筛选好友：昵称或用户ID"
          :maxlength="64"
          clearable
          :input-props="{ 'aria-label': '筛选好友：昵称或用户ID' }"
        />
        <div v-if="!friendsList.length" class="ql-friends-empty">
          <p class="ql-muted">还没有好友。搜索昵称或用户ID，发送好友申请。</p>
          <n-button @click="focusSearch">去搜索添加</n-button>
        </div>
        <p v-else-if="!filteredFriends.length" class="ql-muted">没有匹配的好友，换个关键词试试</p>
        <ul v-else class="ql-friends-list" aria-label="我的好友">
          <li v-for="friend in filteredFriends" :key="friend.userId" class="ql-friends-row">
            <player-avatar :name="friend.nickName" :avatar="friend.avatar" :size="44" />
            <div class="ql-friends-who">
              <strong class="ql-truncate">{{ friend.nickName }}</strong>
              <span class="ql-muted">ID {{ friend.userId }} · 成为好友 {{ dateLabel(friend.createdAt) }}</span>
            </div>
            <n-tag size="small" :type="friendPresenceTagType(friend.presence)">
              <span class="ql-friends-presence"><i class="ql-friends-presence__dot" aria-hidden="true" />{{ friendPresenceLabel(friend.presence) }}</span>
            </n-tag>
            <div class="ql-friends-row__actions">
              <n-button
                size="small" :aria-label="`复制 ${friend.nickName} 的用户ID ${friend.userId}`"
                @click="copyUserId(friend.userId, `friend-${friend.userId}`)"
              >{{ copyStates[`friend-${friend.userId}`] === 'done' ? '已复制' : '复制' }}</n-button>
              <n-button
                size="small" type="error" quaternary :aria-label="`删除好友 ${friend.nickName}`"
                @click="askDelete(friend)"
              >删除好友</n-button>
            </div>
            <p v-if="copyStates[`friend-${friend.userId}`] === 'failed'" role="alert" class="ql-error-text ql-friends-row__note">复制失败，请手动选择用户ID</p>
          </li>
        </ul>
      </section>

      <!-- ⑤ 发出的申请 -->
      <section id="friends-outgoing" class="ql-friends-section ql-panel" aria-labelledby="friends-outgoing-title" tabindex="-1">
        <div class="ql-section-heading">
          <h2 id="friends-outgoing-title">发出的申请 <span class="ql-count">{{ outgoingList.length }}</span></h2>
        </div>
        <p v-if="!outgoingList.length" class="ql-muted">没有等待对方处理的申请</p>
        <ul v-else class="ql-friends-list" aria-label="发出的好友申请">
          <li v-for="item in outgoingList" :key="item.userId" class="ql-friends-row">
            <player-avatar :name="item.nickName" :avatar="item.avatar" :size="40" />
            <div class="ql-friends-who">
              <strong class="ql-truncate">{{ item.nickName }}</strong>
              <span class="ql-muted">ID {{ item.userId }} · {{ dateLabel(item.createdAt) }}</span>
            </div>
            <div class="ql-friends-row__actions">
              <n-button
                size="small" :loading="isBusy(`withdraw:${item.userId}`)"
                :aria-label="`撤回向 ${item.nickName} 的好友申请`" @click="onWithdrawRequest(item)"
              >撤回</n-button>
            </div>
            <p v-if="rowErrors[`outgoing-${item.userId}`]" role="alert" class="ql-error-text ql-friends-row__note">{{ rowErrors[`outgoing-${item.userId}`] }}</p>
          </li>
        </ul>
      </section>
    </template>

    <n-modal
      :show="deleteTarget !== null"
      preset="card"
      :title="deleteTarget ? `删除好友「${deleteTarget.nickName}」？` : '删除好友？'"
      class="ql-game-dialog ql-dialog-small ql-friends-delete-dialog"
      :mask-closable="!deleting"
      :close-on-esc="!deleting"
      :closable="!deleting"
      :auto-focus="false"
      @after-enter="focusDeleteCancel"
      @update:show="value => { if (!value) closeDeleteModal() }"
    >
      <p>删除后将同时从双方好友列表移除，未处理的房间邀请将失效。此操作无法撤销；不会影响正在进行的房间或对局。</p>
      <p v-if="deleteError" role="alert" class="ql-error-text">{{ deleteError }}</p>
      <div class="ql-actions ql-end">
        <n-button ref="deleteCancelRef" :disabled="deleting" @click="closeDeleteModal">取消</n-button>
        <n-button type="error" :loading="deleting" @click="confirmDelete">删除好友</n-button>
      </div>
    </n-modal>
  </main>
</template>

<style scoped>
.ql-friends-page { max-width: 920px; display: grid; gap: 12px; }
.ql-sr-only { position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; border: 0; }
.ql-friends-summary { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 10px; padding: 10px 14px; }
.ql-friends-summary p { font-size: 13px; min-width: 0; }
.ql-friends-anchor { border: 0; background: none; padding: 0 2px; color: var(--ql-primary); font: inherit; cursor: pointer; text-decoration: underline; min-height: 32px; }
.ql-friends-anchor:hover { text-decoration: none; }
.ql-friends-refresh-error { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 10px; padding: 10px 14px; border-color: var(--ql-danger); }
.ql-friends-refresh-error p { flex: 1; min-width: 200px; font-size: 12px; color: var(--ql-danger); }
.ql-friends-section { padding: 16px; display: grid; gap: 10px; min-width: 0; }
.ql-friends-section:focus { outline: none; }
.ql-friends-list { list-style: none; margin: 0; padding: 0; display: grid; gap: 0; }
.ql-friends-row { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; padding: 10px 0; border-top: 1px solid var(--ql-border); min-width: 0; border-radius: 6px; }
.ql-friends-list > .ql-friends-row:first-child { border-top: 0; }
.ql-friends-row.highlight { background: var(--ql-game-soft); outline: 2px solid var(--ql-primary); outline-offset: -2px; padding-left: 8px; padding-right: 8px; }
.ql-friends-who { flex: 1 1 140px; min-width: 0; display: grid; gap: 2px; }
.ql-friends-who strong { font-size: 13px; }
.ql-friends-who p { font-size: 12px; }
.ql-friends-who .ql-muted, .ql-friends-who span { font-size: 11px; }
.ql-friends-row__actions { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; }
.ql-friends-row__note { flex-basis: 100%; font-size: 12px; }
.ql-friends-search-error { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.ql-friends-search-error span { font-size: 12px; }
.ql-friends-loading { display: grid; gap: 6px; padding: 4px 0; }
.ql-friends-presence { display: inline-flex; align-items: center; gap: 5px; }
.ql-friends-presence__dot { display: inline-block; width: 6px; height: 6px; border-radius: 50%; background: currentColor; }
.ql-friends-empty { display: grid; gap: 10px; justify-items: start; padding: 6px 0; }
@media (pointer: coarse) {
  .ql-friends-page :is(button, .ql-friends-anchor) { min-height: 44px; min-width: 44px; }
  .ql-friends-row__actions .n-button { min-height: 44px; min-width: 44px; }
}
@container ql-game (max-width: 640px) {
  .ql-friends-section { padding: 12px; }
  .ql-friends-row__actions { width: 100%; justify-content: flex-end; }
}
</style>
