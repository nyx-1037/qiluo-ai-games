import type { AdventureContent, AdventureMatch, AdventureScript, AdventureScriptId, CreateAdventure } from '../types/adventure'
import { command, ensure, failure, integer, object, signature, success, text, type MockResponse } from './protocol'

/** 仅供本地模拟的四套原创设定；实际剧本目录由 GET /scripts 返回。 */
export const adventureMockScripts: AdventureScript[] = [
  { id: 'HARBOR', name: '雾港来信', subtitle: '一封没有寄件人的信', description: '潮汐将一封迟到的信送到你手中。灯塔熄灭之前，找到等待回信的人。', genre: 'MYSTERY', role: '雾港新任的信件修复师', lore: '雾港依靠灯塔辨认归船。旧邮局保存着未送达的信件，而每到涨潮，钟楼就会响起与潮表不符的钟声。你只知道信封上的灯塔印记与今晚的航班有关。', goal: '沿来信的线索，查清失约的航班并决定信件的去向。', chapters: 3 },
  { id: 'SPACE', name: '星港回声', subtitle: '接住一束失落的信号', description: '废弃泊位重复播放一段求援。穿过静默航道，决定如何回应这次重逢。', genre: 'SCI_FI', role: '星港夜班信号校准员', lore: '星港停泊着往返不同轨道的民用飞船。一次磁暴之后，封存泊位发出了二十年前的呼号。你能使用维修终端和纸质航图，但无法直接读取未知船只的日志。', goal: '核验失落信号，恢复安全航道并选择回应方式。', chapters: 3 },
  { id: 'MOUNTAIN', name: '青岚行记', subtitle: '把春讯送过山脊', description: '山路被一夜青雾遮住。带上无字行记，寻找愿意为你指路的人。', genre: 'FANTASY', role: '携带春讯的见习行路人', lore: '青岚山的山径随季节迁移，村落之间靠行路人传递消息。无字行记只有在亲历地点后才显出文字。春讯必须在最后一盏山灯熄灭前抵达云上驿。', goal: '确认山路，送达春讯并为下一位旅人留下指引。', chapters: 3 },
  { id: 'FOREST', name: '拾光森林', subtitle: '修好一座慢下来的钟', description: '森林里每一户都收藏着一小段时光。找到走失的铃声，让庆典再次开始。', genre: 'COZY', role: '来到森林做客的钟表学徒', lore: '拾光森林的居民以手作交换日常的小快乐。广场上的钟停在茶点之前，铃声却每天从不同的树屋传出。你带着工具袋，可以倾听居民的愿望并修理细小的物件。', goal: '收集钟声的线索，修复庆典时钟并决定庆典的节奏。', chapters: 3 },
]

