<script setup lang="ts">
import type { VNode } from 'vue'
import { SearchOutline, AddOutline, ReorderTwoOutline } from '@vicons/ionicons5'
import { NSpace, NTag, NIcon } from 'naive-ui'
import type { DataTableColumns, FormInst, FormRules, TreeSelectOption } from 'naive-ui'
import {
  listMenu,
  getMenu,
  addMenu,
  updateMenu,
  delMenu,
  menuTreeselect,
  sortMenu,
} from '@/api/system'
import type { SysMenu, TreeSelect } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useDict } from '@/stores/dict'
import { STATUS, FLAG_INVERTED } from '@/constants/common'
import { ICON_MAP, resolveMenuIcon } from '@/utils/menu-icon'

defineOptions({ name: 'Menu' })

const userStore = useUserStore()
const { sys_show_hide, sys_normal_disable } = useDict('sys_show_hide', 'sys_normal_disable')

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// ============ 数据：平铺 → 组树 ============
const loading = ref(false)
const treeData = ref<SysMenu[]>([])
const rawList = ref<SysMenu[]>([])
const queryParams = reactive({ menuName: '', status: null as string | null })

// 按 parentId 关联组树并按 orderNum 排序
function buildTree(list: SysMenu[]): SysMenu[] {
  const map = new Map<number, SysMenu>()
  const roots: SysMenu[] = []
  for (const m of list) map.set(m.menuId!, { ...m })
  for (const m of map.values()) {
    const parent = m.parentId ? map.get(m.parentId) : undefined
    if (parent) {
      ;(parent.children ??= []).push(m)
    } else {
      roots.push(m)
    }
  }
  const sortRec = (nodes: SysMenu[]) => {
    nodes.sort((a, b) => (a.orderNum ?? 0) - (b.orderNum ?? 0))
    for (const n of nodes) if (n.children?.length) sortRec(n.children)
  }
  sortRec(roots)
  return roots
}

async function getList() {
  loading.value = true
  try {
    const res = await listMenu()
    rawList.value = res.data ?? []
    const filtered = rawList.value.filter((m) => {
      if (queryParams.menuName && !(m.menuName ?? '').includes(queryParams.menuName)) return false
      if (queryParams.status !== null && m.status !== queryParams.status) return false
      return true
    })
    treeData.value = buildTree(filtered)
  } finally {
    loading.value = false
  }
}

function handleReset() {
  queryParams.menuName = ''
  queryParams.status = null
  getList()
}

// 类型 tag：M 目录 / C 菜单 / F 按钮
const typeMeta: Record<string, { label: string; type: 'info' | 'success' | 'warning' }> = {
  M: { label: '目录', type: 'info' },
  C: { label: '菜单', type: 'success' },
  F: { label: '按钮', type: 'warning' },
}

// 图标列：真实渲染图标 + 键名小字（在线预览菜单图标的实际效果）
function renderIconCell(row: SysMenu): VNode {
  const comp = resolveMenuIcon(row.icon)
  return h('div', { class: 'icon-cell-view' }, [
    h(NIcon, { size: 18 }, { default: () => h(comp) }),
    h('span', { class: 'icon-key mono' }, row.icon || '-'),
  ])
}

