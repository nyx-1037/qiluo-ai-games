// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { computed, defineComponent, h, KeepAlive, nextTick, reactive, ref } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { adventureDraftError, adventureTextModel, useAdventure, useAdventureWorkshop } from '@/composables/useAdventure'
import Workshop from '@/views/game/adventure/index.vue'
import Play from '@/views/game/adventure/play.vue'
import AdventureArtwork from '@/components/game/AdventureArtwork.vue'
import { adventureMockScripts, createAdventureMockService } from '@/mocks/adventure'
import { seedModels } from '@/mocks/fixtures'
import type { AdventureContentPage, AdventureMatch, CreateAdventure } from '@/types/adventure'
import type { ApiResponse } from '@/types/api'

/** 使用真实 Vue 生命周期和 DOM；只替换 HTTP 与路由边界，不替换业务组合式逻辑。 */
const api = vi.hoisted(() => ({ listAdventureScripts: vi.fn(), createAdventure: vi.fn(), getAdventure: vi.fn(), getAdventureUpdates: vi.fn(), getAdventureContent: vi.fn(), actAdventure: vi.fn(), abandonAdventure: vi.fn(), listGameModels: vi.fn(), getCatalog: vi.fn() }))
vi.mock('@/api/adventure', () => api)
vi.mock('@/api/game', async (original) => ({ ...await original<typeof import('@/api/game')>(), listGameModels: api.listGameModels, getCatalog: api.getCatalog }))
const context = reactive({ token: 'session-a', permissions: ['game:match:play', 'game:match:query'], eligible: true, id: 'adventure-a', review: false })
const push = vi.fn()
vi.mock('@/stores/user', () => ({ useUserStore: () => context }))
vi.mock('@/views/game/support', () => ({ useGameRoute: () => ({ eligible: computed(() => context.eligible), value: computed(() => context.id) }) }))
vi.mock('vue-router', async (original) => ({ ...await original<typeof import('vue-router')>(), useRouter: () => ({ push }), useRoute: () => ({ query: reactive({ get review() { return context.review ? '1' : undefined } }) }) }))

const wrappers: VueWrapper[] = []
const response = <T,>(data: T): ApiResponse<T> => ({ code: 200, msg: '', data })
function draft(): CreateAdventure {
  const script = adventureMockScripts[0]!
  return { commandId: 'create-a', scriptId: script.id, world: { name: script.name, genre: script.genre, role: script.role, lore: script.lore, exclusions: '' }, length: 'STANDARD', useModel: false, textModelId: null }
}
function makeMatch(change: Partial<AdventureMatch> = {}): AdventureMatch {
  const mock = createAdventureMockService()
  const value = mock.handle('POST', '/game/adventures', 'owner', draft(), 'normal')!.body.data as AdventureMatch
  mock.dispose()
  return { ...value, id: 'adventure-a', ...change }
}
const deferred = <T,>() => {
  let resolve!: (value: T) => void
  let reject!: (error: unknown) => void
  const promise = new Promise<T>((done, fail) => { resolve = done; reject = fail })
  return { promise, resolve, reject }
}
function component(screen: typeof Workshop | typeof Play) {
  const wrapper = mount(screen, { global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } }, attachTo: document.body })
  wrappers.push(wrapper); return wrapper
}
function gameplay(readOnly = false) {
  const id = ref('adventure-a'); const enabled = ref(true); const identity = ref('session-a'); const review = ref(readOnly); const shown = ref(true)
  let state!: ReturnType<typeof useAdventure>
  const page = defineComponent({ setup() { state = useAdventure(id, enabled, identity, review); return () => h('div') } })
  const wrapper = mount(defineComponent({ setup: () => () => h(KeepAlive, null, { default: () => shown.value ? h(page) : null }) }))
  wrappers.push(wrapper)
  return { get state() { return state }, id, enabled, identity, review, shown, wrapper }
}
function workshop() {
  const enabled = ref(true); const identity = ref('session-a')
  let state!: ReturnType<typeof useAdventureWorkshop>
  const wrapper = mount(defineComponent({ setup() { state = useAdventureWorkshop(enabled, identity); return () => h('div') } }))
  wrappers.push(wrapper); return { get state() { return state }, enabled, identity }
}
const hidden = (value: boolean) => { Object.defineProperty(document, 'hidden', { configurable: true, value }); document.dispatchEvent(new Event('visibilitychange')) }
beforeEach(() => {
  setActivePinia(createPinia())
  vi.useFakeTimers(); vi.resetAllMocks(); hidden(false)
  // Vue 首次创建渲染器会等待浏览器 DevTools 3 秒；提供空 hook，计时器断言仅衡量业务清理。
  vi.stubGlobal('__VUE_DEVTOOLS_GLOBAL_HOOK__', { emit: vi.fn() })
  Object.assign(context, { token: 'session-a', eligible: true, id: 'adventure-a', review: false, permissions: ['game:match:play', 'game:match:query'] })
  api.listAdventureScripts.mockResolvedValue(response(adventureMockScripts)); api.listGameModels.mockResolvedValue(response(seedModels()))
  api.getCatalog.mockResolvedValue(response({ type: 'ADVENTURE', ruleVersion: 'adventure-qiluo-v1', name: '文字冒险', subtitle: '', description: '', players: '单人冒险', duration: '短篇', rules: [], minAi: 0, maxAi: 0 }))
  api.getAdventure.mockResolvedValue(response(makeMatch())); api.getAdventureUpdates.mockResolvedValue(response(makeMatch()))
  api.getAdventureContent.mockResolvedValue(response({ items: [], nextSeq: -1, hasMore: false }))
  api.actAdventure.mockResolvedValue(response(makeMatch({ version: 1 }))); api.abandonAdventure.mockResolvedValue(response(makeMatch({ version: 1, status: 'ABANDONED', phase: 'FINISHED' })))
  api.createAdventure.mockResolvedValue(response(makeMatch()))
})
afterEach(() => { wrappers.splice(0).forEach((wrapper) => wrapper.unmount()); document.body.replaceChildren(); expect(vi.getTimerCount()).toBe(0); vi.useRealTimers(); vi.unstubAllGlobals() })

