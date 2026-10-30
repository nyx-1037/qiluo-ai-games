import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch, type Ref } from 'vue'
import { gameData, gameErrorText, listGameModels } from '@/api/game'
import { abandonAdventure, actAdventure, createAdventure, getAdventure, getAdventureContent, getAdventureUpdates, listAdventureScripts } from '@/api/adventure'
import type { AdventureAction, AdventureContent, AdventureMatch, AdventureScript, AdventureScriptId, CreateAdventure } from '@/types/adventure'
import type { GameModel } from '@/types/game'

type Flag = Readonly<Ref<boolean>>
type Identity = Readonly<Ref<string>>
export type AdventureDraft = Omit<CreateAdventure, 'commandId'>
const activePhases = new Set(['QUEUED', 'ANALYZING', 'DECIDING'])
export const adventureGenres = { MYSTERY: '悬疑', SCI_FI: '科幻', FANTASY: '奇幻', COZY: '治愈' } as const

/** 无默认模型时必须显式选择，不能擅自换成第一款可收费模型。 */
export function adventureTextModel(models: GameModel[], id: number | null) {
  return models.find((model) => model.enabled && model.kind === 'TEXT' && (id === null ? model.defaultModel : model.id === id))
}
/** UI 与测试共用表单边界；后端仍是最终校验与安全审核的权威。 */
export function adventureDraftError(draft: AdventureDraft, models: GameModel[]): string {
  if (!['HARBOR', 'SPACE', 'MOUNTAIN', 'FOREST', 'CUSTOM'].includes(draft.scriptId)) return '请选择剧本'
  if (!draft.world.name.trim() || draft.world.name.length > 40) return '世界名称须为 1–40 字'
  if (!Object.hasOwn(adventureGenres, draft.world.genre)) return '请选择世界类型'
  if (!draft.world.role.trim() || draft.world.role.length > 80) return '角色身份须为 1–80 字'
  if (!draft.world.lore.trim() || draft.world.lore.length > 1200) return '世界设定须为 1–1200 字'
  if (draft.world.exclusions.length > 200) return '排除项最多 200 字'
  if (!['SHORT', 'STANDARD'].includes(draft.length)) return '请选择篇幅'
  if (draft.scriptId === 'CUSTOM' && !draft.useModel) return '私人世界必须启用文本模型'
  if (draft.useModel && !adventureTextModel(models, draft.textModelId)) return '没有可用的 TEXT 默认模型，请明确选择已开放的文本模型；私人世界无法以内置模式创建'
  return ''
}

/** 统一处理 KeepAlive、路由授权和账号变化；隐藏只取消客户端请求，不撤回服务端任务。 */
function useLifetime(enabled: Flag, identity: Identity, callbacks: { resume: () => void; stop: () => void; reset: () => void }) {
  const active = ref(false)
  let mounted = false
  const stop = () => { active.value = false; callbacks.stop() }
  const resume = () => {
    if (!mounted || active.value || !enabled.value || !identity.value || document.hidden) return
    active.value = true
    callbacks.resume()
  }
  const visibility = () => { if (document.hidden) stop(); else resume() }
  const activate = () => { mounted = true; resume() }
  const deactivate = () => { mounted = false; stop() }
  onMounted(() => { document.addEventListener('visibilitychange', visibility); activate() })
  onActivated(activate)
  onDeactivated(deactivate)
  onBeforeUnmount(() => { deactivate(); document.removeEventListener('visibilitychange', visibility) })
  watch([enabled, identity], () => { stop(); callbacks.reset(); resume() }, { flush: 'sync' })
  return { active, stop, resume, available: () => active.value && enabled.value && !!identity.value && !document.hidden }
}

