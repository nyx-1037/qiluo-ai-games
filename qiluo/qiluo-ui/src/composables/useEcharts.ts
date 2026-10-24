// ECharts 按需引入 composable
// - echarts/core + 按需注册渲染器/图表/组件（避免全量打包）
// - 容器挂载后 init（支持 v-if 延迟渲染）、ResizeObserver + debounce resize、卸载 dispose
// - buildOption 内读取的响应式依赖（统计数据/主题）变化时自动 setOption 重渲染；
//   图表配色由调用方从 theme/presets.ts 的 getChartPalette 按 isDark 取用
import * as echarts from 'echarts/core'
import { LineChart, PieChart } from 'echarts/charts'
import {
  GridComponent,
  LegendComponent,
  TitleComponent,
  TooltipComponent,
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { EChartsCoreOption } from 'echarts/core'

// 按需注册：折线 + 饼图（含环形）+ 网格/提示/图例/标题
echarts.use([
  CanvasRenderer,
  LineChart,
  PieChart,
  GridComponent,
  TooltipComponent,
  LegendComponent,
  TitleComponent,
])

/** buildOption 返回图表配置；读取的响应式数据（含主题）变化时自动重渲染 */
export function useEcharts(buildOption: () => EChartsCoreOption | null) {
  const elRef = ref<HTMLDivElement | null>(null)
  let chart: echarts.ECharts | null = null
  let resizeTimer = 0
  let resizeObserver: ResizeObserver | null = null

  // 容器出现/切换（v-if）时重建实例；卸载时清理
  watch(elRef, (el) => {
    resizeObserver?.disconnect()
    resizeObserver = null
    chart?.dispose()
    chart = null
    if (el) {
      chart = echarts.init(el)
      // 首渲染兜底：消除 watchEffect 早于实例创建运行时 option 被丢弃的边界（重复 setOption 幂等）
      const option = buildOption()
      if (option) {
        chart.setOption(option, true)
      }
      resizeObserver = new ResizeObserver(() => {
        window.clearTimeout(resizeTimer)
        resizeTimer = window.setTimeout(() => chart?.resize(), 150)
      })
      resizeObserver.observe(el)
    }
  })

  // buildOption 内的响应式依赖（数据/主题）变化 → 重渲染（notMerge 全量替换）
  watchEffect(() => {
    const option = buildOption()
    if (chart && option) {
      chart.setOption(option, true)
    }
  })

  onUnmounted(() => {
    resizeObserver?.disconnect()
    window.clearTimeout(resizeTimer)
    chart?.dispose()
    chart = null
  })

  return { elRef }
}