describe('冒险工坊验证与命令稳定性', () => {
  it('四剧本 cards 与私人世界可切换，表单显示默认角色并保留排除项', async () => {
    const wrapper = component(Workshop); await flushPromises()
    expect(wrapper.findAll('[data-script]')).toHaveLength(5)
    await wrapper.get('[name="exclusions"]').setValue('不出现惊吓')
    await wrapper.get('[data-script="SPACE"]').trigger('click')
    expect((wrapper.get('[name="worldName"]').element as HTMLInputElement).value).toBe('星港回声')
    expect((wrapper.get('[name="role"]').element as HTMLInputElement).value).toBe(adventureMockScripts[1]!.role)
    expect((wrapper.get('[name="exclusions"]').element as HTMLTextAreaElement).value).toBe('不出现惊吓')
    expect(api.createAdventure).not.toHaveBeenCalled()
  })
  it('CUSTOM 无TEXT模型明确阻止，决策模型不会被选中；无默认时不暗选其他模型', async () => {
    api.listGameModels.mockResolvedValue(response(seedModels().filter((model) => model.kind === 'DECISION')))
    const wrapper = component(Workshop); await flushPromises()
    await wrapper.get('[data-script="CUSTOM"]').trigger('click')
    await wrapper.get('[name="worldName"]').setValue('私人海岛')
    await wrapper.get('[name="role"]').setValue('地图绘制员')
    await wrapper.get('[name="lore"]').setValue('岛屿随着潮汐移动。')
    expect(wrapper.text()).toContain('没有可用的 TEXT 默认模型')
    expect(wrapper.get('button[type="submit"]').attributes('disabled')).toBeDefined()
    await wrapper.get('form').trigger('submit'); expect(api.createAdventure).not.toHaveBeenCalled()
    expect(adventureTextModel(seedModels().map((model) => ({ ...model, defaultModel: false })), null)).toBeUndefined()
    expect(adventureTextModel(seedModels(), 2)).toBeUndefined()
    expect(adventureTextModel(seedModels(), 4)?.id).toBe(4)
  })
  it('所有契约长度和篇幅边界都经过前端校验', () => {
    for (const change of [{ name: '' }, { name: '字'.repeat(41) }, { role: '字'.repeat(81) }, { lore: '' }, { lore: '字'.repeat(1201) }, { exclusions: '字'.repeat(201) }]) {
      const input = draft(); input.world = { ...input.world, ...change }
      expect(adventureDraftError(input, seedModels())).not.toBe('')
    }
    expect(adventureDraftError(draft(), [])).toBe('')
    expect(adventureDraftError({ ...draft(), scriptId: 'CUSTOM' }, seedModels())).toContain('必须启用')
  })
  it('创建 pending 锁定；丢失响应后重试保持完全相同 body 和 commandId', async () => {
    const page = workshop(); await flushPromises()
    const wait = deferred<ApiResponse<AdventureMatch>>()
    api.createAdventure.mockReturnValueOnce(wait.promise)
    const first = page.state.create(); await page.state.create()
    expect(api.createAdventure).toHaveBeenCalledTimes(1); expect(page.state.locked.value).toBe(true)
    const original = api.createAdventure.mock.calls[0]![0]
    page.state.selectScript('SPACE'); expect(page.state.draft.value.scriptId).toBe('HARBOR')
    wait.reject(new Error('响应丢失')); await first
    expect(page.state.uncertain.value).toBe(true)
    await page.state.create()
    expect(api.createAdventure.mock.calls[1]![0]).toEqual(original)
    expect(page.state.created.value?.id).toBe('adventure-a')
  })
  it('创建隐藏会取消并拒收晚到响应；账号变化擦除私人世界', async () => {
    const page = workshop(); await flushPromises()
    const wait = deferred<ApiResponse<AdventureMatch>>(); api.createAdventure.mockReturnValueOnce(wait.promise)
    const task = page.state.create(); const signal = api.createAdventure.mock.calls[0]![1] as AbortSignal
    hidden(true); expect(signal.aborted).toBe(true)
    wait.resolve(response(makeMatch())); await task; expect(page.state.created.value).toBeUndefined()
    page.identity.value = 'session-b'; expect(page.state.draft.value.world.lore).toBe('')
    hidden(false); await flushPromises(); expect(api.createAdventure).toHaveBeenCalledTimes(1)
  })
  it('明确拒绝创建后可修正表单，但不会自动重发', async () => {
    const page = workshop(); await flushPromises()
    api.createAdventure.mockRejectedValueOnce(Object.assign(new Error('设定需修正'), { response: { status: 400 } }))
    await page.state.create()
    expect(page.state.uncertain.value).toBe(false); expect(page.state.locked.value).toBe(false)
    page.state.selectScript('FOREST'); expect(page.state.draft.value.scriptId).toBe('FOREST')
    expect(api.createAdventure).toHaveBeenCalledTimes(1)
  })
  it('模型列表失败不阻断内置模式，显式模型不被换成默认值', async () => {
    api.listGameModels.mockRejectedValueOnce(new Error('模型列表不可用'))
    const page = workshop(); await flushPromises()
    expect(page.state.validation.value).toBe(''); expect(page.state.modelError.value).toContain('模型列表不可用')
    await page.state.create(); expect(api.createAdventure.mock.calls[0]![0].useModel).toBe(false)
  })
})

