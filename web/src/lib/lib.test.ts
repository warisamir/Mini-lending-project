import { describe, expect, it } from 'vitest'
import type { Consent } from '../api/types'
import { rupees, spoken, words } from './format'
import { isGranted } from './notices'
import { examplePlan, planOf, received } from './plan'

describe('the example plan', () => {
  it('gives the same figures as the server for 5 lakh over 12 months', () => {
    const plan = examplePlan(500_000, 12)
    expect(plan[0]!.principal + plan[0]!.interest).toBeCloseTo(45_840, 2)
    expect(plan.reduce((sum, step) => sum + step.principal + step.interest, 0)).toBeCloseTo(550_079.95, 2)
    expect(received(500_000)).toBe(488_200)
  })

  it.each([[50_000, 3], [333_333, 7], [1_000_000, 24]])('repays exactly %i over %i months', (amount, months) => {
    const plan = examplePlan(amount, months)
    expect(plan).toHaveLength(months)
    expect(plan.reduce((sum, step) => sum + step.principal, 0)).toBeCloseTo(amount, 2)
  })

  it('marks the paid steps of a real loan and carries the balance down', () => {
    const steps = planOf('300.00', [{ principal: '100.10', interest: '3.00' }, { principal: '199.90', interest: '2.00' }], 1)
    expect(steps.map((step) => [step.balance, step.paid])).toEqual([[300, true], [199.9, false]])
  })
})

describe('Indian numbers and words', () => {
  it('groups in lakhs and shows paise only when there are any', () => {
    expect(rupees('1000000.00')).toBe('₹10,00,000')
    expect(rupees('45840.05')).toBe('₹45,840.05')
    expect(spoken('650000')).toBe('6.5 lakh')
    expect(spoken(12_500_000)).toBe('1.25 crore')
    expect(spoken('')).toBe('')
  })

  it('reads server names', () => {
    expect(words('SOLE_PROPRIETORSHIP')).toBe('Sole proprietorship')
    expect(words('GST_ANNUAL_RETURN')).toBe('GST annual return')
  })
})

it('counts only the newest entry of a permission, in any order', () => {
  const entry = (action: Consent['action'], recordedAt: string): Consent =>
    ({ purpose: 'AI_DOCUMENT_ANALYSIS', action, recordedAt, noticeVersion: '1' })
  const history = [entry('REVOKED', '2026-12-02T00:00:00Z'), entry('GRANTED', '2026-12-01T00:00:00Z')]
  expect(isGranted(history, 'AI_DOCUMENT_ANALYSIS')).toBe(false)
  expect(isGranted(history, 'CREDIT_BUREAU_CHECK')).toBe(false)
})
