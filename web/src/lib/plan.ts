export interface PlanStep {
  /** Owed before this instalment. */
  balance: number
  principal: number
  interest: number
  paid?: boolean
}

/** The published terms, for the example on the first page. A real offer always comes from the server. */
export const TERMS = {
  minAmount: 50_000,
  maxAmount: 1_000_000,
  minMonths: 3,
  maxMonths: 24,
  annualRate: 18,
  feePercent: 2,
  feeTaxPercent: 18,
} as const

const paisa = (value: number) => Math.round(value * 100) / 100

/** Same method as RepaymentPlan.java: equal instalments on a reducing balance, the last one takes the rounding. */
export function examplePlan(amount: number, months: number, annualRate: number = TERMS.annualRate): PlanStep[] {
  const rate = annualRate / 1200
  const instalment = paisa((amount * rate) / (1 - (1 + rate) ** -months))
  let balance = amount
  return Array.from({ length: months }, (_, index) => {
    const interest = paisa(balance * rate)
    const principal = index === months - 1 ? balance : paisa(instalment - interest)
    const step = { balance, principal, interest }
    balance = paisa(balance - principal)
    return step
  })
}

export function received(amount: number): number {
  const fee = (amount * TERMS.feePercent) / 100
  return paisa(amount - fee - (fee * TERMS.feeTaxPercent) / 100)
}

/** Turns the instalments of a server offer into steps. */
export function planOf(loanAmount: string, schedule: { principal: string; interest: string }[], paid = 0): PlanStep[] {
  let balance = Number(loanAmount)
  return schedule.map((part, index) => {
    const step = { balance, principal: Number(part.principal), interest: Number(part.interest), paid: index < paid }
    balance = paisa(balance - step.principal)
    return step
  })
}