/** 工坊的失败重试保留整个创建请求；不把私人世界正文持久化到浏览器存储。 */
export function useAdventureWorkshop(enabled: Flag, identity: Identity) {
  const scripts = ref<AdventureScript[]>([])
  const models = ref<GameModel[]>([])
  const loading = ref(false)
  const pending = ref(false)
  const error = ref('')
  const modelError = ref('')
  const created = ref<AdventureMatch>()
  const uncertain = ref(false)
  const draft = ref<AdventureDraft>({ scriptId: 'HARBOR', world: { name: '', genre: 'MYSTERY', role: '', lore: '', exclusions: '' }, length: 'STANDARD', textModelId: null, useModel: false })
  let epoch = 0
  let controller: AbortController | undefined
  let command: CreateAdventure | undefined
  const stop = () => { ++epoch; controller?.abort(); controller = undefined; loading.value = false; pending.value = false }
  const lifetime = useLifetime(enabled, identity, { resume: () => { void load() }, stop, reset: () => {
    scripts.value = []; models.value = []; created.value = undefined; command = undefined; uncertain.value = false
    draft.value = { scriptId: 'HARBOR', world: { name: '', genre: 'MYSTERY', role: '', lore: '', exclusions: '' }, length: 'STANDARD', textModelId: null, useModel: false }
    error.value = ''; modelError.value = ''
  } })
  const valid = (ticket: number, signal: AbortSignal) => ticket === epoch && !signal.aborted && lifetime.available()
  const validation = computed(() => adventureDraftError(draft.value, models.value))
  const locked = computed(() => loading.value || pending.value || uncertain.value || !!created.value)
  const textModels = computed(() => models.value.filter((model) => model.enabled && model.kind === 'TEXT'))
  /** 换剧本仅发生于主动点击，覆盖世界默认值但保留用户排除项与明确模型选择。 */
  function selectScript(id: AdventureScriptId) {
    if (locked.value) return
    const script = scripts.value.find((item) => item.id === id)
    if (id !== 'CUSTOM' && !script) return
    draft.value.scriptId = id
    draft.value.world = { name: script?.name ?? '', genre: script?.genre ?? 'FANTASY', role: script?.role ?? '', lore: script?.lore ?? '', exclusions: draft.value.world.exclusions }
    if (id === 'CUSTOM') draft.value.useModel = true
  }
  async function load() {
    if (!lifetime.available() || pending.value || created.value) return
    stop()
    const current = new AbortController(); controller = current
    const ticket = epoch
    loading.value = true; error.value = ''; modelError.value = ''
    try {
      const [scriptResult, modelResult] = await Promise.allSettled([listAdventureScripts(current.signal), listGameModels(current.signal)])
      if (!valid(ticket, current.signal)) return
      if (scriptResult.status === 'rejected') throw scriptResult.reason
      scripts.value = gameData(scriptResult.value)
      if (modelResult.status === 'fulfilled') models.value = gameData(modelResult.value)
      else { models.value = []; modelError.value = gameErrorText(modelResult.reason) }
      // 重新可见只读刷新能力，不覆盖正在编辑或结果未确认的世界。
      if (!draft.value.world.name && !command && scripts.value.length) {
        loading.value = false
        selectScript(scripts.value[0]!.id)
      }
    } catch (e) { if (valid(ticket, current.signal)) error.value = gameErrorText(e) }
    finally { if (ticket === epoch) { loading.value = false; controller = undefined } }
  }
  async function create(): Promise<AdventureMatch | undefined> {
    if (!lifetime.available() || pending.value || loading.value || created.value || (!command && validation.value)) return
    const current = new AbortController(); controller = current
    const ticket = epoch
    pending.value = true; error.value = ''
    // 一旦发送就冻结 body；任何传输异常都只能由用户显式重试同一命令。
    command ??= { ...draft.value, world: { ...draft.value.world }, textModelId: draft.value.useModel ? draft.value.textModelId : null, commandId: crypto.randomUUID() }
    uncertain.value = true
    try {
      const result = gameData(await createAdventure(command, current.signal))
      if (!valid(ticket, current.signal)) return
      if (result.gameType !== 'ADVENTURE' || result.ruleVersion !== 'adventure-qiluo-v1' || !result.id) throw new Error('开局响应无效，请保留原命令重试')
      created.value = result; uncertain.value = false; command = undefined
      return result
    } catch (e) {
      if (valid(ticket, current.signal)) {
        error.value = gameErrorText(e)
        const status = (e as { response?: { status?: number } })?.response?.status
        // 明确拒绝的参数/权限/额度请求尚未创建任务，允许修正；传输错误仍锁定原命令。
        if (status && [400, 401, 403, 404, 429, 4601, 4602, 4603].includes(status)) { command = undefined; uncertain.value = false }
      }
    } finally { if (ticket === epoch) { pending.value = false; controller = undefined } }
  }
  return { scripts, models, textModels, draft, loading, pending, locked, error, modelError, validation, uncertain, created, selectScript, load, create }
}

