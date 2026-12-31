import { useState, type FormEvent } from 'react'
import { BUSINESS_TYPES, type ApplicationDetails, type BusinessType } from '../api/types'
import { spoken, words } from '../lib/format'
import { TERMS } from '../lib/plan'
import { Button, ErrorNote, useAction } from '../ui/parts'

const EMPTY: ApplicationDetails = {
  businessName: '', businessType: 'PRIVATE_LIMITED', requestedAmount: '', tenorMonths: 12, purpose: '',
  operatingSince: '', annualTurnover: '',
}
const digits = (text: string) => text.replace(/[^\d.]/g, '')

export function ApplicationForm({ start = EMPTY, action, onSave }: {
  start?: ApplicationDetails
  action: string
  onSave: (details: ApplicationDetails) => Promise<unknown>
}) {
  const [details, setDetails] = useState(start)
  const { busy, error, run } = useAction()
  const set = (change: Partial<ApplicationDetails>) => setDetails((old) => ({ ...old, ...change }))
  const save = (event: FormEvent) => {
    event.preventDefault()
    void run('save', () => onSave(details))
  }
  return (
    <form className="form" onSubmit={save}>
      <label className="wide">Registered name of the business
        <input required maxLength={200} value={details.businessName} autoComplete="organization"
          onChange={(event) => set({ businessName: event.target.value })} />
      </label>
      <label>Type of business
        <select value={details.businessType} onChange={(event) => set({ businessType: event.target.value as BusinessType })}>
          {BUSINESS_TYPES.map((type) => <option key={type} value={type}>{words(type)}</option>)}
        </select>
      </label>
      <label>Operating since
        <input required type="date" max={new Date().toISOString().slice(0, 10)} value={details.operatingSince}
          onChange={(event) => set({ operatingSince: event.target.value })} />
      </label>
      <label>Yearly turnover, in rupees
        <input required inputMode="decimal" pattern="\d{1,13}(\.\d{1,2})?" value={details.annualTurnover}
          onChange={(event) => set({ annualTurnover: digits(event.target.value) })} />
        <small>{spoken(details.annualTurnover)}</small>
      </label>
      <label>Loan amount, in rupees
        <input required inputMode="decimal" pattern="\d{1,13}(\.\d{1,2})?" value={details.requestedAmount}
          onChange={(event) => set({ requestedAmount: digits(event.target.value) })} />
        <small>{spoken(details.requestedAmount) || 'From 50,000 to 10 lakh'}</small>
      </label>
      <label>Months to repay
        <input required type="number" min={TERMS.minMonths} max={TERMS.maxMonths} value={details.tenorMonths}
          onChange={(event) => set({ tenorMonths: Number(event.target.value) })} />
        <small>From {TERMS.minMonths} to {TERMS.maxMonths}</small>
      </label>
      <label className="wide">What the money is for
        <textarea required maxLength={500} rows={3} value={details.purpose}
          onChange={(event) => set({ purpose: event.target.value })} />
      </label>
      <div className="wide">
        <ErrorNote error={error} />
        <Button type="submit" busy={busy !== null}>{action}</Button>
      </div>
    </form>
  )
}
