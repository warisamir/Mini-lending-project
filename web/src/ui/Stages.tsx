import type { ApplicationStatus, LoanStatus } from '../api/types'

const STAGES = ['Application', 'Approval', 'Disbursal'] as const
const STAGE_OF: Record<ApplicationStatus, number> = {
  DRAFT: 0, WITHDRAWN: 0, SUBMITTED: 1, IN_REVIEW: 1, DECISION_PROPOSED: 1, REJECTED: 1, APPROVED: 2,
}

/** The three stages of every loan. All are done once the money is paid out. */
export function Stages({ application, loan }: { application: ApplicationStatus; loan?: LoanStatus }) {
  const here = loan === 'ACTIVE' || loan === 'CLOSED' ? STAGES.length : STAGE_OF[application]
  return (
    <ol className="stages" aria-label="Progress">
      {STAGES.map((stage, index) => (
        <li key={stage} className={index < here ? 'done' : index === here ? 'here' : ''}
          aria-current={index === here ? 'step' : undefined}>{stage}</li>
      ))}
    </ol>
  )
}