interface Story {
  chapters: [string, string, string]
  scenes: [string, string, string]
  places: [string, string, string]
  item: string
  clue: string
  companion: string
  endings: [string, string]
}
/** 模拟主线不透露未来隐藏资料：只在动作确认后解锁当章地点与线索。 */
const stories: Record<AdventureScriptId, Story> = {
  HARBOR: { chapters: ['潮水带来的信', '钟楼下的约定', '灯亮之前'], scenes: [
    '雨停在黄昏。你推开旧邮局的门，桌上是一封被海水泡软的信，封口压着小小的灯塔印记。\n\n窗外，灯塔短暂地亮了两次。码头的收信员请你在今晚最后一班渡船离港之前，确认这封信应该送往哪里。信纸尚未展开，一切都需要由你亲手查证。',
    '你把信纸夹在吸水纸之间，潮痕下渐渐浮出一行日期。它与钟楼外贴着的旧航班表相同。\n\n守钟人递来一张补班通知：那艘船没有失踪，而是为避风改靠了外港。有人一直在灯塔等一句平安。现在，你拥有了可以核对的证据。',
    '灯塔的阶梯通向一间温暖的小屋。桌边摆着两只茶杯，窗台上的灯罩仍未合拢。\n\n等信的人已经听见脚步声。你可以把核验过的消息交给全港，也可以先把这封迟到的信亲手交给他。灯是否为所有人点亮，由你的行动决定。',
  ], places: ['旧邮局', '潮汐钟楼', '外港灯塔'], item: '修复夹', clue: '来信日期与补班通知相同', companion: '守钟人', endings: ['归航的灯：你公开了补班消息，港口为所有归船重新点灯。', '独一封回信：你先将信交给等候者。那封终于寄出的回信，成为这夜最安静的灯。'] },
  SPACE: { chapters: ['静默泊位', '磁暴之后', '回答回声'], scenes: [
    '值班终端亮起一格久未使用的指示灯。求援呼号来自封存泊位，声音很轻，间隔却精确得像一颗心跳。\n\n你接过维修钥匙。主航道仍然安全，没有人要求你立刻出航。先比对信号、询问守班员，或沿维护通道查看天线，你可以选择自己的第一步。',
    '维护通道尽头的天线没有损坏。你核对磁暴记录，发现信号经一颗旧中继卫星反射，迟到了整整二十年。\n\n守班员找到了当年的航图：发信者留下的是一条可供小型船只使用的避险航线。它需要重新标定，才能安全地交到后来者手中。',
    '航图已经校准。屏幕上，那段旧呼号第一次有了清晰的坐标。\n\n你可以将航线开放给星港的所有领航员，或保留那个人的原始声音，做一盏只在夜班亮起的纪念信标。两种回答都不会让新的飞船误入危险。',
  ], places: ['夜班控制室', '中继维护站', '回声信标台'], item: '维修钥匙', clue: '求援经过旧卫星延迟反射', companion: '守班员', endings: ['开放航道：安全坐标发往星港，每一艘小船都能找到避风处。', '守望信标：你保存了原始声音，让失落的问候在夜班被温柔回答。'] },
  MOUNTAIN: { chapters: ['山脚的空白页', '雾中的路标', '云上有回音'], scenes: [
    '春讯装在一只轻巧的竹筒里。你在山脚翻开行记，纸上只有一滴尚未干透的露水。\n\n桥边茶棚的主人告诉你，青雾不会欺骗亲自走过路的人。旧石阶、溪水旁的小径、茶棚里的口述地图，都可能成为你的起点。',
    '行记终于显出第一条线。你在溪边找到了被落叶遮住的路标，又与茶棚主人的口述核对过方向。\n\n山径不是消失了，而是被今年新开的花树遮住。将枝条轻轻系起，就能让后来的人看清那段转弯。',
    '云上驿的山灯还亮着。你把竹筒放在驿台，春讯的第一句话让守驿人露出了笑容。\n\n你可以带着伙伴修整一路的路标，也可以留下亲手画的行记，然后独自再走一遍小径。山路会记得不同的善意。',
  ], places: ['山脚茶棚', '花树溪径', '云上驿'], item: '春讯竹筒', clue: '山径被花树遮住而非消失', companion: '茶棚主人', endings: ['山路重明：你和伙伴系起路标，陌生人也能循着春讯走过山脊。', '一人一卷：你留下亲绘行记，将亲历的风景交给下一位旅人。'] },
  FOREST: { chapters: ['茶点之前', '树屋里的铃声', '我们的时间'], scenes: [
    '你抵达广场时，茶壶刚刚烧开，钟的指针却一动不动。松鼠店主把工具袋让在桌边，没有催促你。\n\n远处树屋传来一声铃响。可以先检查时钟、问问店主，也可以循着声音走去。庆典还没开始，森林给了你足够的时间。',
    '树屋里的小铃铛挂在一辆手推车上。原来居民们轮流带着它练习庆典的合奏，忘了把主钟的发条钥匙送回广场。\n\n你与店主对上了钥匙的齿纹，又帮忙擦干推车上的雨水。没有东西真正丢失，只是大家都想多练一遍。',
    '发条转动，指针轻轻越过茶点时刻。居民们在广场留出一块空地，等你说出庆典的第一拍。\n\n你可以邀请所有树屋一起合奏，也可以提议慢慢传递铃声，让每个人都有一小段独处的音乐。没有迟到的人，只有不同的节奏。',
  ], places: ['茶点广场', '铃声树屋', '庆典草坪'], item: '钟表工具袋', clue: '发条钥匙跟着合奏推车旅行', companion: '松鼠店主', endings: ['一起响起：森林用合奏迎来庆典，每个树屋都点亮了窗。', '慢慢传递：铃声一家一家地走过，人人都有自己的安静片刻。'] },
  CUSTOM: { chapters: ['世界的入口', '亲历的线索', '写下这一页'], scenes: [
    '这里是私人世界的本地模拟开篇。你在旅途起点收到一份待确认的委托。观察附近的公开线索，或与同行者核对目标，再决定要如何出发。\n\n这段文字来自固定模板，并非模型生成；你的世界设定不会被发送到外部网络。',
    '你走过第一段路，与同行者核对了现有记录。一处原本不清楚的转弯得到确认，新的地点已写入手记。\n\n模拟动作会推进这条固定主线，但不会调用模型理解你输入的细节。',
    '目标已经近在眼前。你可以把沿路的发现分享给后来者，或为这一段个人旅程写下一页安静的记录。\n\n这是模拟世界的最后一个选择，不会产生真实模型费用。',
  ], places: ['旅途起点', '沿路驿站', '终点平台'], item: '旅途手记', clue: '与同行者核对过的路标', companion: '同行者', endings: ['共享旅程：你将沿路发现留给后来者。', '私人书页：你保存了自己的旅途记录。'] },
}

