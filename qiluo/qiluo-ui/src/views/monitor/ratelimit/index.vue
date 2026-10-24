<script setup lang="ts">
// 访问限流管控（配置中心）：限流配置（全局阈值 + IP 黑白名单 + 角色 RPM）/ 活跃封禁 / 限流日志
// 配置落 sys_config（sys.ratelimit.*），保存即时生效；封禁为 Redis TTL 键到期自动恢复；
// 限流日志落 sys_rate_limit_log（事件级去重），每日由数据清理任务按保留天数清理
import { NInputNumber, NSpace, NTag } from 'naive-ui'
import type { DataTableColumns } from 'naive-ui'
import type { VNode } from 'vue'
import { SearchOutline, TrashOutline } from '@vicons/ionicons5'
import {
  getRateLimitConfig,
  updateRateLimitConfig,
  listRateLimitBans,
  unbanRateLimit,
  listRateLimitLogs,
  cleanRateLimitLogs,
} from '@/api/monitor'
import type { RateLimitConfig, RateLimitBan, RateLimitLog, RoleRateLimit } from '@/api/monitor'
import { RATE_LIMIT_LOG_TYPE } from '@/constants/common'
import { formatTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'

defineOptions({ name: 'RateLimit' })

const userStore = useUserStore()

function hasPerm(...perms: string[]) {
  const permissions = userStore.permissions
  return permissions.includes('*:*:*') || perms.some((p) => permissions.includes(p))
}

const activeTab = ref('config')

// ============ 限流配置（全局阈值 + IP 黑白名单 + 角色 RPM） ============
const configLoading = ref(false)
const saving = ref(false)
const enabled = ref(true)
const roles = ref<RoleRateLimit[]>([])
// 角色 RPM 行内编辑副本（roleKey → 待保存值；null 表示跟随默认）
const rpmDrafts = reactive<Record<string, number | null>>({})

const form = reactive({
  defaultRpm: 120,
  ipRpm: 300,
  captchaRatio: 80,
  banRatio: 120,
  banMinutes: 10,
  captchaPassMinutes: 10,
})
const ipWhitelist = ref('')
const ipBlacklist = ref('')

async function getConfig() {
  configLoading.value = true
  try {
    const res = await getRateLimitConfig()
    const cfg: RateLimitConfig = res.data ?? {}
    enabled.value = cfg.enabled ?? true
    form.defaultRpm = cfg.defaultRpm ?? 120
    form.ipRpm = cfg.ipRpm ?? 300
    form.captchaRatio = cfg.captchaRatio ?? 80
    form.banRatio = cfg.banRatio ?? 120
    form.banMinutes = cfg.banMinutes ?? 10
    form.captchaPassMinutes = cfg.captchaPassMinutes ?? 10
    ipWhitelist.value = cfg.ipWhitelist ?? ''
    ipBlacklist.value = cfg.ipBlacklist ?? ''
    roles.value = cfg.roles ?? []
    for (const r of roles.value) {
      if (r.roleKey) rpmDrafts[r.roleKey] = r.rpm ?? null
    }
  } finally {
    configLoading.value = false
  }
}

async function saveConfig() {
  if (form.banRatio <= form.captchaRatio) {
    window.$message?.warning('封禁线百分比必须大于验证码线百分比')
    return
  }
  saving.value = true
  try {
    await updateRateLimitConfig({
      enabled: enabled.value,
      ...form,
      ipWhitelist: ipWhitelist.value.trim(),
      ipBlacklist: ipBlacklist.value.trim(),
      roles: roles.value.map((r) => ({ roleKey: r.roleKey, rpm: r.roleKey ? rpmDrafts[r.roleKey] ?? null : null })),
    })
    window.$message?.success('限流配置已保存并即时生效')
    getConfig()
  } finally {
    saving.value = false
  }
}

const roleColumns = computed<DataTableColumns<RoleRateLimit>>(() => [
  { title: '角色名称', key: 'roleName', minWidth: 140, render: (r) => r.roleName || '-' },
  { title: '角色标识', key: 'roleKey', minWidth: 120, render: (r) => h('span', { class: 'mono' }, r.roleKey ?? '-') },
  {
    title: '状态',
    key: 'status',
    width: 90,
    render: (r) =>
      h(
        NTag,
        { size: 'small', type: r.status === '0' ? 'success' : 'default', bordered: false },
        { default: () => (r.status === '0' ? '正常' : '停用') },
      ),
  },
  {
    title: '每分钟请求数',
    key: 'rpm',
    width: 160,
    render: (r) => {
      const key = r.roleKey ?? ''
      return h(NInputNumber, {
        value: rpmDrafts[key] ?? null,
        size: 'small',
        min: 0,
        max: 100000,
        placeholder: `默认 ${form.defaultRpm}`,
        style: 'width: 130px',
        'onUpdate:value': (v: number | null) => {
          rpmDrafts[key] = v
        },
      })
    },
  },
])

// ============ 活跃封禁 ============
const banLoading = ref(false)
const bans = ref<RateLimitBan[]>([])

const banColumns = computed<DataTableColumns<RateLimitBan>>(() => [
  {
    title: '类型',
    key: 'type',
    width: 90,
    render: (r) =>
      h(
        NTag,
        { size: 'small', type: r.type === 'ip' ? 'warning' : 'info', bordered: false },
        { default: () => (r.type === 'ip' ? 'IP' : '用户') },
      ),
  },
  { title: '对象', key: 'value', minWidth: 140, render: (r) => h('span', { class: 'mono' }, r.value ?? '-') },
  { title: '触发时间', key: 'banTime', width: 170, render: (r) => r.banTime || '-' },
  { title: '剩余时长', key: 'remainSeconds', width: 130, render: (r) => formatRemain(r.remainSeconds) },
  {
    title: '操作',
    key: 'action',
    width: 100,
    render: (r) => {
      const btns: VNode[] = []
      if (hasPerm('monitor:ratelimit:unban')) {
        btns.push(
          h('button', { class: 'ql-inline-btn', type: 'button', onClick: () => unban(r) }, '解禁'),
        )
      }
      return h(NSpace, { size: 6, wrap: false }, { default: () => btns })
    },
  },
])

async function getBans() {
  banLoading.value = true
  try {
    const res = await listRateLimitBans()
    bans.value = res.data ?? []
  } finally {
    banLoading.value = false
  }
}

function unban(row: RateLimitBan) {
  window.$dialog?.warning({
    title: '解禁确认',
    content: `确定解除「${row.type === 'ip' ? 'IP' : '用户'} ${row.value}」的临时封禁吗？`,
    positiveText: '解禁',
    negativeText: '取消',
    onPositiveClick: async () => {
      await unbanRateLimit(row.type ?? '', row.value ?? '')
      window.$message?.success('已解禁')
      getBans()
    },
  })
}

function formatRemain(seconds?: number) {
  const s = seconds ?? 0
  if (s >= 3600) return `${Math.floor(s / 3600)} 小时 ${Math.floor((s % 3600) / 60)} 分`
  if (s >= 60) return `${Math.floor(s / 60)} 分 ${s % 60} 秒`
  return `${s} 秒`
}

// ============ 限流日志 ============
const logLoading = ref(false)
const logs = ref<RateLimitLog[]>([])
const logQuery = reactive({
  type: null as string | null,
  userName: '',
  ipaddr: '',
})
const logPagination = reactive({
  page: 1,
  pageSize: 10,
  showSizePicker: true,
  pageSizes: [10, 20, 50],
  itemCount: 0,
  prefix: (info: { itemCount: number | undefined }) => `共 ${info.itemCount ?? 0} 条`,
  onChange: (page: number) => {
    logPagination.page = page
    getLogs()
  },
  onUpdatePageSize: (size: number) => {
    logPagination.pageSize = size
    logPagination.page = 1
    getLogs()
  },
})

const LOG_TYPE_META: Record<string, { label: string; tag: 'warning' | 'error' }> = {
  [RATE_LIMIT_LOG_TYPE.CAPTCHA]: { label: '验证码挑战', tag: 'warning' },
  [RATE_LIMIT_LOG_TYPE.BAN]: { label: '临时封禁', tag: 'error' },
  [RATE_LIMIT_LOG_TYPE.BLACKLIST]: { label: '黑名单拒绝', tag: 'error' },
}

const logColumns = computed<DataTableColumns<RateLimitLog>>(() => [
  { title: '编号', key: 'logId', width: 90 },
  {
    title: '事件类型',
    key: 'type',
    width: 110,
    render: (r) => {
      const meta = LOG_TYPE_META[r.type ?? '']
      return h(
        NTag,
        { size: 'small', type: meta?.tag ?? 'default', bordered: false },
        { default: () => meta?.label ?? (r.type ?? '-') },
      )
    },
  },
  { title: '触发用户', key: 'userName', width: 110, render: (r) => r.userName || '匿名' },
  { title: '触发 IP', key: 'ipaddr', width: 130, render: (r) => h('span', { class: 'mono' }, r.ipaddr ?? '-') },
  { title: '请求 URI', key: 'uri', minWidth: 180, render: (r) => h('span', { class: 'mono' }, r.uri ?? '-') },
  { title: '事件描述', key: 'msg', minWidth: 200, render: (r) => r.msg || '-' },
  { title: '事件时间', key: 'logTime', width: 170, render: (r) => formatTime(r.logTime) },
])

async function getLogs() {
  logLoading.value = true
  try {
    const res = await listRateLimitLogs({
      pageNum: logPagination.page,
      pageSize: logPagination.pageSize,
      type: logQuery.type ?? undefined,
      userName: logQuery.userName || undefined,
      ipaddr: logQuery.ipaddr || undefined,
    })
    logs.value = res.rows ?? []
    logPagination.itemCount = res.total ?? 0
  } finally {
    logLoading.value = false
  }
}

function resetLogQuery() {
  logQuery.type = null
  logQuery.userName = ''
  logQuery.ipaddr = ''
  logPagination.page = 1
  getLogs()
}

function handleCleanLogs() {
  window.$dialog?.warning({
    title: '清空确认',
    content: '是否清空所有限流日志？此操作不可恢复。',
    positiveText: '清空',
    negativeText: '取消',
    onPositiveClick: async () => {
      await cleanRateLimitLogs()
      window.$message?.success('清空成功')
      getLogs()
    },
  })
}

onMounted(() => {
  getConfig()
  getBans()
  getLogs()
})
</script>

<template>
  <div class="page">
    <n-tabs v-model:value="activeTab" type="line" animated>
      <!-- ======== 限流配置 ======== -->
      <n-tab-pane name="config" tab="限流配置" display-directive="show:lazy">
        <n-card class="ql-card" title="限流策略">
          <template #header-extra>
            <n-space>
              <n-button size="small" :loading="configLoading" @click="getConfig">
                <template #icon><n-icon :component="SearchOutline" :size="15" /></template>
                刷新
              </n-button>
              <n-button
                v-hasPermi="['monitor:ratelimit:edit']"
                type="primary"
                size="small"
                :loading="saving"
                @click="saveConfig"
              >
                保存配置
              </n-button>
            </n-space>
          </template>
          <n-form label-placement="left" label-width="auto" :show-feedback="false">
            <n-grid :cols="24" :x-gap="12" :y-gap="12">
              <n-form-item-gi :span="6" label="总开关">
                <n-switch v-model:value="enabled" :disabled="!hasPerm('monitor:ratelimit:edit')" />
              </n-form-item-gi>
              <n-form-item-gi :span="9" label="角色默认 RPM">
                <n-input-number v-model:value="form.defaultRpm" size="small" :min="0" :max="100000" style="width: 100%" />
              </n-form-item-gi>
              <n-form-item-gi :span="9" label="单 IP RPM">
                <n-input-number v-model:value="form.ipRpm" size="small" :min="0" :max="100000" style="width: 100%" />
              </n-form-item-gi>
              <n-form-item-gi :span="8" label="验证码线（%）">
                <n-input-number v-model:value="form.captchaRatio" size="small" :min="1" :max="999" style="width: 100%" />
              </n-form-item-gi>
              <n-form-item-gi :span="8" label="封禁线（%）">
                <n-input-number v-model:value="form.banRatio" size="small" :min="1" :max="1000" style="width: 100%" />
              </n-form-item-gi>
              <n-form-item-gi :span="8" label="封禁时长（分）">
                <n-input-number v-model:value="form.banMinutes" size="small" :min="1" :max="1440" style="width: 100%" />
              </n-form-item-gi>
              <n-form-item-gi :span="8" label="验证信任期（分）">
                <n-input-number v-model:value="form.captchaPassMinutes" size="small" :min="1" :max="1440" style="width: 100%" />
              </n-form-item-gi>
              <n-form-item-gi :span="12" label="IP 白名单">
                <n-input
                  v-model:value="ipWhitelist"
                  type="textarea"
                  :autosize="{ minRows: 2, maxRows: 4 }"
                  placeholder="受信地址，命中后跳过所有限流。分号分隔，支持 * 通配，如：192.168.1.*;10.0.0.5"
                />
              </n-form-item-gi>
              <n-form-item-gi :span="12" label="IP 黑名单">
                <n-input
                  v-model:value="ipBlacklist"
                  type="textarea"
                  :autosize="{ minRows: 2, maxRows: 4 }"
                  placeholder="拒绝地址，命中后直接 423。分号分隔，支持 * 通配，如：203.0.113.7;198.51.100.*"
                />
              </n-form-item-gi>
            </n-grid>
          </n-form>
          <p class="table-tip">
            RPM = 每分钟请求数，0 为不限流；验证码线/封禁线为 RPM 的百分比（如 80% / 120%），超过验证码线弹滑块验证（通过后信任期内不再弹），
            超过封禁线临时封禁 IP 与用户、到期自动恢复；白名单优先于黑名单。总开关关闭时限流整体停用（黑白名单一并失效），
            接口上的注解式 @RateLimiter 不受影响；超管（userId=1）用户维度不限流，IP 维度照常。
          </p>
        </n-card>

        <n-card class="ql-card ratelimit-roles" title="角色每分钟请求数">
          <n-data-table
            remote
            :columns="roleColumns"
            :data="roles"
            :loading="configLoading"
            :pagination="false"
            :row-key="(row: RoleRateLimit) => row.roleId!"
            size="small"
          />
          <p class="table-tip">
            同一用户多角色取最大 RPM（与权限并集语义一致）；配置为 0 表示该角色不限流；留空跟随默认 RPM。
            修改后点右上「保存配置」生效。
          </p>
        </n-card>
      </n-tab-pane>

      <!-- ======== 活跃封禁 ======== -->
      <n-tab-pane name="bans" tab="活跃封禁" display-directive="show:lazy">
        <n-card class="ql-card" title="当前临时封禁">
          <template #header-extra>
            <n-button size="small" @click="getBans">
              <template #icon><n-icon :component="SearchOutline" :size="15" /></template>
              刷新
            </n-button>
          </template>
          <n-data-table
            remote
            :columns="banColumns"
            :data="bans"
            :loading="banLoading"
            :pagination="false"
            :row-key="(row: RateLimitBan) => `${row.type}:${row.value}`"
            size="small"
          />
          <p class="table-tip">实时扫描当前封禁（非历史台账）；到期自动恢复，也可手动解禁；历史封禁事件见「限流日志」页签。</p>
        </n-card>
      </n-tab-pane>

      <!-- ======== 限流日志 ======== -->
      <n-tab-pane name="logs" tab="限流日志" display-directive="show:lazy">
        <n-card class="ql-card">
          <n-form label-placement="left" :label-width="70" inline>
            <n-form-item label="事件类型">
              <n-select
                v-model:value="logQuery.type"
                :options="[
                  { label: '验证码挑战', value: RATE_LIMIT_LOG_TYPE.CAPTCHA },
                  { label: '临时封禁', value: RATE_LIMIT_LOG_TYPE.BAN },
                  { label: '黑名单拒绝', value: RATE_LIMIT_LOG_TYPE.BLACKLIST },
                ]"
                placeholder="事件类型"
                clearable
                style="width: 140px"
              />
            </n-form-item>
            <n-form-item label="触发用户">
              <n-input v-model:value="logQuery.userName" placeholder="请输入用户名称" clearable @keyup.enter="getLogs" />
            </n-form-item>
            <n-form-item label="触发 IP">
              <n-input v-model:value="logQuery.ipaddr" placeholder="请输入 IP 地址" clearable @keyup.enter="getLogs" />
            </n-form-item>
            <n-form-item>
              <n-space>
                <n-button type="primary" @click="logPagination.page = 1; getLogs()">
                  <template #icon><n-icon :component="SearchOutline" :size="16" /></template>
                  搜索
                </n-button>
                <n-button @click="resetLogQuery">重置</n-button>
              </n-space>
            </n-form-item>
          </n-form>

          <n-space class="toolbar">
            <n-button v-hasPermi="['monitor:ratelimit:remove']" type="error" ghost @click="handleCleanLogs">
              <template #icon><n-icon :component="TrashOutline" :size="16" /></template>
              清空
            </n-button>
          </n-space>

          <n-data-table
            remote
            :columns="logColumns"
            :data="logs"
            :loading="logLoading"
            :pagination="logPagination"
            :row-key="(row: RateLimitLog) => row.logId!"
            :scroll-x="1000"
            size="small"
          />
          <p class="table-tip">
            事件级记录（同窗口验证码/封禁只记首次、黑名单同 IP 每分钟最多一条）；每日 04:00 由数据清理任务按保留天数自动清理，
            也可在「系统监控-数据清理」调整策略。
          </p>
        </n-card>
      </n-tab-pane>
    </n-tabs>
  </div>
</template>

<style lang="scss" scoped>
.ql-card {
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: var(--ql-radius);
}

.ratelimit-roles {
  margin-top: 12px;
}

.toolbar {
  margin-bottom: 12px;
}

.table-tip {
  margin: 10px 0 0;
  font-size: 12px;
  color: var(--ql-text-muted, #999);
  line-height: 1.5;
}

.mono {
  font-family: 'JetBrains Mono', monospace;
}

// 行内操作按钮（render 函数内不可用指令组件，用轻量按钮样式）
:global(.ql-inline-btn) {
  padding: 2px 8px;
  font-size: 12px;
  color: var(--ql-primary, #4285f4);
  background: transparent;
  border: 1px solid var(--ql-border, #ebebeb);
  border-radius: 4px;
  cursor: pointer;

  &:hover {
    border-color: var(--ql-primary, #4285f4);
  }
}
</style>
