<script setup lang="ts">
import type { VNode } from 'vue'
import { SearchOutline, AddOutline, TrashOutline, RefreshOutline } from '@vicons/ionicons5'
import { NSpace, NTag } from 'naive-ui'
import type { DataTableColumns, FormInst, FormRules } from 'naive-ui'
import {
  listDictType,
  getDictType,
  addDictType,
  updateDictType,
  delDictType,
  refreshDictCache,
  listDictData,
  addDictData,
  updateDictData,
  delDictData,
} from '@/api/system'
import type { DictData, SysDictType } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useDict } from '@/stores/dict'
import { STATUS } from '@/constants/common'

defineOptions({ name: 'Dict' })

const userStore = useUserStore()
const { sys_normal_disable } = useDict('sys_normal_disable')

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

function statusTag(status?: string) {
  return h(
    NTag,
    { size: 'small', type: status === STATUS.NORMAL ? 'success' : 'error', bordered: false },
    { default: () => (status === STATUS.NORMAL ? '正常' : '停用') },
  )
}

// ============ 左侧：字典类型 ============
const typeLoading = ref(false)
const typeList = ref<SysDictType[]>([])
const typePagination = reactive({
  page: 1,
  pageSize: 10,
  itemCount: 0,
  onChange: (page: number) => {
    typePagination.page = page
    loadTypes()
  },
})
const typeQuery = reactive({ dictName: '', dictType: '' })
const selectedType = ref<SysDictType | null>(null)

async function loadTypes() {
  typeLoading.value = true
  try {
    const res = await listDictType({
      pageNum: typePagination.page,
      pageSize: typePagination.pageSize,
      dictName: typeQuery.dictName || undefined,
      dictType: typeQuery.dictType || undefined,
    })
    typeList.value = res.rows ?? []
    typePagination.itemCount = res.total ?? 0
  } finally {
    typeLoading.value = false
  }
}

function handleTypeReset() {
  typeQuery.dictName = ''
  typeQuery.dictType = ''
  typePagination.page = 1
  loadTypes()
}

function selectType(row: SysDictType) {
  selectedType.value = row
  dataPagination.page = 1
  loadData()
}

const typeColumns = computed<DataTableColumns<SysDictType>>(() => [
  { title: '字典名称', key: 'dictName', width: 110 },
  { title: '字典类型', key: 'dictType', minWidth: 150, render: (r) => h('span', { class: 'mono' }, r.dictType ?? '-') },
  {
    title: '操作',
    key: 'action',
    width: 110,
    render(row) {
      const btns: VNode[] = []
      if (hasPerm('system:dict:edit')) {
        btns.push(
          h(
            NButton,
            {
              size: 'small',
              quaternary: true,
              type: 'primary',
              onClick: (e: MouseEvent) => {
                e.stopPropagation()
                openTypeForm(row)
              },
            },
            { default: () => '编辑' },
          ),
        )
      }
      if (hasPerm('system:dict:remove')) {
        btns.push(
          h(
            NButton,
            {
              size: 'small',
              quaternary: true,
              type: 'error',
              onClick: (e: MouseEvent) => {
                e.stopPropagation()
                handleTypeDelete([row.dictId!])
              },
            },
            { default: () => '删除' },
          ),
        )
      }
      return h(NSpace, { size: 2, wrap: false }, { default: () => btns })
    },
  },
])

function handleTypeDelete(ids: Array<number | string>) {
  window.$dialog?.warning({
    title: '删除确认',
    content: ids.length > 1 ? `是否删除选中的 ${ids.length} 个字典类型？` : '是否删除该字典类型？',
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delDictType(ids)
      window.$message?.success('删除成功')
      if (selectedType.value && ids.includes(selectedType.value.dictId!)) {
        selectedType.value = null
        dataList.value = []
      }
      loadTypes()
    },
  })
}

function handleRefreshCache() {
  refreshDictCache().then(() => {
    window.$message?.success('刷新缓存成功')
  })
}

// 类型新增/编辑弹窗
const showTypeForm = ref(false)
const isTypeEdit = ref(false)
const typeFormRef = ref<FormInst | null>(null)
const typeForm = reactive<SysDictType>({ dictId: undefined, dictName: '', dictType: '', status: '0', remark: '' })
const typeRules: FormRules = {
  dictName: { required: true, message: '请输入字典名称', trigger: 'blur' },
  dictType: { required: true, message: '请输入字典类型', trigger: 'blur' },
}