/** 严格字段检查防止客户端把响应投影、userId 或模型结果回传为可信状态。 */
function fields(value: unknown, keys: string[], optional: string[] = []) {
  const input = object(value)
  ensure(keys.every((key) => Object.hasOwn(input, key)) && Object.keys(input).every((key) => keys.includes(key) || optional.includes(key)), '请求字段缺失或包含未知字段')
  return input
}
function createInput(value: unknown): CreateAdventure {
  const input: Record<string, unknown> = { textModelId: null, ...fields(value, ['commandId', 'scriptId', 'world', 'length', 'useModel'], ['textModelId']) }
  command(input.commandId)
  ensure(typeof input.scriptId === 'string' && Object.hasOwn(stories, input.scriptId), '剧本不存在')
  const world = fields(input.world, ['name', 'genre', 'role', 'lore', 'exclusions'])
  ensure(text(world.name, 40) && text(world.role, 80) && text(world.lore, 1200), '世界名称、角色或设定不符合长度要求')
  ensure(['MYSTERY', 'SCI_FI', 'FANTASY', 'COZY'].includes(String(world.genre)) && typeof world.genre === 'string', '世界类型无效')
  ensure(typeof world.exclusions === 'string' && world.exclusions.length <= 200, '排除项最多200字')
  ensure(input.length === 'SHORT' || input.length === 'STANDARD', '篇幅无效')
  ensure(typeof input.useModel === 'boolean', 'useModel 必须为布尔值')
  ensure(input.textModelId === null || integer(input.textModelId, 1, Number.MAX_SAFE_INTEGER), '文本模型编号无效')
  ensure(input.scriptId !== 'CUSTOM' || input.useModel, '私人世界必须启用文本模型')
  return structuredClone(input) as unknown as CreateAdventure
}
interface Saved { match: AdventureMatch; content: AdventureContent[]; together: number }
interface Dedup { signature: string; id: string }

export interface AdventureMockOptions {
  /** 仅为这些 owner 播种可读的已完成存档 `simulated-adventure`（约 45 分钟前结束的三章航道存档）；默认不播种。 */
  seedOwners?: string[]
}