const columns = computed<DataTableColumns<SysMenu>>(() => [
  {
    // 拖拽把手：仅按住把手才发起拖拽——mousedown 时直接把所在 <tr> 的 draggable 置真
    // （纯 DOM 操作，不依赖 naive rowProps 的响应式重渲染），dragstart 后整行作为拖拽影像
    title: '',
    key: 'dragHandle',
    width: 40,
    render: (row) => {
      if (!canDrag.value || row.menuId === undefined) return null
      // 把手仅做展示（注意普通元素 children 必须传数组，slots 对象仅对组件生效会渲染为空）；
      // mousedown 预激活由 rowProps 行级委托处理（列内元素的事件绑定不可靠，行级与 dragstart/drop 同机制）
      return h('span', { class: 'drag-handle', title: '拖动排序' }, [
        h(NIcon, { size: 16 }, { default: () => h(ReorderTwoOutline) }),
      ])
    },
  },
  { title: '菜单名称', key: 'menuName', width: 220, tree: true },
  { title: '图标', key: 'icon', width: 110, render: renderIconCell },
  { title: '排序', key: 'orderNum', width: 70 },
  { title: '权限标识', key: 'perms', minWidth: 180, render: (row) => row.perms || '-' },
  {
    title: '组件路径',
    key: 'component',
    minWidth: 180,
    render: (row) => row.component || '-',
  },
  { title: '类型', key: 'menuType', width: 80, render: (row) => {
      const meta = typeMeta[row.menuType ?? '']
      return meta ? h(NTag, { size: 'small', type: meta.type, bordered: false }, { default: () => meta.label }) : '-'
    } },
  {
    title: '状态',
    key: 'status',
    width: 80,
    render: (row) =>
      h(
        NTag,
        { size: 'small', type: row.status === STATUS.NORMAL ? 'success' : 'error', bordered: false },
        { default: () => (row.status === STATUS.NORMAL ? '正常' : '停用') },
      ),
  },
  {
    title: '操作',
    key: 'action',
    width: 190,
    render(row) {
      const btns: VNode[] = []
      if (hasPerm('system:menu:add') && row.menuType !== 'F') {
        btns.push(
          h(
            NButton,
            {
              size: 'small',
              quaternary: true,
              type: 'primary',
              onClick: () => openForm({ parentId: row.menuId, menuType: row.menuType === 'M' ? 'M' : 'F' }),
            },
            { default: () => '新增子项' },
          ),
        )
      }
      if (hasPerm('system:menu:edit')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => openForm(undefined, row) },
            { default: () => '编辑' },
          ),
        )
      }
      if (hasPerm('system:menu:remove')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'error', onClick: () => handleDelete(row.menuId!) },
            { default: () => '删除' },
          ),
        )
      }
      return h(NSpace, { size: 2, wrap: false }, { default: () => btns })
    },
  },
])

// ============ 同级拖拽排序 ============
// 仅允许同一父级内的兄弟节点拖动重排（跨级调整走编辑表单的上级菜单）；HTML5 原生 DnD，零依赖。
// 整行默认不可拖：行首把手 mousedown 时把 <tr>.draggable 置真，dragend / 全局 mouseup 复位，
// 防止“点一下把手后整行永久可拖”。
// 注意：拖拽过程状态全部用普通变量 + 纯 DOM 高亮（不用 ref）——响应式赋值会触发 n-data-table
// 重渲染，干扰进行中的拖拽会话（dragover 流中断、drop 丢失，实测复现）
const canDrag = computed(() => hasPerm('system:menu:edit'))
let draggingId: number | null = null
let dropTargetId: number | null = null

// 落点行高亮：纯 DOM class 切换（零重渲染）
function clearDropHighlight() {
  document.querySelector('.n-data-table-tr.row-drop-target')?.classList.remove('row-drop-target')
}
function markDropTarget(tr: HTMLElement | null) {
  clearDropHighlight()
  tr?.classList.add('row-drop-target')
}

// 松开鼠标即解除预激活（未发生拖动时把手点击不会残留整行可拖状态）
function disarmAll() {
  document.querySelectorAll('tr[draggable="true"]').forEach((tr) => {
    ;(tr as HTMLElement).draggable = false
  })
}
onMounted(() => window.addEventListener('mouseup', disarmAll))
onUnmounted(() => window.removeEventListener('mouseup', disarmAll))

function rowProps(row: SysMenu) {
  const menuId = row.menuId
  return {
    // 行级 mousedown 委托：点击落在把手上时把 <tr>.draggable 置真（纯 DOM，同步生效）
    onMousedown: (e: MouseEvent) => {
      if (!canDrag.value || menuId === undefined) return
      if ((e.target as HTMLElement).closest('.drag-handle')) {
        ;(e.currentTarget as HTMLElement).draggable = true
      }
    },
    onDragstart: (e: DragEvent) => {
      draggingId = menuId ?? null
      e.dataTransfer?.setData('text/plain', String(menuId ?? ''))
      if (e.dataTransfer) e.dataTransfer.effectAllowed = 'move'
    },
    onDragover: (e: DragEvent) => {
      if (draggingId === null || menuId === undefined || menuId === draggingId) return
      if ((row.parentId ?? 0) !== (siblingsParentId(draggingId) ?? -1)) return
      e.preventDefault()
      if (e.dataTransfer) e.dataTransfer.dropEffect = 'move'
      dropTargetId = menuId
      markDropTarget(e.currentTarget as HTMLElement)
    },
    onDragleave: () => {
      // 只移除高亮样式；dropTargetId 保留为“最后悬停过的有效目标”，供 dragend 兜底排序
      clearDropHighlight()
    },
    onDrop: (e: DragEvent) => {
      e.preventDefault()
      handleDrop(row)
    },
    onDragend: (e: DragEvent) => {
      // 兜底：部分环境（合成拖拽/驱动差异）不派发 drop 而直接 dragend，
      // 此时以最后一次 dragover 记录的目标行完成排序；正常 drop 已清空 dropTargetId，不会重复
      const targetId = dropTargetId
      if (targetId !== null && draggingId !== null && targetId !== draggingId) {
        const target = findRowInTree(treeData.value, targetId)
        if (target) void handleDrop(target)
      }
      draggingId = null
      dropTargetId = null
      clearDropHighlight()
      ;(e.currentTarget as HTMLElement).draggable = false
    },
  }
}

