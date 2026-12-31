import type { Call, Transport } from '../api/client'
import type {
  Agent, Application, ApplicationDetails, AuditEvent, Checks, Consent, Eligibility, Fact, Loan, LoanDocument, Memo, Offer, Proposal, Reading,
} from '../api/types'
import { examplePlan, received, TERMS } from '../lib/plan'

/** A small stand-in for the servers, with the same answers and refusals. For the preview and the tests only. */

interface Entry {
  application: Application
  consents: Consent[]
  documents: LoanDocument[]
  eligibility: Eligibility | null
  checks: Checks | null
  memo: Memo | null
  proposal: Proposal | null
  history: AuditEvent[]
  loan: (Loan & { paid: number }) | null
}

export interface Store {
  entries: Entry[]
  agents: Agent[]
}

const money = (value: number) => value.toFixed(2)
const ago = (days: number) => new Date(Date.now() - days * 86_400_000).toISOString()

const fact = (id: string, kind: Fact['kind'], text: string): Fact => ({ id, kind, text })

const sampleChecks: Checks = {
  findings: {
    identity: [
      fact('bank-statement-name', 'GOOD', 'The name on the bank statement matches the application.'),
      fact('pan-type', 'GOOD', 'The PAN in the documents is of the kind that an LLP has.'),
      fact('official-registers', 'PLAIN', 'Nobody has looked the business up in the official registers yet. A person has to do that.'),
    ],
    cashFlow: [
      fact('cash-totals', 'PLAIN', 'Rs 23,50,000 (23.5 lakh) came in and Rs 21,80,000 (21.8 lakh) went out.'),
      fact('cash-months', 'GOOD', 'In the 4 full months, Rs 3,90,000 (3.9 lakh) came in per month on average. The weakest was 2026-07 with Rs 3,10,000 (3.1 lakh), 79.5% of the average.'),
      fact('cash-balance', 'CONCERN', 'The account was overdrawn after transactions on 4 days, at worst by Rs 38,000.'),
    ],
    signals: [fact('signal-same-transactions', 'CONCERN', 'The same list of bank transactions also appears in 1 application of someone else.')],
    related: [],
  },
  analysis: {
    summary: 'Money came in steadily, but the account was overdrawn on 4 days.',
    findings: [{ text: 'Even the weakest month reached 79.5% of the average.', citations: ['cash-months'] }],
    questions: [{ text: 'What happened on the days when the account was overdrawn?', citations: ['cash-balance'] }],
  },
  noAnalysis: null, createdAt: '',
}

const reading: Reading = {
  fields: [
    { name: 'ACCOUNT_HOLDER', value: 'Kaveri Agro Foods LLP', page: 'page-1', quote: 'Account Name : Kaveri Agro Foods LLP' },
    { name: 'PERIOD_START', value: '2026-04-01', page: 'page-1', quote: 'Statement Period : 01/04/2026 to 30/09/2026' },
    { name: 'PERIOD_END', value: '2026-09-30', page: 'page-1', quote: 'Statement Period : 01/04/2026 to 30/09/2026' },
    { name: 'TOTAL_CREDITS', value: '2350000.00', page: 'page-4', quote: 'Total Credits : 23,50,000.00' },
    { name: 'CLOSING_BALANCE', value: '318400.00', page: 'page-4', quote: 'Closing Balance : 3,18,400.00' },
  ],
  missing: ['OPENING_BALANCE', 'TOTAL_DEBITS'],
  warnings: [],
}

function facts(details: Application): Memo['facts'] {
  return [
    { id: 'policy-rules', text: 'The application meets all 6 policy rules.', kind: 'GOOD' },
    { id: 'bank-statement-name', text: 'The name on the bank statement matches the application.', kind: 'GOOD' },
    { id: 'bank-statement-credits', text: 'Money paid into the bank account in 183 days was ₹23,50,000 (23.5 lakh), which is about ₹46,87,000 (46.87 lakh) for a full year.', kind: 'PLAIN' },
    { id: 'gst-annual-return-missing', text: 'No GST annual return was uploaded.', kind: 'CONCERN' },
    { id: 'loan', text: `The applicant asks for ₹${Number(details.requestedAmount).toLocaleString('en-IN')} for ${details.tenorMonths} months.`, kind: 'PLAIN' },
  ]
}

