<script setup lang="ts">
import type { VNode } from 'vue'
import { SearchOutline, AddOutline, TrashOutline } from '@vicons/ionicons5'
import { NSpace, NSwitch, NTree } from 'naive-ui'
import type {
  DataTableColumns,
  DataTableRowKey,
  FormInst,
  FormRules,
  TreeOption,
} from 'naive-ui'
import {
  listRole,
  getRole,
  addRole,
  updateRole,
  delRole,
  changeRoleStatus,
  roleMenuTreeselect,
  menuTreeselect,
} from '@/api/system'
import type { SysRole, TreeSelect } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useDict } from '@/stores/dict'
import { formatTime } from '@/utils/format'
import { STATUS } from '@/constants/common'

defineOptions({ name: 'Role' })

const userStore = useUserStore()
const { sys_normal_disable } = useDict('sys_normal_disable')

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// ============ 列表 ============
const loading = ref(false)
const data = ref<SysRole[]>([])
const checkedRowKeys = ref<DataTableRowKey[]>([])
const pagination = reactive({
  page: 1,
  pageSize: 10,
  showSizePicker: true,
  pageSizes: [10, 20, 50],
  itemCount: 0,
  prefix: (info: { itemCount: number | undefined }) => `共 ${info.itemCount ?? 0} 条`,
  onChange: (page: number) => {
    pagination.page = page
    getList()
  },
  onUpdatePageSize: (size: number) => {
    pagination.pageSize = size
    pagination.page = 1
    getList()
  },
})
const queryParams = reactive({ roleName: '', roleKey: '', status: null as string | null })

async function getList() {
  loading.value = true
  try {
    const res = await listRole({
      pageNum: pagination.page,
      pageSize: pagination.pageSize,
      roleName: queryParams.roleName || undefined,
      roleKey: queryParams.roleKey || undefined,
      status: queryParams.status ?? undefined,
    })
    data.value = res.rows ?? []
    pagination.itemCount = res.total ?? 0
    checkedRowKeys.value = []
  } finally {
    loading.value = false
  }
}

function handleReset() {
  queryParams.roleName = ''
  queryParams.roleKey = ''
  queryParams.status = null
  pagination.page = 1
  getList()
}

const columns = computed<DataTableColumns<SysRole>>(() => [
  { type: 'selection' },
  { title: '编号', key: 'roleId', width: 80 },
  { title: '角色名称', key: 'roleName', width: 160 },
  { title: '权限字符', key: 'roleKey', width: 160 },
  { title: '显示顺序', key: 'roleSort', width: 90 },
  {
    title: '状态',
    key: 'status',
    width: 80,
    render(row) {
      return h(NSwitch, {
        value: row.status === STATUS.NORMAL,
        size: 'small',
        disabled: !hasPerm('system:role:edit'),
        'onUpdate:value': (val: boolean) => handleStatusChange(row, val),
      })
    },
  },
  {
    title: '创建时间',
    key: 'createTime',
    width: 170,
    render: (row) => formatTime(row.createTime),
  },
  {
    title: '操作',
    key: 'action',
    width: 210,
    render(row) {
      const btns: VNode[] = []
      if (hasPerm('system:role:edit')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => openForm(row) },
            { default: () => '编辑' },
          ),
          h(
            NButton,
            {
              size: 'small',
              quaternary: true,
              type: 'primary',
              onClick: () => openMenuAuth(row),
            },
            { default: () => '菜单权限' },
          ),
        )
      }
      if (hasPerm('system:role:remove')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'error', onClick: () => handleDelete([row.roleId!]) },
            { default: () => '删除' },
          ),
        )
      }
      return h(NSpace, { size: 2, wrap: false }, { default: () => btns })
    },
  },
])

async function handleStatusChange(row: SysRole, val: boolean) {
  const status = val ? STATUS.NORMAL : STATUS.DISABLE
  try {
    await changeRoleStatus(row.roleId!, status)
    row.status = status
    window.$message?.success('状态修改成功')
  } catch {
    getList()
  }
}

function handleDelete(ids: Array<number | string>) {
  window.$dialog?.warning({
    title: '删除确认',
    content: ids.length > 1 ? `是否删除选中的 ${ids.length} 个角色？` : '是否删除该角色？',
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delRole(ids)
      window.$message?.success('删除成功')
      getList()
    },
  })
}

