<script setup lang="ts">
import type { VNode } from 'vue'
import { SearchOutline, AddOutline, TrashOutline, RefreshOutline } from '@vicons/ionicons5'
import { NSpace, NTag } from 'naive-ui'
import type { DataTableColumns, DataTableRowKey, FormInst, FormRules } from 'naive-ui'
import {
  listConfig,
  getConfig,
  addConfig,
  updateConfig,
  delConfig,
  refreshConfigCache,
} from '@/api/system'
import type { SysConfig } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useDict } from '@/stores/dict'
import { YES_NO } from '@/constants/common'
import { formatTime } from '@/utils/format'

defineOptions({ name: 'Config' })

const userStore = useUserStore()
const { sys_yes_no } = useDict('sys_yes_no')

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// ============ 列表 ============
const loading = ref(false)
const data = ref<SysConfig[]>([])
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
const queryParams = reactive({ configName: '', configKey: '', configType: null as string | null })

async function getList() {
  loading.value = true
  try {
    const res = await listConfig({
      pageNum: pagination.page,
      pageSize: pagination.pageSize,
      configName: queryParams.configName || undefined,
      configKey: queryParams.configKey || undefined,
      configType: queryParams.configType ?? undefined,
    })
    data.value = res.rows ?? []
    pagination.itemCount = res.total ?? 0
    checkedRowKeys.value = []
  } finally {
    loading.value = false
  }
}

function handleReset() {
  queryParams.configName = ''
  queryParams.configKey = ''
  queryParams.configType = null
  pagination.page = 1
  getList()
}

const columns = computed<DataTableColumns<SysConfig>>(() => [
  { type: 'selection' },
  { title: '参数主键', key: 'configId', width: 90 },
  { title: '参数名称', key: 'configName', width: 160 },
  { title: '参数键名', key: 'configKey', minWidth: 180, render: (r) => h('span', { class: 'mono' }, r.configKey ?? '-') },
  { title: '参数键值', key: 'configValue', minWidth: 140, render: (r) => h('span', { class: 'mono' }, r.configValue ?? '-') },
  {
    title: '系统内置',
    key: 'configType',
    width: 90,
    render(row) {
      return h(
        NTag,
        { size: 'small', type: row.configType === YES_NO.YES ? 'warning' : 'default', bordered: false },
        { default: () => (row.configType === YES_NO.YES ? '是' : '否') },
      )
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
    width: 130,
    render(row) {
      const btns: VNode[] = []
      if (hasPerm('system:config:edit')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => openForm(row) },
            { default: () => '编辑' },
          ),
        )
      }
      if (hasPerm('system:config:remove')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'error', onClick: () => handleDelete([row.configId!]) },
            { default: () => '删除' },
          ),
        )
      }
      return h(NSpace, { size: 2, wrap: false }, { default: () => btns })
    },
  },
])

function handleDelete(ids: Array<number | string>) {
  window.$dialog?.warning({
    title: '删除确认',
    content: ids.length > 1 ? `是否删除选中的 ${ids.length} 个参数？` : '是否删除该参数？系统内置参数不可删除。',
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delConfig(ids)
      window.$message?.success('删除成功')
      getList()
    },
  })
}

function handleRefreshCache() {
  refreshConfigCache().then(() => {
    window.$message?.success('刷新缓存成功')
  })
}

// ============ 新增 / 编辑弹窗 ============
const showForm = ref(false)
const isEdit = ref(false)
const formRef = ref<FormInst | null>(null)
const form = reactive<SysConfig>({
  configId: undefined,
  configName: '',
  configKey: '',
  configValue: '',
  configType: 'N',
  remark: '',
})
const rules: FormRules = {
  configName: { required: true, message: '请输入参数名称', trigger: 'blur' },
  configKey: { required: true, message: '请输入参数键名', trigger: 'blur' },
  configValue: { required: true, message: '请输入参数键值', trigger: 'blur' },
}

function openForm(row?: SysConfig) {
  isEdit.value = !!row
  Object.assign(form, {
    configId: undefined,
    configName: '',
    configKey: '',
    configValue: '',
    configType: 'N',
    remark: '',
  })
  if (row) {
    getConfig(row.configId!).then((res) => {
      Object.assign(form, res.data ?? {})
    })
  }
  showForm.value = true
}

function submitForm() {
  formRef.value?.validate(async (errors) => {
    if (errors) return
    if (isEdit.value) {
      await updateConfig(form)
      window.$message?.success('修改成功')
    } else {
      await addConfig(form)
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
        <n-form-item label="参数名称">
          <n-input v-model:value="queryParams.configName" placeholder="请输入参数名称" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="参数键名">
          <n-input v-model:value="queryParams.configKey" placeholder="请输入参数键名" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="系统内置">
          <n-select
            v-model:value="queryParams.configType"
            :options="sys_yes_no"
            placeholder="系统内置"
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
        <n-button v-hasPermi="['system:config:add']" type="primary" @click="openForm()">
          <template #icon><n-icon :component="AddOutline" :size="16" /></template>
          新增
        </n-button>
        <n-button
          v-hasPermi="['system:config:remove']"
          type="error"
          ghost
          :disabled="!checkedRowKeys.length"
          @click="handleDelete(checkedRowKeys as number[])"
        >
          <template #icon><n-icon :component="TrashOutline" :size="16" /></template>
          批量删除
        </n-button>
        <n-button @click="handleRefreshCache">
          <template #icon><n-icon :component="RefreshOutline" :size="16" /></template>
          刷新缓存
        </n-button>
      </n-space>

      <n-data-table
        v-model:checked-row-keys="checkedRowKeys"
        remote
        :columns="columns"
        :data="data"
        :loading="loading"
        :pagination="pagination"
        :row-key="(row: SysConfig) => row.configId!"
        :scroll-x="1000"
      />
    </n-card>

    <!-- 新增/编辑参数 -->
    <n-modal v-model:show="showForm" preset="card" :title="isEdit ? '编辑参数' : '新增参数'" style="width: 520px">
      <n-form ref="formRef" :model="form" :rules="rules" label-placement="left" :label-width="90">
        <n-form-item label="参数名称" path="configName">
          <n-input v-model:value="form.configName" placeholder="请输入参数名称" />
        </n-form-item>
        <n-form-item label="参数键名" path="configKey">
          <n-input v-model:value="form.configKey" placeholder="如 sys.account.captchaEnabled" />
        </n-form-item>
        <n-form-item label="参数键值" path="configValue">
          <n-input v-model:value="form.configValue" placeholder="请输入参数键值" />
        </n-form-item>
        <n-form-item label="系统内置" path="configType">
          <n-radio-group v-model:value="form.configType">
            <n-radio v-for="d in sys_yes_no" :key="d.dictValue" :value="d.dictValue">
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

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