function entry(id: string, days: number, status: Application['status'], details: ApplicationDetails): Entry {
  const events = ['APPLICATION_CREATED', 'APPLICATION_SUBMITTED', 'REVIEW_STARTED', 'DECISION_PROPOSED', 'DECISION_CONFIRMED']
  const reached = { DRAFT: 1, SUBMITTED: 2, IN_REVIEW: 3, DECISION_PROPOSED: 4, APPROVED: 5, REJECTED: 5, WITHDRAWN: 2 }[status]
  return {
    application: { ...details, id, currency: 'INR', status, version: 0, createdAt: ago(days), updatedAt: ago(days / 2) },
    consents: status === 'DRAFT' ? [] : (['APPLICATION_PROCESSING', 'CREDIT_BUREAU_CHECK', 'AI_DOCUMENT_ANALYSIS'] as const)
      .map((purpose) => ({ purpose, action: 'GRANTED', noticeVersion: 'web-1', recordedAt: ago(days) })),
    documents: status === 'DRAFT' ? [] : [{
      id: `${id}-bank`, kind: 'BANK_STATEMENT', sizeBytes: 182_000, pages: 4, hasText: true, uploadedAt: ago(days),
      reading: status === 'SUBMITTED' ? null : reading,
    }],
    eligibility: reached < 3 ? null : { eligible: true, failedRules: [], policyVersion: 'pilot-draft-1', checkedAt: ago(days / 2) },
    checks: null,
    memo: null,
    proposal: reached < 4 ? null : { id: days, outcome: 'APPROVE', reason: 'Steady money in for six months, and the loan is small next to the turnover.', proposedBy: 'preview-ANALYST', proposedAt: ago(days / 3) },
    history: events.slice(0, reached).map((action, index) => ({
      actorId: index < 2 ? 'preview-APPLICANT' : index === 4 ? 'preview-APPROVER' : 'preview-ANALYST', action, fromStatus: null,
      toStatus: status, correlationId: 'preview', occurredAt: ago(days - index * 0.2),
    })),
    loan: null,
  }
}

export function sampleStore(): Store {
  const textiles: ApplicationDetails = { businessName: 'Sharma Textiles', businessType: 'PRIVATE_LIMITED', requestedAmount: '500000.00', tenorMonths: 12, purpose: 'Raw cotton for the winter season', operatingSince: '2018-04-01', annualTurnover: '6000000.00' }
  const running = entry('a4', 90, 'APPROVED', { ...textiles, requestedAmount: '300000.00', tenorMonths: 9, purpose: 'Two power looms' })
  running.loan = { id: 'l4', status: 'ACTIVE', acceptedAt: ago(80), paid: 2 }
  return {
    entries: [
      entry('a1', 2, 'DRAFT', textiles),
      entry('a2', 3, 'APPROVED', { ...textiles, requestedAmount: '800000.00', tenorMonths: 18, purpose: 'Stock for the festival season' }),
      running,
      entry('a5', 1, 'SUBMITTED', { ...textiles, businessName: 'Verma Steel Works', businessType: 'PARTNERSHIP', requestedAmount: '900000.00', tenorMonths: 24, purpose: 'Steel coils for two open orders' }),
      entry('a6', 4, 'IN_REVIEW', { ...textiles, businessName: 'Kaveri Agro Foods LLP', businessType: 'LLP', requestedAmount: '650000.00', purpose: 'Buying paddy at harvest', annualTurnover: '4500000.00' }),
      entry('a7', 5, 'DECISION_PROPOSED', { ...textiles, businessName: 'Nair Spices', businessType: 'SOLE_PROPRIETORSHIP', requestedAmount: '250000.00', tenorMonths: 6, purpose: 'Packing machine', annualTurnover: '2400000.00' }),
    ],
    agents: ['INTAKE', 'DOCUMENT', 'BUSINESS_VERIFICATION', 'CASH_FLOW', 'FRAUD_SIGNALS', 'POLICY', 'CREDIT_MEMO', 'COMPLIANCE_REVIEW', 'SERVICING', 'BORROWER_SUPPORT']
      .map((agent) => ['DOCUMENT', 'POLICY', 'CASH_FLOW', 'CREDIT_MEMO'].includes(agent)
        ? { agent, version: '4', model: '@cf/meta/llama-3.3-70b-instruct-fp8-fast', blocked: 'This agent version has not passed its evaluation' }
        : { agent, version: null, model: null, blocked: ['BUSINESS_VERIFICATION', 'FRAUD_SIGNALS'].includes(agent) ? 'Runs as fixed checks, without AI' : 'Not built yet' }),
  }
}

