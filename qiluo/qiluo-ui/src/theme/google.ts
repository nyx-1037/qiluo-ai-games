// 七洛管理系统主题层（骨架唯一权威来源：GoogleDesignForQiLuo css.json）
// 扁平零阴影（box-shadow 全部置 none），层次靠边框 + 色块；圆角统一 8px；控件基准 32px（medium）
// 配色来源：theme/presets.ts 的多套预设（默认谷歌风逐值还原 css.json；极简/极客/小清新为同构扩展）
//
// 工厂化：createThemeOverrides(mode, size, options) 每次调用返回全新 overrides 对象
// （mode × uiSize × 配色预设三个自由度），size 维度控制 common.fontSize 组与 Button / Input 的
// heightSmall/Medium/Large（键名经 naive-ui _styles/common/light.d.ts 与 button/input styles
// light.d.ts 核实，无臆造）。medium 档与原静态 overrides 行为一致。
import type { GlobalThemeOverrides } from 'naive-ui'
import { getThemeTokens, shade, type CustomPalette, type ThemePresetKey } from './presets'

type ThemeMode = 'light' | 'dark'
export type ThemeSize = 'small' | 'medium' | 'large'
export type { ThemePresetKey } from './presets'

const fontFamily = `'DM Sans', ui-sans-serif, sans-serif, system-ui`
const fontFamilyMono = `'JetBrains Mono', monospace`

// size 三档：fontSize 与 global.scss 的 data-size 三档 body 字号（13/14/15px）对齐；
// 控件高度锚定 heightMedium（28/32/36px），相邻档 ±4px 保持 naive 原生梯度
const sizeTokens: Record<
  ThemeSize,
  { fontSize: string; heightSmall: string; heightMedium: string; heightLarge: string }
> = {
  small: { fontSize: '13px', heightSmall: '24px', heightMedium: '28px', heightLarge: '32px' },
  medium: { fontSize: '14px', heightSmall: '28px', heightMedium: '32px', heightLarge: '36px' },
  large: { fontSize: '15px', heightSmall: '32px', heightMedium: '36px', heightLarge: '40px' },
}

/** 配色选项：预设键 + 自定义配色组（preset='custom' 时生效） */
interface ThemeOverrideOptions {
  preset?: ThemePresetKey
  custom?: CustomPalette
}

// 零阴影浮层转写（键名均经 naive-ui light.d.ts/dark.d.ts 核实；每次调用生成新对象）
function zeroShadowOverlays(): GlobalThemeOverrides {
  return {
    Modal: { boxShadow: 'none' },
    Popover: { boxShadow: 'none' },
    Tooltip: { boxShadow: 'none' },
    Dropdown: { peers: { Popover: { boxShadow: 'none' } } },
    Select: {
      peers: {
        InternalSelection: {
          boxShadowHover: 'none',
          boxShadowActive: 'none',
          boxShadowFocus: 'none',
          boxShadowHoverWarning: 'none',
          boxShadowActiveWarning: 'none',
          boxShadowFocusWarning: 'none',
          boxShadowHoverError: 'none',
          boxShadowActiveError: 'none',
          boxShadowFocusError: 'none',
        },
      },
    },
    DatePicker: { panelBoxShadow: 'none' },
  }
}

