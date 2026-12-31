import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import type { Application, AuditEvent, Checks, Eligibility, Fact, Loan, LoanDocument, Memo, MemoPoint, Outcome, Proposal, Reading, Verdict } from '../api/types'
import { useSession } from '../auth/session'
import { day, moment, plural, rupees, spoken, words } from '../lib/format'
import { useLoad } from '../lib/useLoad'
import { Button, ErrorNote, Facts, Fold, Loading, ReasonForm, Section, Status, useAction } from '../ui/parts'
import { Stages } from '../ui/Stages'

interface CaseFile {
  application: Application
  documents: LoanDocument[]
  eligibility: Eligibility | null
  checks: Checks | null
  memo: Memo | null
  proposal: Proposal | null
  history: AuditEvent[]
  loan: Loan | null
}

/** Everything staff know about one application, next to the one thing to do now. */
export function Case() {
  const { id = '' } = useParams()
  const { api } = useSession()
  const file = useLoad<CaseFile>(`case ${id}`, async () => {
    const [application, documents, eligibility, checks, memo, proposal, history, loan] = await Promise.all([
      api.application(id), api.documents(id), api.eligibility(id), api.checks(id), api.memo(id), api.proposal(id), api.history(id), api.loan(id),
    ])
    return { application, documents, eligibility, checks, memo, proposal, history, loan }
  })
  return (
    <Loading {...file}>
      {(data) => (
        <>
          <div className="title">
            <div>
              <h1>{data.application.businessName}</h1>
              <p>
                {rupees(data.application.requestedAmount)} {spoken(data.application.requestedAmount) && `(${spoken(data.application.requestedAmount)})`} over{' '}
                {plural(data.application.tenorMonths, 'month')}
              </p>
            </div>
            <Status of={data.application.status} />
          </div>
          <Stages application={data.application.status} loan={data.loan?.status} />
          <div className="case">
            <div>
              <Section title="Application">
                <Facts rows={[
                  ['Type', words(data.application.businessType)], ['Operating since', day(data.application.operatingSince)],
                  ['Declared yearly turnover', rupees(data.application.annualTurnover)], ['Purpose', data.application.purpose],
                ]} />
              </Section>
              <Rules check={data.eligibility} />
              <Documents file={data} reload={file.reload} />
              <ChecksSection file={data} reload={file.reload} />
              <MemoSection file={data} reload={file.reload} />
              <History events={data.history} />
            </div>
            <aside><NextStep file={data} reload={file.reload} /></aside>
          </div>
        </>
      )}
    </Loading>
  )
}

function NextStep({ file, reload }: { file: CaseFile; reload: () => Promise<void> }) {
  const { api, roles, userId } = useSession()
  const { busy, error, run } = useAction()
  const { id, status } = file.application
  const analyst = roles.includes('ANALYST')
  const approver = roles.includes('APPROVER')
  const { proposal, loan } = file
  const then = (name: string, action: () => Promise<unknown>) => void run(name, async () => { await action(); await reload() })
  return (
    <div className="next">
      <h2>Next step</h2>
      <ErrorNote error={error} />
      {status === 'SUBMITTED' && (analyst
        ? <><p>Nobody is working on this yet.</p><Button busy={busy !== null} onClick={() => then('start', () => api.startReview(id))}>Start review</Button></>
        : <p>Waiting for an analyst to start the review.</p>)}
      {status === 'IN_REVIEW' && (analyst
        ? (
          <>
            <p>Study the case, then propose a decision. A second person has to confirm it.</p>
            <ReasonForm label="Your reason" busy={busy}
              actions={[{ name: 'APPROVE', text: 'Propose approval' }, { name: 'REJECT', text: 'Propose rejection', look: 'danger' }]}
              onSend={(outcome, reason) => then(outcome, () => api.propose(id, outcome as Outcome, reason))} />
            {file.eligibility?.eligible === false && <small>An application that breaks a rule cannot be approved.</small>}
          </>
        )
        : <p>An analyst is studying this application.</p>)}
      {status === 'DECISION_PROPOSED' && proposal && (
        <>
          <p><strong>Proposed: {proposal.outcome === 'APPROVE' ? 'approve' : 'reject'}</strong></p>
          <blockquote>{proposal.reason}<cite>{proposal.proposedBy === userId ? 'You' : 'The analyst'}, {moment(proposal.proposedAt)}</cite></blockquote>
          {proposal.proposedBy === userId ? <p>Someone else has to check your proposal.</p>
            : approver
              ? <ReasonForm label="What you checked" busy={busy}
                  actions={[{ name: 'CONFIRM', text: `Confirm: ${proposal.outcome === 'APPROVE' ? 'approve' : 'reject'}` }, { name: 'RETURN', text: 'Send back', look: 'quiet' }]}
                  onSend={(verdict, reason) => then(verdict, () => api.review(id, proposal.id, verdict as Verdict, reason))} />
              : <p>Waiting for an approver.</p>}
        </>
      )}
      {status === 'APPROVED' && (loan
        ? (
          <>
            <p>The borrower accepted the offer.</p>
            <Status of={loan.status} />
            <Link className="button quiet" to={`/app/desk/${id}/loan`}>Open the loan</Link>
            {loan.status === 'DISBURSEMENT_FAILED' && approver && (
              <Button busy={busy !== null} onClick={() => then('retry', () => api.retryPayout(loan.id))}>Try the payout again</Button>
            )}
          </>
        )
        : <p>Approved. Waiting for the borrower to accept the offer.</p>)}
      {(status === 'REJECTED' || status === 'WITHDRAWN') && <p>Nothing. This case is closed.</p>}
    </div>
  )
}

