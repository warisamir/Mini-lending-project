import { ApiError, ask, type Call, type Transport } from './client'
import type {
  Agent, Analysis, Application, ApplicationDetails, AuditEvent, Checks, Consent, ConsentAction, ConsentPurpose, DocumentKind,
  Eligibility, GovernanceReport, LenderSchedule, Loan, LoanAccount, LoanDocument, Memo, Offer, Outcome, Page, PolicyAnswer, Product, Proposal, Scorecard,
  Statement, Transaction, Verdict,
} from './types'

/** Every server call that the screens make. */
export function lendingApi(transport: Transport) {
  const read = async <T>(path: string, call?: Call) => (await ask(transport, path, call)).json() as Promise<T>
  const post = <T>(path: string, json?: unknown) => read<T>(path, { method: 'POST', json })
  const act = async (path: string, call: Call = { method: 'POST' }) => {
    await ask(transport, path, call)
  }
  /** For things that may not exist yet: the server answers 404 or 409, the screen shows nothing. */
  const maybe = async <T>(request: Promise<T>): Promise<T | null> =>
    request.catch((cause) => {
      if (cause instanceof ApiError && (cause.status === 404 || cause.status === 409)) return null
      throw cause
    })
  const of = (id: string) => `/applications/${encodeURIComponent(id)}`

  return {
    applications: (page = 0, size = 50) => read<Page<Application>>(`/applications?page=${page}&size=${size}`),
    application: (id: string) => read<Application>(of(id)),
    create: (details: ApplicationDetails) => post<Application>('/applications', details),
    edit: (id: string, version: number, details: ApplicationDetails) =>
      act(of(id), { method: 'PUT', json: { version, details } }),
    submit: (id: string) => act(`${of(id)}/submit`),
    withdraw: (id: string) => act(`${of(id)}/withdraw`),

    consents: (id: string) => read<Consent[]>(`${of(id)}/consents`),
    consent: (id: string, purpose: ConsentPurpose, action: ConsentAction, noticeVersion: string) =>
      post<Consent>(`${of(id)}/consents`, { purpose, action, noticeVersion }),

    documents: (id: string) => read<LoanDocument[]>(`${of(id)}/documents`),
    upload: (id: string, kind: DocumentKind, file: File) => {
      const form = new FormData()
      form.append('file', file)
      return read<LoanDocument>(`${of(id)}/documents?kind=${kind}`, { method: 'POST', form })
    },
    documentFile: async (id: string, documentId: string) =>
      (await ask(transport, `${of(id)}/documents/${documentId}/content`)).blob(),
    analyse: (id: string, documentId: string) => post<Analysis>(`${of(id)}/documents/${documentId}/analysis`),

    startReview: (id: string) => act(`${of(id)}/start-review`),
    eligibility: (id: string) => maybe(read<Eligibility>(`${of(id)}/eligibility-checks/latest`)),
    checkEligibility: (id: string) => post<Eligibility>(`${of(id)}/eligibility-checks`),
    checks: (id: string) => maybe(read<Checks>(`${of(id)}/checks`)),
    runChecks: (id: string) => post<Checks>(`${of(id)}/checks`),
    memo: (id: string) => maybe(read<Memo>(`${of(id)}/memo`)),
    draftMemo: (id: string) => post<Memo>(`${of(id)}/memo`),
    proposal: (id: string) => maybe(read<Proposal>(`${of(id)}/proposals/current`)),
    propose: (id: string, outcome: Outcome, reason: string) => post<Proposal>(`${of(id)}/proposals`, { outcome, reason }),
    review: (id: string, proposalId: number, verdict: Verdict, reason: string) =>
      act(`${of(id)}/reviews`, { method: 'POST', json: { proposalId, verdict, reason } }),
    history: (id: string) => read<AuditEvent[]>(`${of(id)}/audit-events`),

    offer: (id: string) => maybe(read<Offer>(`${of(id)}/offer`)),
    accept: (id: string, offerId: number) => post<Loan>(`${of(id)}/offer/accept`, { offerId, keyFactsRead: true }),
    loan: (id: string) => maybe(read<Loan>(`${of(id)}/loan`)),
    statement: (loanId: string) => read<Statement>(`/loans/${loanId}`),
    transactions: (loanId: string) => read<Transaction[]>(`/loans/${loanId}/transactions`),
    accounts: (loanId: string) => read<LoanAccount[]>(`/loans/${loanId}/accounts`),
    lenderSchedule: (loanId: string) => read<LenderSchedule>(`/loans/${loanId}/lender-schedule`),
    product: () => read<Product>('/product'),
    retryPayout: (loanId: string) => post<Loan>(`/loans/${loanId}/retry-disbursement`),
    /** The same key for the same click: a repeat after a lost answer is not a second payment. */
    repay: (loanId: string, amount: string, key: string) =>
      act('/payments', { method: 'POST', json: { loanId, amount }, headers: { 'Idempotency-Key': key } }),

    askPolicy: (question: string) => post<PolicyAnswer>('/policy/questions', { question }),

    agents: () => read<Agent[]>('/agents'),
    evaluate: (agent: string) => post<Scorecard>(`/agents/${agent}/evaluations`),
    approve: (agent: string, scorecardId: number) =>
      act(`/agents/${agent}/approvals`, { method: 'POST', json: { scorecardId } }),
    switchAgent: (agent: string, enabled: boolean, reason: string) =>
      act(`/agents/${agent}/switch`, { method: 'POST', json: { enabled, reason } }),
    governance: () => maybe(read<GovernanceReport>('/governance/reports/latest')),
    checkGovernance: () => post<GovernanceReport>('/governance/reports'),
  }
}

export type LendingApi = ReturnType<typeof lendingApi>
