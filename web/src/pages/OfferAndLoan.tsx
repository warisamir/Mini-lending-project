import { Link } from 'react-router-dom'
import { useEffect, useMemo, useRef, useState } from 'react'
import type { Application, Offer, Statement } from '../api/types'
import { useSession } from '../auth/session'
import { day, plural, rupees, spoken } from '../lib/format'
import { useLoad } from '../lib/useLoad'
import { Button, ErrorNote, Facts, Loading, Section, Status, useAction } from '../ui/parts'

const LOOK_AGAIN_MS = 1500
const LOOKS = 20

export function OfferAndLoan({ application, onLoanChange }: { application: Application; onLoanChange: () => Promise<void> }) {
  const { api } = useSession()
  const both = useLoad(`offer ${application.id}`, async () => {
    const [offer, loan] = await Promise.all([api.offer(application.id), api.loan(application.id)])
    return { offer, loan }
  })
  return (
    <Loading {...both}>
      {({ offer, loan }) => !offer
        ? <p className="note">There is no offer for this application.</p>
        : loan
          ? (
            <Section title="Your loan">
              <LoanSummary loanId={loan.id} offer={offer} onChange={onLoanChange} />
              <Link to={`/app/applications/${application.id}/loan`}>Schedule, transactions, contract and product</Link>
            </Section>
          )
        : <OfferView applicationId={application.id} offer={offer} onAccepted={both.reload} />}
    </Loading>
  )
}