function Rules({ check }: { check: Eligibility | null }) {
  return (
    <Section title="Policy rules" aside={check && <small>Policy {check.policyVersion}, {moment(check.checkedAt)}</small>}>
      {!check ? <p className="empty">Checked when the review starts.</p>
        : check.eligible ? <p className="note good">Meets every rule.</p>
        : <ul className="note bad list">{check.failedRules.map((rule) => <li key={rule}>{words(rule)}</li>)}</ul>}
    </Section>
  )
}

function Documents({ file, reload }: { file: CaseFile; reload: () => Promise<void> }) {
  const { api, roles } = useSession()
  const { busy, error, run } = useAction()
  const [byHand, setByHand] = useState<Record<string, string>>({})
  const { id, status } = file.application
  const download = async (documentId: string) => {
    const address = URL.createObjectURL(await api.documentFile(id, documentId))
    const link = Object.assign(document.createElement('a'), { href: address, download: `${documentId}.pdf` })
    link.click()
    setTimeout(() => URL.revokeObjectURL(address), 1000)
  }
  return (
    <Section title="Documents">
      <ErrorNote error={error} />
      {file.documents.length === 0 && <p className="empty">The applicant has not uploaded any.</p>}
      {file.documents.map((one) => (
        <article key={one.id} className="document">
          <header>
            <div><h3>{words(one.kind)}</h3><small>{plural(one.pages, 'page')}, sent {day(one.uploadedAt)}{!one.hasText && ', a scan'}</small></div>
            <div className="row">
              <Button look="quiet" busy={busy === `open ${one.id}`} onClick={() => run(`open ${one.id}`, () => download(one.id))}>Download</Button>
              {status === 'IN_REVIEW' && roles.includes('ANALYST') && !one.reading && (
                <Button look="quiet" busy={busy === one.id} onClick={() => run(one.id, async () => {
                  const result = await api.analyse(id, one.id)
                  if (result.status === 'MANUAL') setByHand((old) => ({ ...old, [one.id]: result.reason ?? '' }))
                  await reload()
                })}>Let AI read it</Button>
              )}
            </div>
          </header>
          {byHand[one.id] !== undefined && <p className="note">Please read this one yourself. {byHand[one.id]}.</p>}
          {one.reading && <ReadingTable reading={one.reading} />}
        </article>
      ))}
    </Section>
  )
}

