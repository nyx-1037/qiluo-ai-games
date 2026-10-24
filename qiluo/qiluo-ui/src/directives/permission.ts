// 权限指令：v-hasPermi / v-hasRole
// 用法：v-hasPermi="['system:user:add']" / v-hasRole="['admin']"
// 无权限时移除元素（对齐若侧行为）；持有 '*:*:*'（权限）或 'admin'（角色）视为超级管理员
import type { Directive, DirectiveBinding } from 'vue'

import { useUserStore } from '@/stores/user'

function removeElement(el: HTMLElement) {
  el.parentNode?.removeChild(el)
}

export const hasPermi: Directive<HTMLElement, string | string[]> = {
  mounted(el: HTMLElement, binding: DirectiveBinding<string | string[]>) {
    const { permissions } = useUserStore()
    const needed = Array.isArray(binding.value) ? binding.value : [binding.value]
    if (!needed.length) return
    const hasPermission =
      permissions.includes('*:*:*') || needed.some((p) => permissions.includes(p))
    if (!hasPermission) {
      removeElement(el)
    }
  },
}

export const hasRole: Directive<HTMLElement, string | string[]> = {
  mounted(el: HTMLElement, binding: DirectiveBinding<string | string[]>) {
    const { roles } = useUserStore()
    const needed = Array.isArray(binding.value) ? binding.value : [binding.value]
    if (!needed.length) return
    const hasRole = roles.includes('admin') || needed.some((r) => roles.includes(r))
    if (!hasRole) {
      removeElement(el)
    }
  },
}
