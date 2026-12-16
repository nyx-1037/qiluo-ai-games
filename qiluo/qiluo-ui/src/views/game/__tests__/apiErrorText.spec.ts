// @vitest-environment happy-dom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import type { AxiosRequestConfig } from 'axios'
import { gameErrorText, gameRequest } from '@/api/game'
import PlayerAvatar from '@/components/game/PlayerAvatar.vue'

/** 构造与 AxiosError 同形的 HTTP 失败对象（仅含 gameErrorText 读取的字段）。 */
function httpError(status: number, msg?: unknown, headerMsg = 'Request failed with status code ' + status) {
  const error = new Error(headerMsg)
  return Object.assign(error, { response: { status, data: msg === undefined ? undefined : { msg } } })
}

describe('gameErrorText：D1 服务端中文原因优先', () => {
  it.each([400, 403, 404, 409])('HTTP %i 优先返回服务端 msg 并去除首尾空白', (status) => {
    expect(gameErrorText(httpError(status, '  你已在房间 482916 中  '))).toBe('你已在房间 482916 中')
  })

  it('HTTP 409 返回可直接展示的中文业务原因，不暴露 axios 英文 message', () => {
    const text = gameErrorText(httpError(409, '对方正在对局中，可能无法立即加入'))
    expect(text).toBe('对方正在对局中，可能无法立即加入')
    expect(text).not.toContain('Request failed')
  })

  it('msg 缺失、空白、非字符串时回落中文兜底', () => {
    expect(gameErrorText(httpError(403))).toBe('没有执行此操作的权限，请返回已授权的页面')
    expect(gameErrorText(httpError(404, '   '))).toBe('记录不存在或已清理，请返回列表刷新')
    expect(gameErrorText(httpError(409, 123))).toBe('对局或配置已变化，请同步最新状态；在途任务或飞机移动完成后再试')
    expect(gameErrorText(httpError(409, { text: 'x' }))).toBe('对局或配置已变化，请同步最新状态；在途任务或飞机移动完成后再试')
  })

  it('400 与未列出的 4xx 在 msg 无效时回落「操作失败，请稍后重试」，有效 msg 仍优先', () => {
    expect(gameErrorText(httpError(400))).toBe('操作失败，请稍后重试')
    expect(gameErrorText(httpError(400, '   '))).toBe('操作失败，请稍后重试')
    expect(gameErrorText(httpError(418))).toBe('操作失败，请稍后重试')
    expect(gameErrorText(httpError(422, '该玩家不存在或不可用'))).toBe('该玩家不存在或不可用')
  })

  it('msg 超过 200 字视为异常文本并回落中文兜底', () => {
    const long = '超'.repeat(200) + '长'
    expect(gameErrorText(httpError(409, long))).toBe('对局或配置已变化，请同步最新状态；在途任务或飞机移动完成后再试')
    expect(gameErrorText(httpError(404, long))).toBe('记录不存在或已清理，请返回列表刷新')
    expect(gameErrorText(httpError(400, '准'.repeat(200)))).toBe('准'.repeat(200))
  })

  it('业务码错误（HTTP 200 body.code!=200）保留 body.msg 原文', () => {
    const business = Object.assign(new Error('你们已经是好友'), { response: { status: 409 }, business: true })
    expect(gameErrorText(business)).toBe('你们已经是好友')
    const emptyMsg = Object.assign(new Error('请求失败'), { response: { status: 409 }, business: true })
    expect(gameErrorText(emptyMsg)).toBe('请求失败')
  })

  it('纯 JS Error（中文）保持原样，未知对象回落连接提示', () => {
    expect(gameErrorText(new Error('对局版本已改变，请刷新后重试'))).toBe('对局版本已改变，请刷新后重试')
    expect(gameErrorText(null)).toBe('暂时无法连接，请稍后重试')
    expect(gameErrorText({})).toBe('暂时无法连接，请稍后重试')
  })

  it('401 与 5xx 保持固定中文文案', () => {
    expect(gameErrorText(httpError(401, '令牌失效'))).toBe('登录已过期，请重新登录后继续')
    expect(gameErrorText(httpError(500, '内部错误'))).toBe('系统暂时繁忙，请稍后同步重试')
    expect(gameErrorText(httpError(503))).toBe('系统暂时繁忙，请稍后同步重试')
  })

  it('429 保持自动重试兜底，423 从服务端原文解析分钟数', () => {
    expect(gameErrorText(httpError(429, '慢一点'))).toBe('请求过于频繁，正在自动重试')
    expect(gameErrorText(httpError(423, '请求过于频繁，访问已被临时封禁，请于 10 分钟后再试'))).toBe('访问受限，约 10 分钟后恢复')
    expect(gameErrorText(httpError(423))).toBe('访问受限，正在等待限制解除')
  })

  it('网络中断与超时沿用既有文案', () => {
    expect(gameErrorText({ code: 'ERR_NETWORK' })).toBe('网络连接中断，请先同步状态，未确认的操作请勿重复提交')
    expect(gameErrorText({ code: 'ECONNABORTED' })).toBe('请求超时，操作结果尚未确认，请先同步最新状态')
    expect(gameErrorText({ code: 'ETIMEDOUT' })).toBe('请求超时，操作结果尚未确认，请先同步最新状态')
  })
})

