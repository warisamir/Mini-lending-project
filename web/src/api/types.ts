/** The shapes that loan-service and payment-service send. Amounts are text, so no paisa is lost on the way. */

export type Role = 'APPLICANT' | 'ANALYST' | 'APPROVER' | 'AI_OWNER'

export const BUSINESS_TYPES = ['SOLE_PROPRIETORSHIP', 'PARTNERSHIP', 'LLP', 'PRIVATE_LIMITED', 'PUBLIC_LIMITED'] as const
export type BusinessType = (typeof BUSINESS_TYPES)[number]

export type ApplicationStatus =
  | 'DRAFT' | 'SUBMITTED' | 'IN_REVIEW' | 'DECISION_PROPOSED' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'

export interface ApplicationDetails {
  businessName: string
  businessType: BusinessType
  requestedAmount: string
  tenorMonths: number
  purpose: string
  operatingSince: string
  annualTurnover: string
}

export interface Application extends ApplicationDetails {
  id: string
  currency: string
  status: ApplicationStatus
  version: number
  createdAt: string
  updatedAt: string
}

export interface Page<T> {
  items: T[]
  page: number
  size: number
  total: number
}

export type ConsentPurpose = 'APPLICATION_PROCESSING' | 'CREDIT_BUREAU_CHECK' | 'AI_DOCUMENT_ANALYSIS'
export type ConsentAction = 'GRANTED' | 'REVOKED'

export interface Consent {
  purpose: ConsentPurpose
  action: ConsentAction
  noticeVersion: string
  recordedAt: string
}

export const DOCUMENT_KINDS = ['BANK_STATEMENT', 'GST_ANNUAL_RETURN', 'REGISTRATION_CERTIFICATE'] as const
export type DocumentKind = (typeof DOCUMENT_KINDS)[number]

export interface Reading {
  fields: { name: string; value: string; page: string; quote: string }[]
  missing: string[]
  warnings: string[]
}

export interface LoanDocument {
  id: string
  kind: DocumentKind
  sizeBytes: number
  pages: number
  hasText: boolean
  uploadedAt: string
  reading: Reading | null
}

export interface Analysis {
  status: 'READ' | 'MANUAL'
  reason: string | null
  reading: Reading | null
}

export interface Eligibility {
  eligible: boolean
  failedRules: string[]
  policyVersion: string
  checkedAt: string
}

export interface Fact {
  id: string
  text: string
  kind: 'GOOD' | 'PLAIN' | 'CONCERN'
}

export interface MemoPoint {
  text: string
  citations: string[]
}

export interface Memo {
  status: 'DRAFTED' | 'FACTS_ONLY'
  reason: string | null
  memo: { strengths: MemoPoint[]; risks: MemoPoint[]; questions: MemoPoint[]; summary: string } | null
  facts: Fact[]
  createdAt: string | null
}

export interface Checks {
  /** `related`: applications of other people that share a file, transactions or a PAN with this one. */
  findings: { identity: Fact[]; cashFlow: Fact[]; signals: Fact[]; related: string[] }
  analysis: { findings: MemoPoint[]; questions: MemoPoint[]; summary: string } | null
  noAnalysis: string | null
  createdAt: string
}

export type Outcome = 'APPROVE' | 'REJECT'
export type Verdict = 'CONFIRM' | 'RETURN'

export interface Proposal {
  id: number
  outcome: Outcome
  reason: string
  proposedBy: string
  proposedAt: string
}

export interface AuditEvent {
  actorId: string
  action: string
  fromStatus: string | null
  toStatus: string
  correlationId: string
  occurredAt: string
}

export interface Offer {
  offerId: number
  loanAmount: string
  processingFee: string
  taxOnFee: string
  netDisbursed: string
  annualInterestRate: string
  annualPercentageRate: string
  tenorMonths: number
  instalment: string
  totalInterest: string
  totalRepayable: string
  coolingOffDays: number
  grievanceContact: string
  policyVersion: string
  createdAt: string
  expiresAt: string
  schedule: { number: number; principal: string; interest: string; total: string }[]
}

export type LoanStatus = 'AWAITING_DISBURSEMENT' | 'DISBURSEMENT_FAILED' | 'ACTIVE' | 'CLOSED'

export interface Loan {
  id: string
  status: LoanStatus
  acceptedAt: string
}

export interface Statement {
  id: string
  /** Null until the schedule is made, a moment after the payout. */
  accountId: string | null
  status: LoanStatus
  principalOutstanding: string
  totalPaid: string
  daysPastDue: number
  acceptedAt: string
  disbursedAt: string | null
  instalments: Instalment[]
}

export interface Instalment {
  number: number
  dueOn: string
  principal: string
  interest: string
  amount: string
  received: string
  balanceAfter: string
  paid: boolean
  late: boolean
}

export interface Transaction {
  id: number
  kind: 'DISBURSEMENT' | 'REPAYMENT'
  reference: string
  bookedAt: string
  amount: string
  principal: string
  interest: string
  fee: string
  tax: string
  overpaid: string
}

/** One party's account in a loan. A borrower gets only their own. */
export interface LoanAccount {
  accountId: string
  holder: 'BORROWER' | 'LENDER' | 'ORIGINATOR'
  schedule: Pick<Instalment, 'number' | 'dueOn' | 'principal' | 'interest' | 'amount'>[]
}

export interface LenderSchedule {
  accountId: string | null
  paidOut: string
  received: string
  principalOutstanding: string
  interestEarned: string
  feeEarned: string
  taxToPay: string
  owedToBorrower: string
  receipts: {
    number: number
    dueOn: string
    principalDue: string
    interestDue: string
    principalReceived: string
    interestReceived: string
    stillDue: string
    late: boolean
  }[]
}

export interface Product {
  name: string
  version: string
  minAmount: string
  maxAmount: string
  minTenorMonths: number
  maxTenorMonths: number
  annualRate: string
  processingFeePercent: string
  feeTaxPercent: string
  minMonthsInBusiness: number
  minAnnualTurnover: string
  maxPercentOfTurnover: string
  coolingOffDays: number
  offerValidDays: number
}

export interface PolicyAnswer {
  status: 'ANSWERED' | 'NOT_FOUND' | 'CLAUSES_ONLY'
  answer: string | null
  reason: string | null
  clauses: { id: string; title: string; reference: string; text: string }[]
}

export interface Agent {
  agent: string
  version: string | null
  model: string | null
  /** Why it does not work on real applications with AI, or null. */
  blocked: string | null
}

export interface Scorecard {
  id: number
  passed: boolean
  passRates: Record<string, number>
  failures: string[]
  createdAt: string
}

export interface GovernanceReport {
  id: number
  periodStart: string
  periodEnd: string
  runs: number
  unreadAnswers: number
  findings: { kind: string; agent: string; detail: string; recommendation: string }[]
}
