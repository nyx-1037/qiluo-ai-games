<script setup lang="ts">
import { AVATAR_SCALE_MAX, AVATAR_SCALE_MIN, BACKDROP_OPACITY_MAX, BACKDROP_OPACITY_MIN, useSettingsStore, type ThemePresetKey, type UiSize } from '@/stores/settings'
import { themePresets } from '@/theme/presets'

// 系统设置抽屉：全部设置项经 changeSetting 即时生效；接线方通过 ref.open() 唤起
const settingsStore = useSettingsStore()
const avatarPresets = [1, 1.5, 2, 3] as const
const avatarRange = { min: Math.round(AVATAR_SCALE_MIN * 100), max: Math.round(AVATAR_SCALE_MAX * 100) }

const show = ref(false)

function open() {
  show.value = true
}

defineExpose({ open })

type ToggleKey = 'tagsView' | 'sidebarLogo' | 'sidebarInverse' | 'footerVisible' | 'dynamicTitle' | 'reducedMotion' | 'debugMode' | 'virtualAvatars'
type CustomColorKey = 'customPrimary' | 'customSuccess' | 'customWarning' | 'customInfo'

function onSizeChange(value: UiSize) {
  settingsStore.changeSetting('uiSize', value)
}

function onToggleChange(key: ToggleKey, value: boolean) {
  settingsStore.changeSetting(key, value)
}

function onPresetChange(key: ThemePresetKey) {
  settingsStore.changeSetting('themePreset', key)
}

function onCustomColorChange(key: CustomColorKey, value: string) {
  settingsStore.changeSetting(key, value)
}

// 自定义配色组：主色 + 语义三色（成功/警告/信息），联动按钮/标签/图表与 --ql-* 变量
const customColors: { key: CustomColorKey; label: string }[] = [
  { key: 'customPrimary', label: '主色' },
  { key: 'customSuccess', label: '成功' },
  { key: 'customWarning', label: '警告' },
  { key: 'customInfo', label: '信息' },
]
</script>