// ============ 新增 / 编辑弹窗 ============
const showForm = ref(false)
const isEdit = ref(false)
const formRef = ref<FormInst | null>(null)
// 编辑场景回填的角色已授权 menuIds（roleMenuTreeselect.checkedKeys 原值透传）：
// 编辑基本信息弹窗只改角色属性，但后端 updateRole 是 delete+insert 全量替换授权，
// 不回填会清空全部角色菜单 → 提交体必须携带当前授权原值（仅“菜单权限”弹窗才修改授权）
const editMenuIds = ref<number[]>([])
const form = reactive<SysRole>({
  roleId: undefined,
  roleName: '',
  roleKey: '',
  roleSort: 0,
  menuCheckStrictly: true,
  status: STATUS.NORMAL,
  remark: '',
  menuIds: [],
})
const rules: FormRules = {
  roleName: { required: true, message: '请输入角色名称', trigger: 'blur' },
  roleKey: { required: true, message: '请输入权限字符', trigger: 'blur' },
  roleSort: { required: true, type: 'number', message: '请输入显示顺序', trigger: 'blur' },
}

async function openForm(row?: SysRole) {
  isEdit.value = !!row
  Object.assign(form, {
    roleId: undefined,
    roleName: '',
    roleKey: '',
    roleSort: 0,
    menuCheckStrictly: true,
    status: STATUS.NORMAL,
    remark: '',
    menuIds: [],
  })
  editMenuIds.value = []
  showForm.value = true
  if (row?.roleId) {
    // 并行拉取详情与已授权 menuIds（checkedKeys 为后端存储原值，直接透传无级联推导误差）
    const [res, treeRes] = await Promise.all([
      getRole(row.roleId),
      roleMenuTreeselect(row.roleId),
    ])
    Object.assign(form, res.data ?? {})
    editMenuIds.value = (treeRes.checkedKeys as number[] | undefined) ?? []
  }
}

function submitForm() {
  formRef.value?.validate(async (errors) => {
    if (errors) return
    if (isEdit.value) {
      // 编辑：menuIds 必须携带回填的当前授权原值，防止清空授权
      await updateRole({ ...form, menuIds: editMenuIds.value })
      window.$message?.success('修改成功')
    } else {
      await addRole(form)
      window.$message?.success('新增成功')
    }
    showForm.value = false
    getList()
  })
}

// ============ 菜单权限授权弹窗 ============
// 数据来自 GET /system/menu/roleMenuTreeselect/{roleId}：{ checkedKeys, menus } 平铺顶层
const showMenuAuth = ref(false)
const menuTreeRef = ref<InstanceType<typeof NTree> | null>(null)
const menuTreeData = ref<TreeSelect[]>([])
const menuCheckKeys = ref<number[]>([])
const menuAuthModel = reactive<SysRole>({ roleId: undefined, roleName: '', roleKey: '' })
// 父子联动开关（对应 sys_role.menu_check_strictly 语义：true=关联）
const menuCheckStrictly = ref(true)

// 收集所有非叶子节点 id（回显时过滤父节点，避免 cascade 模式下父节点级联全选）
function collectNonLeafIds(nodes: TreeSelect[], nonLeaf: Set<number>) {
  for (const n of nodes) {
    if (n.children?.length) {
      if (n.id !== undefined) nonLeaf.add(n.id)
      collectNonLeafIds(n.children, nonLeaf)
    }
  }
}

async function openMenuAuth(row: SysRole) {
  menuAuthModel.roleId = row.roleId
  menuAuthModel.roleName = row.roleName ?? ''
  menuAuthModel.roleKey = row.roleKey ?? ''
  menuCheckStrictly.value = row.menuCheckStrictly !== false
  // 先并行拉取角色详情与菜单树，数据就绪后再打开弹窗（default-checked-keys 在挂载时生效）
  const [roleRes, treeRes] = await Promise.all([getRole(row.roleId!), roleMenuTreeselect(row.roleId!)])
  Object.assign(menuAuthModel, roleRes.data ?? {})
  menuCheckStrictly.value = menuAuthModel.menuCheckStrictly !== false
  menuTreeData.value = treeRes.menus ?? []
  const checkedKeys = (treeRes.checkedKeys as number[] | undefined) ?? []
  if (menuCheckStrictly.value) {
    // 父子关联：只回显叶子 key，父节点由树自动推导出半选/全选状态
    const nonLeaf = new Set<number>()
    collectNonLeafIds(menuTreeData.value, nonLeaf)
    menuCheckKeys.value = checkedKeys.filter((id) => !nonLeaf.has(id))
  } else {
    // 父子不关联：直接回显全部 checkedKeys
    menuCheckKeys.value = checkedKeys
  }
  showMenuAuth.value = true
}