describe('gameRequest：拦截器抛出中文 Error 且保留状态与原文', () => {
  const errorSpy = vi.fn()
  beforeEach(() => {
    errorSpy.mockReset()
    Object.defineProperty(window, '$message', { value: { error: errorSpy }, configurable: true, writable: true })
  })

  /** 用自定义 adapter 直接触发响应拦截器，不发起真实网络请求。 */
  const rejectAdapter: NonNullable<AxiosRequestConfig['adapter']> = async (config) => {
    throw Object.assign(new Error('Request failed with status code 409'), {
      response: { status: 409, data: { code: 409, msg: '你已在房间 482916 中' } },
      config,
    })
  }

  it('调用方拿到的 error.message 为中文，response.status 与 response.data 保留', async () => {
    const failure = await gameRequest.get('/game/rooms', { silent: true, adapter: rejectAdapter }).catch((error: unknown) => error)
    expect(failure).toBeInstanceOf(Error)
    expect((failure as Error).message).toBe('你已在房间 482916 中')
    const shape = failure as { response?: { status?: number; data?: { msg?: string } }; code?: string }
    expect(shape.response?.status).toBe(409)
    expect(shape.response?.data?.msg).toBe('你已在房间 482916 中')
    expect(errorSpy).not.toHaveBeenCalled()
  })

  it('非 silent 失败由拦截器统一弹一次中文 Toast', async () => {
    await gameRequest.get('/game/rooms', { adapter: rejectAdapter }).catch(() => undefined)
    expect(errorSpy).toHaveBeenCalledTimes(1)
    expect(errorSpy).toHaveBeenCalledWith('你已在房间 482916 中')
  })

  it('HTTP 200 业务码错误保留 body.msg 中文原文', async () => {
    const businessAdapter: NonNullable<AxiosRequestConfig['adapter']> = async (config) => ({
      data: { code: 409, msg: '你们已经是好友' },
      status: 200,
      statusText: 'OK',
      headers: {},
      config,
    })
    const failure = await gameRequest.post('/game/friends/requests', { userId: 1024 }, { silent: true, adapter: businessAdapter }).catch((error: unknown) => error)
    expect((failure as Error).message).toBe('你们已经是好友')
    expect((failure as { response?: { status?: number } }).response?.status).toBe(409)
    expect(errorSpy).not.toHaveBeenCalled()
  })
})

describe('PlayerAvatar：D2 破图回落与占位值', () => {
  it('human/orbit 等非 URL 标识不发图片请求，直接显示首字徽章', () => {
    for (const avatar of ['human', 'orbit', '  ', null]) {
      const wrapper = mount(PlayerAvatar, { props: { name: '棋王阿七', avatar } })
      expect(wrapper.find('img').exists()).toBe(false)
      expect(wrapper.get('.player-avatar__initial').text()).toBe('棋')
      expect(wrapper.attributes('aria-hidden')).toBe('true')
    }
  })

  it('相对路径拼 API 前缀，外链原样使用；图片不带 lazy', () => {
    const relative = mount(PlayerAvatar, { props: { name: '阿七', avatar: '/avatar/a.png' } })
    expect(relative.get('img').attributes('src')).toBe(`${import.meta.env.VITE_APP_BASE_API}/avatar/a.png`)
    // 普通加载而非 lazy：确保视口外也能触发 @error 回落。
    expect(relative.get('img').attributes('loading')).not.toBe('lazy')
    const external = mount(PlayerAvatar, { props: { name: '阿七', avatar: 'https://cdn.example.com/a.png' } })
    expect(external.get('img').attributes('src')).toBe('https://cdn.example.com/a.png')
    expect(external.get('img').attributes('alt')).toBe('')
  })

  it('加载失败只回落一次首字徽章，地址变化后重新尝试新地址', async () => {
    const wrapper = mount(PlayerAvatar, { props: { name: '小满', avatar: '/avatar/a.png' } })
    await wrapper.get('img').trigger('error')
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.get('.player-avatar__initial').text()).toBe('小')
    await wrapper.setProps({ avatar: '/avatar/b.png' })
    expect(wrapper.get('img').attributes('src')).toBe(`${import.meta.env.VITE_APP_BASE_API}/avatar/b.png`)
    await wrapper.setProps({ name: '老周' })
    await wrapper.get('img').trigger('error')
    expect(wrapper.get('.player-avatar__initial').text()).toBe('老')
  })
})
