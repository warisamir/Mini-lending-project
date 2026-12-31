import type { ReactNode } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import type { Application, Instalment, Loan, Offer, Statement } from '../api/types'
import { useSession } from '../auth/session'
import { day, moment, plural, rupees, words } from '../lib/format'
import { useLoad } from '../lib/useLoad'
import { Facts, Loading, Section } from '../ui/parts'
import { LoanSummary } from './OfferAndLoan'
import { ProductFacts } from './Product'

const TABS = [
  { key: 'summary', text: 'Summary' },
  { key: 'schedule', text: 'Borrower schedule' },
  { key: 'lender', text: 'Lender schedule', staffOnly: true },
  { key: 'transactions', text: 'Transactions' },
  { key: 'contract', text: 'Contract' },
  { key: 'product', text: 'Product' },
]

interface File {
  application: Application
  offer: Offer | null
  loan: Loan | null
}

/** Everything about one running loan. Staff also see the lender's side. */
export function LoanPage({ staff = false }: { staff?: boolean }) {
  const { id = '' } = useParams()
  const { api } = useSession()
  const [search, setSearch] = useSearchParams()
  const tabs = TABS.filter((one) => staff || !one.staffOnly)
  const tab = tabs.find((one) => one.key === search.get('tab')) ?? tabs[0]!
  const file = useLoad<File>(`loan of ${id}`, async () => {
    const [application, offer, loan] = await Promise.all([api.application(id), api.offer(id), api.loan(id)])
    return { application, offer, loan }
  })
  return (
    <Loading {...file}>
      {({ application, offer, loan }) => (
        <>
          <div className="title">
            <div>
              <h1>{application.businessName}</h1>
              {offer && <p>Loan of {rupees(offer.loanAmount)} over {plural(offer.tenorMonths, 'month')}</p>}
            </div>
            <Link to={staff ? `/app/desk/${id}` : `/app/applications/${id}`}>{staff ? 'Back to the review' : 'Back to the application'}</Link>
          </div>
          {!offer || !loan ? <p className="empty">There is no loan yet. It starts when the borrower accepts the offer.</p> : (
            <>
              <div className="tabs" role="group" aria-label="Show">
                {tabs.map((one) => (
                  <button type="button" key={one.key} aria-pressed={one === tab}
                    onClick={() => setSearch({ tab: one.key }, { replace: true })}>{one.text}</button>
                ))}
              </div>
              {tab.key === 'summary' && <Section title="Loan details"><LoanSummary loanId={loan.id} offer={offer} staff={staff} /></Section>}
              {tab.key === 'schedule' && <BorrowerSchedule loanId={loan.id} offer={offer} />}
              {tab.key === 'lender' && <LenderScheduleView loanId={loan.id} />}
              {tab.key === 'transactions' && <Transactions loanId={loan.id} />}
              {tab.key === 'contract' && <Contract application={application} offer={offer} loan={loan} />}
              {tab.key === 'product' && (
                <Section title="Product">
                  <ProductFacts contractVersion={offer.policyVersion} />
                </Section>
              )}
            </>
          )}
        </>
      )}
    </Loading>
  )
}

function StateOf({ part }: { part: Pick<Instalment, 'paid' | 'late' | 'received'> }) {
  const [tone, text] = part.paid ? ['good', 'Paid'] : part.late ? ['bad', 'Late'] : Number(part.received) > 0 ? ['active', 'Part paid'] : ['plain', 'To come']
  return <span className={`status ${tone}`}>{text}</span>
}

const sum = (amounts: string[]) => rupees(amounts.reduce((total, one) => total + Math.round(Number(one) * 100), 0) / 100)

function BorrowerSchedule({ loanId, offer }: { loanId: string; offer: Offer }) {
  const { api } = useSession()
  const statement = useLoad<Statement>(`schedule ${loanId}`, () => api.statement(loanId))
  return (
    <Section title="Borrower schedule" aside={<small>What the borrower pays each month</small>}>
      <Loading {...statement}>
        {({ instalments }) => instalments.length === 0
          ? (
            <>
              <p className="note">The due dates are set when the money is paid out.</p>
              <Table heads={['No.', 'Loan part', 'Interest', 'To pay']}
                rows={offer.schedule.map((one) => [one.number, rupees(one.principal), rupees(one.interest), rupees(one.total)])}
                total={['Total', rupees(offer.loanAmount), rupees(offer.totalInterest), rupees(offer.totalRepayable)]} />
            </>
          )
          : (
            <Table heads={['No.', 'Due', 'Loan part', 'Interest', 'To pay', 'Paid', 'Loan left after', 'State']}
              rows={instalments.map((one) => [
                one.number, day(one.dueOn), rupees(one.principal), rupees(one.interest), rupees(one.amount), rupees(one.received),
                rupees(one.balanceAfter), <StateOf part={one} />,
              ])}
              total={['Total', '', sum(instalments.map((one) => one.principal)), sum(instalments.map((one) => one.interest)),
                sum(instalments.map((one) => one.amount)), sum(instalments.map((one) => one.received)), '', '']} />
          )}
      </Loading>
    </Section>
  )
}

