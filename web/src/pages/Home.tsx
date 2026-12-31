import { useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { rupees, spoken } from '../lib/format'
import { examplePlan, received, TERMS } from '../lib/plan'
import { Stepwell } from '../scene/Stepwell'
import { Wordmark } from '../ui/Shell'

const JOURNEY = [
  ['Apply', 'Tell us about the business and upload a bank statement, a GST return and a registration certificate as PDFs.'],
  ['Two people check it', 'An analyst studies the application and proposes a decision. A second person must confirm it.'],
  ['See the full cost', 'You get every charge, the yearly cost and each instalment on one page, before you agree to anything.'],
  ['Step down to zero', 'The money is sent once you accept. Each month you pay one step, until nothing is owed.'],
] as const

export function Home() {
  const [amount, setAmount] = useState(500_000)
  const [months, setMonths] = useState(12)
  const plan = useMemo(() => examplePlan(amount, months), [amount, months])
  const instalment = plan[0]!.principal + plan[0]!.interest
  const interest = plan.reduce((sum, step) => sum + step.interest, 0)

  return (
    <div className="home">
      <header className="bar clear">
        <Wordmark />
        <Link className="button quiet" to="/app">Sign in</Link>
      </header>
      <main>
        <section className="hero">
          <div className="hero-words">
            <h1>A loan you can see the bottom of</h1>
            <p className="lead">
              Working capital for Indian businesses. Every month is one step down, and every rupee of the cost is on
              show before you sign.
            </p>
            <Link className="button main big" to="/app/applications/new">Apply for a loan</Link>
          </div>
          <Stepwell steps={plan} largest={TERMS.maxAmount} walk
            label={`${rupees(amount)} repaid in ${months} monthly steps of about ${rupees(Math.round(instalment))}`} />
          <form className="calculator" aria-label="Example loan" onSubmit={(event) => event.preventDefault()}>
            <label>
              <span>Borrow <output>{rupees(amount)}<small>{spoken(amount)}</small></output></span>
              <input type="range" min={TERMS.minAmount} max={TERMS.maxAmount} step={25_000} value={amount}
                aria-valuetext={rupees(amount)} onChange={(event) => setAmount(Number(event.target.value))} />
            </label>
            <label>
              <span>Repay over <output>{months} months</output></span>
              <input type="range" min={TERMS.minMonths} max={TERMS.maxMonths} value={months}
                aria-valuetext={`${months} months`} onChange={(event) => setMonths(Number(event.target.value))} />
            </label>
            <dl>
              <div><dt>Each month</dt><dd>{rupees(Math.round(instalment))}</dd></div>
              <div><dt><i className="key vermilion" />Interest in all</dt><dd>{rupees(Math.round(interest))}</dd></div>
              <div><dt>You receive</dt><dd>{rupees(received(amount))}</dd></div>
            </dl>
            <p className="fine">
              Example, not an offer. {TERMS.annualRate}% interest a year, a {TERMS.feePercent}% fee and{' '}
              {TERMS.feeTaxPercent}% tax on the fee, taken from the loan.
            </p>
          </form>
        </section>
        <section className="journey" aria-labelledby="journey">
          <h2 id="journey">From application to the last instalment</h2>
          <ol>
            {JOURNEY.map(([title, text]) => <li key={title}><h3>{title}</h3><p>{text}</p></li>)}
          </ol>
        </section>
        <section className="promise">
          <h2>People decide. Software shows its working.</h2>
          <p>
            AI may read your documents, but only if you allow it, and it can never approve or reject a loan. Every value
            it finds is shown with the page and the words it came from. You can take your permission back at any time.
          </p>
        </section>
      </main>
      <footer>Pilot. Use made-up details only. Payments are simulated and no money moves.</footer>
    </div>
  )
}