/** 游玩只在已有活跃任务期间串行 GET；挂载、刷新、回顾均不会隐式 POST。 */
export function useAdventure(id: Readonly<Ref<string>>, enabled: Flag, identity: Identity, readOnly: Flag = ref(false)) {
  const match = ref<AdventureMatch>()
  const loading = ref(false)
  const submitting = ref(false)
  const error = ref('')
  const contentError = ref('')
  const contents = ref<AdventureContent[]>([])
  const contentLoading = ref(false)
  const hasMore = ref(true)
  const inflight = ref(false)
  let cursor = -1
  let epoch = 0
  let controller: AbortController | undefined
  let contentController: AbortController | undefined
  let timer: ReturnType<typeof setTimeout> | undefined
  let pendingCommand: { signature: string; commandId: string } | undefined
  let unchangedSince = Date.now()
  const stop = () => {
    ++epoch; controller?.abort(); contentController?.abort(); clearTimeout(timer)
    controller = undefined; contentController = undefined; timer = undefined
    loading.value = false; submitting.value = false; inflight.value = false; contentLoading.value = false
  }
  const reset = () => {
    match.value = undefined; contents.value = []; cursor = -1; hasMore.value = true
    pendingCommand = undefined; error.value = ''; contentError.value = ''
  }
  const lifetime = useLifetime(enabled, identity, { resume: () => { void refresh() }, stop, reset })
  const valid = (ticket: number, signal: AbortSignal, target: string) => ticket === epoch && !signal.aborted && lifetime.available() && target === id.value
  const jobPending = computed(() => match.value?.status === 'PLAYING' && !!match.value.job && activePhases.has(match.value.job.phase))
  const finished = computed(() => !!match.value && (match.value.status !== 'PLAYING' || match.value.phase === 'FINISHED'))
  const idle = computed(() => lifetime.active.value && enabled.value && match.value?.id === id.value && !loading.value && !submitting.value && !inflight.value && !error.value)
  const canAct = computed(() => idle.value && !readOnly.value && !finished.value && !jobPending.value && ['READY', 'NEEDS_INPUT'].includes(match.value?.phase ?? ''))
  const canAbandon = computed(() => idle.value && !readOnly.value && !finished.value)
  /** 校验记录归属与版本，防止路由切换、晚到响应及旧规则存档覆盖当前视图。 */
  function merge(next: AdventureMatch) {
    if (next.id !== id.value || next.gameType !== 'ADVENTURE' || next.ruleVersion !== 'adventure-qiluo-v1' || !Number.isSafeInteger(next.version) || next.version < 0) throw new Error('存档标识或规则版本不一致，请重新同步')
    if (match.value && next.version < match.value.version) return
    if (next.version !== match.value?.version) unchangedSince = Date.now()
    match.value = next
  }
  function schedule() {
    clearTimeout(timer); timer = undefined
    if (lifetime.available() && jobPending.value && !readOnly.value && !error.value) timer = setTimeout(() => { void poll() }, 2000)
  }
  async function poll() {
    if (!lifetime.available() || !jobPending.value || readOnly.value || inflight.value || error.value) return
    const current = new AbortController(); controller = current
    const ticket = epoch; const target = id.value
    inflight.value = true
    try {
      const next = gameData(await getAdventureUpdates(target, current.signal))
      if (!valid(ticket, current.signal, target)) return
      merge(next)
      if (jobPending.value && Date.now() - unchangedSince > 120000) error.value = '任务等待较久，已暂停轮询。请只读同步状态，不会重新生成。'
    } catch (e) { if (valid(ticket, current.signal, target)) error.value = gameErrorText(e) }
    finally { if (ticket === epoch) { inflight.value = false; controller = undefined; schedule() } }
  }
  async function refresh() {
    if (!lifetime.available() || submitting.value) return
    stop()
    const current = new AbortController(); controller = current
    const ticket = epoch; const target = id.value
    loading.value = true; inflight.value = true; error.value = ''; unchangedSince = Date.now()
    try {
      if (!target) throw new Error('缺少冒险存档编号')
      const next = gameData(await getAdventure(target, current.signal))
      if (valid(ticket, current.signal, target)) merge(next)
    } catch (e) { if (valid(ticket, current.signal, target)) error.value = gameErrorText(e) }
    finally { if (ticket === epoch) { loading.value = false; inflight.value = false; controller = undefined; schedule() } }
  }
  /** 游标单独推进、按 seq 去重；分页读不影响任务链，也不把最新正文当作已读完整历史。 */
  async function loadContent() {
    if (!lifetime.available() || contentLoading.value || !hasMore.value || !match.value) return
    const current = new AbortController(); contentController = current
    const ticket = epoch; const target = id.value; const afterSeq = cursor
    contentLoading.value = true; contentError.value = ''
    try {
      const page = gameData(await getAdventureContent(target, afterSeq, 20, current.signal))
      if (!valid(ticket, current.signal, target)) return
      if (!Array.isArray(page.items) || !Number.isSafeInteger(page.nextSeq) || page.nextSeq < cursor || (page.hasMore && page.nextSeq <= cursor)
        || page.items.some((item) => !Number.isSafeInteger(item.seq) || item.seq < 0 || item.seq > page.nextSeq)) throw new Error('正文分页游标无效，请重试只读加载')
      contents.value = [...new Map([...contents.value, ...page.items].map((item) => [item.seq, item])).values()].sort((a, b) => a.seq - b.seq)
      cursor = page.nextSeq; hasMore.value = page.hasMore
    } catch (e) { if (valid(ticket, current.signal, target)) contentError.value = gameErrorText(e) }
    finally { if (ticket === epoch) { contentLoading.value = false; contentController = undefined } }
  }
  async function mutate(kind: 'action' | 'abandon', choiceId: string | null = null, text: string | null = null): Promise<boolean> {
    if (!lifetime.available() || (kind === 'action' ? !canAct.value : !canAbandon.value) || !match.value) return false
    if (kind === 'action') {
      const supplied = Number(!!choiceId?.trim()) + Number(!!text?.trim())
      if (supplied !== 1 || (text !== null && (!match.value.useModel || text.length > 300)) || (choiceId !== null && !match.value.choices.some((choice) => choice.id === choiceId))) return false
    }
    clearTimeout(timer)
    const current = new AbortController(); controller = current
    const ticket = epoch; const target = id.value; const value = match.value
    submitting.value = true; inflight.value = true; error.value = ''
    const signature = JSON.stringify([target, value.version, kind, choiceId, text])
    if (pendingCommand?.signature !== signature) pendingCommand = { signature, commandId: crypto.randomUUID() }
    const command = { commandId: pendingCommand.commandId, expectedVersion: value.version }
    try {
      const response = kind === 'abandon' ? await abandonAdventure(target, command, current.signal)
        : await actAdventure(target, { ...command, choiceId, text } satisfies AdventureAction, current.signal)
      if (!valid(ticket, current.signal, target)) return false
      merge(gameData(response)); pendingCommand = undefined
      // 后续只读回顾可继续从上次游标读取新正文。
      hasMore.value = true
      return true
    } catch (e) { if (valid(ticket, current.signal, target)) error.value = gameErrorText(e); return false }
    finally { if (ticket === epoch) { submitting.value = false; inflight.value = false; controller = undefined; schedule() } }
  }
  watch(id, () => { lifetime.stop(); reset(); lifetime.resume() }, { flush: 'sync' })
  watch(readOnly, () => { lifetime.stop(); lifetime.resume() }, { flush: 'sync' })
  watch(() => match.value?.latestContent?.seq, (seq) => { if (seq !== undefined && seq > cursor) hasMore.value = true })
  return { match, loading, submitting, error, contentError, contents, contentLoading, hasMore, canAct, canAbandon, jobPending, finished,
    active: lifetime.active, refresh, loadContent, act: (choiceId: string | null, text: string | null) => mutate('action', choiceId, text), abandon: () => mutate('abandon') }
}