<template>
  <n-drawer v-model:show="show" :width="300" placement="right" class="settings-drawer">
    <n-drawer-content title="系统设置" :native-scrollbar="false">
      <!-- 分区：主题配色（预设影响页面底色/按钮/图表配色，纯前端缓存，深浅模式自动适配） -->
      <section class="settings-section">
        <h3 class="section-title">主题配色</h3>

        <div class="preset-grid">
          <button
            v-for="preset in themePresets"
            :key="preset.key"
            type="button"
            class="preset-card"
            :class="{ active: settingsStore.themePreset === preset.key }"
            :title="preset.description"
            @click="onPresetChange(preset.key)"
          >
            <span class="preset-dots">
              <i :style="{ background: preset.preview[0] }" />
              <i :style="{ background: preset.preview[1] }" />
              <i :style="{ background: preset.preview[2] }" />
            </span>
            <span class="preset-label">{{ preset.label }}</span>
          </button>
          <!-- 自定义：第 5 张卡，激活后展开配色组（主色 + 语义三色，派生规则见 theme/presets.ts） -->
          <button
            type="button"
            class="preset-card"
            :class="{ active: settingsStore.themePreset === 'custom' }"
            title="基于自定义配色组派生主题"
            @click="onPresetChange('custom')"
          >
            <span class="preset-dots">
              <i :style="{ background: settingsStore.customPrimary }" />
              <i :style="{ background: settingsStore.customSuccess }" />
              <i :style="{ background: settingsStore.customWarning }" />
            </span>
            <span class="preset-label">自定义</span>
          </button>
        </div>

        <div v-if="settingsStore.themePreset === 'custom'" class="custom-palette">
          <div v-for="color in customColors" :key="color.key" class="field">
            <span class="field-label">{{ color.label }}</span>
            <n-color-picker
              :value="settingsStore[color.key]"
              :show-alpha="false"
              :modes="['hex']"
              size="small"
              style="width: 96px"
              @update:value="(v: string) => onCustomColorChange(color.key, v)"
            />
          </div>
          <p class="preset-tip">主色驱动激活态/链接/图表首色；成功/警告/信息驱动语义标签与图表配色。</p>
        </div>
        <p v-else class="preset-tip">切换预设即改页面底色、按钮与图表配色；深色模式下各预设均有独立适配。</p>
      </section>

      <!-- 分区：界面 -->
      <section class="settings-section">
        <h3 class="section-title">界面</h3>

        <div class="field">
          <span class="field-label">布局大小</span>
          <n-radio-group
            :value="settingsStore.uiSize"
            size="small"
            @update:value="onSizeChange"
          >
            <n-radio-button value="small">小</n-radio-button>
            <n-radio-button value="medium">中</n-radio-button>
            <n-radio-button value="large">大</n-radio-button>
          </n-radio-group>
        </div>

        <div class="field">
          <span class="field-label">标签页栏</span>
          <n-switch
            :value="settingsStore.tagsView"
            size="small"
            @update:value="(v: boolean) => onToggleChange('tagsView', v)"
          />
        </div>

        <div class="field">
          <span class="field-label">显示 Logo</span>
          <n-switch
            :value="settingsStore.sidebarLogo"
            size="small"
            @update:value="(v: boolean) => onToggleChange('sidebarLogo', v)"
          />
        </div>

        <div class="field">
          <span class="field-label">侧边栏深色</span>
          <n-switch
            :value="settingsStore.sidebarInverse"
            size="small"
            @update:value="(v: boolean) => onToggleChange('sidebarInverse', v)"
          />
        </div>

        <div class="field">
          <span class="field-label">显示页脚</span>
          <n-switch
            :value="settingsStore.footerVisible"
            size="small"
            @update:value="(v: boolean) => onToggleChange('footerVisible', v)"
          />
        </div>

        <div class="field">
          <span class="field-label">动态标题</span>
          <n-switch
            :value="settingsStore.dynamicTitle"
            size="small"
            @update:value="(v: boolean) => onToggleChange('dynamicTitle', v)"
          />
        </div>

        <div class="field">
          <span class="field-label-wrap">
            <span class="field-label">强制桌面布局</span>
            <span class="field-desc">移动端也按桌面版式渲染</span>
          </span>
          <n-switch
            :value="settingsStore.forceDesktop"
            size="small"
            @update:value="(v: boolean) => settingsStore.changeSetting('forceDesktop', v)"
          />
        </div>

        <div class="field">
          <span class="field-label-wrap">
            <span class="field-label">减少动画</span>
            <span class="field-desc">关闭打字机、呼吸灯与全局过渡动效；首次默认跟随系统</span>
          </span>
          <n-switch
            :value="settingsStore.reducedMotion"
            size="small"
            @update:value="(v: boolean) => onToggleChange('reducedMotion', v)"
          />
        </div>

        <div class="field">
          <span class="field-label-wrap">
            <span class="field-label">调试模式</span>
            <span class="field-desc">模型输出旁显示请求与响应，可能包含 AI 私牌</span>
          </span>
          <n-switch
            :value="settingsStore.debugMode"
            size="small"
            @update:value="(v: boolean) => onToggleChange('debugMode', v)"
          />
        </div>
      </section>

      <!-- 分区：游戏 -->
      <section class="settings-section">
        <h3 class="section-title">游戏</h3>
        <div class="field">
          <span class="field-label-wrap">
            <span class="field-label">棋盘虚拟形象</span>
            <span class="field-desc">在玩家与 AI 席位显示 Q 版角色；关闭后保留席位文字与牌桌信息</span>
          </span>
          <n-switch
            :value="settingsStore.virtualAvatars"
            size="small"
            aria-label="棋盘虚拟形象"
            @update:value="(v: boolean) => onToggleChange('virtualAvatars', v)"
          />
        </div>
        <div class="field field--slider">
          <span class="field-label-wrap">
            <span class="field-label">虚拟形象大小</span>
            <span class="field-desc">80%–300%；席位随容器宽度自适应，过大时自动换行</span>
          </span>
          <div class="avatar-size-control">
            <n-slider
              :value="Math.round(settingsStore.avatarScale * 100)"
              :min="avatarRange.min"
              :max="avatarRange.max"
              :step="5"
              :disabled="!settingsStore.virtualAvatars"
              aria-label="虚拟形象大小"
              @update:value="(v: number) => settingsStore.changeSetting('avatarScale', v / 100)"
            />
            <span class="avatar-size-value">{{ Math.round(settingsStore.avatarScale * 100) }}%</span>
          </div>
          <div class="avatar-size-presets" role="group" aria-label="虚拟形象快捷尺寸">
            <button
              v-for="value in avatarPresets"
              :key="value"
              type="button"
              :disabled="!settingsStore.virtualAvatars"
              :aria-pressed="Math.round(settingsStore.avatarScale * 100) === value * 100"
              @click="settingsStore.changeSetting('avatarScale', value)"
            >
              {{ value * 100 }}%
            </button>
          </div>
        </div>
        <div class="field field--slider">
          <span class="field-label-wrap">
            <span class="field-label">棋盘背景透明度</span>
            <span class="field-desc">0%–100%；调节对局、回放与文字冒险页的等距几何背景装饰浓度</span>
          </span>
          <div class="avatar-size-control">
            <n-slider
              :value="settingsStore.backdropOpacity"
              :min="BACKDROP_OPACITY_MIN"
              :max="BACKDROP_OPACITY_MAX"
              :step="5"
              aria-label="棋盘背景透明度"
              @update:value="(v: number) => settingsStore.changeSetting('backdropOpacity', v)"
            />
            <span class="avatar-size-value">{{ settingsStore.backdropOpacity }}%</span>
          </div>
        </div>
      </section>

      <!-- 底部：重置默认 -->
      <n-button class="reset-btn" block secondary strong @click="settingsStore.resetDefaults()">
        重置默认
      </n-button>
    </n-drawer-content>
  </n-drawer>
