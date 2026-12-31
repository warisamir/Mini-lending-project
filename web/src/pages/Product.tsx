import { useSession } from '../auth/session'
import { plural, rupees } from '../lib/format'
import { useLoad } from '../lib/useLoad'
import { Facts, Loading } from '../ui/parts'

/** The product as the server is set up now. A contract keeps the terms it was made with. */
export function ProductFacts({ contractVersion }: { contractVersion?: string }) {
  const { api } = useSession()
  const product = useLoad('product', () => api.product())
  return (
    <Loading {...product}>
      {(data) => (
        <>
          {contractVersion && contractVersion !== data.version && (
            <p className="note">This loan was made under version {contractVersion}. Its own terms are in the contract. Below is the product as it is today.</p>
          )}
          <Facts rows={[
            ['Name', data.name], ['Version', data.version],
            ['Loan amount', `${rupees(data.minAmount)} to ${rupees(data.maxAmount)}`],
            ['Time to repay', `${data.minTenorMonths} to ${data.maxTenorMonths} months, in equal monthly instalments`],
            ['Interest', `${Number(data.annualRate)}% a year, on what is still owed`],
            ['Fee', `${Number(data.processingFeePercent)}% of the loan, plus ${Number(data.feeTaxPercent)}% tax on the fee`],
            ['Time in business', `At least ${plural(data.minMonthsInBusiness, 'month')}`],
            ['Yearly turnover', `At least ${rupees(data.minAnnualTurnover)}`],
            ['Largest loan for a business', `${Number(data.maxPercentOfTurnover)}% of its yearly turnover`],
            ['Security', 'None (unsecured)'],
            ['Time to change your mind', plural(data.coolingOffDays, 'day')], ['An offer stays open', plural(data.offerValidDays, 'day')],
          ]} />
          <p className="fine">Pilot numbers, not final. They cannot be changed from this screen.</p>
        </>
      )}
    </Loading>
  )
}

export function Product() {
  return (
    <>
      <div className="title"><h1>Our loan product</h1></div>
      <ProductFacts />
    </>
  )
}
