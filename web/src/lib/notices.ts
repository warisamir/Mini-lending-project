import type { Consent, ConsentPurpose } from '../api/types'

/** Stored with every consent. Change it whenever a word below changes. A lawyer has not checked these texts yet. */
export const NOTICE_VERSION = 'web-1'

export const NOTICES: { purpose: ConsentPurpose; title: string; text: string; required: boolean }[] = [
  {
    purpose: 'APPLICATION_PROCESSING', required: true, title: 'Handle my application',
    text: 'We use the details and documents you give us to decide on this loan, and for nothing else.',
  },
  {
    purpose: 'CREDIT_BUREAU_CHECK', required: true, title: 'Check my credit history',
    text: 'We may ask a credit bureau how the business has repaid earlier loans.',
  },
  {
    purpose: 'AI_DOCUMENT_ANALYSIS', required: false, title: 'Let AI read my documents',
    text: 'AI finds dates and amounts in your documents and drafts notes for our staff. A person always decides. If you say no, only people read them.',
  },
]

/** The newest entry for a purpose counts. */
export function isGranted(history: Consent[], purpose: ConsentPurpose): boolean {
  const newest = history.filter((entry) => entry.purpose === purpose)
    .reduce<Consent | null>((last, entry) => (!last || entry.recordedAt >= last.recordedAt ? entry : last), null)
  return newest?.action === 'GRANTED'
}
