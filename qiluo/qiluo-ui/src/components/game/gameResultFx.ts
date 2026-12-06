import type { ResultOutcome } from './gameResult'

/** 结算特效句柄：浮层关闭或组件卸载时调用 stop，取消帧回调并释放监听与画布内容。 */
export interface ResultFxHandle {
  readonly active: boolean
  stop(): void
}

export interface ResultFxOptions {
  /** 为真时直接不启动，不创建帧回调。 */
  reducedMotion?: boolean
}

type Shape = 'ribbon' | 'dot'

interface Particle {
  x: number
  y: number
  vx: number
  vy: number
  gravity: number
  drag: number
  size: number
  life: number
  rot: number
  spin: number
  color: string
  shape: Shape
}

interface Wave {
  at: number
  side: -1 | 1
  power: number
}

/** 画布只能消费主题令牌，不内联颜色字面量。 */
const PALETTE: Record<ResultOutcome, string[]> = {
  win: ['--ql-primary', '--ql-primary-hover', '--ql-warning', '--ql-success', '--ql-text'],
  draw: ['--ql-primary', '--ql-text-secondary'],
  loss: ['--ql-danger', '--ql-warning'],
  abandoned: ['--ql-text-secondary', '--ql-text-muted'],
}
const WAVES: Record<ResultOutcome, number[]> = {
  win: [0, 180, 380, 620],
  draw: [120],
  loss: [160],
  abandoned: [160],
}
const MAX_PARTICLES = 260
/** 只接受画布可解析的色值；var() 与 color-mix() 交由浏览器解析前不直接使用。 */
const USABLE_COLOR = /^(#|rgba?\(|hsla?\(|[a-z]+$)/i

function readTheme(owner: unknown, names: string[]): string[] {
  if (typeof getComputedStyle !== 'function') return []
  try {
    const style = getComputedStyle(owner as Element)
    return names.map((name) => style.getPropertyValue(name).trim()).filter((value) => USABLE_COLOR.test(value))
  } catch {
    return []
  }
}

function palette(canvas: HTMLCanvasElement, outcome: ResultOutcome): string[] {
  if (typeof document === 'undefined') return []
  const names = PALETTE[outcome]
  return [...new Set([...readTheme(canvas, names), ...readTheme(document.documentElement, names)])]
}

class ResultFx implements ResultFxHandle {
  private readonly particles: Particle[] = []
  private readonly waves: Wave[]
  private width = 1
  private height = 1
  private dpr = 1
  private raf = 0
  private stopped = false
  private startedAt = 0
  private last = 0

  constructor(
    private readonly canvas: HTMLCanvasElement,
    private readonly ctx: CanvasRenderingContext2D,
    private readonly colors: string[],
    outcome: ResultOutcome,
  ) {
    this.waves = WAVES[outcome].flatMap((at, index) => {
      const power = 1 - index * 0.15
      return [{ at, side: -1 as const, power }, { at, side: 1 as const, power }]
    })
    this.resize()
    window.addEventListener('resize', this.resize)
    this.startedAt = performance.now()
    this.last = this.startedAt
    this.raf = requestAnimationFrame(this.tick)
  }

  get active(): boolean {
    return !this.stopped
  }

  stop(): void {
    if (this.stopped) return
    this.stopped = true
    if (this.raf) cancelAnimationFrame(this.raf)
    this.raf = 0
    window.removeEventListener('resize', this.resize)
    this.particles.length = 0
    this.waves.length = 0
    this.ctx.clearRect(0, 0, this.width, this.height)
  }

  private resize = (): void => {
    const rect = typeof this.canvas.getBoundingClientRect === 'function' ? this.canvas.getBoundingClientRect() : undefined
    this.width = Math.max(1, rect?.width || window.innerWidth || 1)
    this.height = Math.max(1, rect?.height || window.innerHeight || 1)
    this.dpr = Math.min(2, window.devicePixelRatio || 1)
    this.canvas.width = Math.round(this.width * this.dpr)
    this.canvas.height = Math.round(this.height * this.dpr)
    this.ctx.setTransform(this.dpr, 0, 0, this.dpr, 0, 0)
    if (!this.raf) this.draw()
  }

  private tick = (now: number): void => {
    this.raf = 0
    if (this.stopped) return
    const dt = Math.min(0.05, Math.max(0, (now - this.last) / 1000))
    this.last = now
    const elapsed = now - this.startedAt
    while (this.waves.length && elapsed >= this.waves[0]!.at) this.burst(this.waves.shift()!)
    this.step(dt)
    this.draw()
    if (this.waves.length || this.particles.length) this.raf = requestAnimationFrame(this.tick)
  }

  private burst(wave: Wave): void {
    const x = wave.side < 0 ? this.width * 0.06 : this.width * 0.94
    const y = this.height * 0.94
    const scale = Math.min(1.2, Math.max(0.55, Math.min(this.width, this.height) / 720))
    const base = wave.side < 0 ? -Math.PI / 3 : -Math.PI * 2 / 3
    const count = Math.round(26 * (0.55 + wave.power * 0.45))
    for (let index = 0; index < count && this.particles.length < MAX_PARTICLES; index += 1) {
      const angle = base + (Math.random() - 0.5) * 0.62
      const speed = (560 + Math.random() * 680) * scale * (0.68 + wave.power * 0.32)
      const shape: Shape = Math.random() < 0.45 ? 'ribbon' : 'dot'
      const color = this.colors[Math.floor(Math.random() * this.colors.length)]!
      this.particles.push({
        x,
        y,
        vx: Math.cos(angle) * speed,
        vy: Math.sin(angle) * speed,
        gravity: (900 + Math.random() * 400) * scale,
        drag: 0.4 + Math.random() * 0.3,
        size: shape === 'ribbon' ? 6 + Math.random() * 7 : 3 + Math.random() * 4,
        life: 1.4 + Math.random() * 1.2,
        rot: Math.random() * Math.PI * 2,
        spin: (Math.random() - 0.5) * 14,
        color,
        shape,
      })
    }
  }

  private step(dt: number): void {
    let write = 0
    for (const particle of this.particles) {
      const damp = Math.exp(-particle.drag * dt)
      particle.vx *= damp
      particle.vy = (particle.vy + particle.gravity * dt) * damp
      particle.x += particle.vx * dt
      particle.y += particle.vy * dt
      particle.rot += particle.spin * dt
      particle.life -= dt
      const alive = particle.life > 0
        && particle.x > -80
        && particle.x < this.width + 80
        && particle.y < this.height + 80
      if (alive) this.particles[write++] = particle
    }
    this.particles.length = write
  }

  private draw(): void {
    const ctx = this.ctx
    ctx.clearRect(0, 0, this.width, this.height)
    for (const particle of this.particles) {
      ctx.save()
      ctx.globalAlpha = Math.max(0, Math.min(1, particle.life / 0.45))
      ctx.translate(particle.x, particle.y)
      ctx.rotate(particle.rot)
      ctx.fillStyle = particle.color
      if (particle.shape === 'ribbon') {
        ctx.fillRect(-particle.size / 2, -particle.size * 0.3, particle.size, particle.size * 0.6)
      } else {
        ctx.beginPath()
        ctx.arc(0, 0, particle.size / 2, 0, Math.PI * 2)
        ctx.fill()
      }
      ctx.restore()
    }
  }
}

/** 启动彩带与粒子；reducedMotion、缺少画布上下文或取不到主题色时返回 null。 */
export function startResultFx(
  canvas: HTMLCanvasElement | null | undefined,
  outcome: ResultOutcome,
  options: ResultFxOptions = {},
): ResultFxHandle | null {
  if (typeof window === 'undefined' || !canvas || options.reducedMotion) return null
  let ctx: CanvasRenderingContext2D | null = null
  try {
    ctx = canvas.getContext('2d')
  } catch {
    return null
  }
  if (!ctx) return null
  const colors = palette(canvas, outcome)
  if (!colors.length) return null
  return new ResultFx(canvas, ctx, colors, outcome)
}

/** 幂等停止，重复调用不会再次取消帧回调。 */
export function stopResultFx(handle: ResultFxHandle | null | undefined): void {
  handle?.stop()
}
