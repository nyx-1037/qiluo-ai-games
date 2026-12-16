export interface FlipBox {
  left: number
  top: number
  width: number
  height: number
}

export interface FlipDelta {
  x: number
  y: number
  scale: number
}

export function measureFlipBox(el: HTMLElement): FlipBox {
  const rect = el.getBoundingClientRect()
  return { left: rect.left, top: rect.top, width: rect.width, height: rect.height }
}

/** 元素不可见（零尺寸、display:none、happy-dom）时不执行 FLIP，避免写入无效位移。 */
export function measurable(box: FlipBox, expected: number): boolean {
  return expected > 0
    && Number.isFinite(box.width)
    && Number.isFinite(box.height)
    && box.width > 0
    && box.height > 0
    && Number.isFinite(box.left)
    && Number.isFinite(box.top)
}

/** 中心点差 + 宽度比补偿；缩放限幅防止异常布局数据把卡片放大到不可见。 */
export function flipDelta(from: FlipBox, to: FlipBox): FlipDelta {
  const scale = to.width > 0 ? Math.min(2, Math.max(0.5, from.width / to.width)) : 1
  return {
    x: from.left + from.width / 2 - (to.left + to.width / 2),
    y: from.top + from.height / 2 - (to.top + to.height / 2),
    scale,
  }
}