// 拖拽行所在父级（找不到返回 undefined）
function siblingsParentId(menuId: number): number | undefined {
  const row = rawList.value.find((m) => m.menuId === menuId)
  return row ? (row.parentId ?? 0) : undefined
}

// 在树中定位包含 menuId 的兄弟数组（根层或某父级 children）
function findSiblingList(nodes: SysMenu[], menuId: number): SysMenu[] | null {
  if (nodes.some((n) => n.menuId === menuId)) return nodes
  for (const n of nodes) {
    if (n.children?.length) {
      const found = findSiblingList(n.children, menuId)
      if (found) return found
    }
  }
  return null
}

// 在树中按 menuId 查找节点（dragend 兜底时还原目标行）
function findRowInTree(nodes: SysMenu[], id: number): SysMenu | null {
  for (const n of nodes) {
    if (n.menuId === id) return n
    if (n.children?.length) {
      const found = findRowInTree(n.children, id)
      if (found) return found
    }
  }
  return null
}

async function handleDrop(target: SysMenu) {
  const sourceId = draggingId
  draggingId = null
  dropTargetId = null
  clearDropHighlight()
  if (sourceId === null || target.menuId === undefined || target.menuId === sourceId) return

  const list = findSiblingList(treeData.value, sourceId)
  if (!list) return
  const fromIndex = list.findIndex((n) => n.menuId === sourceId)
  const toIndex = list.findIndex((n) => n.menuId === target.menuId)
  if (fromIndex < 0 || toIndex < 0) return

  // 兄弟节点重排为 1..n，只提交 orderNum 变化的项
  const before = new Map(list.map((n) => [n.menuId!, n.orderNum ?? 0]))
  const [moved] = list.splice(fromIndex, 1)
  list.splice(toIndex, 0, moved!)
  const changed = list
    .map((n, idx) => ({ menuId: n.menuId!, orderNum: idx + 1 }))
    .filter((n) => (before.get(n.menuId) ?? 0) !== n.orderNum)
  if (!changed.length) return

  await sortMenu(changed)
  window.$message?.success('排序已保存')
  getList()
}

function handleDelete(menuId: number) {
  window.$dialog?.warning({
    title: '删除确认',
    content: '是否删除该菜单？若存在子菜单或已分配角色将无法删除。',
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delMenu(menuId)
      window.$message?.success('删除成功')
      getList()
    },
  })
}

// ============ 新增 / 编辑弹窗 ============
const showForm = ref(false)
const isEdit = ref(false)
const formRef = ref<FormInst | null>(null)
const form = reactive<SysMenu>({
  menuId: undefined,
  parentId: 0,
  menuType: 'M',
  menuName: '',
  icon: '',
  orderNum: 0,
  path: '',
  component: '',
  perms: '',
  isFrame: '1',
  isCache: '0',
  visible: '0',
  status: '0',
})
const rules: FormRules = {
  menuName: { required: true, message: '请输入菜单名称', trigger: 'blur' },
  orderNum: { required: true, type: 'number', message: '请输入显示排序', trigger: 'blur' },
  path: { required: true, message: '请输入路由地址', trigger: 'blur' },
}

// 图标选择器：遍历 ICON_MAP 字典值渲染网格，点击选中；'#' 为后端默认（侧边栏回落 AppsOutline）
const showIconPicker = ref(false)

function selectIcon(key: string) {
  form.icon = key
  showIconPicker.value = false
}