/** 主题覆盖工厂：mode（light/dark）× size（small/medium/large）× 配色预设，每次返回全新对象 */
export function createThemeOverrides(
  mode: ThemeMode,
  size: ThemeSize,
  options?: ThemeOverrideOptions,
): GlobalThemeOverrides {
  const token = sizeTokens[size]
  const isDark = mode === 'dark'
  const p = getThemeTokens(options?.preset ?? 'google', isDark, options?.custom)

  // 语义色三态派生：dark 下 hover 提亮、light 下压暗（与 primary/error 显式三态的取向一致）
  const semantic = (color: string) => ({
    color,
    hover: shade(color, isDark ? 0.15 : -0.12),
    pressed: shade(color, isDark ? -0.05 : -0.25),
  })
  const success = semantic(p.success)
  const warning = semantic(p.warning)
  const info = semantic(p.info)

  const common: GlobalThemeOverrides['common'] = {
    fontFamily,
    fontFamilyMono,
    fontWeightStrong: '600',
    borderRadius: '8px',
    borderRadiusSmall: '6px',
    // 主色
    primaryColor: p.primary,
    primaryColorHover: p.primaryHover,
    primaryColorPressed: p.primaryPressed,
    primaryColorSuppl: p.primarySuppl,
    // 危险色
    errorColor: p.error,
    errorColorHover: p.errorHover,
    errorColorPressed: p.errorPressed,
    errorColorSuppl: p.errorSuppl,
    // 成功 / 警告 / 信息（派生三态）
    successColor: success.color,
    successColorHover: success.hover,
    successColorPressed: success.pressed,
    successColorSuppl: success.hover,
    warningColor: warning.color,
    warningColorHover: warning.hover,
    warningColorPressed: warning.pressed,
    warningColorSuppl: warning.hover,
    infoColor: info.color,
    infoColorHover: info.hover,
    infoColorPressed: info.pressed,
    infoColorSuppl: info.hover,
    // 表面 / 背景（层次靠色块与边框，零阴影）
    bodyColor: p.bodyColor,
    cardColor: p.cardColor,
    popoverColor: p.popoverColor,
    modalColor: p.modalColor,
    tableColor: p.tableColor,
    inputColor: p.inputColor,
    actionColor: p.actionColor,
    hoverColor: p.hoverColor,
    // 文字
    textColorBase: p.textBase,
    textColor1: p.text1,
    textColor2: p.text2,
    textColor3: p.text3,
    placeholderColor: p.text3,
    // 浮层阴影统一置 none（零阴影规范，common 级全局兜底）
    boxShadow1: 'none',
    boxShadow2: 'none',
    boxShadow3: 'none',
    // 边框
    borderColor: p.border,
    dividerColor: p.divider,
    // 字号随 uiSize 档位统一缩放（13/14/15px）
    fontSizeSmall: token.fontSize,
    fontSizeMedium: token.fontSize,
    fontSizeLarge: token.fontSize,
  }

  const button: NonNullable<GlobalThemeOverrides['Button']> = {
    heightSmall: token.heightSmall,
    heightMedium: token.heightMedium,
    heightLarge: token.heightLarge,
    paddingMedium: '0 14px',
  }
  if (isDark) {
    // 次级表面取当前预设的 action 色（common 无 secondaryColor 键，落在 Button 合法键 colorSecondary 上）
    button.colorSecondary = p.actionColor
    button.colorSecondaryHover = shade(p.actionColor, 0.07)
    button.colorSecondaryPressed = p.actionColor
  }

  return {
    common,
    Button: button,
    Input: {
      heightSmall: token.heightSmall,
      heightMedium: token.heightMedium,
      heightLarge: token.heightLarge,
      border: `1px solid ${p.inputBorder}`,
    },
    ...zeroShadowOverlays(),
    // 侧边菜单激活态：menuActive 色块 + menuActiveText 前景
    // （预设激活块可能为深色也可能为浅色，前景色随预设 token 决定，不写死白字）；
    // 图标前景必须与文字同源——naive 默认 itemIconColorActive=primaryColor，会被
    // 实心 menuActive（=primary）色块吞掉（亮色侧栏“选中项图标消失”的根因）
    Menu: {
      itemHeight: '34px',
      itemColorActive: p.menuActive,
      itemColorActiveHover: p.menuActive,
      itemColorActiveCollapsed: p.menuActive,
      itemTextColorActive: p.menuActiveText,
      itemTextColorActiveHover: p.menuActiveText,
      itemTextColorChildActive: p.menuActiveText,
      itemTextColorChildActiveHover: p.menuActiveText,
      itemIconColorActive: p.menuActiveText,
      itemIconColorActiveHover: p.menuActiveText,
    },
    Card: {
      borderRadius: '8px',
    },
  }
}