describe('冒险串行请求与回顾', () => {
  it('首次挂载、普通刷新和只读回顾从不POST或无任务轮询', async () => {
    const page = gameplay(true); await flushPromises()
    await page.state.refresh(); await page.state.loadContent(); await vi.advanceTimersByTimeAsync(10000)
    expect(api.getAdventureUpdates).not.toHaveBeenCalled()
    expect(await page.state.act('observe', null)).toBe(false); expect(await page.state.abandon()).toBe(false)
    expect(api.actAdventure).not.toHaveBeenCalled(); expect(api.createAdventure).not.toHaveBeenCalled(); expect(api.abandonAdventure).not.toHaveBeenCalled()
  })
  it('只在已有活跃任务时2秒串行GET，慢请求不积压，完成后停止', async () => {
    const match = makeMatch({ phase: 'GENERATING', job: { id: 'job', phase: 'QUEUED', source: 'BUILTIN', message: '', startedAt: '', elapsedMs: 0 } })
    api.getAdventure.mockResolvedValue(response(match))
    const wait = deferred<ApiResponse<AdventureMatch>>(); api.getAdventureUpdates.mockReturnValueOnce(wait.promise)
    const page = gameplay(); await flushPromises()
    await vi.advanceTimersByTimeAsync(1999); expect(api.getAdventureUpdates).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(10001); expect(api.getAdventureUpdates).toHaveBeenCalledTimes(1)
    expect(page.state.canAct.value).toBe(false)
    wait.resolve(response(makeMatch({ version: 1 }))); await flushPromises()
    await vi.advanceTimersByTimeAsync(10000); expect(api.getAdventureUpdates).toHaveBeenCalledTimes(1)
    expect(api.actAdventure).not.toHaveBeenCalled(); expect(page.state.canAct.value).toBe(true)
  })
  it('选项和自由动作互斥、pending锁定、失败需先同步，再使用同commandId重试', async () => {
    api.getAdventure.mockResolvedValue(response(makeMatch({ useModel: true })))
    const page = gameplay(); await flushPromises()
    expect(await page.state.act('observe', '查看')).toBe(false)
    expect(await page.state.act(null, '字'.repeat(301))).toBe(false)
    const wait = deferred<ApiResponse<AdventureMatch>>(); api.actAdventure.mockReturnValueOnce(wait.promise)
    const first = page.state.act(null, '查看灯塔')
    expect(await page.state.act('observe', null)).toBe(false)
    wait.reject(new Error('超时')); await first
    expect(await page.state.act(null, '查看灯塔')).toBe(false)
    await page.state.refresh(); await page.state.act(null, '查看灯塔')
    expect(api.actAdventure).toHaveBeenCalledTimes(2)
    expect(api.actAdventure.mock.calls[0]![1]).toEqual(api.actAdventure.mock.calls[1]![1])
    expect(api.actAdventure.mock.calls[1]![1]).toMatchObject({ choiceId: null, text: '查看灯塔', expectedVersion: 0 })
  })
  it('路由改变、账号变化与并发刷新都不能接收旧响应', async () => {
    const old = deferred<ApiResponse<AdventureMatch>>(); api.getAdventure.mockReturnValueOnce(old.promise)
    const page = gameplay(); const signal = api.getAdventure.mock.calls[0]![1] as AbortSignal
    api.getAdventure.mockResolvedValue(response(makeMatch({ id: 'adventure-b', version: 5 })))
    page.id.value = 'adventure-b'; await flushPromises(); expect(signal.aborted).toBe(true)
    old.resolve(response(makeMatch({ version: 99 }))); await flushPromises(); expect(page.state.match.value?.id).toBe('adventure-b')
    const stale = deferred<ApiResponse<AdventureMatch>>(); api.getAdventure.mockReturnValueOnce(stale.promise)
    const refresh = page.state.refresh(); await page.state.refresh()
    stale.resolve(response(makeMatch({ id: 'adventure-b', version: 100 }))); await refresh
    expect(page.state.match.value?.version).toBe(5)
    page.identity.value = ''; expect(page.state.match.value).toBeUndefined(); expect(page.state.contents.value).toEqual([])
  })
  it('拒绝返回错误ID或回退版本，终局始终不能操作', async () => {
    api.getAdventure.mockResolvedValueOnce(response(makeMatch({ id: 'wrong' })))
    const page = gameplay(); await flushPromises(); expect(page.state.error.value).toContain('存档标识')
    api.getAdventure.mockResolvedValueOnce(response(makeMatch({ version: 5 }))); await page.state.refresh()
    api.getAdventure.mockResolvedValueOnce(response(makeMatch({ version: 3 }))); await page.state.refresh()
    expect(page.state.match.value?.version).toBe(5)
    api.getAdventure.mockResolvedValueOnce(response(makeMatch({ version: 6, status: 'FINISHED', phase: 'FINISHED' }))); await page.state.refresh()
    expect(await page.state.act('observe', null)).toBe(false); expect(await page.state.abandon()).toBe(false)
  })
  it('隐藏与KeepAlive失活取消请求，失活期间可见性变化不唤醒页面', async () => {
    const wait = deferred<ApiResponse<AdventureMatch>>(); api.getAdventure.mockReturnValueOnce(wait.promise)
    const page = gameplay(); const signal = api.getAdventure.mock.calls[0]![1] as AbortSignal
    page.shown.value = false; await nextTick(); expect(signal.aborted).toBe(true)
    hidden(true); hidden(false); await flushPromises(); expect(api.getAdventure).toHaveBeenCalledTimes(1)
    wait.resolve(response(makeMatch({ version: 5 }))); await flushPromises(); expect(page.state.match.value).toBeUndefined()
    page.shown.value = true; await flushPromises(); expect(api.getAdventure).toHaveBeenCalledTimes(2)
    const next = deferred<ApiResponse<AdventureMatch>>(); api.getAdventure.mockReturnValueOnce(next.promise)
    const refresh = page.state.refresh(); page.wrapper.unmount()
    expect((api.getAdventure.mock.calls.at(-1)![1] as AbortSignal).aborted).toBe(true)
    next.resolve(response(makeMatch({ version: 99 }))); await refresh; expect(page.state.match.value?.version).toBe(0)
    wrappers.splice(wrappers.indexOf(page.wrapper), 1)
  })
  it('内容游标分页去重、并发锁定，坏游标不会死循环，切路由丢弃迟到正文', async () => {
    const page = gameplay(); await flushPromises(); const entry = makeMatch().latestContent!
    api.getAdventureContent.mockResolvedValueOnce(response({ items: [entry], nextSeq: 0, hasMore: true }))
    await page.state.loadContent()
    api.getAdventureContent.mockResolvedValueOnce(response({ items: [entry, { ...entry, seq: 1 }], nextSeq: 1, hasMore: true }))
    await page.state.loadContent(); expect(page.state.contents.value.map((item) => item.seq)).toEqual([0, 1])
    expect(api.getAdventureContent.mock.calls[1]![1]).toBe(0)
    api.getAdventureContent.mockResolvedValueOnce(response({ items: [], nextSeq: 1, hasMore: true }))
    await page.state.loadContent(); expect(page.state.contentError.value).toContain('游标')
    const wait = deferred<ApiResponse<AdventureContentPage>>(); api.getAdventureContent.mockReturnValueOnce(wait.promise)
    const task = page.state.loadContent(); await page.state.loadContent(); expect(api.getAdventureContent).toHaveBeenCalledTimes(4)
    page.id.value = 'adventure-b'; wait.resolve(response({ items: [{ ...entry, seq: 2 }], nextSeq: 2, hasMore: false })); await task
    expect(page.state.contents.value).toEqual([])
  })
})

