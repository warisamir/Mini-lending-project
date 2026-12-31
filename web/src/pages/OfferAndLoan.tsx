import { useEffect, useMemo, useRef, useState } from 'react'
import type { Application, Offer, Statement } from '../api/types'
import { useSession } from '../auth/session'
import { day, plural, rupees, spoken } from '../lib/format'
import { planOf, TERMS } from '../lib/plan'
import { useLoad } from '../lib/useLoad'
import { Stepwell } from '../scene/Stepwell'
import { Button, ErrorNote, Facts, Loading, Section, Status, useAction } from '../ui/parts'

const LOOK_AGAIN_MS = 1500
const LOOKS = 20

export function OfferAndLoan({ application }: { application: Application }) {
  const { api } = useSession()
  const both = useLoad(`offer ${application.id}`, async () => {
    const [offer, loan] = await Promise.all([api.offer(application.id), api.loan(application.id)])
    return { offer, loan }
  })
  return (
    <Loading {...both}>
      {({ offer, loan }) => !offer
        ? <p className="note">There is no offer for this application.</p>
        : loan ? <LoanView loanId={loan.id} offer={offer} />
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
  const steps = useMemo(() => planOf(offer.loanAmount, offer.schedule), [offer])
  const expired = new Date(offer.expiresAt) < new Date()
  return (
    <Section title="Your offer" aside={<small>{expired ? 'Expired' : 'Open until'} {day(offer.expiresAt)}</small>}>
      <div className="offer">
        <Stepwell steps={steps} largest={TERMS.maxAmount}
          label={`${plural(offer.tenorMonths, 'monthly step')} from ${rupees(offer.loanAmount)} down to zero`} />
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

function LoanView({ loanId, offer }: { loanId: string; offer: Offer }) {
  const { api } = useSession()
  const statement = useLoad(`loan ${loanId}`, () => api.statement(loanId))
  const { data, reload } = statement
  // The payout and each payment reach the loan a moment later.
  const [expecting, setExpecting] = useState<string | null>(null)
  const looks = useRef(0)
  const waiting = data?.status === 'AWAITING_DISBURSEMENT' || (expecting !== null && data?.totalPaid === expecting)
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
      {(loan) => <LoanDetails loan={loan} offer={offer} waiting={waiting} onPaid={async () => {
        setExpecting(loan.totalPaid)
        await reload()
      }} />}
    </Loading>
  )
}

function LoanDetails({ loan, offer, waiting, onPaid }: {
  loan: Statement
  offer: Offer
  waiting: boolean
  onPaid: () => Promise<void>
}) {
  const { api } = useSession()
  const { busy, error, run } = useAction()
  const paid = loan.instalments.filter((part) => part.paid).length
  const steps = useMemo(() => planOf(offer.loanAmount, offer.schedule, paid), [offer, paid])
  const next = loan.instalments.find((part) => !part.paid)
  // One key for one instalment: pressing again after a lost answer cannot take the money twice.
  const key = useMemo(() => crypto.randomUUID(), [next?.number, loan.totalPaid])
  return (
    <Section title="Your loan" aside={<Status of={loan.status} />}>
      <div className="offer">
        <Stepwell steps={steps} largest={TERMS.maxAmount} label={`${paid} of ${plural(offer.tenorMonths, 'step')} paid`} />
        <div className="offer-words">
          <p className="huge">{rupees(loan.principalOutstanding)}<small>still owed, before interest</small></p>
          {loan.daysPastDue > 0 && <p className="note bad">A payment is {plural(loan.daysPastDue, 'day')} late.</p>}
          {loan.status === 'AWAITING_DISBURSEMENT' && <p className="note" role="status">The money is on its way. This page updates by itself.</p>}
          {loan.status === 'DISBURSEMENT_FAILED' && <p className="note bad">The payout did not go through. Our staff will try again.</p>}
          {loan.status === 'CLOSED' && <p className="note good">Fully repaid. You owe nothing.</p>}
          <Facts rows={[
            ['Paid so far', rupees(loan.totalPaid)], ['Steps done', `${paid} of ${offer.tenorMonths}`],
            ...(next ? [['Next due', `${rupees(next.amount)} on ${day(next.dueOn)}`] as [string, string]] : []),
          ]} />
          <ErrorNote error={error} />
          {loan.status === 'ACTIVE' && next && (
            <Button busy={busy !== null || waiting}
              onClick={() => run('pay', async () => { await api.repay(loan.id, next.amount, key); await onPaid() })}>
              {waiting ? 'Payment on its way…' : `Pay ${rupees(next.amount)} (simulated)`}
            </Button>
          )}
        </div>
      </div>
      {loan.instalments.length > 0 && (
        <details>
          <summary>All {loan.instalments.length} instalments</summary>
          <div className="scroll">
            <table>
              <thead><tr><th>Month</th><th>Due</th><th>Amount</th><th>State</th></tr></thead>
              <tbody>
                {loan.instalments.map((part) => (
                  <tr key={part.number}>
                    <td>{part.number}</td><td>{day(part.dueOn)}</td><td>{rupees(part.amount)}</td><td>{part.paid ? 'Paid' : 'Open'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </details>
      )}
    </Section>
  )
}
