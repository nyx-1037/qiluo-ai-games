import { computed, ref, watch, type Ref } from 'vue'
import { gameData, gameErrorText, listCatalog } from '@/api/game'
import { getLeaderboard } from '@/api/lobby'
import type { Board, Leaderboard } from '@/types/lobby'
import type { GameCatalog, GameType } from '@/types/game'

export const LEADERBOARD_PAGE_SIZE = 20

export interface RankTab {
  type: GameType
  name: string
  available: boolean
  reason: string
}

/** 排行榜页签 = 目录里 ranked=true 的游戏（含暂未开放多人的条目）；文字冒险不出现。 */
export function leaderboardTabs(games: GameCatalog[]): RankTab[] {
  return games.flatMap((game) => game.type === 'ADVENTURE' || !game.multiplayer?.ranked ? [] : [{
    type: game.type,
    name: game.name,
    available: game.multiplayer.available && game.multiplayer.players.length > 0,
    reason: game.multiplayer.reason,
  }])
}

/** 不设榜的游戏只用于页脚说明，名称与原因都取目录。 */
export function unrankedGames(games: GameCatalog[]) {
  return games.flatMap((game) => game.multiplayer && !game.multiplayer.ranked ? [{ name: game.name, reason: game.multiplayer.reason }] : [])
}

/** 排行榜不轮询：榜单只在结算时变化，只在进入、切换与手动刷新时请求。 */
export function useLeaderboard(options: { eligible: Readonly<Ref<boolean>>; initialGame?: string; initialBoard?: Board; initialPage?: number }) {
  const catalog = ref<GameCatalog[]>([])
  const tabs = computed(() => leaderboardTabs(catalog.value))
  const unranked = computed(() => unrankedGames(catalog.value))
  const gameType = ref<GameType | ''>('')
  const board = ref<Board>(options.initialBoard ?? 'RATED')
  const page = ref(options.initialPage != null && options.initialPage > 0 ? Math.round(options.initialPage) : 1)
  const data = ref<Leaderboard | null>(null)
  const loading = ref(false)
  const error = ref('')
  const catalogError = ref('')
  let generation = 0

  async function loadCatalog() {
    if (catalog.value.length) return
    try {
      catalog.value = gameData(await listCatalog())
      const requested = options.initialGame?.toUpperCase()
      const initial = tabs.value.find((tab) => tab.type === requested) ?? tabs.value[0]
      if (initial && !gameType.value) gameType.value = initial.type
    } catch (errorValue) {
      catalogError.value = gameErrorText(errorValue)
    }
  }

  async function load() {
    if (!options.eligible.value || !gameType.value) return
    const ticket = ++generation
    loading.value = true
    error.value = ''
    try {
      const result = gameData(await getLeaderboard({ gameType: gameType.value, board: board.value, page: page.value, pageSize: LEADERBOARD_PAGE_SIZE }))
      if (ticket !== generation) return
      if (result.gameType !== gameType.value) throw new Error('榜单返回的游戏与当前页签不一致，请刷新后重试')
      data.value = result
    } catch (errorValue) {
      if (ticket === generation) error.value = gameErrorText(errorValue)
    } finally {
      if (ticket === generation) loading.value = false
    }
  }

  function selectGame(type: GameType) {
    if (!tabs.value.some((tab) => tab.type === type)) return
    if (gameType.value === type && page.value === 1) return
    gameType.value = type
    page.value = 1
    void load()
  }

  function selectBoard(next: Board) {
    if (board.value === next) return
    board.value = next
    page.value = 1
    void load()
  }

  function setPage(value: number) {
    const next = Math.max(1, Math.round(value))
    if (next === page.value) return
    page.value = next
    void load()
  }

  /** 我的名次跳转：按服务端名次算页，加载后聚焦我的行。 */
  async function jumpToMe(): Promise<boolean> {
    const rank = data.value?.me.rank
    if (rank == null) return false
    const target = Math.max(1, Math.ceil(rank / LEADERBOARD_PAGE_SIZE))
    page.value = target
    await load()
    return true
  }

  function refresh() { void load() }

  watch(() => options.initialGame, () => {
    const requested = options.initialGame?.toUpperCase()
    const initial = tabs.value.find((tab) => tab.type === requested)
    if (initial) selectGame(initial.type)
  })

  watch(() => options.eligible.value, (allowed) => { if (allowed && gameType.value && !data.value) void load() })

  return {
    catalog, catalogError, tabs, unranked, gameType, board, page, pageSize: LEADERBOARD_PAGE_SIZE,
    data, loading, error, loadCatalog, load, selectGame, selectBoard, setPage, jumpToMe, refresh,
  }
}
