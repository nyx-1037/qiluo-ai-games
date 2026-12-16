import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { adventureMockScripts, createAdventureMockService } from '../src/mocks/adventure'
import type { AdventureContentPage, AdventureMatch, CreateAdventure } from '../src/types/adventure'

/** 独立模拟契约回归：不启动代理，也不连接模型或数据库。 */
let service: ReturnType<typeof createAdventureMockService>
const base = '/game/adventures'
function draft(scriptId: CreateAdventure['scriptId'] = 'HARBOR', useModel = false): CreateAdventure {
  const script = adventureMockScripts.find((item) => item.id === scriptId) ?? adventureMockScripts[0]!
  return { commandId: crypto.randomUUID(), scriptId, world: { name: script.name, genre: script.genre, role: script.role, lore: script.lore, exclusions: '' }, length: 'STANDARD', useModel, textModelId: null }
}
function create(input = draft(), owner = 'alice', scenario = 'normal') {
  const response = service.handle('POST', base, owner, input, scenario)!
  expect(response.status).toBe(200)
  return response.body.data as AdventureMatch
}
function act(match: AdventureMatch, choiceId = 'observe', owner = 'alice') {
  return service.handle('POST', `${base}/${match.id}/actions`, owner, { commandId: crypto.randomUUID(), expectedVersion: match.version, choiceId, text: null }, 'normal')!
}
function read(id: string) { return service.handle('GET', `${base}/${id}`, 'alice', null, 'normal')!.body.data as AdventureMatch }
beforeEach(() => { vi.useFakeTimers(); service = createAdventureMockService() })
afterEach(() => { service.dispose(); expect(vi.getTimerCount()).toBe(0); vi.useRealTimers() })

