<script setup lang="ts">
// 通知公告管理页（CRUD + Markdown 内容预览）
// 后端契约：/system/notice 五端点，权限 system:notice:list/query/add/edit/remove
// 类型/状态走字典 sys_notice_type / sys_notice_status（qiluo.sql 种子）
import type { VNode } from 'vue'
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import { SearchOutline, AddOutline, TrashOutline, EyeOutline } from '@vicons/ionicons5'
import { NSpace, NTag, NButton, NIcon } from 'naive-ui'
import type { DataTableColumns, DataTableRowKey, FormInst, FormRules } from 'naive-ui'
import { listNotice, getNotice, addNotice, updateNotice, delNotice } from '@/api/system'
import type { SysNotice } from '@/types/api'
import { useUserStore } from '@/stores/user'
import { useDict } from '@/stores/dict'
import { STATUS } from '@/constants/common'
import { formatTime } from '@/utils/format'

marked.use({ gfm: true, breaks: true })

defineOptions({ name: 'Notice' })

const userStore = useUserStore()
const { sys_notice_type, sys_notice_status } = useDict('sys_notice_type', 'sys_notice_status')

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

// 字典值 → 标签（tag 颜色直接消费字典 listClass：warning/success/primary/danger）
function dictLabel(options: { dictLabel?: string; dictValue?: string; listClass?: string }[], value?: string) {
  return options.find((d) => d.dictValue === value)
}
type NaiveTagType = 'default' | 'primary' | 'info' | 'success' | 'warning' | 'error'
function toTagType(listClass?: string): NaiveTagType {
  if (listClass === 'primary') return 'primary'
  if (listClass === 'success') return 'success'
  if (listClass === 'warning') return 'warning'
  if (listClass === 'danger') return 'error'
  if (listClass === 'info') return 'info'
  return 'default'
}

// ============ 列表 ============
const loading = ref(false)
const data = ref<SysNotice[]>([])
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
const queryParams = reactive({ noticeTitle: '', createBy: '', noticeType: null as string | null })

async function getList() {
  loading.value = true
  try {
    const res = await listNotice({
      pageNum: pagination.page,
      pageSize: pagination.pageSize,
      noticeTitle: queryParams.noticeTitle || undefined,
      createBy: queryParams.createBy || undefined,
      noticeType: queryParams.noticeType ?? undefined,
    })
    data.value = res.rows ?? []
    pagination.itemCount = res.total ?? 0
    checkedRowKeys.value = []
  } finally {
    loading.value = false
  }
}

function handleReset() {
  queryParams.noticeTitle = ''
  queryParams.createBy = ''
  queryParams.noticeType = null
  pagination.page = 1
  getList()
}

const columns = computed<DataTableColumns<SysNotice>>(() => [
  { type: 'selection' },
  { title: '编号', key: 'noticeId', width: 80 },
  {
    title: '公告标题',
    key: 'noticeTitle',
    minWidth: 200,
    render: (row) => h('span', { class: 'notice-title-cell' }, row.noticeTitle ?? '-'),
  },
  {
    title: '类型',
    key: 'noticeType',
    width: 90,
    render: (row) => {
      const d = dictLabel(sys_notice_type.value, row.noticeType)
      return d
        ? h(NTag, { size: 'small', bordered: false, type: toTagType(d.listClass) }, { default: () => d.dictLabel })
        : (row.noticeType ?? '-')
    },
  },
  {
    title: '状态',
    key: 'status',
    width: 90,
    render: (row) => {
      const d = dictLabel(sys_notice_status.value, row.status)
      return d
        ? h(NTag, { size: 'small', bordered: false, type: toTagType(d.listClass) }, { default: () => d.dictLabel })
        : (row.status ?? '-')
    },
  },
  { title: '创建者', key: 'createBy', width: 110 },
  {
    title: '创建时间',
    key: 'createTime',
    width: 170,
    render: (row) => h('span', { class: 'mono' }, formatTime(row.createTime)),
  },
  {
    title: '操作',
    key: 'action',
    width: 200,
    render(row) {
      const btns: VNode[] = [
        h(
          NButton,
          { size: 'small', quaternary: true, onClick: () => openPreview(row) },
          {
            icon: () => h(NIcon, { component: EyeOutline, size: 14 }),
            default: () => '预览',
          },
        ),
      ]
      if (hasPerm('system:notice:edit')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'primary', onClick: () => openForm(undefined, row) },
            { default: () => '修改' },
          ),
        )
      }
      if (hasPerm('system:notice:remove')) {
        btns.push(
          h(
            NButton,
            { size: 'small', quaternary: true, type: 'error', onClick: () => handleDelete([row.noticeId!]) },
            { default: () => '删除' },
          ),
        )
      }
      return h(NSpace, { size: 2, wrap: false }, { default: () => btns })
    },
  },
])

