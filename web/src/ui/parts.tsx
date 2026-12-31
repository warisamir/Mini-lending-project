import { useId, useState, type ButtonHTMLAttributes, type ReactNode } from 'react'
import { ApiError } from '../api/client'
import type { ApplicationStatus, LoanStatus } from '../api/types'
import { words } from '../lib/format'

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  look?: 'main' | 'quiet' | 'danger'
  busy?: boolean
}

export function Button({ look = 'main', busy = false, disabled, children, ...rest }: ButtonProps) {
  return (
    <button type="button" {...rest} className={`button ${look}`} disabled={disabled || busy} aria-busy={busy}>
      {children}
    </button>
  )
}

/** Runs one action at a time and keeps the server's reason when it is refused. */
export function useAction() {
  const [busy, setBusy] = useState<string | null>(null)
  const [error, setError] = useState<ApiError | null>(null)
  const run = async (name: string, action: () => Promise<unknown>) => {
    setBusy(name)
    setError(null)
    try {
      await action()
      return true
    } catch (cause) {
      setError(ApiError.of(cause))
      return false
    } finally {
      setBusy(null)
    }
  }
  return { busy, error, run }
}

export function ErrorNote({ error }: { error?: ApiError | null }) {
  if (!error) return null
  return (
    <div className="note bad" role="alert">
      {error.message}
      {error.fields.length > 0 && (
        <ul>{error.fields.map((one) => <li key={one.field}>{words(one.field.replace(/.*\./, '').replace(/([A-Z])/g, '_$1'))} {one.message}</li>)}</ul>
      )}
    </div>
  )
}

/** The three states of anything that loads. */
export function Loading<T>({ data, error, children }: { data?: T; error?: ApiError; children: (data: T) => ReactNode }) {
  if (error) return <ErrorNote error={error} />
  if (data === undefined) return <p className="waiting" role="status">Loading…</p>
  return <>{children(data)}</>
}

const TONES: Record<ApplicationStatus | LoanStatus, string> = {
  DRAFT: 'plain', SUBMITTED: 'active', IN_REVIEW: 'active', DECISION_PROPOSED: 'active', APPROVED: 'good',
  REJECTED: 'bad', WITHDRAWN: 'plain', AWAITING_DISBURSEMENT: 'active', DISBURSEMENT_FAILED: 'bad', ACTIVE: 'good',
  CLOSED: 'good',
}

export function Status({ of }: { of: ApplicationStatus | LoanStatus }) {
  return <span className={`status ${TONES[of]}`}>{words(of)}</span>
}

export function Section({ title, aside, children }: { title: string; aside?: ReactNode; children: ReactNode }) {
  const id = useId()
  return (
    <section className="section" aria-labelledby={id}>
      <header>
        <h2 id={id}>{title}</h2>
        {aside}
      </header>
      {children}
    </section>
  )
}

export function Facts({ rows }: { rows: [string, ReactNode][] }) {
  return (
    <dl className="facts">
      {rows.map(([name, value]) => <div key={name}><dt>{name}</dt><dd>{value}</dd></div>)}
    </dl>
  )
}

/** Details that most readers do not need at first. The summary must say when something inside needs a look. */
export function Fold({ summary, open = false, children }: { summary: string; open?: boolean; children: ReactNode }) {
  return (
    <details className="fold" open={open}>
      <summary>{summary}</summary>
      {children}
    </details>
  )
}

/** Asks for a written reason before something that is recorded for good. */
export function ReasonForm({ label, actions, busy, onSend }: {
  label: string
  actions: { name: string; text: string; look?: ButtonProps['look'] }[]
  busy: string | null
  onSend: (action: string, reason: string) => void
}) {
  const [reason, setReason] = useState('')
  const empty = reason.trim() === ''
  return (
    <div className="reason">
      <label>
        {label}
        <textarea value={reason} maxLength={500} rows={3} onChange={(event) => setReason(event.target.value)} />
      </label>
      <div className="row">
        {actions.map((action) => (
          <Button key={action.name} look={action.look} disabled={empty || busy !== null} busy={busy === action.name}
            onClick={() => onSend(action.name, reason.trim())}>{action.text}</Button>
        ))}
      </div>
    </div>
  )
}
