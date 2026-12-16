import type { ResultOutcome } from './gameResult'

type Shape = 'ribbon' | 'star' | 'dot' | 'spark'

interface Particle {
  x: number
  y: number
  vx: number
  vy: number
  gravity: number
  drag: number
  size: number
  life: number
  ttl: number
  rot: number
  spin: number
  wobble: number
  wobbleSpeed: number
  color: string
  shape: Shape
}

interface Flash {
  x: number
  y: number
  age: number
  ttl: number
  power: number
}

interface Wave {
  at: number
  side: -1 | 1
  power: number
}

const VICTORY_WAVES = [0, 160, 340, 560, 820]
const VICTORY_COLORS = ['#f6d365', '#fda085', '#7ee8fa', '#ff8fa3', '#ffffff']
const DRAW_COLORS = ['#c7d9ff', '#7ee8fa', '#ffffff', '#a9e8ff']
const DEFEAT_COLORS = ['#ef4444', '#f97316', '#fca5a5', '#b91c1c', '#7f1d1d']

function starPath(ctx: CanvasRenderingContext2D, radius: number) {
  ctx.beginPath()
  for (let index = 0; index < 10; index += 1) {
    const size = index % 2 === 0 ? radius : radius * 0.44
    const angle = -Math.PI / 2 + index * Math.PI / 5
    const x = Math.cos(angle) * size
    const y = Math.sin(angle) * size
    if (index === 0) ctx.moveTo(x, y)
    else ctx.lineTo(x, y)
  }
  ctx.closePath()
}

export class ResultFx {
  private readonly canvas: HTMLCanvasElement
  private readonly ctx: CanvasRenderingContext2D
  private readonly outcome: ResultOutcome
  private readonly animate: boolean
  private readonly colors: string[]
  private particles: Particle[] = []
  private flashes: Flash[] = []
  private waves: Wave[] = []
  private width = 1
  private height = 1
  private dpr = 1
  private budget = 780
  private startedAt = 0
  private last = 0
  private raf = 0
  private stopped = false

  static start(canvas: HTMLCanvasElement, outcome: ResultOutcome, options: { animate?: boolean } = {}): ResultFx | null {
    if (typeof window === 'undefined') return null
    let ctx: CanvasRenderingContext2D | null = null
    try {
      ctx = canvas.getContext('2d')
    } catch {
      return null
    }
    if (!ctx) return null
    return new ResultFx(canvas, ctx, outcome, options.animate !== false)
  }

  private constructor(canvas: HTMLCanvasElement, ctx: CanvasRenderingContext2D, outcome: ResultOutcome, animate: boolean) {
    this.canvas = canvas
    this.ctx = ctx
    this.outcome = outcome
    this.animate = animate
    this.colors = this.palette()
    this.resize()
    window.addEventListener('resize', this.resize)
    this.seed()
    if (!this.animate) {
      this.emit(450, 0.45)
      this.step(0.45)
      this.draw()
      return
    }
    this.startedAt = performance.now()
    this.last = this.startedAt
    this.raf = requestAnimationFrame(this.tick)
  }

  stop() {
    if (this.stopped) return
    this.stopped = true
    if (this.raf) cancelAnimationFrame(this.raf)
    this.raf = 0
    window.removeEventListener('resize', this.resize)
    this.particles.length = 0
    this.flashes.length = 0
    this.ctx.clearRect(0, 0, this.width, this.height)
  }

  private palette() {
    const base = this.outcome === 'defeat' ? DEFEAT_COLORS : this.outcome === 'draw' ? DRAW_COLORS : VICTORY_COLORS
    try {
      const style = getComputedStyle(document.documentElement)
      const names = this.outcome === 'defeat'
        ? ['--ql-danger']
        : ['--ql-primary', '--ql-primary-hover', '--ql-warning', '--ql-success']
      const themed = names.map((name) => style.getPropertyValue(name).trim()).filter(Boolean)
      return [...themed, ...base]
    } catch {
      return [...base]
    }
  }

