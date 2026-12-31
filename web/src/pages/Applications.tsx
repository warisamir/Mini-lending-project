import { Link, useNavigate } from 'react-router-dom'
import { useSession } from '../auth/session'
import { day, plural, rupees } from '../lib/format'
import { useLoad } from '../lib/useLoad'
import { Loading, Status } from '../ui/parts'
import { ApplicationForm } from './ApplicationForm'

export function Applications() {
  const { api } = useSession()
  const list = useLoad('applications', () => api.applications())
  return (
    <>
      <div className="title">
        <h1>My applications</h1>
        <Link className="button main" to="/app/applications/new">New application</Link>
      </div>
      <Loading {...list}>
        {({ items }) => items.length === 0
          ? <p className="empty">You have not applied yet. An application takes about ten minutes, and you can save it as a draft.</p>
          : (
            <ul className="entries">
              {items.map((item) => (
                <li key={item.id}>
                  <Link to={`/app/applications/${item.id}`}>
                    <span><strong>{item.businessName}</strong><small>Started {day(item.createdAt)}</small></span>
                    <span>{rupees(item.requestedAmount)}<small>{plural(item.tenorMonths, 'month')}</small></span>
                    <Status of={item.status} />
                  </Link>
                </li>
              ))}
            </ul>
          )}
      </Loading>
    </>
  )
}

export function NewApplication() {
  const { api } = useSession()
  const go = useNavigate()
  return (
    <>
      <div className="title"><h1>Apply for a loan</h1></div>
      <p className="lead">This saves a draft. Nobody sees it until you send it.</p>
      <ApplicationForm action="Save and continue"
        onSave={async (details) => go(`/app/applications/${(await api.create(details)).id}`)} />
    </>
  )
}
