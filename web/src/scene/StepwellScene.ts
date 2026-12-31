import {
  ACESFilmicToneMapping, AmbientLight, CircleGeometry, Color, DirectionalLight, ExtrudeGeometry, Fog, Group, Mesh,
  MeshPhysicalMaterial, MeshStandardMaterial, PCFSoftShadowMap, PerspectiveCamera, PMREMGenerator, PointLight, Scene,
  Shape, SphereGeometry, Vector3, WebGLRenderer,
} from 'three'
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js'
import type { PlanStep } from '../lib/plan'

const NIGHT = 0x0e1238
const TURN = Math.PI * 1.72
const INNER = 1.05
const OUTER = 3.35
const GAP = 0.018
const POOL = 3.9
const TALLEST = 3.9
const SMALLEST_SHARE = 0.45
const EASE = 5
const HEIGHT = 7.2
const DISTANCE = 12.6
/** From this shape on, the whole well fits. A narrower picture needs more distance. */
const FULL_VIEW = 1.15
const HOP_SECONDS = 0.85

interface Column {
  group: Group
  stone: Mesh
  cap: Mesh
  lip: Mesh
  now: [number, number, number]
  goal: [number, number, number]
}

export interface StepwellOptions {
  /** The largest amount that can be shown, so a smaller loan makes a shallower well. */
  largest: number
  still: boolean
  /** Lets a ball walk down again and again. Without it, the ball rests on the next unpaid step. */
  walk: boolean
}

/** A repayment plan as a stepwell: one step a month, down to the water where nothing is owed. */
export class StepwellScene {
  private readonly renderer: WebGLRenderer
  private readonly scene = new Scene()
  private readonly camera = new PerspectiveCamera(34, 1, 0.1, 60)
  private readonly well = new Group()
  private readonly stone = new MeshStandardMaterial({ color: 0x39479f, roughness: 0.62, metalness: 0.12 })
  private readonly marigold = new MeshPhysicalMaterial({ color: 0xf7a823, roughness: 0.28, metalness: 0.35, clearcoat: 0.6 })
  private readonly vermilion = new MeshPhysicalMaterial({ color: 0xff5436, roughness: 0.35, metalness: 0.1, clearcoat: 0.5 })
  private readonly paid = new MeshPhysicalMaterial({ color: 0x39c6c0, roughness: 0.25, metalness: 0.3, clearcoat: 0.7 })
  private readonly ball: Mesh
  private columns: Column[] = []
  private steps: PlanStep[] = []
  private frame = 0
  private last = 0
  private walked = 0
  private lookX = 0
  private lookY = 0
  private visible = true
  private readonly watchSize: ResizeObserver
  private readonly watchView: IntersectionObserver

  constructor(private readonly holder: HTMLElement, private readonly options: StepwellOptions) {
    this.renderer = new WebGLRenderer({ antialias: true, alpha: true, powerPreference: 'high-performance' })
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
    this.renderer.toneMapping = ACESFilmicToneMapping
    this.renderer.toneMappingExposure = 1.05
    this.renderer.shadowMap.enabled = true
    this.renderer.shadowMap.type = PCFSoftShadowMap
    holder.append(this.renderer.domElement)

    const environment = new PMREMGenerator(this.renderer)
    this.scene.environment = environment.fromScene(new RoomEnvironment(), 0.04).texture
    this.scene.environmentIntensity = 0.42
    environment.dispose()
    this.scene.fog = new Fog(NIGHT, 14, 30)
    this.lights()

    const water = new Mesh(new CircleGeometry(POOL, 96),
      new MeshPhysicalMaterial({ color: 0x1c8f97, roughness: 0.22, metalness: 0.35, clearcoat: 0.8 }))
    water.rotation.x = -Math.PI / 2
    water.receiveShadow = true
    this.ball = new Mesh(new SphereGeometry(0.17, 40, 40),
      new MeshPhysicalMaterial({ color: 0xfff6e2, roughness: 0.18, clearcoat: 1, emissive: 0xffdca0, emissiveIntensity: 0.25 }))
    this.ball.castShadow = true
    this.well.add(water, this.ball)
    this.scene.add(this.well)

    this.watchSize = new ResizeObserver(() => this.resize())
    this.watchSize.observe(holder)
    this.watchView = new IntersectionObserver(([entry]) => {
      this.visible = entry?.isIntersecting ?? true
      if (this.visible) this.start()
    })
    this.watchView.observe(holder)
    window.addEventListener('pointermove', this.point, { passive: true })
    this.resize()
  }

  show(steps: PlanStep[]) {
    const first = this.columns.length === 0
    this.steps = steps
    if (steps.length !== this.columns.length) this.rebuild(steps.length)
    const borrowed = steps[0]?.balance ?? 1
    const share = SMALLEST_SHARE + (1 - SMALLEST_SHARE) * Math.sqrt(Math.min(1, borrowed / this.options.largest))
    const scale = (TALLEST * share) / borrowed
    this.columns.forEach((column, index) => {
      const step = steps[index]!
      column.goal = [(step.balance - step.principal) * scale + 0.06, step.principal * scale, Math.max(step.interest * scale, 0.02)]
      column.cap.material = step.paid ? this.paid : this.marigold
      if (first && this.options.still) column.now = [...column.goal]
    })
    this.walked = 0
    this.start()
  }