/** 每个实例、每个 owner 独立存档；GET 从不创建任务，dispose 会取消所有模拟计时器。 */
export function createAdventureMockService(options: AdventureMockOptions = {}) {
  const owners = new Map<string, Map<string, Saved>>()
  const commands = new Map<string, Map<string, Dedup>>()
  const timers = new Map<string, ReturnType<typeof setTimeout>>()
  let disposed = false
  const records = (owner: string) => {
    if (!owners.has(owner)) owners.set(owner, new Map())
    return owners.get(owner)!
  }
  const history = (owner: string) => {
    if (!commands.has(owner)) commands.set(owner, new Map())
    return commands.get(owner)!
  }
  const lookup = (owner: string, id: string) => {
    const record = records(owner).get(id)
    ensure(record, '冒险存档不存在或不属于当前用户', 404)
    return record
  }
  const duplicate = (owner: string, key: string, body: unknown, endpoint: string) => {
    const previous = history(owner).get(key)
    if (!previous) return undefined
    ensure(previous.signature === signature([endpoint, body]), '同一 commandId 不能用于不同请求', 409)
    return success(lookup(owner, previous.id).match)
  }
  const remember = (owner: string, key: string, body: unknown, endpoint: string, id: string) => history(owner).set(key, { signature: signature([endpoint, body]), id })
  const choices = (chapter: number) => chapter < 3 ? [
    { id: 'observe', label: '仔细查验眼前的线索', hint: '先确认事实，再推进主线。', kind: 'EXPLORE' },
    { id: 'consult', label: '与同行者核对发现', hint: '分享观察，建立信任。', kind: 'TALK' },
    { id: 'follow', label: '沿已确认的方向出发', hint: '亲自走一段，寻找新的地点。', kind: 'MOVE' },
  ] : [
    { id: 'share', label: '把发现分享给大家', hint: '选择共同完成的结局。', kind: 'FINISH' },
    { id: 'keep', label: '留下属于自己的记录', hint: '选择安静独行的结局。', kind: 'FINISH' },
    { id: 'trust', label: '邀请同行者一起完成', hint: '与旅途中结识的人分享这一刻。', kind: 'FINISH' },
  ]
  /** 写入已保存正文的唯一入口，模拟来源固定 BUILTIN，绝不伪称真实 LLM 成功。 */
  function append(record: Saved, ending?: string) {
    const value = record.match; const story = stories[value.scriptId]; const index = value.chapter - 1
    const entry: AdventureContent = { seq: record.content.length, chapter: value.chapter, title: ending ? '尾声 · 旅途留痕' : story.chapters[index]!, text: `${ending ?? story.scenes[index]}\n\n（simulated · 本地内置正文，不代表真实 LLM 生成，无真实费用。）`, source: 'BUILTIN', createdAt: new Date().toISOString() }
    record.content.push(entry); value.latestContent = entry; value.sceneIndex = entry.seq
    value.updatedAt = entry.createdAt
    if (!ending) value.locations = story.places.slice(0, value.chapter).map((name, position) => ({ id: `place-${position + 1}`, name, visited: true }))
  }
  /** 模型模式只模拟异步时延；超时/无效场景终止任务并保留显式操作窗口。 */
  function queue(record: Saved, scenario: string, complete: () => void) {
    const value = record.match
    value.phase = 'GENERATING'; value.choices = []
    value.job = { id: `simulated-adventure-job-${crypto.randomUUID()}`, phase: 'QUEUED', source: 'BUILTIN', message: 'simulated · 仅模拟生成等待，不访问真实模型。', startedAt: new Date().toISOString(), elapsedMs: 0 }
    const delay = scenario === 'slow' ? 6500 : scenario === 'timeout' ? 4500 : 800
    const jobId = value.job.id
    timers.set(value.id, setTimeout(() => {
      timers.delete(value.id)
      if (disposed || value.status !== 'PLAYING' || value.job?.id !== jobId) return
      value.version++; value.updatedAt = new Date().toISOString()
      if (scenario === 'timeout' || scenario === 'invalid') {
        value.phase = 'NEEDS_INPUT'; value.choices = choices(value.chapter)
        value.job.phase = 'CANCELLED'; value.job.elapsedMs = delay
        value.message = `simulated · ${scenario === 'timeout' ? '生成超时' : '生成结果未通过校验'}，未写入新正文。没有自动重试或真实扣费。`
      } else {
        complete()
        value.job.phase = 'FALLBACK'; value.job.elapsedMs = delay
        value.message = 'simulated · 已保存内置模拟正文，未访问 LLM，未产生真实费用。'
      }
    }, delay))
  }
  /**
   * 种子存档：与历史种子 `simulated-adventure` 对齐（HARBOR、第二章、已完成、无任务、不可继续行动）。
   * 仅保存前两章内置正文，供回放与阅读接口读取；不创建任务、不产生费用。
   */
  function seedSaved(owner: string) {
    const script = adventureMockScripts.find((item) => item.id === 'HARBOR')!
    const story = stories.HARBOR
    const updatedAt = Date.now() - 45 * 60000
    const createdAt = updatedAt - 600000
    const stamp = (offset: number) => new Date(createdAt + offset).toISOString()
    const builtin = (index: number): AdventureContent => ({
      seq: index, chapter: index + 1, title: story.chapters[index]!,
      text: `${story.scenes[index]}\n\n（simulated · 本地内置正文，不代表真实 LLM 生成，无真实费用。）`,
      source: 'BUILTIN', createdAt: stamp(index * 300000),
    })
    const content: AdventureContent[] = [builtin(0), builtin(1)]
    const match: AdventureMatch = {
      id: 'simulated-adventure', gameType: 'ADVENTURE', ruleVersion: 'adventure-qiluo-v1', status: 'FINISHED', version: 2,
      createdAt: new Date(createdAt).toISOString(), updatedAt: new Date(updatedAt).toISOString(), title: '雾港来信', scriptId: 'HARBOR',
      useModel: false, textModelId: null, phase: 'FINISHED', chapter: 2, chapterCount: 3, sceneIndex: 1, goal: script.goal,
      world: { name: '雾港来信', genre: 'MYSTERY', role: script.role, lore: script.lore, exclusions: '' },
      hero: { name: '旅人', role: script.role, health: 100, maxHealth: 100, focus: 80, maxFocus: 100 },
      inventory: [{ id: 'starter', name: story.item, quantity: 1 }],
      clues: [story.clue],
      locations: story.places.slice(0, 2).map((name, index) => ({ id: `place-${index + 1}`, name, visited: true })),
      relationships: [{ id: 'companion', name: story.companion, trust: 30 }],
      choices: [], latestContent: content[1]!, job: null,
      message: 'simulated · 已完成的种子存档，仅供阅读回顾；不会创建任务或产生费用。', simulated: true,
    }
    records(owner).set(match.id, { match, content, together: 1 })
  }
  for (const owner of options.seedOwners ?? []) seedSaved(owner)
  function handle(method: string, path: string, owner: string, body: unknown, scenario: string): MockResponse | undefined {
    // 保留 URL 查询串给正文分页；未命中时交回主模拟服务。
    const url = new URL(path, 'https://adventure.invalid')
    const route = url.pathname.replace(/\/$/, '')
    if (route !== '/game/adventures' && !route.startsWith('/game/adventures/')) return undefined
    try {
      ensure(!disposed, '模拟服务已释放', 503)
      ensure(!!owner, '请先登录', 401)
      if (scenario === 'offline') ensure(false, '模拟网络不可用，没有访问真实服务', 503)
      if (method === 'GET' && route === '/game/adventures/scripts') return success(adventureMockScripts)
      if (method === 'POST' && route === '/game/adventures') {
        const input = createInput(body)
        const previous = duplicate(owner, input.commandId, input, route)
        if (previous) return previous
        if (input.useModel && scenario === 'quota') ensure(false, '模拟额度不足，未发起生成或审核请求；没有真实账单', 429)
        const now = new Date().toISOString(); const script = adventureMockScripts.find((item) => item.id === input.scriptId)
        const record: Saved = { together: 0, content: [], match: {
          id: `simulated-adventure-${crypto.randomUUID()}`, gameType: 'ADVENTURE', ruleVersion: 'adventure-qiluo-v1', status: 'PLAYING', version: 0,
          createdAt: now, updatedAt: now, title: input.world.name, scriptId: input.scriptId, useModel: input.useModel, textModelId: input.useModel ? input.textModelId : null,
          phase: 'READY', chapter: 1, chapterCount: 3, sceneIndex: 0, goal: script?.goal ?? '完成委托，记录旅途中亲历的发现。', world: input.world,
          hero: { name: '旅人', role: input.world.role, health: 100, maxHealth: 100, focus: 80, maxFocus: 100 }, inventory: [{ id: 'starter', name: stories[input.scriptId].item, quantity: 1 }],
          clues: [], locations: [], relationships: [], choices: choices(1), latestContent: null, job: null,
          message: 'simulated · 独立三章内置模拟；篇幅设置已接收，模拟正文长度固定。无真实模型费用。', simulated: true,
        } }
        records(owner).set(record.match.id, record)
        remember(owner, input.commandId, input, route, record.match.id)
        const opening = () => { append(record); record.match.phase = 'READY'; record.match.choices = choices(1) }
        if (input.useModel) queue(record, scenario, opening); else opening()
        return success(record.match)
      }
      const matchRoute = route.match(/^\/game\/adventures\/([^/]+)(?:\/(updates|content|actions|abandon))?$/)
      if (!matchRoute) return undefined
      const id = decodeURIComponent(matchRoute[1]!); const suffix = matchRoute[2]
      const record = lookup(owner, id); const value = record.match
      if (method === 'GET' && (!suffix || suffix === 'updates')) return success(value)
      if (method === 'GET' && suffix === 'content') {
        ensure([...url.searchParams.keys()].every((key) => ['afterSeq', 'limit'].includes(key)), '分页包含未知参数')
        ensure(url.searchParams.getAll('afterSeq').length <= 1 && url.searchParams.getAll('limit').length <= 1, '分页参数不能重复')
        const after = url.searchParams.get('afterSeq') ?? '-1'; const size = url.searchParams.get('limit') ?? '20'
        ensure(/^-?\d+$/.test(after) && /^\d+$/.test(size), '分页参数必须为整数')
        const afterSeq = Number(after); const limit = Number(size)
        ensure(integer(afterSeq, -1, Number.MAX_SAFE_INTEGER) && integer(limit, 1, 50), '分页范围无效')
        const remaining = record.content.filter((item) => item.seq > afterSeq); const items = remaining.slice(0, limit)
        return success({ items, nextSeq: items.at(-1)?.seq ?? afterSeq, hasMore: remaining.length > items.length })
      }
      if (method === 'POST' && (suffix === 'actions' || suffix === 'abandon')) {
        // OpenAPI 允许未选中的动作字段省略；与显式 null 归一为同一幂等签名。
        const input: Record<string, unknown> = suffix === 'actions'
          ? { choiceId: null, text: null, ...fields(body, ['commandId', 'expectedVersion'], ['choiceId', 'text']) }
          : fields(body, ['commandId', 'expectedVersion'])
        const key = command(input.commandId)
        ensure(integer(input.expectedVersion, 0, Number.MAX_SAFE_INTEGER), 'expectedVersion 必须为非负整数')
        const previous = duplicate(owner, key, input, route)
        if (previous) return previous
        ensure(value.status === 'PLAYING' && value.version === input.expectedVersion, '版本已变化或对局已结束', 409)
        if (suffix === 'abandon') {
          clearTimeout(timers.get(id)); timers.delete(id)
          value.status = 'ABANDONED'; value.phase = 'FINISHED'; value.choices = []; value.version++; value.updatedAt = new Date().toISOString()
          if (value.job) value.job.phase = 'CANCELLED'
          value.result = 'simulated · 旅程已放弃，已保存正文仍可回顾。'
        } else {
          ensure(value.phase !== 'GENERATING', '已有生成任务，请只读查询', 409)
          ensure((input.choiceId === null && text(input.text, 300)) || (text(input.choiceId, 64) && input.text === null), 'choiceId 与 text 必须且只能一个非空')
          if (input.text !== null) ensure(value.useModel, '内置模式不能使用自由输入')
          if (input.choiceId !== null) ensure(value.choices.some((choice) => choice.id === input.choiceId), '行动选项无效')
          if (value.useModel && scenario === 'quota') ensure(false, '模拟额度不足，未访问模型，没有真实费用', 429)
          value.version++; value.updatedAt = new Date().toISOString()
          const advance = () => {
            if (input.choiceId === 'consult' || input.choiceId === 'share' || input.choiceId === 'trust') record.together++
            if (!value.latestContent) { append(record); value.phase = 'READY'; value.choices = choices(value.chapter); return }
            if (value.chapter < 3) {
              value.chapter++; value.phase = 'READY'; value.choices = choices(value.chapter)
              value.clues = [stories[value.scriptId].clue]; value.relationships = [{ id: 'companion', name: stories[value.scriptId].companion, trust: 30 + record.together * 10 }]
              append(record)
            } else {
              const shared = input.choiceId === 'share' || input.choiceId === 'trust' || (input.text !== null && record.together > 0)
              value.status = 'FINISHED'; value.phase = 'FINISHED'; value.choices = []; value.result = stories[value.scriptId].endings[shared ? 0 : 1]
              append(record, value.result)
            }
          }
          if (value.useModel) queue(record, scenario, advance); else advance()
        }
        remember(owner, key, input, route, id)
        return success(value)
      }
      return undefined
    } catch (e) { return failure(e) }
  }
  return {
    handle,
    /** 合并列表时返回副本，主服务不能修改隔离存档或读取其他 owner 的数据。 */
    list: (owner: string): AdventureMatch[] => disposed ? [] : [...(owners.get(owner)?.values() ?? [])].map((record) => structuredClone(record.match)),
    dispose: () => { disposed = true; timers.forEach((timer) => clearTimeout(timer)); timers.clear(); owners.clear(); commands.clear() },
  }
}