// 上级菜单下拉树
const parentTreeOptions = ref<TreeSelectOption[]>([])
async function loadParentTree() {
  const res = await menuTreeselect()
  parentTreeOptions.value = toTreeOptions(res.data ?? [])
}
function toTreeOptions(nodes: TreeSelect[]): TreeSelectOption[] {
  return nodes.map((n) => ({
    key: n.id!,
    label: n.label ?? String(n.id),
    children: n.children?.length ? toTreeOptions(n.children) : undefined,
  }))
}

function openForm(childInit?: Partial<SysMenu>, row?: SysMenu) {
  isEdit.value = !!row
  Object.assign(form, {
    menuId: undefined,
    parentId: 0,
    menuType: 'M',
    menuName: '',
    icon: '',
    orderNum: 0,
    path: '',
    component: '',
    perms: '',
    isFrame: '1',
    isCache: '0',
    visible: '0',
    status: '0',
  })
  if (childInit) Object.assign(form, childInit)
  if (row) {
    getMenu(row.menuId!).then((res) => {
      Object.assign(form, res.data ?? {})
    })
  }
  showForm.value = true
  loadParentTree()
}

function submitForm() {
  formRef.value?.validate(async (errors) => {
    if (errors) return
    if (isEdit.value) {
      await updateMenu(form)
      window.$message?.success('修改成功')
    } else {
      await addMenu(form)
      window.$message?.success('新增成功')
    }
    showForm.value = false
    getList()
  })
}

onMounted(getList)
</script>

<template>
  <div class="page">
    <n-card class="ql-card">
      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="菜单名称">
          <n-input v-model:value="queryParams.menuName" placeholder="请输入菜单名称" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="状态">
          <n-select
            v-model:value="queryParams.status"
            :options="sys_normal_disable"
            placeholder="状态"
            clearable
            style="width: 140px"
            label-field="dictLabel"
            value-field="dictValue"
          />
        </n-form-item>
        <n-form-item>
          <n-space>
            <n-button type="primary" @click="getList">
              <template #icon><n-icon :component="SearchOutline" :size="16" /></template>
              搜索
            </n-button>
            <n-button @click="handleReset">重置</n-button>
          </n-space>
        </n-form-item>
      </n-form>

      <n-space class="toolbar" align="center">
        <n-button v-hasPermi="['system:menu:add']" type="primary" @click="openForm()">
          <template #icon><n-icon :component="AddOutline" :size="16" /></template>
          新增
        </n-button>
        <span class="toolbar-tip">提示：按住行首把手拖动可在同级内直接排序（需编辑权限）</span>
      </n-space>

      <n-data-table
        :columns="columns"
        :data="treeData"
        :loading="loading"
        :row-key="(row: SysMenu) => row.menuId!"
        :row-props="rowProps"
        default-expand-all
        :scroll-x="1140"
      />
    </n-card>

    <!-- 新增/编辑菜单 -->
    <n-modal v-model:show="showForm" preset="card" :title="isEdit ? '编辑菜单' : '新增菜单'" style="width: 640px">
      <n-form ref="formRef" :model="form" :rules="rules" label-placement="left" :label-width="90">
        <n-grid :cols="2" :x-gap="12">
          <n-gi>
            <n-form-item label="上级菜单" path="parentId">
              <n-tree-select
                v-model:value="form.parentId"
                :options="parentTreeOptions"
                placeholder="请选择上级菜单"
                default-expand-all
              />
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="菜单类型" path="menuType">
              <n-radio-group v-model:value="form.menuType">
                <n-radio-button value="M">目录</n-radio-button>
                <n-radio-button value="C">菜单</n-radio-button>
                <n-radio-button value="F">按钮</n-radio-button>
              </n-radio-group>
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="菜单名称" path="menuName">
              <n-input v-model:value="form.menuName" placeholder="请输入菜单名称" />
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="图标" path="icon">
              <n-input-group>
                <n-input v-model:value="form.icon" placeholder="图标名（留空或 # 用默认）" />
                <n-popover trigger="click" placement="bottom-end" :width="288" v-model:show="showIconPicker">
                  <template #trigger>
                    <n-button>选择</n-button>
                  </template>
                  <div class="icon-grid">
                    <button
                      v-for="(comp, key) in ICON_MAP"
                      :key="key"
                      type="button"
                      class="icon-cell"
                      :class="{ active: form.icon === key }"
                      :title="key"
                      @click="selectIcon(key)"
                    >
                      <n-icon :component="comp" :size="20" />
                    </button>
                  </div>
                  <div class="icon-picker-footer">
                    <span class="icon-picker-tip">当前：{{ form.icon || '默认' }}</span>
                    <n-button size="tiny" @click="selectIcon('#')">恢复默认</n-button>
                  </div>
                </n-popover>
              </n-input-group>
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="显示排序" path="orderNum">
              <n-input-number v-model:value="form.orderNum" :min="0" style="width: 100%" />
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="路由地址" path="path">
              <n-input v-model:value="form.path" placeholder="如 system" />
            </n-form-item>
          </n-gi>
          <n-gi v-if="form.menuType === 'C'">
            <n-form-item label="组件路径" path="component">
              <n-input v-model:value="form.component" placeholder="如 system/user/index" />
            </n-form-item>
          </n-gi>
          <n-gi v-if="form.menuType !== 'M'">
            <n-form-item label="权限标识" path="perms">
              <n-input v-model:value="form.perms" placeholder="如 system:user:list" />
            </n-form-item>
          </n-gi>
          <n-gi v-if="form.menuType !== 'F'">
            <n-form-item label="显示状态" path="visible">
              <n-radio-group v-model:value="form.visible">
                <n-radio v-for="d in sys_show_hide" :key="d.dictValue" :value="d.dictValue">
                  {{ d.dictLabel }}
                </n-radio>
              </n-radio-group>
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="菜单状态" path="status">
              <n-radio-group v-model:value="form.status">
                <n-radio v-for="d in sys_normal_disable" :key="d.dictValue" :value="d.dictValue">
                  {{ d.dictLabel }}
                </n-radio>
              </n-radio-group>
            </n-form-item>
          </n-gi>
          <n-gi v-if="form.menuType === 'C'">
            <n-form-item label="是否缓存" path="isCache">
              <n-radio-group v-model:value="form.isCache">
                <n-radio :value="FLAG_INVERTED.YES">缓存</n-radio>
                <n-radio :value="FLAG_INVERTED.NO">不缓存</n-radio>
              </n-radio-group>
            </n-form-item>
          </n-gi>
        </n-grid>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showForm = false">取消</n-button>
          <n-button type="primary" @click="submitForm">确定</n-button>
        </n-space>
      </template>
    </n-modal>
  </div>