  dispose() {
    cancelAnimationFrame(this.frame)
    this.frame = 0
    this.watchSize.disconnect()
    this.watchView.disconnect()
    window.removeEventListener('pointermove', this.point)
    this.scene.traverse((item) => {
      if (item instanceof Mesh) {
        item.geometry.dispose()
        for (const material of [item.material].flat()) material.dispose()
      }
    })
    this.scene.environment?.dispose()
    this.renderer.dispose()
    this.renderer.domElement.remove()
  }

  private lights() {
    const sun = new DirectionalLight(0xffe2b0, 3.1)
    sun.position.set(5.5, 8.5, 4)
    sun.castShadow = true
    sun.shadow.mapSize.set(2048, 2048)
    sun.shadow.bias = -0.0004
    sun.shadow.normalBias = 0.03
    Object.assign(sun.shadow.camera, { left: -5, right: 5, top: 5, bottom: -5, near: 1, far: 22 })
    const rim = new DirectionalLight(0x5f7bff, 2.2)
    rim.position.set(-6, 3.5, -5)
    const depth = new PointLight(0x39c6c0, 9, 6)
    depth.position.set(0, 0.7, 0)
    this.scene.add(sun, rim, depth, new AmbientLight(new Color(0x6b76c9), 0.55))
  }

  private rebuild(count: number) {
    for (const column of this.columns) {
      this.well.remove(column.group)
      column.stone.geometry.dispose()
    }
    const angle = TURN / count
    const wedge = new Shape()
    wedge.absarc(0, 0, OUTER, GAP / 2, angle - GAP / 2, false)
    wedge.absarc(0, 0, INNER, angle - GAP, GAP, true)
    const geometry = new ExtrudeGeometry(wedge, {
      depth: 1, bevelEnabled: false, curveSegments: Math.max(3, Math.ceil(48 / count)),
    })
    geometry.rotateX(-Math.PI / 2)
    const old = this.columns
    this.columns = Array.from({ length: count }, (_, index) => {
      const group = new Group()
      const part = (material: MeshStandardMaterial) => {
        const mesh = new Mesh(geometry, material)
        mesh.castShadow = true
        mesh.receiveShadow = true
        group.add(mesh)
        return mesh
      }
      group.rotation.y = index * angle
      this.well.add(group)
      return {
        group, stone: part(this.stone), cap: part(this.marigold), lip: part(this.vermilion),
        now: old[index]?.now ?? [0.01, 0.01, 0.01], goal: [0, 0, 0],
      }
    })
  }

  private readonly point = (event: PointerEvent) => {
    this.lookX = event.clientX / window.innerWidth - 0.5
    this.lookY = event.clientY / window.innerHeight - 0.5
  }

  private start() {
    if (this.frame || !this.visible) return
    this.last = performance.now()
    this.frame = requestAnimationFrame(this.tick)
  }

  private readonly tick = (time: number) => {
    const passed = Math.min((time - this.last) / 1000, 0.05)
    this.last = time
    this.frame = 0
    this.draw(passed, time / 1000)
    const moving = this.columns.some(({ now, goal }) => now.some((value, part) => Math.abs(value - goal[part]!) > 0.002))
    if (this.visible && (!this.options.still || moving)) this.frame = requestAnimationFrame(this.tick)
  }

  private draw(passed: number, seconds: number) {
    const pull = this.options.still ? 1 : 1 - Math.exp(-EASE * passed)
    for (const { stone, cap, lip, now, goal } of this.columns) {
      for (let part = 0; part < 3; part++) now[part]! += (goal[part]! - now[part]!) * pull
      stone.scale.y = now[0]
      lip.position.y = now[0]
      lip.scale.y = now[2]
      cap.position.y = now[0] + now[2]
      cap.scale.y = now[1]
    }
    this.moveBall(passed)
    if (!this.options.still) {
      this.well.rotation.y += (Math.sin(seconds * 0.16) * 0.22 + this.lookX * 0.5 - this.well.rotation.y) * Math.min(1, passed * 2)
      this.camera.position.y += (HEIGHT - this.lookY * 1.4 - this.camera.position.y) * Math.min(1, passed * 2)
    }
    this.camera.lookAt(new Vector3(0, 1.15, 0))
    this.renderer.render(this.scene, this.camera)
  }

  private moveBall(passed: number) {
    const count = this.columns.length
    if (count === 0) return
    let at: number
    if (this.options.walk && !this.options.still) {
      this.walked = (this.walked + passed / HOP_SECONDS) % (count + 2)
      at = Math.min(this.walked, count)
    } else {
      const next = this.steps.findIndex((step) => !step.paid)
      at = next === -1 ? count : next
    }
    const from = Math.min(Math.floor(at), count)
    const hop = at - from
    const eased = hop * hop * (3 - 2 * hop)
    const here = this.top(from)
    const there = this.top(Math.min(from + 1, count))
    const angle = ((from + eased + 0.5) * TURN) / count
    const radius = (INNER + OUTER) / 2
    this.ball.position.set(Math.cos(angle) * radius, here + (there - here) * eased + 0.17 + Math.sin(Math.PI * hop) * 0.5,
      -Math.sin(angle) * radius)
  }

  private top(index: number): number {
    const column = this.columns[index]
    return column ? column.now[0] + column.now[1] + column.now[2] : 0
  }

  private resize() {
    const { clientWidth: width, clientHeight: height } = this.holder
    if (!width || !height) return
    this.renderer.setSize(width, height)
    this.camera.aspect = width / height
    this.camera.position.set(0, HEIGHT, DISTANCE * Math.max(1, FULL_VIEW / this.camera.aspect))
    this.camera.updateProjectionMatrix()
    this.draw(0, this.last / 1000)
    this.start()
  }
}
