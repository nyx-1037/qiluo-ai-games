import { computed, ref } from 'vue'
import { gameData, gameErrorText } from '@/api/game'
import { getHistory, getHistoryStats } from '@/api/lobby'
import type { Arena, HistoryPage, HistoryRow, HistoryStats, Outcome } from '@/types/lobby'
import type { GameType } from '@/types/game'

export const HISTORY_PAGE_SIZE = 20
/** “结果”下拉合并了原状态与我的结果：进行中走 status，其余走 outcome。 */
export type HistoryResult = 'ALL' | 'PLAYING' | Outcome

export interface HistoryFilterState {
  gameType: 'ALL' | GameType | 'ADVENTURE'
  result: HistoryResult
  arena: 'ALL' | Arena
  keyword: string
}

export const emptyHistoryFilters = (): HistoryFilterState => ({ gameType: 'ALL', result: 'ALL', arena: 'ALL', keyword: '' })

export function hasHistoryFilters(filters: HistoryFilterState): boolean {
  return filters.gameType !== 'ALL' || filters.result !== 'ALL' || filters.arena !== 'ALL' || filters.keyword.trim() !== ''
}

/** 对局记录：服务端筛选与分页；战绩统计独立加载，统计失败不阻断列表。 */
export function useHistory(options: { eligible: Readonly<Ref<boolean>> }) {
  const filters = ref<HistoryFilterState>(emptyHistoryFilters())
  const page = ref(1)
  const data = ref<HistoryPage | null>(null)
  const loading = ref(false)
  const error = ref('')
  const stats = ref<HistoryStats | null>(null)
  const statsLoading = ref(false)
  const statsError = ref('')
  let generation = 0
  let statsGeneration = 0

  const rows = computed<HistoryRow[]>(() => data.value?.rows ?? [])
  const total = computed(() => data.value?.total ?? 0)
  const activeFilters = computed(() => hasHistoryFilters(filters.value))

  function clearAll() {
    filters.value = emptyHistoryFilters()
    page.value = 1
    void load()
    void loadStats()
  }

  async function load() {
    if (!options.eligible.value) return
    const ticket = ++generation
    loading.value = true
    error.value = ''
    try {
      const current = filters.value
      const result = gameData(await getHistory({
        gameType: current.gameType === 'ALL' ? undefined : current.gameType,
        status: current.result === 'PLAYING' ? 'PLAYING' : undefined,
        outcome: current.result === 'ALL' || current.result === 'PLAYING' ? undefined : current.result,
        arena: current.arena === 'ALL' ? undefined : current.arena,
        keyword: current.keyword.trim() || undefined,
        page: page.value,
        pageSize: HISTORY_PAGE_SIZE,
      }))
      if (ticket !== generation) return
      data.value = result
      if (result.page > 0 && result.page !== page.value) page.value = result.page
    } catch (errorValue) {
      if (ticket === generation) error.value = gameErrorText(errorValue)
    } finally {
      if (ticket === generation) loading.value = false
    }
  }

  async function loadStats() {
    if (!options.eligible.value) return
    const ticket = ++statsGeneration
    statsLoading.value = true
    statsError.value = ''
    try {
      const result = gameData(await getHistoryStats())
      if (ticket === statsGeneration) stats.value = result
    } catch (errorValue) {
      if (ticket === statsGeneration) statsError.value = gameErrorText(errorValue)
    } finally {
      if (ticket === statsGeneration) statsLoading.value = false
    }
  }

  function setFilter<K extends keyof HistoryFilterState>(key: K, value: HistoryFilterState[K]) {
    if (filters.value[key] === value) return
    filters.value = { ...filters.value, [key]: value }
    page.value = 1
    void load()
  }

  function setGame(gameType: HistoryFilterState['gameType']) { setFilter('gameType', gameType) }
  function setResult(result: HistoryResult) { setFilter('result', result) }
  function setArena(arena: 'ALL' | Arena) { setFilter('arena', arena) }
  function setKeyword(keyword: string) { setFilter('keyword', keyword) }

  function setPage(value: number) {
    const next = Math.max(1, Math.round(value))
    if (next === page.value) return
    page.value = next
    void load()
  }

  function applyQuery(query: Record<string, unknown>, allowedGames: string[]) {
    const pick = (key: string) => typeof query[key] === 'string' ? query[key] as string : ''
    const gameType = pick('game')
    const result = pick('result')
    const arena = pick('arena')
    const keyword = pick('keyword')
    const pageValue = Number(pick('page'))
    filters.value = {
      gameType: allowedGames.includes(gameType) ? gameType as HistoryFilterState['gameType'] : 'ALL',
      result: result === 'PLAYING' || result === 'WIN' || result === 'LOSS' || result === 'DRAW' || result === 'UNFINISHED' ? result : 'ALL',
      arena: arena === 'SOLO' || arena === 'MULTI' ? arena : 'ALL',
      keyword,
    }
    page.value = Number.isSafeInteger(pageValue) && pageValue > 0 ? pageValue : 1
  }

  function retry() { void load() }
  function retryStats() { void loadStats() }

  return {
    filters, page, pageSize: HISTORY_PAGE_SIZE, data, rows, total, loading, error, activeFilters,
    stats, statsLoading, statsError,
    load, loadStats, setGame, setResult, setArena, setKeyword, setPage, clearAll, applyQuery, retry, retryStats,
  }
}
