import { useState } from 'react'
import { Link } from 'react-router-dom'
import type { ApplicationStatus } from '../api/types'
import { useSession } from '../auth/session'
import { moment, rupees, words } from '../lib/format'
import { useLoad } from '../lib/useLoad'
import { Button, Loading, Status } from '../ui/parts'

const FILTERS: { text: string; of: ApplicationStatus[] }[] = [
  { text: 'To do', of: ['SUBMITTED', 'IN_REVIEW', 'DECISION_PROPOSED'] },
  { text: 'Decided', of: ['APPROVED', 'REJECTED'] },
  { text: 'Withdrawn', of: ['WITHDRAWN'] },
]
const PAGE_SIZE = 50

export function Desk() {
  const { api } = useSession()
  const [page, setPage] = useState(0)
  const [filter, setFilter] = useState(FILTERS[0]!)
  const list = useLoad(`desk ${page}`, () => api.applications(page, PAGE_SIZE))
  return (
    <>
      <div className="title">
        <h1>Review desk</h1>
        <div className="tabs" role="group" aria-label="Show">
          {FILTERS.map((one) => (
            <button type="button" key={one.text} aria-pressed={one === filter} onClick={() => setFilter(one)}>{one.text}</button>
          ))}
        </div>
      </div>
      <Loading {...list}>
        {({ items, total }) => {
          const shown = items.filter((item) => filter.of.includes(item.status))
          return (
            <>
              {shown.length === 0
                ? <p className="empty">Nothing here{total > PAGE_SIZE ? ' on this page' : ''}.</p>
                : (
                  <div className="scroll">
                    <table className="queue">
                      <thead><tr><th>Business</th><th>Asks for</th><th>Months</th><th>Status</th><th>Last change</th></tr></thead>
                      <tbody>
                        {shown.map((item) => (
                          <tr key={item.id}>
                            <td><Link to={`/app/desk/${item.id}`}>{item.businessName}</Link><small>{words(item.businessType)}</small></td>
                            <td>{rupees(item.requestedAmount)}</td>
                            <td>{item.tenorMonths}</td>
                            <td><Status of={item.status} /></td>
                            <td>{moment(item.updatedAt)}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              {total > PAGE_SIZE && (
                <div className="row">
                  <Button look="quiet" disabled={page === 0} onClick={() => setPage(page - 1)}>Newer</Button>
                  <Button look="quiet" disabled={(page + 1) * PAGE_SIZE >= total} onClick={() => setPage(page + 1)}>Older</Button>
                </div>
              )}
            </>
          )
        }}
      </Loading>
    </>
  )
}