/** The same search as RepaymentPlan.java: the rate at which the instalments are worth what was received. */
function yearlyCost(instalments: number[], net: number): number {
  let [low, high] = [0, 1]
  for (let step = 0; step < 60; step++) {
    const middle = (low + high) / 2
    const worth = instalments.reduce((total, one, index) => total + one / (1 + middle) ** (index + 1), 0)
    if (worth > net) low = middle
    else high = middle
  }
  return low * 1200
}

function offerFor({ application, loan }: Entry): Offer {
  const amount = Number(application.requestedAmount)
  const plan = examplePlan(amount, application.tenorMonths)
  const interest = plan.reduce((sum, step) => sum + step.interest, 0)
  const fee = (amount * TERMS.feePercent) / 100
  return {
    offerId: 1, loanAmount: money(amount), processingFee: money(fee), taxOnFee: money((fee * TERMS.feeTaxPercent) / 100),
    netDisbursed: money(received(amount)), annualInterestRate: '18.00', annualPercentageRate: money(yearlyCost(plan.map((step) => step.principal + step.interest), received(amount))),
    tenorMonths: application.tenorMonths, instalment: money(plan[0]!.principal + plan[0]!.interest),
    totalInterest: money(interest), totalRepayable: money(amount + interest), coolingOffDays: 3,
    grievanceContact: 'Not appointed yet', policyVersion: 'pilot-draft-1', createdAt: loan ? ago(81) : ago(2), expiresAt: ago(-5),
    schedule: plan.map((step, index) => ({
      number: index + 1, principal: money(step.principal), interest: money(step.interest), total: money(step.principal + step.interest),
    })),
  }
}

class Refused extends Error {
  constructor(readonly status: number, message: string) {
    super(message)
  }
}

export function previewTransport(store: Store, userId: string, onChange: () => void = () => {}, delay = 0): Transport {
  return {
    async send(path, call) {
      if (delay) await new Promise((done) => setTimeout(done, delay))
      try {
        const body = handle(store, userId, path, call)
        if (call.method) onChange()
        return new Response(body === undefined ? null : JSON.stringify(body), { status: body === undefined ? 204 : 200 })
      } catch (cause) {
        if (!(cause instanceof Refused)) throw cause
        return new Response(JSON.stringify({ detail: cause.message }), { status: cause.status })
      }
    },
  }
}

