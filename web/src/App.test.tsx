import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it } from 'vitest'
import { lendingApi } from './api/lending'
import type { Role } from './api/types'
import { App } from './App'
import { previewTransport, sampleStore, type Store } from './preview/backend'

let store: Store
beforeEach(() => {
  store = sampleStore()
})

function open(path: string, role: Role) {
  window.history.pushState({}, '', path)
  const userId = `preview-${role}`
  const signIn = async () => ({
    userId, name: role, roles: [role], api: lendingApi(previewTransport(store, userId)), signOut: () => {},
  })
  render(<App signIn={signIn} />)
  return userEvent.setup()
}
const status = (id: string) => store.entries.find((one) => one.application.id === id)!.application.status

describe('a borrower', () => {
  it('sees the example change with the sliders, without signing in', () => {
    window.history.pushState({}, '', '/')
    render(<App signIn={() => Promise.reject(new Error('not needed'))} />)
    expect(screen.getByText('₹45,840')).toBeTruthy()
    expect(screen.getByText(/Example, not an offer/)).toBeTruthy()
  })

  it('fills in an application and saves a draft', async () => {
    const user = open('/app/applications/new', 'APPLICANT')
    await user.type(await screen.findByLabelText(/Registered name/), 'Iyer Tools')
    await user.type(screen.getByLabelText(/Operating since/), '2019-04-01')
    await user.type(screen.getByLabelText(/Yearly turnover/), '40,00,000')
    await user.type(screen.getByLabelText(/Loan amount/), '4,00,000')
    await user.type(screen.getByLabelText(/What the money is for/), 'A lathe')
    await user.click(screen.getByRole('button', { name: 'Save and continue' }))
    expect(await screen.findByRole('heading', { name: 'Iyer Tools' })).toBeTruthy()
    expect(store.entries[0]!.application).toMatchObject({ requestedAmount: '400000', annualTurnover: '4000000', status: 'DRAFT' })
  })

  it('cannot send an application before giving the needed permissions', async () => {
    const user = open('/app/applications/a1', 'APPLICANT')
    await user.click(await screen.findByRole('button', { name: 'Send application' }))
    expect((await screen.findByRole('alert')).textContent).toMatch(/has not given permission/)

    for (const name of [/Handle my application/, /Check my credit history/]) {
      await user.click(screen.getByRole('checkbox', { name }))
      await waitFor(() => expect(screen.getByRole<HTMLInputElement>('checkbox', { name }).checked).toBe(true))
    }
    expect(screen.getByRole<HTMLInputElement>('checkbox', { name: /Let AI read/ }).checked).toBe(false)
    await user.click(screen.getByRole('button', { name: 'Send application' }))
    await waitFor(() => expect(status('a1')).toBe('SUBMITTED'))
  })

  it('withdraws only after a second click', async () => {
    const user = open('/app/applications/a1', 'APPLICANT')
    await user.click(await screen.findByRole('button', { name: 'Withdraw application' }))
    expect(status('a1')).toBe('DRAFT')
    await user.click(screen.getByRole('button', { name: /Yes, withdraw/ }))
    await waitFor(() => expect(status('a1')).toBe('WITHDRAWN'))
  })

  it('accepts only after confirming the key facts, then sees the loan', async () => {
    const user = open('/app/applications/a2', 'APPLICANT')
    const accept = await screen.findByRole<HTMLButtonElement>('button', { name: 'Accept the loan' })
    expect(accept.disabled).toBe(true)
    expect(screen.getByText(/^\d\d\.\d\d%$/)).toBeTruthy()
    await user.click(screen.getByRole('checkbox', { name: /I have read these key facts/ }))
    await user.click(accept)
    expect(await screen.findByText('0 of 18')).toBeTruthy()
  })

  it('pays one instalment', async () => {
    const user = open('/app/applications/a4', 'APPLICANT')
    expect(await screen.findByText('2 of 9')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: /^Pay / }))
    expect(await screen.findByText('3 of 9')).toBeTruthy()
  })
})

it('works out the same yearly cost as the server for the made-up loans', async () => {
  store.entries[1]!.application.requestedAmount = '500000.00'
  store.entries[1]!.application.tenorMonths = 12
  const offer = await lendingApi(previewTransport(store, 'preview-APPLICANT')).offer('a2')
  expect(offer!.annualPercentageRate).toBe('22.63')
})