describe('冒险页面可访问展示与文本隐私', () => {
  it('正文只插值、不执行HTML；未发现地点与隐私线索不猜测展示', async () => {
    const html = '<img src="https://private.invalid" onerror="alert(1)"><script>secret()</script>'
    const value = makeMatch(); value.latestContent!.text = html; value.locations.push({ id: 'hidden', name: '不应透露的密室', visited: false })
    value.world.lore = html; api.getAdventure.mockResolvedValue(response(value))
    const wrapper = component(Play); await flushPromises()
    expect(wrapper.get('[data-testid="scene-text"]').text()).toBe(html)
    expect(wrapper.findAll('img, script, iframe')).toHaveLength(0)
    expect(wrapper.text()).not.toContain('不应透露的密室'); expect(wrapper.text()).toContain('保持未知')
    expect(wrapper.get('#adventure-free-action').attributes('disabled')).toBeDefined()
    expect(wrapper.findAll('[data-choice]')).toHaveLength(3)
  })
  it('只读页面加载已保存正文，不渲染行动区或放弃按钮', async () => {
    context.review = true
    const wrapper = component(Play); await flushPromises()
    expect(wrapper.text()).toContain('只读回顾'); expect(wrapper.find('[aria-label="行动区"]').exists()).toBe(false)
    expect(wrapper.findAll('button').some((button) => button.text().includes('放弃'))).toBe(false)
    expect(api.getAdventureContent).toHaveBeenCalledTimes(1); expect(api.actAdventure).not.toHaveBeenCalled(); expect(api.createAdventure).not.toHaveBeenCalled()
  })
  it('点击放弃只打开确认，取消不调用API', async () => {
    const wrapper = component(Play); await flushPromises()
    await wrapper.findAll('button').find((button) => button.text() === '放弃本次冒险')!.trigger('click')
    expect(api.abandonAdventure).not.toHaveBeenCalled()
    const cancel = [...document.querySelectorAll('button')].find((button) => button.textContent?.trim() === '继续探索')
    expect(cancel).toBeDefined(); cancel!.click(); await nextTick()
    expect(api.abandonAdventure).not.toHaveBeenCalled()
  })
  it.each(['HARBOR', 'SPACE', 'MOUNTAIN', 'FOREST', 'CUSTOM'])('%s 封面是无外链的原创SVG且装饰图不抢键盘焦点', (scriptId) => {
    const wrapper = mount(AdventureArtwork, { props: { scriptId, cover: true } }); wrappers.push(wrapper)
    expect(wrapper.get('svg').attributes('aria-hidden')).toBe('true'); expect(wrapper.get('svg').attributes('focusable')).toBe('false')
    expect(wrapper.find('image, foreignObject, a').exists()).toBe(false)
    expect(wrapper.html()).not.toMatch(/https?:\/\//)
  })
})
