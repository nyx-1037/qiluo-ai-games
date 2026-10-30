import { beforeEach, describe, expect, it, vi } from 'vitest'
import { abandonAdventure, actAdventure, createAdventure, getAdventure, getAdventureContent, getAdventureUpdates, listAdventureScripts } from '@/api/adventure'
import type { CreateAdventure } from '@/types/adventure'

/** API 包装只白名单序列化请求，不新增 Axios 实例、重试或身份字段。 */
const request = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('@/api/game', () => ({ gameRequest: request }))
beforeEach(() => { vi.resetAllMocks(); request.get.mockResolvedValue({ code: 200, data: {} }); request.post.mockResolvedValue({ code: 200, data: {} }) })

describe('冒险 API 无重试契约适配', () => {
  it('GET 路由正确编码，分页保留游标与取消信号，不调用POST', async () => {
    const signal = new AbortController().signal
    await listAdventureScripts(signal); await getAdventure('a/b', signal); await getAdventureUpdates('a/b', signal); await getAdventureContent('a/b', 12, 20, signal)
    expect(request.get.mock.calls).toEqual([
      ['/game/adventures/scripts', { signal }], ['/game/adventures/a%2Fb', { signal }], ['/game/adventures/a%2Fb/updates', { signal }],
      ['/game/adventures/a%2Fb/content', { params: { afterSeq: 12, limit: 20 }, signal }],
    ])
    expect(request.post).not.toHaveBeenCalled()
  })
  it('创建不会把userId、模拟标识或额外世界字段回传', async () => {
    const signal = new AbortController().signal
    const input = { commandId: 'original', scriptId: 'CUSTOM', world: { name: '山海', genre: 'FANTASY', role: '旅人', lore: '群岛随着季节漂移。', exclusions: '', hidden: '不可提交' }, length: 'SHORT', textModelId: 7, useModel: true, userId: 999, simulated: true } as const
    await createAdventure(input satisfies CreateAdventure, signal)
    expect(request.post).toHaveBeenCalledExactlyOnceWith('/game/adventures', {
      commandId: 'original', scriptId: 'CUSTOM', world: { name: '山海', genre: 'FANTASY', role: '旅人', lore: '群岛随着季节漂移。', exclusions: '' }, length: 'SHORT', textModelId: 7, useModel: true,
    }, { signal })
  })
  it('动作与放弃只发送定稿字段，错误不触发隐式重试', async () => {
    const signal = new AbortController().signal
    await actAdventure('a', { commandId: 'action', expectedVersion: 3, choiceId: 'observe', text: null }, signal)
    await abandonAdventure('a', { commandId: 'abandon', expectedVersion: 4 }, signal)
    expect(request.post.mock.calls).toEqual([
      ['/game/adventures/a/actions', { commandId: 'action', expectedVersion: 3, choiceId: 'observe', text: null }, { signal }],
      ['/game/adventures/a/abandon', { commandId: 'abandon', expectedVersion: 4 }, { signal }],
    ])
    request.post.mockRejectedValueOnce(new Error('网络中断'))
    await expect(actAdventure('a', { commandId: 'original', expectedVersion: 5, choiceId: null, text: '沿路查验' }, signal)).rejects.toThrow('网络中断')
    expect(request.post).toHaveBeenCalledTimes(3)
  })
})