describe('the loan page', () => {
  it('shows a borrower the schedule, transactions, contract and product, but not the lender side', async () => {
    const user = open('/app/applications/a4', 'APPLICANT')
    await user.click(await screen.findByRole('link', { name: /Schedule, transactions/ }))
    await user.click(await screen.findByRole('button', { name: 'Schedule' }))
    expect(await screen.findAllByText('Paid', { selector: '.status' })).toHaveLength(2)
    expect(screen.getByText('BOR-00000003')).toBeTruthy()
    expect(screen.getAllByRole('columnheader').map((one) => one.textContent))
      .toEqual(['No.', 'Date', 'Loan part', 'Interest', 'Charges', 'To pay', 'Paid', 'Outstanding', 'State'])
    expect(screen.getAllByText('₹7,080').length).toBeGreaterThan(0)
    expect(screen.queryByRole('button', { name: 'Lender' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Originator' })).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Transactions' }))
    expect(await screen.findByText('Loan received')).toBeTruthy()
    expect(screen.getAllByText('Repayment paid')).toHaveLength(2)
    await user.click(screen.getByRole('button', { name: 'Charges' }))
    expect(await screen.findByText('Processing fee')).toBeTruthy()
    expect(screen.getByText('₹7,080')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Contract' }))
    expect(screen.getByText(/There is no signed agreement yet/)).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Product' }))
    expect(await screen.findByText('Working capital loan')).toBeTruthy()
  })

  it('shows staff the schedule, transactions and charges of each party, and no button to pay', async () => {
    const user = open('/app/desk/a4', 'ANALYST')
    await user.click(await screen.findByRole('link', { name: 'Open the loan' }))
    expect(await screen.findByText('2 of 9')).toBeTruthy()
    expect(screen.queryByRole('button', { name: /^Pay / })).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Lender' }))
    expect(await screen.findByText('LEN-00000003')).toBeTruthy()
    // The lender's outstanding is worked out from its own rows and must match the borrower's.
    expect(screen.getAllByText('₹2,36,763.36')).toHaveLength(2)
    await user.click(screen.getByRole('button', { name: 'Transactions' }))
    expect(await screen.findAllByText('Repayment received')).toHaveLength(2)
    await user.click(screen.getByRole('button', { name: 'Charges' }))
    expect(await screen.findByText('Government, through the lender')).toBeTruthy()
    await user.click(screen.getByRole('button', { name: 'Originator' }))
    expect(await screen.findByText('ORG-00000003')).toBeTruthy()
  })

  it.each([['a1', 'Application'], ['a2', 'Disbursal'], ['a4', null]])('shows the stage of %s: %s', async (id, stage) => {
    open(`/app/applications/${id}`, 'APPLICANT')
    const progress = await screen.findByRole('list', { name: 'Progress' })
    expect(progress.querySelector('[aria-current]')?.textContent ?? null).toBe(stage)
    expect(within(progress).getAllByRole('listitem').map((one) => one.textContent)).toEqual(['Application', 'Approval', 'Disbursal'])
  })

  it('falls back to the summary when a borrower asks for the lender tab', async () => {
    open('/app/applications/a4/loan?tab=lender', 'APPLICANT')
    expect(await screen.findByRole('heading', { name: 'Loan details' })).toBeTruthy()
  })
})

describe('staff', () => {
  it('see the queue without drafts', async () => {
    open('/app', 'ANALYST')
    expect(await screen.findByRole('link', { name: 'Verma Steel Works' })).toBeTruthy()
    expect(screen.queryByText('Sharma Textiles')).toBeNull()
  })

  it('must give a reason to propose, and cannot confirm their own proposal', async () => {
    const user = open('/app/desk/a6', 'ANALYST')
    const propose = await screen.findByRole<HTMLButtonElement>('button', { name: 'Propose approval' })
    expect(propose.disabled).toBe(true)
    await user.type(screen.getByLabelText('Your reason'), 'Steady credits')
    await user.click(propose)
    expect(await screen.findByText('Someone else has to check your proposal.')).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Confirm/ })).toBeNull()
  })

  it('run the checks and get a link to the application that shares a document', async () => {
    const user = open('/app/desk/a6', 'ANALYST')
    await user.click(await screen.findByRole('button', { name: 'Run the checks' }))
    expect(await screen.findByText(/also appears in 1 application of someone else/)).toBeTruthy()
    expect(screen.getByText(/overdrawn after transactions on 4 days/)).toBeTruthy()
    await user.click(screen.getByRole('link', { name: 'application a7' }))
    expect(await screen.findByRole('heading', { name: 'Nair Spices' })).toBeTruthy()
  })

  it('confirm as a second person', async () => {
    const user = open('/app/desk/a7', 'APPROVER')
    await user.type(await screen.findByLabelText('What you checked'), 'Statement and rules')
    await user.click(screen.getByRole('button', { name: 'Confirm: approve' }))
    await waitFor(() => expect(status('a7')).toBe('APPROVED'))
  })

  it('see text from documents as text, never as page code', async () => {
    const reading = store.entries.find((one) => one.application.id === 'a6')!.documents[0]!.reading!
    reading.fields[0]!.quote = '<img src=x onerror="alert(1)">'
    open('/app/desk/a6', 'ANALYST')
    expect(await screen.findByText('<img src=x onerror="alert(1)">')).toBeTruthy()
    expect(document.querySelector('img')).toBeNull()
  })
})

describe('screens for other roles', () => {
  it.each<[string, Role]>([['/app/desk', 'APPLICANT'], ['/app/agents', 'APPROVER'], ['/app/applications', 'AI_OWNER']])(
    '%s is closed to %s', async (path, role) => {
      open(path, role)
      expect(await screen.findByText('Your account cannot open this page.')).toBeTruthy()
    })
})

it('lets the AI owner approve only a version that passed its test', async () => {
  const user = open('/app/agents', 'AI_OWNER')
  const card = within((await screen.findByRole('heading', { name: 'Document' })).closest('li')!)
  expect(card.queryByRole('button', { name: 'Approve this version' })).toBeNull()
  await user.click(card.getByRole('button', { name: 'Run its test' }))
  await user.click(await card.findByRole('button', { name: 'Approve this version' }))
  expect(await card.findByText('Working')).toBeTruthy()
})
