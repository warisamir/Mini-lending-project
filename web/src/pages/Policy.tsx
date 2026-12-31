import { useState, type FormEvent } from 'react'
import type { PolicyAnswer } from '../api/types'
import { useSession } from '../auth/session'
import { Button, ErrorNote, useAction } from '../ui/parts'

const EXAMPLES = ['What is the largest loan amount?', 'Can the borrower cancel after accepting?', 'Who handles complaints?']

export function Policy() {
  const { api } = useSession()
  const [question, setQuestion] = useState('')
  const [answer, setAnswer] = useState<PolicyAnswer | null>(null)
  const { busy, error, run } = useAction()
  const ask = (text: string) => {
    setQuestion(text)
    setAnswer(null)
    void run('ask', async () => setAnswer(await api.askPolicy(text)))
  }
  return (
    <>
      <div className="title"><h1>Ask the policy</h1></div>
      <form className="ask" onSubmit={(event: FormEvent) => { event.preventDefault(); ask(question.trim()) }}>
        <label className="sr-only" htmlFor="question">Your question</label>
        <input id="question" required maxLength={500} value={question} placeholder="What do the rules say about…"
          onChange={(event) => setQuestion(event.target.value)} />
        <Button type="submit" busy={busy !== null} disabled={question.trim() === ''}>Ask</Button>
      </form>
      <div className="row">
        {EXAMPLES.map((text) => <button type="button" className="chip" key={text} disabled={busy !== null} onClick={() => ask(text)}>{text}</button>)}
      </div>
      <ErrorNote error={error} />
      {busy && <p className="waiting" role="status">Looking through the rules…</p>}
      {answer && (
        <div aria-live="polite">
          {answer.answer ? <p className="answer">{answer.answer}</p>
            : <p className="note">{answer.status === 'NOT_FOUND' ? 'The rules do not cover this. These are the closest ones.' : 'These rules fit best. There is no AI answer right now, so please read them yourself.'}</p>}
          <ul className="clauses">
            {answer.clauses.map((clause) => (
              <li key={clause.id}><h2>{clause.title}</h2><p>{clause.text}</p><small>{clause.id}, {clause.reference}</small></li>
            ))}
          </ul>
        </div>
      )}
    </>
  )
}