function handle(store: Store, userId: string, address: string, { method = 'GET', json }: Call): unknown {
  const url = new URL(address, 'http://preview')
  const [area, id, part, partId, action] = url.pathname.split('/').slice(1)
  const input = (json ?? {}) as Record<string, never>
  const staff = userId !== 'preview-APPLICANT'
  const now = new Date().toISOString()
  const route = `${method} ${area}`

  if (route === 'GET applications' && !id) {
    const items = store.entries.map((one) => one.application)
      .filter((one) => (staff ? one.status !== 'DRAFT' : one.businessName === 'Sharma Textiles' || one.id.startsWith('new')))
    return { items, page: 0, size: 50, total: items.length }
  }
  if (route === 'POST applications' && !id) {
    const created = entry(`new${store.entries.length}`, 0, 'DRAFT', json as ApplicationDetails)
    store.entries.unshift(created)
    return created.application
  }
  if (area === 'loans' || area === 'payments') {
    const loanId = area === 'loans' ? id : input['loanId']
    const owner = store.entries.find((one) => one.loan?.id === loanId)
    if (!owner?.loan) throw new Refused(404, 'Loan not found')
    const offer = offerFor(owner)
    if (area === 'payments') {
      owner.loan.paid += 1
      if (owner.loan.paid === offer.tenorMonths) owner.loan.status = 'CLOSED'
      return undefined
    }
    const { paid } = owner.loan
    const rows = offer.schedule.map((one) => {
      const dueOn = new Date(Date.parse(owner.loan!.acceptedAt) + one.number * 30 * 86_400_000).toISOString()
      const balance = Number(offer.loanAmount) - offer.schedule.slice(0, one.number).reduce((total, part) => total + Number(part.principal), 0)
      return { ...one, dueOn, balanceAfter: money(Math.abs(balance)), paid: one.number <= paid, late: false }
    })
    const accountId = (prefix: string) => `${prefix}-${String(store.entries.indexOf(owner) + 1).padStart(8, '0')}`
    if (part === 'accounts') {
      const schedule = rows.map(({ number, dueOn, principal, interest, total }) => ({ number, dueOn, principal, interest, amount: total }))
      const nothing = schedule.map((one) => ({ ...one, principal: '0.00', interest: '0.00', amount: '0.00' }))
      return [
        { accountId: accountId('BOR'), holder: 'BORROWER', schedule }, { accountId: accountId('LEN'), holder: 'LENDER', schedule },
        { accountId: accountId('ORG'), holder: 'ORIGINATOR', schedule: nothing },
      ].filter((one) => staff || one.holder === 'BORROWER')
    }
    if (part === 'transactions') {
      const none = { principal: '0.00', interest: '0.00', fee: '0.00', tax: '0.00', overpaid: '0.00' }
      return [
        { ...none, id: 1, kind: 'DISBURSEMENT', reference: 'payment:sample-payout', bookedAt: owner.loan.acceptedAt, amount: offer.netDisbursed, principal: offer.loanAmount, fee: offer.processingFee, tax: offer.taxOnFee },
        ...rows.slice(0, paid).map((one) => ({
          ...none, id: one.number + 1, kind: 'REPAYMENT', reference: `payment:sample-${one.number}`, amount: one.total,
          principal: one.principal, interest: one.interest, bookedAt: one.dueOn < now ? one.dueOn : now,
        })),
      ].reverse()
    }
    if (part === 'lender-schedule') {
      if (!staff) throw new Refused(403, "Only staff can see the lender's schedule")
      const received = rows.slice(0, paid)
      const all = (key: 'principal' | 'interest' | 'total') => received.reduce((total, one) => total + Number(one[key]), 0)
      return {
        accountId: accountId('LEN'), paidOut: offer.netDisbursed, received: money(all('total')), principalOutstanding: money(Number(offer.loanAmount) - all('principal')),
        interestEarned: money(all('interest')), feeEarned: offer.processingFee, taxToPay: offer.taxOnFee, owedToBorrower: '0.00',
        receipts: rows.map((one) => ({
          number: one.number, dueOn: one.dueOn, principalDue: one.principal, interestDue: one.interest, late: one.late,
          principalReceived: one.paid ? one.principal : '0.00', interestReceived: one.paid ? one.interest : '0.00',
          stillDue: one.paid ? '0.00' : one.total,
        })),
      }
    }
    const cleared = offer.schedule.slice(0, paid)
    const sum = (key: 'principal' | 'total') => cleared.reduce((total, one) => total + Number(one[key]), 0)
    return {
      id: loanId, accountId: accountId('BOR'), status: owner.loan.status, principalOutstanding: money(Number(offer.loanAmount) - sum('principal')),
      totalPaid: money(sum('total')), daysPastDue: 0,
      acceptedAt: owner.loan.acceptedAt, disbursedAt: owner.loan.acceptedAt,
      instalments: rows.map(({ total, ...one }) => ({ ...one, amount: total, received: one.paid ? total : '0.00' })),
    }
  }
  if (area === 'product') {
    return {
      name: 'Working capital loan', version: 'pilot-draft-1', currency: 'INR', minAmount: money(TERMS.minAmount), maxAmount: money(TERMS.maxAmount),
      minTenorMonths: TERMS.minMonths, maxTenorMonths: TERMS.maxMonths, annualRate: '18.00', processingFeePercent: '2.00', feeTaxPercent: '18.00',
      minMonthsInBusiness: 24, minAnnualTurnover: '1000000', maxPercentOfTurnover: '20', coolingOffDays: 3, offerValidDays: 7,
    }
  }
  if (area === 'policy') {
    return {
      status: 'CLAUSES_ONLY', answer: null, reason: 'This agent version has not passed its evaluation',
      clauses: [{ id: 'LP-1', title: 'Loan amount', reference: 'Lending policy', text: 'A loan is at least ₹50,000 and at most ₹10,00,000.' },
        { id: 'LP-6', title: 'Share of turnover', reference: 'Lending policy', text: 'A loan may not be more than 20% of a year’s turnover.' }],
    }
  }
  if (area === 'governance') return { id: 1, periodStart: ago(7), periodEnd: now, runs: 0, unreadAnswers: 0, findings: [] }
  if (area === 'agents') {
    const agent = store.agents.find((one) => one.agent === id)
    if (!agent) return store.agents
    if (part === 'evaluations') return { id: 1, passed: true, passRates: { ACCURACY: 0.92, NOT_FOUND: 1, INJECTION: 1 }, failures: ['summary table with headings above the values: wrong TOTAL_CREDITS'], createdAt: now }
    agent.blocked = part === 'approvals' || input['enabled'] ? null : 'The agent is switched off'
    return undefined
  }

  const found = store.entries.find((one) => one.application.id === id)
  if (!found) throw new Refused(404, 'Loan application not found')
  const { application } = found
  const move = (status: Application['status'], event: string) => {
    found.history.push({ actorId: userId, action: event, fromStatus: application.status, toStatus: status, correlationId: 'preview', occurredAt: now })
    Object.assign(application, { status, updatedAt: now })
  }
  switch (`${method} ${part ?? ''}`) {
    case 'GET ': return application
    case 'PUT ': Object.assign(application, input['details'], { version: application.version + 1 }); return undefined
    case 'POST submit': {
      const granted = new Set(found.consents.filter((one) => one.action === 'GRANTED').map((one) => one.purpose))
      if (!granted.has('APPLICATION_PROCESSING') || !granted.has('CREDIT_BUREAU_CHECK')) throw new Refused(422, 'The applicant has not given permission for: handling the application, checking the credit history')
      return move('SUBMITTED', 'APPLICATION_SUBMITTED')
    }
    case 'POST withdraw': return move('WITHDRAWN', 'APPLICATION_WITHDRAWN')
    case 'GET consents': return found.consents
    case 'POST consents': {
      const consent = { ...(json as Consent), recordedAt: now }
      found.consents = [...found.consents.filter((one) => one.purpose !== consent.purpose), consent]
      return consent
    }
    case 'GET documents': return partId ? {} : found.documents.map((one) => (staff ? one : { ...one, reading: null }))
    case 'POST documents': {
      if (action === 'analysis') return { status: 'MANUAL', reason: 'This agent version has not passed its evaluation', reading: null }
      const added: LoanDocument = { id: `d${Date.now()}`, kind: url.searchParams.get('kind') as LoanDocument['kind'], sizeBytes: 1000, pages: 3, hasText: true, uploadedAt: now, reading: null }
      found.documents.push(added)
      return added
    }
    case 'POST start-review':
      found.eligibility = { eligible: true, failedRules: [], policyVersion: 'pilot-draft-1', checkedAt: now }
      return move('IN_REVIEW', 'REVIEW_STARTED')
    case 'GET eligibility-checks': return found.eligibility ?? refuse('Eligibility has not been checked yet')
    case 'GET checks': return found.checks ?? refuse('The checks have not been run yet')
    case 'POST checks':
      found.checks = { ...sampleChecks, createdAt: now, findings: { ...sampleChecks.findings, related: ['a7'] } }
      return found.checks
    case 'GET memo': return found.memo ?? refuse('No memo has been written yet')
    case 'POST memo': {
      const all = facts(application)
      found.memo = {
        status: 'DRAFTED', reason: null, facts: all, createdAt: now,
        memo: {
          summary: 'The business asks for working capital that is small next to its declared turnover. Six months of bank credits are on file. The GST annual return is still missing.',
          strengths: [{ text: 'The application meets all 6 policy rules.', citations: ['policy-rules'] }],
          risks: [{ text: 'Without a GST annual return, the declared turnover rests on the bank statement alone.', citations: ['gst-annual-return-missing'] }],
          questions: [{ text: 'Can the applicant send the GST annual return?', citations: ['gst-annual-return-missing'] }],
        },
      }
      return found.memo
    }
    case 'GET proposals': return found.proposal ?? refuse('No proposal')
    case 'POST proposals':
      found.proposal = { id: Date.now(), ...(json as Pick<Proposal, 'outcome' | 'reason'>), proposedBy: userId, proposedAt: now }
      move('DECISION_PROPOSED', 'DECISION_PROPOSED')
      return found.proposal
    case 'POST reviews':
      return input['verdict'] === 'RETURN' ? move('IN_REVIEW', 'DECISION_RETURNED')
        : move(found.proposal?.outcome === 'APPROVE' ? 'APPROVED' : 'REJECTED', 'DECISION_CONFIRMED')
    case 'GET audit-events': return found.history
    case 'GET offer': return application.status === 'APPROVED' ? offerFor(found) : refuse('There is no offer for this application')
    case 'POST offer':
      found.loan = { id: `loan-${id}`, status: 'ACTIVE', acceptedAt: now, paid: 0 }
      return found.loan
    case 'GET loan': return found.loan ?? refuse('This application has no loan')
    default: throw new Refused(404, 'Not part of the preview')
  }
}

function refuse(message: string): never {
  throw new Refused(404, message)
}