describe('冒险 mock 契约与隔离', () => {
  it('目录固定四原创剧本，非冒险路径交回主服务', () => {
    expect(service.handle('GET', `${base}/scripts`, 'alice', null, 'normal')!.body.data).toEqual(adventureMockScripts)
    expect(adventureMockScripts.map((item) => item.name)).toEqual(['雾港来信', '星港回声', '青岚行记', '拾光森林'])
    expect(service.handle('GET', '/game/matches', 'alice', null, 'normal')).toBeUndefined()
  })
  it('每 owner 独立存档，跨 owner GET/更新/动作/正文/放弃均404', () => {
    const input = draft(); const alice = create(input); const bob = create(input, 'bob')
    expect(alice.id).toMatch(/^simulated-adventure-/); expect(bob.id).not.toBe(alice.id)
    for (const [method, suffix] of [['GET', ''], ['GET', '/updates'], ['GET', '/content?afterSeq=-1&limit=20'], ['POST', '/actions'], ['POST', '/abandon']]) {
      expect(service.handle(method!, `${base}/${alice.id}${suffix}`, 'bob', {}, 'normal')!.status).toBe(404)
    }
    expect(service.list('bob').map((item) => item.id)).toEqual([bob.id])
    const copy = service.list('alice'); copy[0]!.world.lore = '被修改'
    expect(read(alice.id).world.lore).not.toBe('被修改')
  })
  it('创建幂等且拒绝相同命令更换body', () => {
    const input = draft(); const match = create(input)
    expect(create({ ...input, world: { ...input.world } }).id).toBe(match.id)
    expect(service.list('alice')).toHaveLength(1)
    expect(service.handle('POST', base, 'alice', { ...input, length: 'SHORT' }, 'normal')!.status).toBe(409)
  })
  it.each([
    { userId: 1 }, { useModel: 'false' }, { textModelId: '1' }, { scriptId: 'UNKNOWN' }, { scriptId: 'CUSTOM', useModel: false }, { length: 'LONG' },
  ])('严格拒绝额外或错误类型字段 %j', (change) => {
    const response = service.handle('POST', base, 'alice', { ...draft(), ...change }, 'normal')!
    expect(response.status).toBe(400); expect(response.body.simulated).toBe(true); expect(service.list('alice')).toHaveLength(0)
  })
  it('OpenAPI可选模型与非选中动作字段可省略，正文页上限50', () => {
    const { textModelId: omitted, ...input } = draft()
    expect(omitted).toBeNull()
    const match = service.handle('POST', base, 'alice', input, 'normal')!.body.data as AdventureMatch
    expect(match.textModelId).toBeNull()
    const endpoint = `${base}/${match.id}/actions`
    const action = { commandId: 'optional-action', expectedVersion: 0, choiceId: 'observe' }
    expect(service.handle('POST', endpoint, 'alice', action, 'normal')!.status).toBe(200)
    expect(service.handle('POST', endpoint, 'alice', { ...action, text: null }, 'normal')!.status).toBe(200)
    expect(service.handle('GET', `${base}/${match.id}/content?limit=51`, 'alice', null, 'normal')!.status).toBe(400)
  })
  it('世界长度与未知嵌套字段都受校验', () => {
    for (const world of [{ name: '字'.repeat(41) }, { role: '字'.repeat(81) }, { lore: '字'.repeat(1201) }, { exclusions: '字'.repeat(201) }, { userId: 1 }]) {
      const input = draft()
      expect(service.handle('POST', base, 'alice', { ...input, world: { ...input.world, ...world } }, 'normal')!.status).toBe(400)
    }
  })
  it('动作幂等、版本冲突和内置自由输入边界', () => {
    const match = create(); const endpoint = `${base}/${match.id}/actions`
    const command = { commandId: 'same-action', expectedVersion: 0, choiceId: 'observe', text: null }
    const first = service.handle('POST', endpoint, 'alice', command, 'normal')!
    expect((first.body.data as AdventureMatch).chapter).toBe(2)
    expect(service.handle('POST', endpoint, 'alice', command, 'normal')!.body.data).toEqual(first.body.data)
    expect(act(match).status).toBe(409)
    for (const action of [{ choiceId: 'observe', text: '查看' }, { choiceId: null, text: null }, { choiceId: null, text: '查看' }, { choiceId: 'hidden', text: null }]) {
      expect(service.handle('POST', endpoint, 'alice', { commandId: crypto.randomUUID(), expectedVersion: 1, ...action }, 'normal')!.status).toBe(400)
    }
  })
  it.each(['HARBOR', 'SPACE', 'MOUNTAIN', 'FOREST'] as const)('%s 三章主线可达两种不同结局，终局只读', (scriptId) => {
    const results: string[] = []
    for (const ending of ['share', 'keep']) {
      let match = create(draft(scriptId))
      match = act(match).body.data as AdventureMatch
      expect(match.chapter).toBe(2)
      match = act(match).body.data as AdventureMatch
      expect(match.chapter).toBe(3)
      match = act(match, ending).body.data as AdventureMatch
      expect(match.status).toBe('FINISHED'); expect(match.choices).toHaveLength(0)
      expect(act(match).status).toBe(409); results.push(match.result!)
    }
    expect(results[0]).not.toBe(results[1])
  })
  it('分页保留query，稳定游标不重复、不含未来地点或正文', () => {
    let match = create()
    expect(match.locations).toHaveLength(1); expect(match.clues).toHaveLength(0)
    match = act(match).body.data as AdventureMatch
    const page = (query: string) => service.handle('GET', `${base}/${match.id}/content?${query}`, 'alice', null, 'normal')!
    const first = page('afterSeq=-1&limit=1').body.data as AdventureContentPage
    const second = page(`afterSeq=${first.nextSeq}&limit=1`).body.data as AdventureContentPage
    expect(first.items.map((item) => item.seq)).toEqual([0]); expect(first.hasMore).toBe(true)
    expect(second.items.map((item) => item.seq)).toEqual([1]); expect(second.hasMore).toBe(false)
    expect(page('afterSeq=0&limit=1.2').status).toBe(400)
    expect(page('afterSeq=0&limit=1&limit=2').status).toBe(400)
    expect(page('afterSeq=-2&limit=20').status).toBe(400)
  })
  it('模型仅模拟延迟，GET不会续写，所有正文明确BUILTIN与simulated', async () => {
    const match = create(draft('CUSTOM', true)); expect(match.phase).toBe('GENERATING')
    for (let index = 0; index < 3; index++) service.handle('GET', `${base}/${match.id}/updates`, 'alice', null, 'normal')
    expect(vi.getTimerCount()).toBe(1)
    expect(act(match).status).toBe(409)
    await vi.advanceTimersByTimeAsync(1000)
    const opened = read(match.id)
    expect(opened.latestContent?.source).toBe('BUILTIN'); expect(opened.latestContent?.text).toContain('simulated')
    await vi.advanceTimersByTimeAsync(10000)
    expect(read(match.id).latestContent?.seq).toBe(0)
    const response = service.handle('POST', `${base}/${match.id}/actions`, 'alice', { commandId: 'free', expectedVersion: opened.version, choiceId: null, text: '查看石阶' }, 'normal')!
    expect(response.status).toBe(200); expect((response.body.data as AdventureMatch).phase).toBe('GENERATING')
    await vi.advanceTimersByTimeAsync(1000)
    expect(read(match.id).chapter).toBe(2)
  })
  it('超时与无效生成不自动重试，额度和离线显式模拟错误', async () => {
    for (const scenario of ['timeout', 'invalid']) {
      const match = create(draft('CUSTOM', true), 'alice', scenario)
      await vi.advanceTimersByTimeAsync(7000)
      expect(read(match.id).job?.phase).toBe('CANCELLED'); expect(read(match.id).latestContent).toBeNull()
    }
    expect(service.handle('POST', base, 'alice', draft('CUSTOM', true), 'quota')!.status).toBe(429)
    expect(service.handle('GET', `${base}/scripts`, 'alice', null, 'offline')!.status).toBe(503)
    expect(vi.getTimerCount()).toBe(0)
  })
  it('种子存档 simulated-adventure 仅对开启 seedOwners 的 owner 可读，已完成不可继续行动', () => {
    const seeded = createAdventureMockService({ seedOwners: ['mock-player'] })
    try {
      const match = seeded.handle('GET', `${base}/simulated-adventure`, 'mock-player', null, 'normal')!
      expect(match.status).toBe(200)
      expect(match.body.data).toMatchObject({
        id: 'simulated-adventure', status: 'FINISHED', scriptId: 'HARBOR', title: '雾港来信', chapter: 2, chapterCount: 3,
        useModel: false, textModelId: null, phase: 'FINISHED', job: null, choices: [], simulated: true,
      })
      const seededMatch = match.body.data as AdventureMatch
      expect(seededMatch.latestContent).toMatchObject({ seq: 1, chapter: 2, source: 'BUILTIN' })
      const updates = seeded.handle('GET', `${base}/simulated-adventure/updates`, 'mock-player', null, 'normal')!
      expect(updates.body.data).toEqual(seededMatch)
      const content = seeded.handle('GET', `${base}/simulated-adventure/content?afterSeq=-1&limit=20`, 'mock-player', null, 'normal')!
      expect(content.status).toBe(200)
      expect((content.body.data as AdventureContentPage).items.map((item) => [item.seq, item.chapter, item.source])).toEqual([[0, 1, 'BUILTIN'], [1, 2, 'BUILTIN']])
      expect(seeded.list('mock-player').map((item) => item.id)).toEqual(['simulated-adventure'])
      // 其他 owner 与未开启 seedOwners 的实例都不播种。
      expect(seeded.handle('GET', `${base}/simulated-adventure`, 'alice', null, 'normal')!.status).toBe(404)
      expect(seeded.list('alice')).toEqual([])
      const plain = createAdventureMockService()
      expect(plain.list('mock-player')).toEqual([])
      expect(plain.handle('GET', `${base}/simulated-adventure`, 'mock-player', null, 'normal')!.status).toBe(404)
      plain.dispose()
      // 已完成存档不可继续行动，也不产生定时器。
      expect(seeded.handle('POST', `${base}/simulated-adventure/actions`, 'mock-player', { commandId: 'seed-act', expectedVersion: seededMatch.version, choiceId: 'observe', text: null }, 'normal')!.status).toBe(409)
      expect(seeded.handle('POST', `${base}/simulated-adventure/abandon`, 'mock-player', { commandId: 'seed-abandon', expectedVersion: seededMatch.version }, 'normal')!.status).toBe(409)
      expect(vi.getTimerCount()).toBe(0)
    } finally { seeded.dispose() }
  })
  it('放弃取消在途任务，重复放弃幂等；dispose清空全部任务', async () => {
    const match = create(draft('SPACE', true), 'alice', 'slow')
    const endpoint = `${base}/${match.id}/abandon`; const input = { commandId: 'abandon', expectedVersion: match.version }
    expect(service.handle('POST', endpoint, 'alice', input, 'normal')!.status).toBe(200)
    await vi.advanceTimersByTimeAsync(10000)
    expect(read(match.id).status).toBe('ABANDONED'); expect(read(match.id).latestContent).toBeNull()
    expect(service.handle('POST', endpoint, 'alice', input, 'normal')!.status).toBe(200)
    create(draft('FOREST', true)); service.dispose()
    expect(vi.getTimerCount()).toBe(0); expect(service.list('alice')).toEqual([])
  })
})