function openTypeForm(row?: SysDictType) {
  isTypeEdit.value = !!row
  Object.assign(typeForm, { dictId: undefined, dictName: '', dictType: '', status: '0', remark: '' })
  if (row) {
    getDictType(row.dictId!).then((res) => {
      Object.assign(typeForm, res.data ?? {})
    })
  }
  showTypeForm.value = true
}

function submitTypeForm() {
  typeFormRef.value?.validate(async (errors) => {
    if (errors) return
    if (isTypeEdit.value) {
      await updateDictType(typeForm)
      window.$message?.success('修改成功')
    } else {
      await addDictType(typeForm)
      window.$message?.success('新增成功')
    }
    showTypeForm.value = false
    loadTypes()
  })
}

// ============ 右侧：字典数据 ============
const dataLoading = ref(false)
const dataList = ref<DictData[]>([])
const checkedDataKeys = ref<Array<number | string>>([])
const dataPagination = reactive({
  page: 1,
  pageSize: 10,
  showSizePicker: true,
  pageSizes: [10, 20, 50],
  itemCount: 0,
  prefix: (info: { itemCount: number | undefined }) => `共 ${info.itemCount ?? 0} 条`,
  onChange: (page: number) => {
    dataPagination.page = page
    loadData()
  },
  onUpdatePageSize: (size: number) => {
    dataPagination.pageSize = size
    dataPagination.page = 1
    loadData()
  },
})
const dataQuery = reactive({ dictLabel: '', status: null as string | null })

async function loadData() {
  if (!selectedType.value) return
  dataLoading.value = true
  try {
    const res = await listDictData({
      pageNum: dataPagination.page,
      pageSize: dataPagination.pageSize,
      dictType: selectedType.value.dictType,
      dictLabel: dataQuery.dictLabel || undefined,
      status: dataQuery.status ?? undefined,
    })
    dataList.value = res.rows ?? []
    dataPagination.itemCount = res.total ?? 0
    checkedDataKeys.value = []
  } finally {
    dataLoading.value = false
  }
}

function handleDataReset() {
  dataQuery.dictLabel = ''
  dataQuery.status = null
  dataPagination.page = 1
  loadData()
}

const dataColumns = computed<DataTableColumns<DictData>>(() => [
  { type: 'selection' },
  { title: '字典编码', key: 'dictCode', width: 90 },
  { title: '字典标签', key: 'dictLabel', width: 120 },
  { title: '字典键值', key: 'dictValue', width: 100, render: (r) => h('span', { class: 'mono' }, r.dictValue ?? '-') },
  { title: '排序', key: 'dictSort', width: 70 },
  {
    title: '状态',
    key: 'status',
    width: 80,
    render: (row) => statusTag(row.status),
  },
  {
    title: '操作',
    key: 'action',
    width: 130,
    render(row) {
      const btns: VNode[] = []
      if (hasPerm('system:dict:edit')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => openDataForm(row) },
            { default: () => '编辑' },
          ),
        )
      }
      if (hasPerm('system:dict:remove')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'error', onClick: () => handleDataDelete([row.dictCode!]) },
            { default: () => '删除' },
          ),
        )
      }
      return h(NSpace, { size: 2, wrap: false }, { default: () => btns })
    },
  },
])

function handleDataDelete(ids: Array<number | string>) {
  window.$dialog?.warning({
    title: '删除确认',
    content: ids.length > 1 ? `是否删除选中的 ${ids.length} 条字典数据？` : '是否删除该字典数据？',
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delDictData(ids)
      window.$message?.success('删除成功')
      loadData()
    },
  })
}

// 数据新增/编辑弹窗
const showDataForm = ref(false)
const isDataEdit = ref(false)
const dataFormRef = ref<FormInst | null>(null)
const dataForm = reactive<DictData>({
  dictCode: undefined,
  dictType: '',
  dictLabel: '',
  dictValue: '',
  dictSort: 0,
  listClass: 'default',
  isDefault: 'N',
  status: '0',
  remark: '',
})
const dataRules: FormRules = {
  dictLabel: { required: true, message: '请输入字典标签', trigger: 'blur' },
  dictValue: { required: true, message: '请输入字典键值', trigger: 'blur' },
}

