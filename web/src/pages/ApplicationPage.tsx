import { useState } from 'react'
import { useParams } from 'react-router-dom'
import { DOCUMENT_KINDS, type Application, type ApplicationStatus, type DocumentKind, type Loan } from '../api/types'
import { useSession } from '../auth/session'
import { day, plural, rupees, words } from '../lib/format'
import { isGranted, NOTICES, NOTICE_VERSION } from '../lib/notices'
import { useLoad } from '../lib/useLoad'
import { Button, ErrorNote, Facts, Loading, Section, Status, useAction } from '../ui/parts'
import { Stages } from '../ui/Stages'
import { ApplicationForm } from './ApplicationForm'
import { OfferAndLoan } from './OfferAndLoan'

const NEXT: Partial<Record<ApplicationStatus, string>> = {
  SUBMITTED: 'An analyst will pick this up. You can still add documents.',
  IN_REVIEW: 'An analyst is studying your application. You can still add documents.',
  DECISION_PROPOSED: 'A decision is proposed. A second person has to confirm it.',
  REJECTED: 'We cannot offer this loan. You may apply again when something has changed.',
  WITHDRAWN: 'You withdrew this application.',
}
const MAX_BYTES = 5 * 1024 * 1024

export function ApplicationPage() {
  const { id = '' } = useParams()
  const { api } = useSession()
  const file = useLoad(id, async () => {
    const [application, loan] = await Promise.all([api.application(id), api.loan(id)])
    return { application, loan }
  })
  return (
    <Loading {...file}>
      {({ application, loan }) => <Details application={application} loan={loan} reload={file.reload} />}
    </Loading>
  )
}

function Details({ application, loan, reload }: { application: Application; loan: Loan | null; reload: () => Promise<void> }) {
  const { api } = useSession()
  const { id, status } = application
  const { busy, error, run } = useAction()
  const [leaving, setLeaving] = useState(false)
  const open = ['DRAFT', 'SUBMITTED', 'IN_REVIEW', 'DECISION_PROPOSED'].includes(status)
  return (
    <>
      <div className="title">
        <div>
          <h1>{application.businessName}</h1>
          <p>{rupees(application.requestedAmount)} over {plural(application.tenorMonths, 'month')}</p>
        </div>
        <Status of={status} />
      </div>
      <Stages application={status} loan={loan?.status} />
      {NEXT[status] && <p className="lead">{NEXT[status]}</p>}
      {status === 'APPROVED' && <OfferAndLoan application={application} onLoanChange={reload} />}
      {status === 'DRAFT'
        ? (
          <Section title="Your business and the loan">
            <ApplicationForm start={application} action="Save changes"
              onSave={async (details) => { await api.edit(id, application.version, details); await reload() }} />
          </Section>
        )
        : (
          <Section title="What you told us">
            <Facts rows={[
              ['Type', words(application.businessType)], ['Operating since', day(application.operatingSince)],
              ['Yearly turnover', rupees(application.annualTurnover)], ['Purpose', application.purpose],
            ]} />
          </Section>
        )}
      <Documents id={id} open={status !== 'DECISION_PROPOSED' && open} />
      <Permissions id={id} draft={status === 'DRAFT'} onChange={reload} />
      <ErrorNote error={error} />
      {open && (
        <div className="row">
          {status === 'DRAFT' && (
            <Button busy={busy === 'send'} onClick={() => run('send', async () => { await api.submit(id); await reload() })}>
              Send application
            </Button>
          )}
          {leaving
            ? (
              <>
                <Button look="danger" busy={busy === 'withdraw'}
                  onClick={() => run('withdraw', async () => { await api.withdraw(id); await reload() })}>
                  Yes, withdraw for good
                </Button>
                <Button look="quiet" onClick={() => setLeaving(false)}>Keep it</Button>
              </>
            )
            : <Button look="quiet" onClick={() => setLeaving(true)}>Withdraw application</Button>}
        </div>
      )}
    </>
  )
}

function Documents({ id, open }: { id: string; open: boolean }) {
  const { api } = useSession()
  const documents = useLoad(`documents ${id}`, () => api.documents(id))
  const { busy, error, run } = useAction()
  const [tooLarge, setTooLarge] = useState(false)
  const send = (kind: DocumentKind, file: File | undefined) => {
    if (!file) return
    setTooLarge(file.size > MAX_BYTES)
    if (file.size <= MAX_BYTES) void run(kind, async () => { await api.upload(id, kind, file); await documents.reload() })
  }
  return (
    <Section title="Documents" aside={<small>PDF, up to 5 MB each. Stored encrypted.</small>}>
      <ErrorNote error={error} />
      {tooLarge && <p className="note bad" role="alert">This file is larger than 5 MB.</p>}
      <Loading {...documents}>
        {(items) => (
          <ul className="uploads">
            {DOCUMENT_KINDS.map((kind) => {
              const sent = items.filter((item) => item.kind === kind)
              return (
                <li key={kind}>
                  <div>
                    <strong>{words(kind)}</strong>
                    {sent.map((item) => (
                      <small key={item.id}>
                        Sent {day(item.uploadedAt)}, {plural(item.pages, 'page')}
                        {!item.hasText && '. This is a scan, so a person will read it'}
                      </small>
                    ))}
                  </div>
                  {open && (
                    <label className="button quiet">
                      {busy === kind ? 'Sending…' : sent.length > 0 ? 'Add another' : 'Choose file'}
                      <input type="file" accept="application/pdf" className="hidden-input" disabled={busy !== null}
                        aria-label={`Upload ${words(kind)}`}
                        onChange={(event) => { send(kind, event.target.files?.[0]); event.target.value = '' }} />
                    </label>
                  )}
                </li>
              )
            })}
          </ul>
        )}
      </Loading>
    </Section>
  )
}

function Permissions({ id, draft, onChange }: { id: string; draft: boolean; onChange: () => Promise<void> }) {
  const { api } = useSession()
  const history = useLoad(`consents ${id}`, () => api.consents(id))
  const { busy, error, run } = useAction()
  return (
    <Section title="Your permissions" aside={draft ? <small>The first two are needed to send the application.</small> : undefined}>
      <ErrorNote error={error} />
      <Loading {...history}>
        {(entries) => (
          <ul className="permissions">
            {NOTICES.map(({ purpose, title, text, required }) => {
              const granted = isGranted(entries, purpose)
              return (
                <li key={purpose}>
                  <label>
                    <input type="checkbox" checked={granted} disabled={busy !== null}
                      onChange={() => run(purpose, async () => {
                        await api.consent(id, purpose, granted ? 'REVOKED' : 'GRANTED', NOTICE_VERSION)
                        await Promise.all([history.reload(), onChange()])
                      })} />
                    <span><strong>{title}</strong>{!required && <em>Your choice</em>}<small>{text}</small></span>
                  </label>
                </li>
              )
            })}
          </ul>
        )}
      </Loading>
    </Section>
  )
}
