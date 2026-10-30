import type { GameJob } from './game'

/** Team Lead 定稿的文字冒险契约；仅保存玩家公开视图，不携带身份或隐藏谜底。 */
export type AdventureScriptId = 'HARBOR' | 'SPACE' | 'MOUNTAIN' | 'FOREST' | 'CUSTOM'
export type AdventureGenre = 'MYSTERY' | 'SCI_FI' | 'FANTASY' | 'COZY'
export interface AdventureWorld {
  name: string
  genre: AdventureGenre
  role: string
  lore: string
  exclusions: string
}
export interface AdventureScript {
  id: Exclude<AdventureScriptId, 'CUSTOM'>
  name: string
  subtitle: string
  description: string
  genre: AdventureGenre
  role: string
  lore: string
  goal: string
  chapters: 3
}
/** 创建与动作的 commandId 在结果未确认期间保持稳定，不能用于自动收费重试。 */
export interface CreateAdventure {
  commandId: string
  scriptId: AdventureScriptId
  world: AdventureWorld
  length: 'SHORT' | 'STANDARD'
  textModelId: number | null
  useModel: boolean
}
export interface AdventureAction {
  commandId: string
  expectedVersion: number
  choiceId: string | null
  text: string | null
}
export interface AbandonAdventure {
  commandId: string
  expectedVersion: number
}
export interface AdventureContent {
  seq: number
  chapter: number
  title: string
  text: string
  source: 'MODEL' | 'BUILTIN'
  createdAt: string
}
export interface AdventureContentPage {
  items: AdventureContent[]
  nextSeq: number
  hasMore: boolean
}
export interface AdventureMatch {
  id: string
  gameType: 'ADVENTURE'
  ruleVersion: 'adventure-qiluo-v1'
  status: 'PLAYING' | 'FINISHED' | 'ABANDONED'
  version: number
  createdAt: string
  updatedAt: string
  title: string
  scriptId: AdventureScriptId
  useModel: boolean
  textModelId: number | null
  phase: 'READY' | 'GENERATING' | 'NEEDS_INPUT' | 'FINISHED'
  chapter: number
  chapterCount: number
  sceneIndex: number
  goal: string
  world: AdventureWorld
  hero: { name: string; role: string; health: number; maxHealth: number; focus: number; maxFocus: number }
  inventory: { id: string; name: string; quantity: number }[]
  clues: string[]
  locations: { id: string; name: string; visited: boolean }[]
  relationships: { id: string; name: string; trust: number }[]
  choices: { id: string; label: string; hint: string; kind: string }[]
  latestContent: AdventureContent | null
  job: GameJob | null
  message: string
  result?: string
  simulated?: boolean
}