function openDataForm(row?: DictData) {
  if (!selectedType.value) {
    window.$message?.warning('请先在左侧选择字典类型')
    return
  }
  isDataEdit.value = !!row
  Object.assign(dataForm, {
    dictCode: undefined,
    dictType: selectedType.value.dictType,
    dictLabel: '',
    dictValue: '',
    dictSort: 0,
    listClass: 'default',
    isDefault: 'N',
    status: '0',
    remark: '',
  })
  if (row) Object.assign(dataForm, row)
  showDataForm.value = true
}

function submitDataForm() {
  dataFormRef.value?.validate(async (errors) => {
    if (errors) return
    if (isDataEdit.value) {
      await updateDictData(dataForm)
      window.$message?.success('修改成功')
    } else {
      await addDictData(dataForm)
      window.$message?.success('新增成功')
    }
    showDataForm.value = false
    loadData()
  })
}

onMounted(loadTypes)
</script>

<template>
  <div class="page dict-page">
    <!-- 左：字典类型 -->
    <n-card class="ql-card type-card" title="字典类型">
      <template #header-extra>
        <n-space size="small">
          <n-button v-hasPermi="['system:dict:add']" size="small" type="primary" @click="openTypeForm()">
            <template #icon><n-icon :component="AddOutline" :size="16" /></template>
            新增
          </n-button>
          <n-button size="small" @click="handleRefreshCache">
            <template #icon><n-icon :component="RefreshOutline" :size="16" /></template>
            刷新缓存
          </n-button>
        </n-space>
      </template>
      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="名称">
          <n-input v-model:value="typeQuery.dictName" placeholder="字典名称" clearable @keyup.enter="loadTypes" />
        </n-form-item>
        <n-form-item label="类型">
          <n-input v-model:value="typeQuery.dictType" placeholder="字典类型" clearable @keyup.enter="loadTypes" />
        </n-form-item>
        <n-form-item>
          <n-space>
            <n-button type="primary" @click="loadTypes">
              <template #icon><n-icon :component="SearchOutline" :size="16" /></template>
              搜索
            </n-button>
            <n-button @click="handleTypeReset">重置</n-button>
          </n-space>
        </n-form-item>
      </n-form>
      <n-data-table
        :columns="typeColumns"
        :data="typeList"
        :loading="typeLoading"
        :pagination="typePagination"
        :row-key="(row: SysDictType) => row.dictId!"
        :row-class-name="(row: SysDictType) => (selectedType?.dictId === row.dictId ? 'row-selected' : '')"
        :row-props="(row: SysDictType) => ({ style: 'cursor: pointer', onClick: () => selectType(row) })"
        size="small"
      />
    </n-card>

    <!-- 右：字典数据 -->
    <n-card class="ql-card data-card">
      <template #header>
        数据
        <n-tag v-if="selectedType" size="small" type="info" class="mono" style="margin-left: 8px">
          {{ selectedType.dictType }}
        </n-tag>
      </template>
      <template #header-extra>
        <n-button v-hasPermi="['system:dict:add']" size="small" type="primary" :disabled="!selectedType" @click="openDataForm()">
          <template #icon><n-icon :component="AddOutline" :size="16" /></template>
          新增
        </n-button>
      </template>

      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="标签">
          <n-input v-model:value="dataQuery.dictLabel" placeholder="字典标签" clearable @keyup.enter="loadData" />
        </n-form-item>
        <n-form-item label="状态">
          <n-select
            v-model:value="dataQuery.status"
            :options="sys_normal_disable"
            placeholder="状态"
            clearable
            style="width: 130px"
            label-field="dictLabel"
            value-field="dictValue"
          />
        </n-form-item>
        <n-form-item>
          <n-space>
            <n-button type="primary" @click="loadData">
              <template #icon><n-icon :component="SearchOutline" :size="16" /></template>
              搜索
            </n-button>
            <n-button @click="handleDataReset">重置</n-button>
          </n-space>
        </n-form-item>
      </n-form>

      <n-space v-if="checkedDataKeys.length" class="toolbar" size="small">
        <n-button
          v-hasPermi="['system:dict:remove']"
          size="small"
          type="error"
          ghost
          @click="handleDataDelete(checkedDataKeys)"
        >
          <template #icon><n-icon :component="TrashOutline" :size="16" /></template>
          批量删除
        </n-button>
      </n-space>

      <n-data-table
        v-model:checked-row-keys="checkedDataKeys"
        remote
        :columns="dataColumns"
        :data="dataList"
        :loading="dataLoading"
        :pagination="dataPagination"
        :row-key="(row: DictData) => row.dictCode!"
        size="small"
      />
    </n-card>

    <!-- 字典类型新增/编辑 -->
    <n-modal v-model:show="showTypeForm" preset="card" :title="isTypeEdit ? '编辑字典类型' : '新增字典类型'" style="width: 480px">
      <n-form ref="typeFormRef" :model="typeForm" :rules="typeRules" label-placement="left" :label-width="90">
        <n-form-item label="字典名称" path="dictName">
          <n-input v-model:value="typeForm.dictName" placeholder="请输入字典名称" />
        </n-form-item>
        <n-form-item label="字典类型" path="dictType">
          <n-input v-model:value="typeForm.dictType" placeholder="如 sys_user_sex" />
        </n-form-item>
        <n-form-item label="状态" path="status">
          <n-radio-group v-model:value="typeForm.status">
            <n-radio v-for="d in sys_normal_disable" :key="d.dictValue" :value="d.dictValue">
              {{ d.dictLabel }}
            </n-radio>
          </n-radio-group>
        </n-form-item>
        <n-form-item label="备注" path="remark">
          <n-input v-model:value="typeForm.remark" type="textarea" placeholder="请输入备注" />
        </n-form-item>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showTypeForm = false">取消</n-button>
          <n-button type="primary" @click="submitTypeForm">确定</n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- 字典数据新增/编辑 -->
    <n-modal v-model:show="showDataForm" preset="card" :title="isDataEdit ? '编辑字典数据' : '新增字典数据'" style="width: 520px">
      <n-form ref="dataFormRef" :model="dataForm" :rules="dataRules" label-placement="left" :label-width="90">
        <n-form-item label="字典类型">
          <n-input :value="dataForm.dictType" disabled />
        </n-form-item>
        <n-form-item label="字典标签" path="dictLabel">
          <n-input v-model:value="dataForm.dictLabel" placeholder="请输入字典标签" />
        </n-form-item>
        <n-form-item label="字典键值" path="dictValue">
          <n-input v-model:value="dataForm.dictValue" placeholder="请输入字典键值" />
        </n-form-item>
        <n-grid :cols="2" :x-gap="12">
          <n-gi>
            <n-form-item label="显示排序" path="dictSort">
              <n-input-number v-model:value="dataForm.dictSort" :min="0" style="width: 100%" />
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="回显样式" path="listClass">
              <n-select
                v-model:value="dataForm.listClass"
                :options="[
                  { label: '默认', value: 'default' },
                  { label: '主要', value: 'primary' },
                  { label: '成功', value: 'success' },
                  { label: '信息', value: 'info' },
                  { label: '警告', value: 'warning' },
                  { label: '危险', value: 'danger' },
                ]"
                placeholder="回显样式"
              />
            </n-form-item>
          </n-gi>
        </n-grid>
        <n-form-item label="状态" path="status">
          <n-radio-group v-model:value="dataForm.status">
            <n-radio v-for="d in sys_normal_disable" :key="d.dictValue" :value="d.dictValue">
              {{ d.dictLabel }}
            </n-radio>
          </n-radio-group>
        </n-form-item>
        <n-form-item label="备注" path="remark">
          <n-input v-model:value="dataForm.remark" type="textarea" placeholder="请输入备注" />
        </n-form-item>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showDataForm = false">取消</n-button>
          <n-button type="primary" @click="submitDataForm">确定</n-button>
        </n-space>
      </template>
    </n-modal>
  </div>
</template>

<style lang="scss" scoped>
.dict-page {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}

.ql-card {
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius);
}

.type-card {
  width: 46%;
  flex-shrink: 0;
}

.data-card {
  flex: 1;
  min-width: 0;
}

.row-selected {
  /* 保留 rgba：--ql-primary-hover 为实色，不适用 8% 透明选中底；待 global.scss 增加主色透明变量后再替换 */
  background-color: rgba(66, 133, 244, 0.08);
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}
</style>