  private resize = () => {
    const rect = this.canvas.getBoundingClientRect()
    const width = Math.max(1, rect.width || window.innerWidth)
    const height = Math.max(1, rect.height || window.innerHeight)
    this.width = width
    this.height = height
    this.dpr = Math.min(2, window.devicePixelRatio || 1)
    this.canvas.width = Math.round(width * this.dpr)
    this.canvas.height = Math.round(height * this.dpr)
    this.ctx.setTransform(this.dpr, 0, 0, this.dpr, 0, 0)
    const coarse = typeof window.matchMedia === 'function' && window.matchMedia('(pointer: coarse)').matches
    this.budget = coarse ? 480 : 780
    if (!this.animate) this.draw()
  }

  private seed() {
    if (this.outcome === 'victory') {
      VICTORY_WAVES.forEach((at, index) => {
        const power = 1 - index * 0.14
        this.waves.push({ at, side: -1, power }, { at, side: 1, power })
      })
    } else if (this.outcome === 'draw') {
      this.waves.push({ at: 120, side: -1, power: 0.4 }, { at: 120, side: 1, power: 0.4 })
      this.flashes.push({ x: this.width / 2, y: this.height * 0.52, age: 0, ttl: 0.7, power: 0.45 })
    }
  }

  private tick = (now: number) => {
    if (this.stopped) return
    const dt = Math.min(0.05, Math.max(0, (now - this.last) / 1000))
    this.last = now
    this.emit(now - this.startedAt, dt)
    this.step(dt)
    this.draw()
    this.raf = requestAnimationFrame(this.tick)
  }

  private emit(elapsed: number, dt: number) {
    if (this.outcome === 'defeat') {
      if (elapsed < 2200) {
        const count = Math.max(1, Math.round(dt * 24))
        for (let index = 0; index < count && this.particles.length < this.budget; index += 1) {
          this.particles.push(this.ember())
        }
      }
      return
    }
    while (this.waves.length && elapsed >= this.waves[0]!.at) {
      const wave = this.waves.shift()!
      this.burst(wave.side, wave.power)
    }
  }

  private burst(side: -1 | 1, power: number) {
    const x = side < 0 ? this.width * 0.05 : this.width * 0.95
    const y = this.height * 0.96
    const scale = Math.min(1.25, Math.max(0.55, Math.min(this.width, this.height) / 760))
    const base = side < 0 ? -Math.PI / 3 : -Math.PI * 2 / 3
    const count = Math.round((this.budget > 600 ? 32 : 24) * (0.55 + power * 0.45))
    for (let index = 0; index < count && this.particles.length < this.budget; index += 1) {
      const angle = base + (Math.random() - 0.5) * 0.62
      const speed = (620 + Math.random() * 720) * scale * (0.68 + power * 0.32)
      const shape = this.pickShape()
      const ttl = 1.5 + Math.random() * 1.3
      this.particles.push({
        x: x + (Math.random() - 0.5) * 6,
        y: y + (Math.random() - 0.5) * 6,
        vx: Math.cos(angle) * speed,
        vy: Math.sin(angle) * speed,
        gravity: (980 + Math.random() * 420) * scale,
        drag: 0.42 + Math.random() * 0.3,
        size: shape === 'ribbon' ? 5 + Math.random() * 7 : shape === 'dot' ? 2 + Math.random() * 4 : 3 + Math.random() * 5,
        life: ttl,
        ttl,
        rot: Math.random() * Math.PI * 2,
        spin: (Math.random() - 0.5) * 16,
        wobble: Math.random() * Math.PI * 2,
        wobbleSpeed: 2 + Math.random() * 4,
        color: this.colors[Math.floor(Math.random() * this.colors.length)] ?? '#ffffff',
        shape,
      })
    }
    this.flashes.push({ x, y, age: 0, ttl: 0.24, power })
  }

  private ember(): Particle {
    const x = Math.random() * this.width
    const y = this.height + 8
    const ttl = 1.6 + Math.random() * 1.2
    return {
      x,
      y,
      vx: (Math.random() - 0.5) * 70,
      vy: -(40 + Math.random() * 120),
      gravity: -18,
      drag: 0.18,
      size: 1.5 + Math.random() * 3,
      life: ttl,
      ttl,
      rot: Math.random() * Math.PI * 2,
      spin: (Math.random() - 0.5) * 4,
      wobble: Math.random() * Math.PI * 2,
      wobbleSpeed: 1 + Math.random() * 2.5,
      color: this.colors[Math.floor(Math.random() * this.colors.length)] ?? '#ef4444',
      shape: Math.random() < 0.7 ? 'spark' : 'dot',
    }
  }