</template>

<style lang="scss" scoped>
.ql-card {
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius);
}

.toolbar {
  margin-bottom: 12px;
}

.toolbar-tip {
  font-size: 12px;
  color: var(--ql-text-muted);
}

// 图标列：图标 + 键名上下排布（在线预览实际渲染效果）。
// 注意：这两个类用在 h() 渲染函数创建的元素上，不带 scoped 属性，必须 :global 命中
:global(.icon-cell-view) {
  display: flex;
  align-items: center;
  gap: 6px;
}

:global(.icon-key) {
  font-size: 11px;
  color: var(--ql-text-muted);
}

// 图标选择器网格
.icon-grid {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 4px;
  max-height: 240px;
  overflow-y: auto;
}

.icon-cell {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 40px;
  border: 1px solid transparent;
  border-radius: var(--ql-radius-sm, 4px);
  background: transparent;
  color: var(--ql-text-secondary);
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, border-color 0.15s ease;

  &:hover {
    background: var(--ql-bg-muted);
    color: var(--ql-primary);
  }

  &.active {
    border-color: var(--ql-primary);
    color: var(--ql-primary);
    background: color-mix(in srgb, var(--ql-primary) 10%, transparent);
  }
}

.icon-picker-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--ql-border);
}

.icon-picker-tip {
  font-size: 12px;
  color: var(--ql-text-muted);
}

// 拖拽落点行高亮（rowProps 动态 class，需穿透 scoped）
:global(.n-data-table-tr.row-drop-target) {
  outline: 2px dashed var(--ql-primary);
  outline-offset: -2px;
}

// 拖拽把手（h() 渲染的元素不带 scoped 属性，走 :global；抓取态用 grabbing 光标）
:global(.drag-handle) {
  color: var(--ql-text-muted);
  cursor: grab;
  transition: color 0.15s ease;

  &:hover {
    color: var(--ql-primary);
  }

  &:active {
    cursor: grabbing;
  }
}
</style>