function LenderScheduleView({ loanId }: { loanId: string }) {
  const { api } = useSession()
  const schedule = useLoad(`lender ${loanId}`, () => api.lenderSchedule(loanId))
  return (
    <Section title="Lender schedule" aside={<small>What we should receive, and what has arrived</small>}>
      <Loading {...schedule}>
        {(data) => (
          <>
            <Facts rows={[
              ['Paid out', rupees(data.paidOut)], ['Received', rupees(data.received)],
              ['Loan still out', rupees(data.principalOutstanding)], ['Interest earned', rupees(data.interestEarned)],
              ['Fee earned', rupees(data.feeEarned)], ['Tax to pass on', rupees(data.taxToPay)],
              ...(Number(data.owedToBorrower) > 0 ? [['To give back to the borrower', rupees(data.owedToBorrower)] as [string, string]] : []),
            ]} />
            {data.receipts.length === 0 ? <p className="empty">The schedule starts when the money is paid out.</p> : (
              <Table heads={['No.', 'Due', 'Loan part due', 'Loan part received', 'Interest due', 'Interest received', 'Still to come', 'State']}
                rows={data.receipts.map((one) => {
                  const received = (Number(one.principalReceived) + Number(one.interestReceived)).toFixed(2)
                  return [
                    one.number, day(one.dueOn), rupees(one.principalDue), rupees(one.principalReceived), rupees(one.interestDue),
                    rupees(one.interestReceived), rupees(one.stillDue),
                    <StateOf part={{ paid: Number(one.stillDue) === 0, late: one.late, received }} />,
                  ]
                })}
                total={['Total', '', sum(data.receipts.map((one) => one.principalDue)), sum(data.receipts.map((one) => one.principalReceived)),
                  sum(data.receipts.map((one) => one.interestDue)), sum(data.receipts.map((one) => one.interestReceived)),
                  sum(data.receipts.map((one) => one.stillDue)), '']} />
            )}
          </>
        )}
      </Loading>
    </Section>
  )
}

const KINDS = { DISBURSEMENT: 'Loan paid out', REPAYMENT: 'Repayment' }

function Transactions({ loanId }: { loanId: string }) {
  const { api } = useSession()
  const transactions = useLoad(`transactions ${loanId}`, () => api.transactions(loanId))
  const amount = (value: string) => (Number(value) === 0 ? '–' : rupees(value))
  return (
    <Section title="Transactions" aside={<small>Only money that really moved, newest first</small>}>
      <Loading {...transactions}>
        {(items) => items.length === 0 ? <p className="empty">No money has moved yet.</p> : (
          <Table heads={['When', 'What', 'Amount', 'Loan part', 'Interest', 'Fee', 'Tax', 'Overpaid']}
            rows={items.map((one) => [
              moment(one.bookedAt), <>{KINDS[one.kind] ?? words(one.kind)}<small className="reference">{one.reference}</small></>, rupees(one.amount),
              amount(one.principal), amount(one.interest), amount(one.fee), amount(one.tax), amount(one.overpaid),
            ])} />
        )}
      </Loading>
    </Section>
  )
}

function Contract({ application, offer, loan }: { application: Application; offer: Offer; loan: Loan }) {
  return (
    <Section title="Contract">
      <Facts rows={[
        ['Loan number', loan.id], ['Offer number', offer.offerId],
        ['Borrower', `${application.businessName} (${words(application.businessType)})`], ['Lender', 'Our own business (legal name not set yet)'],
        ['Offer made', day(offer.createdAt)], ['Accepted by the borrower', day(loan.acceptedAt)],
        ['Purpose', application.purpose], ['Terms version', offer.policyVersion],
        ['Loan', rupees(offer.loanAmount)], ['Fee', rupees(offer.processingFee)], ['Tax on the fee', rupees(offer.taxOnFee)],
        ['Paid out after charges', rupees(offer.netDisbursed)], ['Interest rate', `${offer.annualInterestRate}% a year`],
        ['Yearly cost with all charges (APR)', `${offer.annualPercentageRate}%`],
        ['Instalment', `${rupees(offer.instalment)} for ${plural(offer.tenorMonths, 'month')}`],
        ['Interest in all', rupees(offer.totalInterest)], ['Repaid in all', rupees(offer.totalRepayable)],
        ['Time to change your mind', plural(offer.coolingOffDays, 'day')], ['Complaints', offer.grievanceContact],
      ]} />
      <p className="note">There is no signed agreement yet. The borrower ticked that they read these terms. A lawyer has to write the agreement before any real loan.</p>
    </Section>
  )
}

function Table({ heads, rows, total }: { heads: string[]; rows: ReactNode[][]; total?: string[] }) {
  return (
    <div className="scroll">
      <table className="figures">
        <thead><tr>{heads.map((head) => <th key={head} scope="col">{head}</th>)}</tr></thead>
        <tbody>{rows.map((row, index) => <tr key={index}>{row.map((cell, column) => <td key={heads[column]}>{cell}</td>)}</tr>)}</tbody>
        {total && <tfoot><tr>{total.map((cell, column) => <td key={heads[column]}>{cell}</td>)}</tr></tfoot>}
      </table>
    </div>
  )
}
