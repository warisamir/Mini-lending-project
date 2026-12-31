import { lendingApi } from '../api/lending'
import type { Role } from '../api/types'
import type { Session } from '../auth/session'
import { previewTransport, sampleStore, type Store } from './backend'

const PEOPLE: { role: Role; name: string }[] = [
  { role: 'APPLICANT', name: 'Borrower' }, { role: 'ANALYST', name: 'Analyst' },
  { role: 'APPROVER', name: 'Approver' }, { role: 'AI_OWNER', name: 'AI owner' },
]
const KEEP = 'preview-data'
const WHO = 'preview-role'

const person = () => PEOPLE.find((one) => one.role === sessionStorage.getItem(WHO)) ?? PEOPLE[0]!

export async function previewSignIn(): Promise<Session> {
  const { role, name } = person()
  const kept = sessionStorage.getItem(KEEP)
  const store = kept ? (JSON.parse(kept) as Store) : sampleStore()
  const userId = `preview-${role}`
  const keep = () => sessionStorage.setItem(KEEP, JSON.stringify(store))
  return {
    userId, name, roles: [role], api: lendingApi(previewTransport(store, userId, keep, 250)),
    signOut: () => window.location.assign('/'),
  }
}

export function PreviewBar() {
  return (
    <div className="preview-bar">
      <strong>Demo, not a real lender. Enter no real details.</strong>
      <label>
        View as{' '}
        <select value={person().role} onChange={(event) => { sessionStorage.setItem(WHO, event.target.value); window.location.assign('/app') }}>
          {PEOPLE.map((one) => <option key={one.role} value={one.role}>{one.name}</option>)}
        </select>
      </label>
      <button type="button" onClick={() => { sessionStorage.removeItem(KEEP); window.location.reload() }}>Start over</button>
    </div>
  )
}
