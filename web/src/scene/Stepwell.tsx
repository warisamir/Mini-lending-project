import { useEffect, useRef, useState } from 'react'
import type { PlanStep } from '../lib/plan'
import type { StepwellScene } from './StepwellScene'

interface Props {
  steps: PlanStep[]
  largest: number
  walk?: boolean
  /** Says in words what the picture shows. */
  label: string
}

/** Loads the 3D library only when a picture is really drawn. Without WebGL, flat bars show the same plan. */
export function Stepwell({ steps, largest, walk = false, label }: Props) {
  const holder = useRef<HTMLDivElement>(null)
  const scene = useRef<StepwellScene>(null)
  const newest = useRef(steps)
  const [flat, setFlat] = useState(false)
  newest.current = steps

  useEffect(() => {
    let gone = false
    const still = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? true
    import('./StepwellScene')
      .then(({ StepwellScene: Scene }) => {
        if (gone || !holder.current) return
        scene.current = new Scene(holder.current, { largest, still, walk })
        scene.current.show(newest.current)
      })
      .catch(() => !gone && setFlat(true))
    return () => {
      gone = true
      scene.current?.dispose()
      scene.current = null
    }
  }, [largest, walk])

  useEffect(() => scene.current?.show(steps), [steps])

  return (
    <div className="stepwell" role="img" aria-label={label}>
      {flat ? <FlatSteps steps={steps} /> : <div className="stepwell-canvas" ref={holder} />}
    </div>
  )
}

function FlatSteps({ steps }: { steps: PlanStep[] }) {
  const tallest = steps[0]?.balance ?? 1
  return (
    <svg viewBox={`0 0 ${steps.length * 10} 100`} preserveAspectRatio="none" className="stepwell-flat">
      {steps.map((step, index) => (
        <g key={index} transform={`translate(${index * 10} 0)`}>
          <rect x="0.5" width="9" y={100 - (step.balance / tallest) * 90} height={(step.balance / tallest) * 90} className="flat-stone" />
          <rect x="0.5" width="9" y={100 - (step.balance / tallest) * 90} height={(step.principal / tallest) * 90}
            className={step.paid ? 'flat-paid' : 'flat-cap'} />
        </g>
      ))}
    </svg>
  )
}
