<script setup lang="ts">
import { computed, onActivated, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { NButton, NForm, NFormItem, NModal, NPagination, NRadioButton, NRadioGroup, NSelect, NSwitch, NTag } from 'naive-ui'
import GameArtwork from '@/components/game/GameArtwork.vue'
import GameFeedback from '@/components/game/GameFeedback.vue'
import PlayerAvatar from '@/components/game/PlayerAvatar.vue'
import ConnectionBanner from '@/components/game/ConnectionBanner.vue'
import RoomCodeInput from '@/components/game/RoomCodeInput.vue'
import { useLobby } from '@/composables/useLobby'
import { consumeLeftMatchedRoom, formatSeconds, lobbyPath, matchPlayPath, roomCodeLabel, roomPath, useGameRoute, type MatchQueueParams } from '../support'
import type { GameType } from '@/types/game'
import type { Visibility } from '@/types/lobby'
import '@/styles/game.scss'

const route = useRoute()
const router = useRouter()
const { eligible } = useGameRoute()
const lobby = useLobby({ eligible, initialGame: typeof route.query.game === 'string' ? route.query.game : '' })
const {
  catalogError, catalogLoading, channels, playableChannels, selectedGame, rooms, roomTotal, page, pageSize, roomsLoading, roomsLoaded, roomsError,
  me, meError, meActionError, retryMe, connection, queue, matchedRoom, queueError, queueNotice, cancelFailed, queueLost, waitedMs: waitingMs, showWaitingExits,
  submitting, submittingAction, submitError, enqueueing, cancelling, lastQueue,
  selectGame, setPage, retry, refresh, loadCatalog, create, join, startMatchmaking, cancelMatchmakingWait, quickAiMatch, leaveMyRoom,
} = lobby

const currentChannel = computed(() => selectedGame.value === 'ALL' ? null : channels.value.find((channel) => channel.type === selectedGame.value) ?? null)
const myRoom = computed(() => me.value?.room ?? null)
const myLiveMatch = computed(() => me.value?.liveMatch ?? null)
const myQueue = computed(() => me.value?.queue ?? null)

/* ---------- 地址栏：频道可分享；“加入房间”链接用 ?code= 预填 ---------- */
function syncChannel() {
  const query = { ...route.query }
  if (selectedGame.value === 'ALL') delete query.game
  else query.game = selectedGame.value
  if (query.game === route.query.game) return
  void router.replace({ path: route.path, query }).catch(() => undefined)
}
function stripQuery(key: string) {
  if (typeof route.query[key] !== 'string') return
  const query = { ...route.query }
  delete query[key]
  void router.replace({ path: route.path, query }).catch(() => undefined)
}
function chooseChannel(type: 'ALL' | GameType) {
  if (type !== 'ALL' && !playableChannels.value.some((channel) => channel.type === type)) return
  selectGame(type)
  syncChannel()
}

/* ---------- 我的联机上下文 ---------- */
function backToRoom() { if (myRoom.value) void router.push(roomPath(myRoom.value.id)) }
async function leaveCurrentRoom() {
  const ok = await leaveMyRoom()
  if (!ok) {
    leaveMessageError.value = meActionError.value
    if (meActionError.value) window.$message?.error(meActionError.value)
    return
  }
  leaveMessageError.value = ''
  leaveConfirmOpen.value = false
}
const leaveConfirmOpen = ref(false)
const leaveMessageError = ref('')
const leaveDescription = computed(() => {
  const room = myRoom.value
  if (!room) return '离开这间房间？'
  const parts: string[] = []
  if (room.status === 'COUNTDOWN') parts.push('离开会取消本桌自动开局。')
  if (room.amHost && room.seatsFilled <= 1) parts.push('你是唯一在场的成员，离开后房间将解散。')
  else if (room.amHost) parts.push('你是房主，离开后房主会转给最早加入的在场成员。')
  else parts.push('离开后需要重新加入才能回到这间房间。')
  parts.push('这个操作不会影响你的对局记录。')
  return parts.join('')
})

/* ---------- 创建房间 ---------- */
const createOpen = ref(false)
const createGame = ref<GameType | ''>('')
const createVisibility = ref<Visibility>('PUBLIC')
const createPlayers = ref(2)
const createVariant = ref('')
const createAiFill = ref(false)
const createChannel = computed(() => playableChannels.value.find((channel) => channel.type === createGame.value) ?? null)
const createVariantOptions = computed(() => createChannel.value?.variants ?? [])
const createPlayerOptions = computed(() => {
  const channel = createChannel.value
  if (!channel) return [] as number[]
  const bound = channel.variantPlayers[createVariant.value]
  return bound ? [bound] : channel.players
})
const createPlayersBound = computed(() => createChannel.value?.variantPlayers[createVariant.value] != null)

function applyCreateDefaults() {
  const channel = createChannel.value
  if (!channel) return
  if (!channel.variants.some((variant) => variant.value === createVariant.value)) createVariant.value = channel.defaultVariant
  const bound = channel.variantPlayers[createVariant.value]
  const maximum = bound ?? Math.max(...channel.players)
  if (!createPlayerOptions.value.includes(createPlayers.value)) createPlayers.value = maximum
}
function openCreate(game: GameType | '' = '') {
  if (!createGame.value || (game && game !== createGame.value)) {
    createGame.value = game || playableChannels.value[0]?.type || ''
    createVariant.value = ''
  }
  applyCreateDefaults()
  submitError.value = ''
  createOpen.value = true
}
function onCreateGame(value: GameType) {
  createGame.value = value
  createVariant.value = ''
  applyCreateDefaults()
}
function onCreateVariant(value: string) {
  createVariant.value = value
  applyCreateDefaults()
}
const createHint = computed(() => createChannel.value
  ? `开局阵容最多 ${createPlayers.value} 人 · ${createChannel.value.rated ? '天梯计分' : '不计分'}`
  : '正在读取游戏目录')
async function submitCreate() {
  const channel = createChannel.value
  if (!channel) return
  const room = await create({
    gameType: channel.type,
    visibility: createVisibility.value,
    players: createPlayers.value,
    variant: createVariant.value || undefined,
    aiFill: createAiFill.value,
  })
  if (!room) return
  createOpen.value = false
  await router.push(roomPath(room.id))
}

/* ---------- 加入房间 ---------- */
const joinOpen = ref(false)
const joinCode = ref('')
function openJoin(code = '') {
  joinCode.value = /^\d{6}$/.test(code) ? code : ''
  submitError.value = ''
  joinOpen.value = true
  if (typeof route.query.code === 'string' && route.query.code) {
    const query = { ...route.query }
    delete query.code
    void router.replace({ path: route.path, query }).catch(() => undefined)
  }
}
async function submitJoin() {
  const room = await join(joinCode.value)
  if (!room) return
  joinOpen.value = false
  await router.push(roomPath(room.id))
}
const joiningCode = ref('')
const joinRowError = ref('')
async function joinFromRow(code: string) {
  if (joiningCode.value) return
  joiningCode.value = code
  joinRowError.value = ''
  const room = await join(code)
  joiningCode.value = ''
  if (room) { await router.push(roomPath(room.id)); return }
  joinRowError.value = submitError.value
  refresh()
}

/* ---------- 快速匹配 ---------- */
const matchOpen = ref(false)
const matchGame = ref<GameType | ''>('')
const matchVariant = ref('')
const matchPlayers = ref(2)
/** 仅“创建房间”触发的取消失败才提供 [重试取消]，并在成功后继续打开建房。 */
const cancelRetryForCreate = ref(false)
const matchChannel = computed(() => playableChannels.value.find((channel) => channel.type === matchGame.value) ?? null)
const matchVariantOptions = computed(() => matchChannel.value?.variants ?? [])
const matchPlayerOptions = computed(() => {
  const channel = matchChannel.value
  if (!channel) return [] as number[]
  const bound = channel.variantPlayers[matchVariant.value]
  return bound ? [bound] : channel.players
})
function applyMatchDefaults() {
  const channel = matchChannel.value
  if (!channel) return
  if (!channel.variants.some((variant) => variant.value === matchVariant.value)) matchVariant.value = channel.defaultVariant
  const bound = channel.variantPlayers[matchVariant.value]
  const minimum = bound ?? Math.min(...channel.players)
  if (!matchPlayerOptions.value.includes(matchPlayers.value)) matchPlayers.value = minimum
}
function openMatch(game: GameType | '' = '') {
  if (!matchGame.value || (game && game !== matchGame.value)) {
    matchGame.value = game || playableChannels.value[0]?.type || ''
    matchVariant.value = ''
  }
  applyMatchDefaults()
  queueError.value = ''
  matchOpen.value = true
}
async function submitMatch() {
  const channel = matchChannel.value
  if (!channel) return
  const status = await startMatchmaking({
    gameType: channel.type,
    variant: matchVariant.value || undefined,
    players: matchPlayers.value,
  })
  if (status === 'FAILED') return
  matchOpen.value = false
  if (matchedRoom.value) await router.push(roomPath(matchedRoom.value.id))
}
async function onCreateFromQueue() {
  const game = queue.value?.gameType
  const status = await cancelMatchmakingWait()
  // 只有确认取消成功（非 FAILED）才打开建房；已配对直接进房并说明原因。
  if (status === 'MATCHED') { cancelRetryForCreate.value = false; window.$message?.info('取消前已配对成功，正在进入房间'); return }
  if (status === 'FAILED') {
    cancelRetryForCreate.value = true
    if (queueError.value) window.$message?.error(queueError.value)
    return
  }
  cancelRetryForCreate.value = false
  openCreate(game ?? '')
}
async function onQuickAi() {
  const target = queue.value
  if (!target) return
  const matchId = await quickAiMatch(target.gameType, target.variant)
  if (matchId) await router.push(matchPlayPath({ gameType: target.gameType, id: matchId }))
  else if (queueError.value) window.$message?.error(queueError.value)
}
async function cancelQueue() {
  const status = await cancelMatchmakingWait()
  if (status === 'MATCHED') { cancelRetryForCreate.value = false; window.$message?.info('取消前已配对成功，正在进入房间'); return }
  if (status === 'FAILED') {
    cancelRetryForCreate.value = false
    if (queueError.value) window.$message?.error(queueError.value)
    return
  }
  cancelRetryForCreate.value = false
  queueNotice.value = '已取消匹配。'
}

/* ---------- 取消后的重新匹配 / 退出匹配房后的重新入队 ---------- */
function reMatch() {
  const params = lastQueue.value
  if (!params) { openMatch(); queueNotice.value = ''; return }
  openMatch(params.gameType)
  if (matchVariantOptions.value.some((variant) => variant.value === params.variant)) matchVariant.value = params.variant
  if (params.players && matchPlayerOptions.value.includes(params.players)) matchPlayers.value = params.players
  queueNotice.value = ''
}
const requeueHint = ref<MatchQueueParams | null>(null)
const requeueError = ref('')
function pullRequeueHint() {
  const hint = consumeLeftMatchedRoom()
  if (hint) { requeueHint.value = hint; requeueError.value = '' }
}
async function requeue() {
  const hint = requeueHint.value
  if (!hint) return
  requeueError.value = ''
  const status = await startMatchmaking({ gameType: hint.gameType, variant: hint.variant || undefined, players: hint.players || undefined })
  if (status === 'FAILED') {
    requeueError.value = queueError.value || '重新入队失败，请重试。'
    window.$message?.error(requeueError.value)
    return
  }
  requeueHint.value = null
}

watch(matchedRoom, (room) => { if (room) void router.push(roomPath(room.id)) })
watch([channels, () => route.query.game], () => {
  // 目录未加载时绝不清空 ?game=：深链要等元数据到达后再判断是否可用。
  if (!channels.value.length) return
  const requested = typeof route.query.game === 'string' ? route.query.game.toUpperCase() : ''
  if (requested && !channels.value.some((channel) => channel.type === requested && channel.available)) {
    // 目录确认该频道不可用：回落到“全部”，并同步地址栏。
    if (selectedGame.value !== 'ALL') selectGame('ALL')
    syncChannel()
    return
  }
  if (requested && selectedGame.value === 'ALL') {
    selectGame(requested as GameType)
    return
  }
  // 频道切换统一回写地址栏，刷新后保持。
  if (selectedGame.value !== 'ALL' && selectedGame.value !== requested) syncChannel()
}, { immediate: true })
watch(() => route.query.game, (value) => {
  if (!channels.value.length) return
  const requested = typeof value === 'string' ? value.toUpperCase() : ''
  if (requested && channels.value.some((channel) => channel.type === requested && channel.available)) {
    if (requested !== selectedGame.value) selectGame(requested as GameType)
    return
  }
  if (selectedGame.value !== 'ALL') selectGame('ALL')
  if (requested) syncChannel()
})

/* ---------- ?create=1：从房间错误态“重新创建”直接打开建房 ---------- */
const pendingCreate = ref(false)
const pendingCreateGame = ref('')
function consumeCreateQuery() {
  if (typeof route.query.create !== 'string') return
  const requested = typeof route.query.game === 'string' ? route.query.game.toUpperCase() : ''
  stripQuery('create')
  // 缓存的页面重新激活时目录已在：立即打开；首次加载则等目录到达。
  const ready = playableChannels.value.find((channel) => channel.type === requested)?.type ?? playableChannels.value[0]?.type
  if (ready) { openCreate(ready); return }
  pendingCreateGame.value = requested
  pendingCreate.value = true
}
watch(playableChannels, (list) => {
  if (!pendingCreate.value || !list.length) return
  pendingCreate.value = false
  const requested = list.find((channel) => channel.type === pendingCreateGame.value)
  openCreate(requested?.type ?? list[0]!.type)
})

onMounted(() => {
  pullRequeueHint()
  consumeCreateQuery()
  const code = typeof route.query.code === 'string' ? route.query.code : ''
  if (/^\d{6}$/.test(code)) openJoin(code)
})
onActivated(() => {
  pullRequeueHint()
  consumeCreateQuery()
})
</script>

<template>
  <main class="ql-game-page ql-lobby-page">
    <header class="ql-page-heading">
      <div>
        <div class="ql-eyebrow">QILUO / LOBBY</div>
        <h1>联机大厅</h1>
        <p>和真人对一局：加入公开房间，或凭 6 位房间号找朋友。</p>
      </div>
      <div class="ql-actions">
        <n-button :disabled="!!queue" @click="openCreate()">创建房间</n-button>
        <n-button :disabled="!!queue" @click="openJoin()">加入房间</n-button>
        <n-button type="primary" :disabled="!!queue || !playableChannels.length" @click="openMatch()">快速匹配</n-button>
      </div>
      <p v-if="queue" class="ql-lobby-head-note" role="status">匹配中，请先取消匹配，再创建或加入房间。</p>
    </header>

    <connection-banner v-if="connection" :kind="connection.kind" :retry-in-seconds="connection.retryInSeconds" />
    <p v-if="catalogError" class="ql-muted" role="status">游戏目录暂时无法加载，暂时不能建房或匹配。<n-button text @click="loadCatalog">重试</n-button><router-link class="ql-text-link" to="/game/plaza">返回游戏广场</router-link></p>
    <p v-else-if="catalogLoading && !channels.length" class="ql-muted" role="status">正在读取游戏目录…</p>
    <section v-if="queueLost && !queue" class="ql-lobby-me ql-panel" role="status">
      <span class="ql-status-dot" aria-hidden="true" />
      <p>{{ queueError || '你离开太久，已自动退出匹配队列。' }}</p>
      <div class="ql-actions"><n-button size="small" @click="reMatch">重新匹配</n-button></div>
    </section>
    <section v-if="queueNotice && !queue" class="ql-lobby-me ql-panel" role="status">
      <span class="ql-status-dot" aria-hidden="true" />
      <p>{{ queueNotice }}</p>
      <div class="ql-actions">
        <n-button size="small" @click="reMatch">重新匹配</n-button>
        <n-button size="small" quaternary @click="queueNotice = ''">关闭</n-button>
      </div>
    </section>
    <section v-if="requeueHint && !queue" class="ql-lobby-me ql-panel" role="status">
      <span class="ql-status-dot" aria-hidden="true" />
      <p>你已退出匹配房间。</p>
      <p v-if="requeueError" role="alert" class="ql-error-text">{{ requeueError }}</p>
      <div class="ql-actions">
        <n-button size="small" type="primary" :loading="enqueueing" @click="requeue">重新入队</n-button>
        <n-button size="small" quaternary @click="requeueHint = null">关闭</n-button>
      </div>
    </section>
    <p v-if="meError" class="ql-muted" role="status">联机状态暂时无法读取。<n-button text @click="retryMe">重试</n-button><router-link class="ql-text-link" to="/game/plaza">返回游戏广场</router-link></p>

    <section v-if="!queue && (myRoom || myQueue || myLiveMatch)" class="ql-lobby-me ql-panel" aria-label="我的联机状态">
      <template v-if="myRoom">
        <span class="ql-status-dot" aria-hidden="true" />
        <p>你正在房间 <strong class="mono">{{ roomCodeLabel(myRoom.code) }}</strong>（{{ myRoom.gameName }}）等待开局。</p>
        <div class="ql-actions">
          <n-button size="small" @click="backToRoom">回到房间</n-button>
          <n-button size="small" :loading="submitting && submittingAction === 'leave'" @click="leaveConfirmOpen = true">离开房间</n-button>
        </div>
        <p v-if="meActionError" role="alert" class="ql-error-text">{{ meActionError }}</p>
      </template>
      <template v-else-if="myQueue">
        <span class="ql-status-dot" aria-hidden="true" />
        <p>你正在匹配中（{{ myQueue.gameName }}）{{ myQueue.variantLabel ? ` · ${myQueue.variantLabel}` : '' }}。</p>
        <div class="ql-actions"><n-button size="small" @click="refresh()">回到匹配</n-button></div>
      </template>
      <template v-else-if="myLiveMatch">
        <span class="ql-status-dot" aria-hidden="true" />
        <p>你有一场联机对局正在进行{{ myLiveMatch.myTurn ? ' · 轮到你行动' : '' }}{{ myLiveMatch.hosted ? ' · 你的席位正由系统代管' : '' }}。</p>
        <div class="ql-actions"><router-link class="ql-link-button" :to="matchPlayPath({ gameType: myLiveMatch.gameType, id: myLiveMatch.matchId })">回到对局</router-link></div>
      </template>
    </section>

    <section v-if="queue" class="ql-lobby-match ql-panel" aria-label="匹配等待">
      <div class="ql-section-heading">
        <h2>匹配中 · {{ queue.gameName }}<template v-if="queue.variantLabel"> · {{ queue.variantLabel }}</template> · {{ queue.players }} 人</h2>
        <span class="mono" role="timer">{{ formatSeconds(waitingMs / 1000) }}</span>
      </div>
      <p>同池排队 <strong>{{ queue.poolSize }}</strong> 人（含你；后台中的人暂不参与配对）。配对成功后进入房间，10 秒后自动开局。</p>
      <p v-if="queueError" role="alert" class="ql-error-text">{{ queueError }}</p>
      <div v-if="showWaitingExits" class="ql-lobby-wait-exits">
        <p>已经等了 {{ formatSeconds(waitingMs / 1000) }}。不想再等？</p>
        <div class="ql-actions">
          <n-button @click="onCreateFromQueue">创建房间</n-button>
          <n-button @click="onQuickAi">开一局人机</n-button>
          <n-button quaternary>继续等待</n-button>
        </div>
      </div>
      <div class="ql-actions ql-end">
        <n-button v-if="cancelFailed && cancelRetryForCreate" type="warning" quaternary :loading="cancelling" @click="onCreateFromQueue">重试取消</n-button>
        <n-button type="error" quaternary :loading="cancelling" @click="cancelQueue">取消匹配</n-button>
      </div>
    </section>

    <div v-else class="ql-lobby-layout">
      <nav class="ql-lobby-channels ql-panel" aria-label="频道">
        <div class="ql-eyebrow">频道</div>
        <button type="button" class="ql-channel" :class="{ selected: selectedGame === 'ALL' }" :aria-current="selectedGame === 'ALL' ? 'true' : undefined" @click="chooseChannel('ALL')">全部</button>
        <button
          v-for="channel in channels" :key="channel.type" type="button" class="ql-channel"
          :class="{ selected: selectedGame === channel.type, disabled: !channel.available }"
          :aria-current="selectedGame === channel.type ? 'true' : undefined" :disabled="!channel.available"
          @click="chooseChannel(channel.type)"
        >
          <span>{{ channel.name }}</span>
          <small v-if="!channel.available">{{ channel.reason }}</small>
        </button>
      </nav>

      <section class="ql-lobby-main">
        <div v-if="currentChannel" class="ql-lobby-channel-head ql-panel">
          <game-artwork :type="currentChannel.type" class="ql-lobby-art" />
          <div class="ql-lobby-channel-copy">
            <h2>{{ currentChannel.name }}</h2>
            <div class="ql-card-meta">
              <span>{{ currentChannel.players.join(' / ') }} 人</span>
              <span>{{ currentChannel.rated ? '天梯计分' : '不计分' }}</span>
              <span v-if="currentChannel.variants.length">{{ currentChannel.variants.map((variant) => variant.label).join(' · ') }}</span>
            </div>
            <div class="ql-actions"><n-button size="small" @click="openCreate(currentChannel.type)">创建房间</n-button><n-button size="small" @click="openMatch(currentChannel.type)">快速匹配</n-button></div>
          </div>
        </div>
        <div v-else class="ql-lobby-channel-head ql-panel">
          <div class="ql-lobby-channel-copy"><h2>全部公开房间</h2><p class="ql-muted">按创建时间排列；切到具体频道可以只看一款游戏。</p></div>
        </div>

        <p v-if="joinRowError" role="alert" class="ql-error-text">{{ joinRowError }}</p>
        <p v-if="roomsLoaded && roomsError" role="alert" class="ql-error-text">{{ roomsError }} <n-button text @click="retry()">重试</n-button></p>
        <game-feedback
          :loading="roomsLoading && !roomsLoaded" :error="!roomsLoaded ? roomsError : ''"
          :empty="roomsLoaded && !rooms.length"
          :empty-text="selectedGame === 'ALL' ? '大厅里还没有公开房间。你来开第一间。' : '这个频道还没有公开房间。创建一间等朋友，或直接快速匹配。'"
          @retry="retry()"
        >
          <div class="ql-actions ql-lobby-empty-actions"><n-button type="primary" @click="openCreate()">创建房间</n-button><n-button @click="openMatch()">快速匹配</n-button></div>
        </game-feedback>
        <div v-if="!roomsLoaded && roomsError" class="ql-actions ql-lobby-error-actions">
          <router-link class="ql-link-button" to="/game/plaza">返回游戏广场</router-link>
        </div>

        <div v-if="rooms.length" class="ql-lobby-rooms">
          <article v-for="room in rooms" :key="room.id" class="ql-lobby-room ql-panel">
            <player-avatar :name="room.hostName" :avatar="room.hostAvatar" :size="38" />
            <div class="ql-lobby-room__body">
              <strong>{{ room.gameName }}<template v-if="room.variantLabel"> · {{ room.variantLabel }}</template></strong>
              <p class="ql-muted">房主 {{ room.hostName }} · {{ room.joined }}/{{ room.players }} 人<template v-if="room.aiFill"> · AI 补位</template></p>
              <div class="ql-actions">
                <n-tag size="small" :type="room.status === 'COUNTDOWN' ? 'warning' : 'default'">{{ room.status === 'COUNTDOWN' ? '即将开始' : '等待开局' }}</n-tag>
                <span v-if="!room.joinable && room.joinBlockedCode" class="ql-muted">{{ room.joinBlockedCode === 'FULL' ? '已满' : room.joinBlockedCode === 'STARTED' ? '已开局' : '即将开始' }}</span>
              </div>
            </div>
            <n-button :disabled="!room.joinable" :loading="joiningCode === room.code" @click="joinFromRow(room.code)">加入</n-button>
          </article>
        </div>
        <n-pagination
          v-if="roomTotal > pageSize" class="ql-lobby-pagination" :page="page" :item-count="roomTotal" :page-size="pageSize"
          :page-slot="5" @update:page="setPage"
        />
      </section>
    </div>

    <n-modal :show="createOpen" preset="card" title="创建房间" class="ql-game-dialog" :mask-closable="!submitting" @update:show="value => { if (!value && !submitting) createOpen = false }">
      <n-form label-placement="top" @submit.prevent="submitCreate">
        <n-form-item label="游戏">
          <n-select :value="createGame || null" :options="playableChannels.map(channel => ({ label: channel.name, value: channel.type }))" :disabled="submitting || !playableChannels.length" @update:value="onCreateGame" />
        </n-form-item>
        <n-form-item label="规则变体">
          <n-radio-group v-if="createVariantOptions.length > 1" :value="createVariant" :disabled="submitting" @update:value="onCreateVariant">
            <n-radio-button v-for="variant in createVariantOptions" :key="variant.value" :value="variant.value">{{ variant.label }}</n-radio-button>
          </n-radio-group>
          <span v-else-if="createVariantOptions.length === 1" class="ql-muted">{{ createVariantOptions[0]?.label }}</span>
          <span v-else class="ql-muted">该游戏没有变体</span>
        </n-form-item>
        <n-form-item label="人数上限">
          <n-radio-group v-if="createPlayerOptions.length > 1 && !createPlayersBound" :value="createPlayers" :disabled="submitting" @update:value="value => createPlayers = value">
            <n-radio-button v-for="count in createPlayerOptions" :key="count" :value="count">{{ count }} 人</n-radio-button>
          </n-radio-group>
          <span v-else class="ql-muted">{{ createPlayers }} 人{{ createPlayersBound ? '（由变体决定）' : '' }}</span>
        </n-form-item>
        <n-form-item label="公开到大厅">
          <n-switch v-model:value="createVisibility" checked-value="PUBLIC" unchecked-value="PRIVATE" :disabled="submitting" />
        </n-form-item>
        <n-form-item label="允许 AI 补位">
          <n-switch v-model:value="createAiFill" :disabled="submitting" />
        </n-form-item>
        <p class="ql-muted">{{ createHint }}</p>
        <p v-if="submitError" role="alert" class="ql-error-text">{{ submitError }}</p>
        <div class="ql-actions ql-end">
          <n-button :disabled="submitting" @click="createOpen = false">取消</n-button>
          <n-button type="primary" attr-type="submit" :loading="submitting" :disabled="!createChannel">{{ submittingAction === 'create' ? '创建中…' : '创建房间' }}</n-button>
        </div>
      </n-form>
    </n-modal>

    <n-modal :show="joinOpen" preset="card" title="加入房间" class="ql-game-dialog ql-dialog-small" @update:show="value => { if (!value && !submitting) joinOpen = false }">
      <p>输入朋友发来的 6 位房间号。前导 0 同样有效，可直接粘贴。</p>
      <room-code-input v-model="joinCode" :disabled="submitting" @submit="submitJoin" />
      <p v-if="joinCode && joinCode.length < 6" class="ql-muted">还需要 {{ 6 - joinCode.length }} 位数字。</p>
      <p v-if="submitError" role="alert" class="ql-error-text">{{ submitError }}</p>
      <div class="ql-actions ql-end">
        <n-button :disabled="submitting" @click="joinOpen = false">取消</n-button>
        <n-button type="primary" :loading="submitting" :disabled="!/^\d{6}$/.test(joinCode)" @click="submitJoin">加入房间</n-button>
      </div>
    </n-modal>

    <n-modal :show="matchOpen" preset="card" title="快速匹配" class="ql-game-dialog" :mask-closable="!enqueueing" @update:show="value => { if (!value && !enqueueing) matchOpen = false }">
      <n-form label-placement="top" @submit.prevent="submitMatch">
        <n-form-item label="游戏">
          <n-select :value="matchGame || null" :options="playableChannels.map(channel => ({ label: channel.name, value: channel.type }))" :disabled="enqueueing || !playableChannels.length" @update:value="value => { matchGame = value; matchVariant = ''; applyMatchDefaults() }" />
        </n-form-item>
        <n-form-item label="规则变体">
          <n-radio-group v-if="matchVariantOptions.length > 1" :value="matchVariant" :disabled="enqueueing" @update:value="value => { matchVariant = value; applyMatchDefaults() }">
            <n-radio-button v-for="variant in matchVariantOptions" :key="variant.value" :value="variant.value">{{ variant.label }}</n-radio-button>
          </n-radio-group>
          <span v-else-if="matchVariantOptions.length === 1" class="ql-muted">{{ matchVariantOptions[0]?.label }}</span>
          <span v-else class="ql-muted">该游戏没有变体</span>
        </n-form-item>
        <n-form-item label="目标人数">
          <n-radio-group v-if="matchPlayerOptions.length > 1" :value="matchPlayers" :disabled="enqueueing" @update:value="value => matchPlayers = value">
            <n-radio-button v-for="count in matchPlayerOptions" :key="count" :value="count">{{ count }} 人</n-radio-button>
          </n-radio-group>
          <span v-else class="ql-muted">{{ matchPlayers }} 人</span>
        </n-form-item>
        <p class="ql-muted">同池在场且不在后台的玩家够人数即配对；配对成功后进入房间，10 秒后自动开局，期间可退出。</p>
        <p v-if="queueError" role="alert" class="ql-error-text">{{ queueError }}</p>
        <div class="ql-actions ql-end">
          <n-button :disabled="enqueueing" @click="matchOpen = false">取消</n-button>
          <n-button type="primary" attr-type="submit" :loading="enqueueing" :disabled="!matchChannel">开始匹配</n-button>
        </div>
      </n-form>
    </n-modal>

    <n-modal :show="leaveConfirmOpen" preset="card" title="离开房间？" class="ql-game-dialog ql-dialog-small" :mask-closable="submittingAction !== 'leave'" @update:show="value => { if (!value && submittingAction !== 'leave') leaveConfirmOpen = false }">
      <p>{{ leaveDescription }}</p>
      <p v-if="leaveMessageError" role="alert" class="ql-error-text">{{ leaveMessageError }}</p>
      <div class="ql-actions ql-end">
        <n-button :disabled="submittingAction === 'leave'" @click="leaveConfirmOpen = false">留下</n-button>
        <n-button type="error" :loading="submittingAction === 'leave'" @click="leaveCurrentRoom">离开房间</n-button>
      </div>
    </n-modal>

    <footer class="ql-footnote">
      <span>房间局与匹配局都计入天梯；不计分的对局会在结果里说明原因。</span>
      <router-link class="ql-text-link" :to="lobbyPath()">刷新大厅</router-link>
    </footer>
  </main>
</template>

<style scoped>
.ql-lobby-me { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 12px 16px; margin-bottom: 16px; }
.ql-lobby-me p { flex: 1; min-width: 0; font-size: 13px; }
.ql-lobby-layout { display: grid; grid-template-columns: minmax(0, 1fr); gap: 16px; align-items: start; }
.ql-lobby-channels { padding: 12px; display: grid; gap: 4px; align-content: start; }
.ql-lobby-channels .ql-eyebrow { padding: 6px 8px; }
.ql-channel { display: flex; flex-direction: column; align-items: flex-start; gap: 2px; width: 100%; min-height: 44px; padding: 8px 10px; border: 0; border-left: 2px solid transparent; background: none; color: var(--ql-text); text-align: left; cursor: pointer; font-size: 13px; }
.ql-channel:hover { background: var(--ql-game-soft); }
.ql-channel.selected { border-left-color: var(--ql-primary); background: var(--ql-game-soft); color: var(--ql-primary); font-weight: 600; }
.ql-channel.disabled { color: var(--ql-text-secondary); cursor: not-allowed; opacity: .7; }
.ql-channel small { font-size: 10px; color: var(--ql-text-secondary); }
.ql-lobby-main { display: grid; gap: 12px; min-width: 0; }
.ql-lobby-channel-head { display: grid; grid-template-columns: minmax(0, 1fr); overflow: hidden; }
.ql-lobby-art { width: 100%; height: auto; border-bottom: 1px solid var(--ql-border); }
.ql-lobby-channel-copy { padding: 16px; display: grid; gap: 8px; }
.ql-lobby-rooms { display: grid; gap: 8px; }
.ql-lobby-room { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 12px 16px; }
.ql-lobby-room__body { flex: 1; min-width: 0; display: grid; gap: 4px; }
.ql-lobby-room__body strong { font-size: 13px; }
.ql-lobby-room__body p { font-size: 11px; }
.ql-lobby-pagination { justify-content: center; margin-top: 8px; }
.ql-lobby-empty-actions { justify-content: center; margin-top: 12px; }
.ql-lobby-error-actions { justify-content: center; }
.ql-lobby-head-note { flex-basis: 100%; font-size: 11px; color: var(--ql-text-secondary); }
.ql-lobby-match { padding: 20px; display: grid; gap: 12px; }
.ql-lobby-match .mono { font-size: 18px; }
.ql-lobby-wait-exits { border-top: 1px solid var(--ql-border); padding-top: 12px; display: grid; gap: 8px; }
@container ql-game (min-width: 900px) {
  .ql-lobby-layout { grid-template-columns: 200px minmax(0, 1fr); }
  .ql-lobby-channel-head { grid-template-columns: 220px minmax(0, 1fr); }
  .ql-lobby-art { border-bottom: 0; border-right: 1px solid var(--ql-border); height: 100%; object-fit: cover; }
}
</style>