function handleDelete(noticeIds: number[]) {
  window.$dialog?.warning({
    title: '删除确认',
    content: '是否删除选中的公告？已读记录将同步清理。',
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      await delNotice(noticeIds)
      window.$message?.success('删除成功')
      getList()
    },
  })
}

// ============ 新增 / 编辑弹窗 ============
const showForm = ref(false)
const isEdit = ref(false)
const formRef = ref<FormInst | null>(null)
const form = reactive<SysNotice>({
  noticeId: undefined,
  noticeTitle: '',
  noticeType: '1',
  noticeContent: '',
  status: '0',
  remark: '',
})
const rules: FormRules = {
  noticeTitle: { required: true, message: '请输入公告标题', trigger: 'blur' },
  noticeType: { required: true, message: '请选择公告类型', trigger: 'change' },
}

function openForm(childInit?: Partial<SysNotice>, row?: SysNotice) {
  isEdit.value = !!row
  Object.assign(form, {
    noticeId: undefined,
    noticeTitle: '',
    noticeType: '1',
    noticeContent: '',
    status: '0',
    remark: '',
  })
  if (childInit) Object.assign(form, childInit)
  if (row) {
    getNotice(row.noticeId!).then((res) => {
      Object.assign(form, res.data ?? {})
    })
  }
  showForm.value = true
}

function submitForm() {
  formRef.value?.validate(async (errors) => {
    if (errors) return
    if (isEdit.value) {
      await updateNotice(form)
      window.$message?.success('修改成功')
    } else {
      await addNotice(form)
      window.$message?.success('新增成功')
    }
    showForm.value = false
    getList()
  })
}

// ============ 内容预览（Markdown 渲染，marked + DOMPurify 消毒） ============
const showPreview = ref(false)
const previewNotice = ref<SysNotice | null>(null)
const previewHtml = computed(() => {
  const content = previewNotice.value?.noticeContent
  if (!content) return ''
  return DOMPurify.sanitize(marked.parse(content) as string)
})

function openPreview(row: SysNotice) {
  previewNotice.value = row
  showPreview.value = true
}

onMounted(getList)
</script>

