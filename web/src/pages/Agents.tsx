import { useState } from 'react'
import type { Agent, GovernanceReport, Scorecard } from '../api/types'
import { useSession } from '../auth/session'
import { moment, plural, words } from '../lib/format'
import { useLoad } from '../lib/useLoad'
import { Button, ErrorNote, Loading, ReasonForm, Section, useAction } from '../ui/parts'

const WORK: Record<string, string> = {
  INTAKE: 'Turns messages into a draft application', DOCUMENT: 'Reads statements, returns and certificates',
  BUSINESS_VERIFICATION: 'Compares names and tax numbers', CASH_FLOW: 'Studies money in and out',
  FRAUD_SIGNALS: 'Looks for signs of a changed or reused document', POLICY: 'Answers questions about the rules',
  CREDIT_MEMO: 'Drafts strengths, risks and questions', COMPLIANCE_REVIEW: 'Checks what the borrower was told',
  SERVICING: 'Drafts reminders', BORROWER_SUPPORT: 'Answers borrowers',
}
const NOT_BUILT = 'Not built yet'
/** Exact checks in code: nothing to test, approve or switch off. */
const NO_AI = 'Runs as fixed checks, without AI'

export function Agents() {
  const { api } = useSession()
  const agents = useLoad('agents', () => api.agents())
  const report = useLoad('governance', () => api.governance())
  return (
    <>
      <div className="title"><h1>AI agents</h1></div>
      <p className="lead">An agent works on real applications only after it passes its test and you approve that version.</p>
      <Loading {...report}>{(data) => <Governance report={data} reload={report.reload} />}</Loading>
      <Loading {...agents}>
        {(items) => (
          <>
            <ul className="agents">
              {items.filter((item) => item.blocked !== NOT_BUILT && item.blocked !== NO_AI).map((item) => <AgentCard key={item.agent} agent={item} reload={agents.reload} />)}
            </ul>
            <Section title="Done by fixed checks, without AI">
              <Planned agents={items.filter((item) => item.blocked === NO_AI)} />
            </Section>
            <Section title="Not built yet">
              <Planned agents={items.filter((item) => item.blocked === NOT_BUILT)} />
            </Section>
          </>
        )}
      </Loading>
    </>
  )
}

function Planned({ agents }: { agents: Agent[] }) {
  return (
    <ul className="planned">
      {agents.map((item) => <li key={item.agent}><strong>{words(item.agent)}</strong> {WORK[item.agent]}</li>)}
    </ul>
  )
}

function Governance({ report, reload }: { report: GovernanceReport | null; reload: () => Promise<void> }) {
  const { api } = useSession()
  const { busy, error, run } = useAction()
  return (
    <Section title="Daily check" aside={(
      <Button look="quiet" busy={busy !== null} onClick={() => run('check', async () => { await api.checkGovernance(); await reload() })}>Check now</Button>
    )}>
      <ErrorNote error={error} />
      {!report ? <p className="empty">No report yet.</p> : (
        <>
          <p className={`note ${report.findings.length === 0 ? 'good' : 'bad'}`}>
            {report.findings.length === 0 ? 'Nothing found' : `${plural(report.findings.length, 'finding')}`} in {plural(report.runs, 'live run')}, {moment(report.periodStart)} to {moment(report.periodEnd)}.
          </p>
          <ul className="findings">
            {report.findings.map((finding) => (
              <li key={`${finding.kind} ${finding.agent} ${finding.detail}`}>
                <strong>{words(finding.agent)}: {words(finding.kind).toLowerCase()}</strong><p>{finding.detail}</p><small>{finding.recommendation}</small>
              </li>
            ))}
          </ul>
        </>
      )}
    </Section>
  )
}

function AgentCard({ agent, reload }: { agent: Agent; reload: () => Promise<void> }) {
  const { api } = useSession()
  const { busy, error, run } = useAction()
  const [card, setCard] = useState<Scorecard | null>(null)
  const [switching, setSwitching] = useState(false)
  const off = agent.blocked === 'The agent is switched off'
  return (
    <li>
      <header><h2>{words(agent.agent)}</h2><span className={`status ${agent.blocked ? 'plain' : 'good'}`}>{agent.blocked ? 'Not working' : 'Working'}</span></header>
      <p>{WORK[agent.agent]}</p>
      <small>{agent.blocked ?? 'Approved for real applications'}. Version {agent.version}, {agent.model?.split('/').pop()}</small>
      <ErrorNote error={error} />
      {busy === 'test' && <p className="waiting" role="status">Testing. This can take a few minutes.</p>}
      {card && (
        <div className={`note ${card.passed ? 'good' : 'bad'}`}>
          <strong>{card.passed ? 'Passed' : 'Did not pass'}</strong>
          <ul>{Object.entries(card.passRates).map(([kind, rate]) => <li key={kind}>{words(kind)}: {Math.round(rate * 100)}%</li>)}</ul>
          {card.failures.length > 0 && <details><summary>{plural(card.failures.length, 'failed case')}</summary><ul>{card.failures.map((text) => <li key={text}>{text}</li>)}</ul></details>}
        </div>
      )}
      <div className="row">
        <Button look="quiet" busy={busy === 'test'} disabled={busy !== null} onClick={() => run('test', async () => { setCard(await api.evaluate(agent.agent)); await reload() })}>Run its test</Button>
        {card?.passed && (
          <Button busy={busy === 'approve'} disabled={busy !== null}
            onClick={() => run('approve', async () => { await api.approve(agent.agent, card.id); setCard(null); await reload() })}>Approve this version</Button>
        )}
        <Button look="quiet" onClick={() => setSwitching(!switching)}>{off ? 'Switch on…' : 'Switch off…'}</Button>
      </div>
      {switching && (
        <ReasonForm label="Reason, kept in the records" busy={busy}
          actions={[off ? { name: 'on', text: 'Switch on' } : { name: 'off', text: 'Switch off', look: 'danger' }]}
          onSend={(name, reason) => void run(name, async () => { await api.switchAgent(agent.agent, name === 'on', reason); setSwitching(false); await reload() })} />
      )}
    </li>
  )
}