function ReadingTable({ reading }: { reading: Reading }) {
  const show = (name: string, value: string) =>
    /BALANCE|CREDITS|DEBITS|TURNOVER/.test(name) ? rupees(value) : /START|END|DATE/.test(name) ? day(value) : value
  return (
    <>
      <Fold summary={`${plural(reading.fields.length, 'value')} found by AI`}>
        <div className="scroll">
          <table>
            <thead><tr><th>Found by AI</th><th>Value</th><th>Words in the document</th></tr></thead>
            <tbody>
              {reading.fields.map((field) => (
                <tr key={field.name}>
                  <td>{words(field.name)}</td><td>{show(field.name, field.value)}</td>
                  <td><q>{field.quote}</q><small>{field.page.replace('-', ' ')}</small></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Fold>
      {reading.missing.length > 0 && <p className="note">Not found: {reading.missing.map(words).join(', ')}.</p>}
      {reading.warnings.map((warning) => <p key={warning} className="note bad">{warning}.</p>)}
    </>
  )
}

function ChecksSection({ file, reload }: { file: CaseFile; reload: () => Promise<void> }) {
  const { api, roles } = useSession()
  const { busy, error, run } = useAction()
  const { checks } = file
  const { identity = [], cashFlow = [], signals = [], related = [] } = checks?.findings ?? {}
  const all = [...signals, ...cashFlow, ...identity]
  const concerns = all.filter((fact) => fact.kind === 'CONCERN')
  const rest = all.filter((fact) => fact.kind !== 'CONCERN')
  const canRun = file.application.status === 'IN_REVIEW' && roles.includes('ANALYST')
  return (
    <Section title="Checks" aside={canRun && (
      <Button look="quiet" busy={busy !== null} onClick={() => run('checks', async () => {
        await api.runChecks(file.application.id)
        await reload()
      })}>{checks ? 'Check again' : 'Run the checks'}</Button>
    )}>
      <ErrorNote error={error} />
      {!checks ? <p className="empty">Compares names and tax numbers, follows every bank transaction and looks for signs of a changed document.</p> : (
        <>
          {concerns.length > 0 ? <FactList facts={concerns} /> : <p className="empty">No warning signs in what could be checked.</p>}
          {related.length > 0 && (
            <p>
              Compare with{' '}
              {related.map((other, index) => (
                <span key={other}>{index > 0 && ', '}<Link to={`/app/desk/${other}`}>application {other.slice(0, 8)}</Link></span>
              ))}
            </p>
          )}
          {cashFlow.length === 0 && <p className="note">There is no readable bank statement.</p>}
          {checks.analysis ? (
            <div className="memo">
              <p className="lead">{checks.analysis.summary}</p>
              <div className="columns">
                <Points title="What the figures show" points={checks.analysis.findings} />
                <Points title="To ask" points={checks.analysis.questions} />
              </div>
              <small>Written by AI from the figures above. It does not decide anything.</small>
            </div>
          ) : cashFlow.length > 0 && <p className="note">No AI explanation. {checks.noAnalysis}.</p>}
          {rest.length > 0 && <Fold summary={plural(rest.length, 'other finding')}><FactList facts={rest} /></Fold>}
          <small>Checked {moment(checks.createdAt)}. A warning sign can have an honest reason, so a person decides.</small>
        </>
      )}
    </Section>
  )
}

function FactList({ facts }: { facts: Fact[] }) {
  return (
    <ul className="fact-list">
      {facts.map((fact) => <li key={fact.id} className={fact.kind.toLowerCase()}>{fact.text}</li>)}
    </ul>
  )
}

function MemoSection({ file, reload }: { file: CaseFile; reload: () => Promise<void> }) {
  const { api, roles } = useSession()
  const { busy, error, run } = useAction()
  const [fresh, setFresh] = useState<Memo | null>(null)
  const memo = fresh ?? file.memo
  const risky = memo?.facts.filter((fact) => fact.kind === 'CONCERN').length ?? 0
  const canDraft = file.application.status === 'IN_REVIEW' && roles.includes('ANALYST')
  return (
    <Section title="Facts and memo" aside={canDraft && (
      <Button look="quiet" busy={busy !== null} onClick={() => run('memo', async () => {
        setFresh(await api.draftMemo(file.application.id))
        await reload()
      })}>{memo ? 'Collect again' : 'Collect the facts'}</Button>
    )}>
      <ErrorNote error={error} />
      {!memo && !error && <p className="empty">Compares what the applicant said with the documents and the rules.</p>}
      {memo?.status === 'FACTS_ONLY' && <p className="note">These are the facts without an AI memo. {memo.reason}.</p>}
      {memo?.memo && (
        <div className="memo">
          <p className="lead">{memo.memo.summary}</p>
          <div className="columns">
            <Points title="Strengths" points={memo.memo.strengths} />
            <Points title="Risks" points={memo.memo.risks} />
            <Points title="To ask" points={memo.memo.questions} />
          </div>
          <small>Drafted by AI from the facts below. It does not decide anything.</small>
        </div>
      )}
      {memo && (
        <Fold open={!memo.memo} summary={`${plural(memo.facts.length, 'fact')}${risky > 0 ? `, ${risky} to look at` : ''}`}>
          <FactList facts={memo.facts} />
        </Fold>
      )}
    </Section>
  )
}

function Points({ title, points }: { title: string; points: MemoPoint[] }) {
  return (
    <div>
      <h3>{title}</h3>
      {points.length === 0 ? <p className="empty">None</p>
        : <ul>{points.map((point) => <li key={point.text}>{point.text}</li>)}</ul>}
    </div>
  )
}

function History({ events }: { events: AuditEvent[] }) {
  const { userId } = useSession()
  const who = (actor: string) => (actor === userId ? 'you' : actor.startsWith('system:') ? 'the system' : `user ${actor.slice(0, 8)}`)
  return (
    <Section title="History" aside={<small>Cannot be changed</small>}>
      <Fold summary={plural(events.length, 'event')}>
        <ol className="history">
          {events.map((event, index) => (
            <li key={index}><span>{words(event.action)}</span><small>{who(event.actorId)}, {moment(event.occurredAt)}</small></li>
          ))}
        </ol>
      </Fold>
    </Section>
  )
}
