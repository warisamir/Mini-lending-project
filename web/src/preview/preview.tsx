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
      <span>Preview with made-up data. Look as:</span>
      {PEOPLE.map((one) => (
        <button type="button" key={one.role} aria-pressed={one.role === person().role}
          onClick={() => { sessionStorage.setItem(WHO, one.role); window.location.assign('/app') }}>{one.name}</button>
      ))}
      <button type="button" onClick={() => { sessionStorage.removeItem(KEEP); window.location.reload() }}>Start over</button>
    </div>
  )
}