<template>
  <div class="page">
    <n-card class="ql-card">
      <n-form label-placement="left" :label-width="70" inline>
        <n-form-item label="公告标题">
          <n-input
            v-model:value="queryParams.noticeTitle"
            placeholder="请输入公告标题"
            clearable
            @keyup.enter="getList"
          />
        </n-form-item>
        <n-form-item label="操作人员">
          <n-input v-model:value="queryParams.createBy" placeholder="请输入创建者" clearable @keyup.enter="getList" />
        </n-form-item>
        <n-form-item label="类型">
          <n-select
            v-model:value="queryParams.noticeType"
            :options="sys_notice_type"
            placeholder="类型"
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
        <n-button v-hasPermi="['system:notice:add']" type="primary" @click="openForm()">
          <template #icon><n-icon :component="AddOutline" :size="16" /></template>
          新增
        </n-button>
        <n-button
          v-hasPermi="['system:notice:remove']"
          type="error"
          :disabled="checkedRowKeys.length === 0"
          @click="handleDelete(checkedRowKeys as number[])"
        >
          <template #icon><n-icon :component="TrashOutline" :size="16" /></template>
          删除
        </n-button>
      </n-space>

      <n-data-table
        :columns="columns"
        :data="data"
        :loading="loading"
        remote
        :pagination="pagination"
        :row-key="(row: SysNotice) => row.noticeId!"
        v-model:checked-row-keys="checkedRowKeys"
        :scroll-x="1100"
      />
    </n-card>

    <!-- 新增/编辑公告 -->
    <n-modal v-model:show="showForm" preset="card" :title="isEdit ? '编辑公告' : '新增公告'" style="width: 700px">
      <n-form ref="formRef" :model="form" :rules="rules" label-placement="left" :label-width="90">
        <n-form-item label="公告标题" path="noticeTitle">
          <n-input v-model:value="form.noticeTitle" placeholder="请输入公告标题（50 字以内）" :maxlength="50" show-count />
        </n-form-item>
        <n-grid :cols="2" :x-gap="12">
          <n-gi>
            <n-form-item label="公告类型" path="noticeType">
              <n-radio-group v-model:value="form.noticeType">
                <n-radio v-for="d in sys_notice_type" :key="d.dictValue" :value="d.dictValue">
                  {{ d.dictLabel }}
                </n-radio>
              </n-radio-group>
            </n-form-item>
          </n-gi>
          <n-gi>
            <n-form-item label="状态" path="status">
              <n-radio-group v-model:value="form.status">
                <n-radio v-for="d in sys_notice_status" :key="d.dictValue" :value="d.dictValue">
                  {{ d.dictLabel }}
                </n-radio>
              </n-radio-group>
            </n-form-item>
          </n-gi>
        </n-grid>
        <n-form-item label="公告内容" path="noticeContent">
          <n-input
            v-model:value="form.noticeContent"
            type="textarea"
            placeholder="支持 Markdown 语法"
            :autosize="{ minRows: 8, maxRows: 16 }"
          />
        </n-form-item>
        <n-form-item label="备注" path="remark">
          <n-input v-model:value="form.remark" placeholder="可留空" />
        </n-form-item>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showForm = false">取消</n-button>
          <n-button type="primary" @click="submitForm">确定</n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- 公告内容预览 -->
    <n-modal v-model:show="showPreview" preset="card" style="width: 640px" :title="previewNotice?.noticeTitle ?? '公告预览'">
      <div class="notice-content ql-markdown" v-html="previewHtml" />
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

.notice-title-cell {
  color: var(--ql-text);
}

// 预览内容排版（v-html 内容不带 scope 属性，需 :deep 穿透）
.notice-content {
  max-height: 60vh;
  overflow-y: auto;
  font-size: 14px;
  line-height: 1.7;
  color: var(--ql-text);

  :deep(p) {
    margin: 0 0 10px;
  }

  :deep(ul),
  :deep(ol) {
    margin: 0 0 10px;
    padding-left: 20px;
  }

  :deep(h1),
  :deep(h2),
  :deep(h3),
  :deep(h4) {
    margin: 14px 0 8px;
    font-size: 15px;
  }

  :deep(a) {
    color: var(--ql-primary);
  }

  :deep(code) {
    padding: 1px 5px;
    border-radius: 4px;
    background: var(--ql-bg-muted);
    font-size: 13px;
    font-family: 'JetBrains Mono', monospace;
  }

  :deep(pre) {
    padding: 12px;
    border-radius: 6px;
    background: var(--ql-bg-muted);
    overflow-x: auto;
  }

  :deep(blockquote) {
    margin: 0 0 10px;
    padding: 4px 12px;
    border-left: 3px solid var(--ql-primary);
    background: var(--ql-bg-muted);
    color: var(--ql-text-secondary);
  }

  :deep(img) {
    max-width: 100%;
  }
}
</style>