  private pickShape(): Shape {
    const roll = Math.random()
    if (roll < 0.32) return 'ribbon'
    if (roll < 0.54) return 'star'
    if (roll < 0.78) return 'dot'
    return 'spark'
  }

  private step(dt: number) {
    for (const flash of this.flashes) flash.age += dt
    this.flashes = this.flashes.filter((flash) => flash.age < flash.ttl)
    let write = 0
    for (const particle of this.particles) {
      particle.vx *= Math.exp(-particle.drag * dt)
      particle.vy = (particle.vy + particle.gravity * dt) * Math.exp(-particle.drag * dt)
      particle.x += particle.vx * dt + Math.sin(particle.wobble) * 18 * dt
      particle.y += particle.vy * dt
      particle.wobble += particle.wobbleSpeed * dt
      particle.rot += particle.spin * dt
      particle.life -= dt
      const alive = particle.life > 0
        && particle.x > -100
        && particle.x < this.width + 100
        && particle.y > -160
        && particle.y < this.height + 120
      if (alive) this.particles[write++] = particle
    }
    this.particles.length = write
  }

  private draw() {
    const ctx = this.ctx
    ctx.clearRect(0, 0, this.width, this.height)
    for (const flash of this.flashes) this.drawFlash(flash)
    for (const particle of this.particles) this.drawParticle(particle)
  }

  private drawFlash(flash: Flash) {
    const ctx = this.ctx
    const progress = Math.min(1, flash.age / flash.ttl)
    const alpha = (1 - progress) * flash.power
    const radius = 44 + progress * Math.min(this.width, this.height) * 0.18
    const gradient = ctx.createRadialGradient(flash.x, flash.y, 0, flash.x, flash.y, radius)
    gradient.addColorStop(0, `rgba(255, 255, 255, ${alpha})`)
    gradient.addColorStop(0.35, `rgba(255, 214, 120, ${alpha * 0.55})`)
    gradient.addColorStop(1, 'rgba(255, 180, 80, 0)')
    ctx.save()
    ctx.globalCompositeOperation = 'lighter'
    ctx.fillStyle = gradient
    ctx.beginPath()
    ctx.arc(flash.x, flash.y, radius, 0, Math.PI * 2)
    ctx.fill()
    ctx.strokeStyle = `rgba(255, 255, 255, ${alpha * 0.4})`
    ctx.lineWidth = 2
    ctx.beginPath()
    ctx.arc(flash.x, flash.y, radius * 0.72, 0, Math.PI * 2)
    ctx.stroke()
    ctx.restore()
  }

  private drawParticle(particle: Particle) {
    const ctx = this.ctx
    const appear = Math.min(1, (particle.ttl - particle.life) / 0.08)
    const fade = Math.min(1, particle.life / 0.45)
    ctx.save()
    ctx.globalAlpha = Math.max(0, Math.min(1, appear * fade))
    ctx.translate(particle.x, particle.y)
    ctx.rotate(particle.rot)
    if (particle.shape === 'ribbon') {
      const flip = 0.25 + Math.abs(Math.cos(particle.wobble * 1.7)) * 0.75
      ctx.scale(flip, 1)
      ctx.fillStyle = particle.color
      ctx.fillRect(-particle.size / 2, -particle.size * 0.32, particle.size, particle.size * 0.64)
    } else if (particle.shape === 'dot') {
      ctx.fillStyle = particle.color
      ctx.beginPath()
      ctx.arc(0, 0, particle.size / 2, 0, Math.PI * 2)
      ctx.fill()
    } else if (particle.shape === 'star') {
      ctx.fillStyle = particle.color
      starPath(ctx, particle.size * 0.6)
      ctx.fill()
    } else {
      ctx.strokeStyle = particle.color
      ctx.lineWidth = Math.max(1, particle.size * 0.6)
      ctx.beginPath()
      ctx.moveTo(0, 0)
      ctx.lineTo(-particle.vx * 0.018, -particle.vy * 0.018)
      ctx.stroke()
    }
    ctx.restore()
  }
}