// 提交：全选 + 半选（半选父节点也要带上，getCheckedKeys+getHalfCheckedKeys 合并提交）
async function submitMenuAuth() {
  const tree = menuTreeRef.value
  const checked = (tree?.getCheckedData().keys ?? []) as number[]
  const indeterminate = (tree?.getIndeterminateData().keys ?? []) as number[]
  const menuIds = [...checked, ...indeterminate]
  await updateRole({
    ...menuAuthModel,
    menuCheckStrictly: menuCheckStrictly.value,
    menuIds,
  })
  window.$message?.success('授权成功')
  showMenuAuth.value = false
  getList()
}

const treeData = computed<TreeOption[]>(() => menuTreeData.value as unknown as TreeOption[])

onMounted(getList)
</script>

<template>
  <div class="page">
    <n-card class="ql-card">
      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="角色名称">
          <n-input v-model:value="queryParams.roleName" placeholder="请输入角色名称" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="权限字符">
          <n-input v-model:value="queryParams.roleKey" placeholder="请输入权限字符" clearable @keyup.enter="getList" />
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

      <n-space class="toolbar">
        <n-button v-hasPermi="['system:role:add']" type="primary" @click="openForm()">
          <template #icon><n-icon :component="AddOutline" :size="16" /></template>
          新增
        </n-button>
        <n-button
          v-hasPermi="['system:role:remove']"
          type="error"
          ghost
          :disabled="!checkedRowKeys.length"
          @click="handleDelete(checkedRowKeys as number[])"
        >
          <template #icon><n-icon :component="TrashOutline" :size="16" /></template>
          批量删除
        </n-button>
      </n-space>

      <n-data-table
        v-model:checked-row-keys="checkedRowKeys"
        remote
        :columns="columns"
        :data="data"
        :loading="loading"
        :pagination="pagination"
        :row-key="(row: SysRole) => row.roleId!"
        :scroll-x="1000"
      />
    </n-card>

    <!-- 新增/编辑角色 -->
    <n-modal v-model:show="showForm" preset="card" :title="isEdit ? '编辑角色' : '新增角色'" style="width: 560px">
      <n-form ref="formRef" :model="form" :rules="rules" label-placement="left" :label-width="100">
        <n-form-item label="角色名称" path="roleName">
          <n-input v-model:value="form.roleName" placeholder="请输入角色名称" />
        </n-form-item>
        <n-form-item label="权限字符" path="roleKey">
          <n-input v-model:value="form.roleKey" placeholder="请输入权限字符" />
        </n-form-item>
        <n-form-item label="显示顺序" path="roleSort">
          <n-input-number v-model:value="form.roleSort" :min="0" style="width: 100%" />
        </n-form-item>
        <n-form-item label="状态" path="status">
          <n-radio-group v-model:value="form.status">
            <n-radio v-for="d in sys_normal_disable" :key="d.dictValue" :value="d.dictValue">
              {{ d.dictLabel }}
            </n-radio>
          </n-radio-group>
        </n-form-item>
        <n-form-item label="备注" path="remark">
          <n-input v-model:value="form.remark" type="textarea" placeholder="请输入备注" />
        </n-form-item>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showForm = false">取消</n-button>
          <n-button type="primary" @click="submitForm">确定</n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- 菜单权限授权弹窗 -->
    <n-modal v-model:show="showMenuAuth" preset="card" title="分配菜单权限" style="width: 520px">
      <n-form label-placement="left" :label-width="100">
        <n-form-item label="角色名称">
          <n-input :value="menuAuthModel.roleName" disabled />
        </n-form-item>
        <n-form-item label="权限字符">
          <n-input :value="menuAuthModel.roleKey" disabled />
        </n-form-item>
        <n-form-item label="父子联动">
          <n-radio-group v-model:value="menuCheckStrictly">
            <n-radio :value="true">关联（勾选父节点自动选子）</n-radio>
            <n-radio :value="false">不关联</n-radio>
          </n-radio-group>
        </n-form-item>
        <n-form-item label="菜单权限">
          <div class="tree-box">
            <n-tree
              ref="menuTreeRef"
              block-line
              checkable
              :data="treeData"
              key-field="id"
              label-field="label"
              children-field="children"
              :cascade="menuCheckStrictly"
              :check-strictly="!menuCheckStrictly"
              default-expand-all
              :default-checked-keys="menuCheckKeys"
              style="max-height: 320px; overflow: auto"
            />
          </div>
        </n-form-item>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showMenuAuth = false">取消</n-button>
          <n-button type="primary" @click="submitMenuAuth">保存授权</n-button>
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

.tree-box {
  width: 100%;
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius, 8px);
  padding: 8px;
}

.tree-tools {
  margin-bottom: 4px;
}
</style>
