import type { ReactNode } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import type { LendingApi } from '../api/lending'
import type { Application, Instalment, Loan, Offer, Transaction } from '../api/types'
import { useSession } from '../auth/session'
import { day, moment, plural, rupees, words } from '../lib/format'
import { useLoad } from '../lib/useLoad'
import { Facts, Loading, Section } from '../ui/parts'
import { Stages } from '../ui/Stages'
import { LoanSummary } from './OfferAndLoan'
import { ProductFacts } from './Product'

interface Tab {
  key: string
  text: string
}

const VIEWS: Tab[] = [{ key: 'schedule', text: 'Schedule' }, { key: 'transactions', text: 'Transactions' }, { key: 'charges', text: 'Charges' }]
const SUMMARY: Tab = { key: 'summary', text: 'Summary' }
const TERMS: Tab[] = [{ key: 'contract', text: 'Contract' }, { key: 'product', text: 'Product' }]
/** Staff choose a party first, then one of its views. A borrower has only their own views. */
const STAFF_TABS: Tab[] = [SUMMARY, { key: 'borrower', text: 'Borrower' }, { key: 'lender', text: 'Lender' }, { key: 'originator', text: 'Originator' }, ...TERMS]
const BORROWER_TABS: Tab[] = [SUMMARY, ...VIEWS, ...TERMS]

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
  const tabs = staff ? STAFF_TABS : BORROWER_TABS
  const tab = tabs.find((one) => one.key === search.get('tab')) ?? SUMMARY
  const party = (['borrower', 'lender', 'originator'] as const).find((one) => staff && one === tab.key)
  const view = VIEWS.find((one) => one.key === (staff ? search.get('view') : tab.key))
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
          <Stages application={application.status} loan={loan?.status} />
          {!offer || !loan ? <p className="empty">There is no loan yet. It starts when the borrower accepts the offer.</p> : (
            <>
              <Tabs label="Show" tabs={tabs} chosen={tab} onChoose={(key) => setSearch({ tab: key }, { replace: true })} />
              {party && (
                <Tabs label={`${tab.text} account`} tabs={VIEWS} chosen={view ?? VIEWS[0]!}
                  onChoose={(key) => setSearch({ tab: party, view: key }, { replace: true })} />
              )}
              {tab.key === 'summary' && <Section title="Loan details"><LoanSummary loanId={loan.id} offer={offer} staff={staff} onChange={file.reload} /></Section>}
              {(party || (!staff && view)) && <PartyView party={party ?? 'borrower'} view={view?.key ?? 'schedule'} loanId={loan.id} offer={offer} />}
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

function Tabs({ label, tabs, chosen, onChoose }: { label: string; tabs: Tab[]; chosen: Tab; onChoose: (key: string) => void }) {
  return (
    <div className="tabs" role="group" aria-label={label}>
      {tabs.map((one) => <button type="button" key={one.key} aria-pressed={one === chosen} onClick={() => onChoose(one.key)}>{one.text}</button>)}
    </div>
  )
}

function StateOf({ part }: { part: Pick<Instalment, 'paid' | 'late' | 'received'> }) {
  const [tone, text] = part.paid ? ['good', 'Paid'] : part.late ? ['bad', 'Late'] : Number(part.received) > 0 ? ['active', 'Part paid'] : ['plain', 'To come']
  return <span className={`status ${tone}`}>{text}</span>
}

type Party = 'borrower' | 'lender' | 'originator'

/** The three views of one account. The borrower and staff read the same figures, each side in its own words. */
function PartyView({ party, view, loanId, offer }: { party: Party; view: string; loanId: string; offer: Offer }) {
  if (view === 'transactions') return <Transactions party={party} loanId={loanId} />
  if (view === 'charges') return <Charges party={party} loanId={loanId} offer={offer} />
  return <Schedule party={party} loanId={loanId} offer={offer} />
}

interface Line {
  number: number
  dueOn: string
  principal: string
  interest: string
  amount: string
  received: string
  outstanding: string
  paid: boolean
  late: boolean
}

interface AccountSchedule {
  accountId: string | null
  lines: Line[]
  payout: Transaction | undefined
}

const paise = (amount: string) => Math.round(Number(amount) * 100)
const total = (...amounts: string[]) => (amounts.reduce((all, one) => all + paise(one), 0) / 100).toFixed(2)
const sum = (amounts: string[]) => rupees(total(...amounts))

async function accountSchedule(api: LendingApi, party: Party, loanId: string): Promise<AccountSchedule> {
  const transactions = api.transactions(loanId)
  const payoutOf = async () => (await transactions).find((one) => one.kind === 'DISBURSEMENT')
  if (party === 'borrower') {
    const [{ accountId, instalments }, payout] = await Promise.all([api.statement(loanId), payoutOf()])
    return { accountId, payout, lines: instalments.map((one) => ({ ...one, outstanding: one.balanceAfter })) }
  }
  if (party === 'lender') {
    const [{ accountId, receipts }, payout] = await Promise.all([api.lenderSchedule(loanId), payoutOf()])
    return {
      accountId, payout,
      lines: receipts.map((one, index) => ({
        number: one.number, dueOn: one.dueOn, principal: one.principalDue, interest: one.interestDue, late: one.late,
        amount: total(one.principalDue, one.interestDue), received: total(one.principalReceived, one.interestReceived),
        outstanding: total(...receipts.slice(index + 1).map((later) => later.principalDue)), paid: Number(one.stillDue) === 0,
      })),
    }
  }
  const [accounts, payout] = await Promise.all([api.accounts(loanId), payoutOf()])
  const account = accounts.find((one) => one.holder === 'ORIGINATOR')
  return {
    accountId: account?.accountId ?? null, payout,
    lines: (account?.schedule ?? []).map((one) => ({ ...one, received: '0.00', outstanding: '0.00', paid: false, late: false })),
  }
}

const PARTIES = {
  borrower: { title: 'Borrower schedule', account: 'Borrower account ID', hint: 'What the borrower pays each month', due: 'To pay', done: 'Paid' },
  lender: { title: 'Lender schedule', account: 'Lender account ID', hint: 'What the lender receives each month', due: 'To receive', done: 'Received' },
  originator: { title: 'Originator schedule', account: 'Originator account ID', hint: 'What goes to the business that brought the loan', due: 'To receive', done: 'Received' },
}
const NO_SHARE = 'Our own business brought this loan and lent all the money, so everything goes to the lender account and nothing to this one.'

function Schedule({ party, loanId, offer }: { party: Party; loanId: string; offer: Offer }) {
  const { api } = useSession()
  const schedule = useLoad(`schedule ${party} ${loanId}`, () => accountSchedule(api, party, loanId))
  const text = PARTIES[party]
  const nothing = party === 'originator'
  return (
    <Section title={text.title} aside={<small>{text.hint}</small>}>
      <Loading {...schedule}>
        {({ accountId, lines, payout }) => {
          if (lines.length === 0) return <Planned offer={offer} paidOut={payout !== undefined} />
          const charges = nothing || !payout ? '0.00' : total(payout.fee, payout.tax)
          const left = lines.filter((one) => !one.paid)
          return (
            <>
              <Facts rows={[
                [text.account, accountId],
                ['Loan outstanding', rupees(total(...lines.map((one) => one.principal), ...lines.map((one) => `-${principalReceived(one)}`)))],
                ['Interest still to come', rupees(total(...left.map((one) => one.interest), ...left.map((one) => `-${interestReceived(one)}`)))],
                ['Charges', rupees(charges)], [`${text.done} so far`, sum(lines.map((one) => one.received))],
              ]} />
              {nothing && <p className="note">{NO_SHARE}</p>}
              <Table heads={['No.', 'Date', 'Loan part', 'Interest', 'Charges', text.due, text.done, 'Outstanding', 'State']}
                rows={[
                  ...(payout ? [['–', day(payout.bookedAt), '–', '–', rupees(charges), '–', '–', rupees(nothing ? '0.00' : payout.principal), <span className="status good">Paid out</span>]] : []),
                  ...lines.map((one) => [
                    one.number, day(one.dueOn), rupees(one.principal), rupees(one.interest), rupees('0.00'), rupees(one.amount),
                    rupees(one.received), rupees(one.outstanding), nothing ? <span className="status plain">No share</span> : <StateOf part={one} />,
                  ]),
                ]}
                total={['Total', '', sum(lines.map((one) => one.principal)), sum(lines.map((one) => one.interest)), rupees(charges),
                  sum(lines.map((one) => one.amount)), sum(lines.map((one) => one.received)), '', '']} />
              {!nothing && <small>Charges were taken out of the payout, so they are not in the monthly amount. Outstanding is the loan left after that line, without interest.</small>}
            </>
          )
        }}
      </Loading>
    </Section>
  )
}

/** Each instalment takes interest first, then the loan part: the same rule as the ledger. */
const interestReceived = (one: Line) => Math.min(Number(one.received), Number(one.interest)).toFixed(2)
const principalReceived = (one: Line) => ((paise(one.received) - paise(interestReceived(one))) / 100).toFixed(2)

function Planned({ offer, paidOut }: { offer: Offer; paidOut: boolean }) {
  return (
    <>
      <p className="note">{paidOut ? 'The schedule is being made. Open this tab again in a moment.' : 'This is the plan. The accounts and due dates are made when the money is paid out.'}</p>
      <Table heads={['No.', 'Loan part', 'Interest', 'To pay']}
        rows={offer.schedule.map((one) => [one.number, rupees(one.principal), rupees(one.interest), rupees(one.total)])}
        total={['Total', rupees(offer.loanAmount), rupees(offer.totalInterest), rupees(offer.totalRepayable)]} />
    </>
  )
}

const KINDS: Record<'borrower' | 'lender', Record<Transaction['kind'], string>> = {
  borrower: { DISBURSEMENT: 'Loan received', REPAYMENT: 'Repayment paid' },
  lender: { DISBURSEMENT: 'Loan paid out', REPAYMENT: 'Repayment received' },
}

function Transactions({ party, loanId }: { party: Party; loanId: string }) {
  const { api } = useSession()
  const transactions = useLoad(`transactions ${loanId}`, () => api.transactions(loanId))
  const amount = (value: string) => (Number(value) === 0 ? '–' : rupees(value))
  return (
    <Section title={`${words(party)} transactions`} aside={<small>Only money that really moved, newest first</small>}>
      {party === 'originator' ? <><p className="empty">No money has moved on this account.</p><p className="note">{NO_SHARE}</p></> : (
        <Loading {...transactions}>
          {(items) => items.length === 0 ? <p className="empty">No money has moved yet.</p> : (
            <Table heads={['When', 'What', 'Amount', 'Loan part', 'Interest', 'Fee', 'Tax', 'Overpaid', 'Outstanding']}
              rows={items.map((one, index) => [
                moment(one.bookedAt), <>{KINDS[party][one.kind]}<small className="reference">{one.reference}</small></>, rupees(one.amount),
                amount(one.principal), amount(one.interest), amount(one.fee), amount(one.tax), amount(one.overpaid),
                rupees(total(...items.slice(index).map((older) => (older.kind === 'DISBURSEMENT' ? older.principal : `-${older.principal}`)))),
              ])} />
          )}
        </Loading>
      )}
    </Section>
  )
}

function Charges({ party, loanId, offer }: { party: Party; loanId: string; offer: Offer }) {
  const { api } = useSession()
  const transactions = useLoad(`transactions ${loanId}`, () => api.transactions(loanId))
  const lender = party === 'lender'
  return (
    <Section title={`${words(party)} charges`} aside={<small>{lender ? 'What the lender collects besides interest' : 'What the loan costs besides interest'}</small>}>
      {party === 'originator' ? <><p className="empty">There are no charges on this account.</p><p className="note">{NO_SHARE}</p></> : (
        <Loading {...transactions}>
          {(items) => {
            const payout = items.find((one) => one.kind === 'DISBURSEMENT')
            const [fee, tax] = payout ? [payout.fee, payout.tax] : [offer.processingFee, offer.taxOnFee]
            const when = payout ? day(payout.bookedAt) : 'At the payout'
            const state = <span className={`status ${payout ? 'good' : 'plain'}`}>{payout ? 'Taken from the payout' : 'To come'}</span>
            return (
              <>
                <Table heads={['When', 'Charge', 'Amount', lender ? 'Goes to' : 'Paid to', 'State']}
                  rows={[
                    [when, 'Processing fee', rupees(fee), 'Lender', state],
                    [when, 'Tax on the fee', rupees(tax), lender ? 'Government, through the lender' : 'Government', state],
                  ]}
                  total={['Total', '', rupees(total(fee, tax)), '', '']} />
                <p className="note">There are no late or early repayment charges yet. They have to be in the signed agreement first.</p>
              </>
            )
          }}
        </Loading>
      )}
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