function OfferView({ applicationId, offer, onAccepted }: {
  applicationId: string
  offer: Offer
  onAccepted: () => Promise<void>
}) {
  const { api } = useSession()
  const { busy, error, run } = useAction()
  const [read, setRead] = useState(false)
  const expired = new Date(offer.expiresAt) < new Date()
  return (
    <Section title="Your offer" aside={<small>{expired ? 'Expired' : 'Open until'} {day(offer.expiresAt)}</small>}>
      <div className="offer">
        <div className="offer-words">
          <p className="huge">{rupees(offer.instalment)}<small>a month for {plural(offer.tenorMonths, 'month')}</small></p>
          <Facts rows={[
            ['Loan', `${rupees(offer.loanAmount)} ${spoken(offer.loanAmount) && `(${spoken(offer.loanAmount)})`}`],
            ['Fee', rupees(offer.processingFee)], ['Tax on the fee', rupees(offer.taxOnFee)],
            ['You receive', rupees(offer.netDisbursed)], ['Interest rate', `${offer.annualInterestRate}% a year`],
            ['Yearly cost with all charges (APR)', `${offer.annualPercentageRate}%`],
            ['Interest in all', rupees(offer.totalInterest)], ['You repay in all', rupees(offer.totalRepayable)],
            ['Time to change your mind', plural(offer.coolingOffDays, 'day')], ['Complaints', offer.grievanceContact],
          ]} />
        </div>
      </div>
      <details>
        <summary>All {offer.schedule.length} instalments</summary>
        <div className="scroll">
          <table>
            <thead><tr><th>Month</th><th>Loan part</th><th>Interest</th><th>You pay</th></tr></thead>
            <tbody>
              {offer.schedule.map((part) => (
                <tr key={part.number}>
                  <td>{part.number}</td><td>{rupees(part.principal)}</td><td>{rupees(part.interest)}</td><td>{rupees(part.total)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
      {!expired && (
        <div className="accept">
          <label>
            <input type="checkbox" checked={read} onChange={(event) => setRead(event.target.checked)} />
            I have read these key facts and I agree to repay {rupees(offer.totalRepayable)}.
          </label>
          <ErrorNote error={error} />
          <Button disabled={!read} busy={busy !== null}
            onClick={() => run('accept', async () => { await api.accept(applicationId, offer.offerId); await onAccepted() })}>
            Accept the loan
          </Button>
        </div>
      )}
    </Section>
  )
}

/** What is owed now. Only the borrower gets the button to pay. */
export function LoanSummary({ loanId, offer, staff = false, onChange }: {
  loanId: string
  offer: Offer
  staff?: boolean
  onChange: () => Promise<void>
}) {
  const { api } = useSession()
  const statement = useLoad(`loan ${loanId}`, () => api.statement(loanId))
  const { data, reload } = statement
  const known = useRef<string>(undefined)
  useEffect(() => {
    if (known.current && known.current !== data?.status) void onChange()
    known.current = data?.status
  }, [data?.status, onChange])
  // The payout, the schedule and each payment reach the loan a moment later.
  const [expecting, setExpecting] = useState<string | null>(null)
  const looks = useRef(0)
  const waiting = data?.status === 'AWAITING_DISBURSEMENT' || (data?.status === 'ACTIVE' && !data.accountId) || (expecting !== null && data?.totalPaid === expecting)
  useEffect(() => {
    if (!waiting) {
      looks.current = 0
      return
    }
    const timer = setInterval(() => {
      looks.current += 1
      if (looks.current > LOOKS) clearInterval(timer)
      else void reload()
    }, LOOK_AGAIN_MS)
    return () => clearInterval(timer)
  }, [waiting, reload])
  return (
    <Loading {...statement}>
      {(loan) => <LoanDetails loan={loan} offer={offer} staff={staff} waiting={waiting} onPaid={async () => {
        setExpecting(loan.totalPaid)
        await reload()
      }} />}
    </Loading>
  )
}

function LoanDetails({ loan, offer, staff, waiting, onPaid }: {
  loan: Statement
  offer: Offer
  staff: boolean
  waiting: boolean
  onPaid: () => Promise<void>
}) {
  const { api } = useSession()
  const { busy, error, run } = useAction()
  const paid = loan.instalments.filter((part) => part.paid).length
  const next = loan.instalments.find((part) => !part.paid)
  const toPay = next ? (Number(next.amount) - Number(next.received)).toFixed(2) : '0.00'
  // One key for one instalment: pressing again after a lost answer cannot take the money twice.
  const key = useMemo(() => crypto.randomUUID(), [next?.number, loan.totalPaid])
  return (
    <div className="offer-words">
      <Status of={loan.status} />
      <p className="huge">{rupees(loan.principalOutstanding)}<small>still owed, before interest</small></p>
      <progress value={paid} max={offer.tenorMonths} aria-label="Instalments paid" />
      {loan.daysPastDue > 0 && <p className="note bad">A payment is {plural(loan.daysPastDue, 'day')} late.</p>}
      {loan.status === 'AWAITING_DISBURSEMENT' && <p className="note" role="status">The money is on its way. This page updates by itself.</p>}
      {loan.status === 'ACTIVE' && !loan.accountId && <p className="note" role="status">The money is paid out. Your repayment schedule is being made.</p>}
      {loan.status === 'DISBURSEMENT_FAILED' && (
        <p className="note bad">The payout did not go through. {staff ? 'An approver can try again from the review page.' : 'Our staff will try again.'}</p>
      )}
      {loan.status === 'CLOSED' && <p className="note good">Fully repaid. {staff ? 'Nothing is owed.' : 'You owe nothing.'}</p>}
      <Facts rows={[
        ['Paid so far', rupees(loan.totalPaid)], ['Instalments paid', `${paid} of ${offer.tenorMonths}`],
        ...(next ? [['Next due', `${rupees(toPay)} on ${day(next.dueOn)}`] as [string, string]] : []),
      ]} />
      <ErrorNote error={error} />
      {!staff && loan.status === 'ACTIVE' && next && (
        <Button busy={busy !== null || waiting}
          onClick={() => run('pay', async () => { await api.repay(loan.id, toPay, key); await onPaid() })}>
          {waiting ? 'Payment on its way…' : `Pay ${rupees(toPay)} (simulated)`}
        </Button>
      )}
    </div>
  )
}
