// 全局 window 上的 naive-ui 实例（由 App.vue 挂载，供拦截器/守卫等非组件上下文使用）
import type { DialogApiInjection } from 'naive-ui'
import type { DialogOptions } from 'naive-ui'
import type { MessageApiInjection } from 'naive-ui'
import type { MessageReactive } from 'naive-ui'

declare global {
  interface Window {
    $message: MessageApiInjection<MessageReactive>
    $dialog: DialogApiInjection<DialogOptions>
  }
}

export {}