</template>

<style lang="scss" scoped>
.settings-section {
  margin-bottom: 24px;
}

// 分区标题：小字 muted，下边框分层（零阴影）
.section-title {
  margin: 0 0 12px;
  padding-bottom: 8px;
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.04em;
  color: var(--ql-text-muted);
  border-bottom: 1px solid var(--ql-border);
}

// 开关行：32px 控件高度，左右两端对齐
.field {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: var(--ql-control-height);
}

.field-label {
  font-size: 13px;
  color: var(--ql-text-secondary);
}

// 双行标签（主标签 + 说明小字）
.field-label-wrap {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.field-desc {
  font-size: 11px;
  color: var(--ql-text-muted);
}

// 虚拟形象缩放：纵向标签 + 滑杆 + 快捷档位，关闭形象时禁用
.field--slider {
  flex-direction: column;
  align-items: stretch;
  gap: 6px;
  padding: 8px 0;
}

.avatar-size-control {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.avatar-size-control :deep(.n-slider) {
  flex: 1;
  min-width: 0;
}

.avatar-size-value {
  width: 44px;
  text-align: right;
  color: var(--ql-text-secondary);
  font: 12px 'JetBrains Mono', monospace;
  font-variant-numeric: tabular-nums;
}

.avatar-size-presets {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.avatar-size-presets button {
  min-height: 30px;
  padding: 2px 8px;
  border: 1px solid var(--ql-border);
  border-radius: 6px;
  background: var(--ql-bg);
  color: var(--ql-text-secondary);
  font-size: 11px;
  cursor: pointer;
}

.avatar-size-presets button:hover:not(:disabled) {
  border-color: var(--ql-primary-hover);
}

.avatar-size-presets button[aria-pressed="true"] {
  border-color: var(--ql-primary);
  color: var(--ql-primary);
  background: var(--ql-bg-muted);
}

.avatar-size-presets button:disabled {
  opacity: .55;
  cursor: default;
}

// 自定义配色组：四个拾色器纵向排列
.custom-palette {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 12px;
}

// 配色预设卡片：2×3 网格，激活态主色描边 + 圆点色板预览
.preset-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 8px;
  margin-bottom: 12px;
}

.preset-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  align-items: flex-start;
  padding: 8px 10px;
  background: transparent;
  border: 1px solid var(--ql-border);
  border-radius: var(--ql-radius);
  cursor: pointer;
  text-align: left;

  &:hover {
    border-color: var(--ql-primary-hover);
  }

  &.active {
    border-color: var(--ql-primary);
    box-shadow: inset 0 0 0 1px var(--ql-primary);
  }
}

.preset-dots {
  display: flex;
  gap: 4px;

  i {
    width: 12px;
    height: 12px;
    border-radius: 50%;
    border: 1px solid var(--ql-border);
  }
}

.preset-label {
  font-size: 12px;
  color: var(--ql-text-secondary);
}

.preset-tip {
  margin: 0;
  font-size: 12px;
  line-height: 1.5;
  color: var(--ql-text-muted);
}

.reset-btn {
  margin-top: 8px;
}
</style>

<style lang="scss">
// 抽屉外壳零阴影（teleport 到 body，scoped 无法命中）：
// 与 global.scss 的浮层兜底规则同族——靠边框分层
.n-drawer {
  box-shadow: none !important;
}
</style>
