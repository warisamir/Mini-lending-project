import { useEffect, useState, type ReactNode } from 'react'
import { BrowserRouter, Link, Navigate, Outlet, Route, Routes } from 'react-router-dom'
import { SessionProvider, useSession, type Session } from './auth/session'
import type { Role } from './api/types'
import { Agents } from './pages/Agents'
import { ApplicationPage } from './pages/ApplicationPage'
import { Applications, NewApplication } from './pages/Applications'
import { Case } from './pages/Case'
import { Desk } from './pages/Desk'
import { Home } from './pages/Home'
import { LoanPage } from './pages/LoanPage'
import { Policy } from './pages/Policy'
import { Product } from './pages/Product'
import { linksFor, Shell } from './ui/Shell'

export type SignIn = () => Promise<Session>

export function App({ signIn, extra }: { signIn: SignIn; extra?: ReactNode }) {
  return (
    <BrowserRouter>
      {extra}
      <Routes>
        <Route path="/" element={<Home />} />
        <Route path="/app" element={<SignedIn signIn={signIn} />}>
          <Route element={<Shell />}>
            <Route index element={<Start />} />
            <Route element={<Only roles={['APPLICANT']} />}>
              <Route path="applications" element={<Applications />} />
              <Route path="applications/new" element={<NewApplication />} />
              <Route path="applications/:id" element={<ApplicationPage />} />
              <Route path="applications/:id/loan" element={<LoanPage />} />
            </Route>
            <Route element={<Only roles={['ANALYST', 'APPROVER']} />}>
              <Route path="desk" element={<Desk />} />
              <Route path="desk/:id" element={<Case />} />
              <Route path="desk/:id/loan" element={<LoanPage staff />} />
              <Route path="product" element={<Product />} />
              <Route path="policy" element={<Policy />} />
            </Route>
            <Route element={<Only roles={['AI_OWNER']} />}>
              <Route path="agents" element={<Agents />} />
            </Route>
          </Route>
        </Route>
        <Route path="*" element={<NotFound />} />
      </Routes>
    </BrowserRouter>
  )
}

function SignedIn({ signIn }: { signIn: SignIn }) {
  const [session, setSession] = useState<Session | null>(null)
  const [failed, setFailed] = useState(false)
  useEffect(() => {
    let current = true
    signIn().then((ready) => current && setSession(ready), () => current && setFailed(true))
    return () => {
      current = false
    }
  }, [signIn])
  if (failed) {
    return <div className="alone"><h1>Sign-in is not working</h1><p>The login server did not answer. Try again in a minute.</p><a className="button main" href="/app">Try again</a></div>
  }
  if (!session) return <div className="alone"><p className="waiting" role="status">Signing you in…</p></div>
  return <SessionProvider value={session}><Outlet /></SessionProvider>
}

function Start() {
  const { roles } = useSession()
  const first = linksFor(roles)[0]
  return first ? <Navigate to={first.to} replace /> : <p className="empty">Your account has no role yet. Ask the administrator to add one.</p>
}

/** Only hides screens that would not work. The server refuses the requests by itself. */
function Only({ roles }: { roles: Role[] }) {
  const session = useSession()
  return roles.some((role) => session.roles.includes(role)) ? <Outlet />
    : <p className="empty">Your account cannot open this page.</p>
}

function NotFound() {
  return <div className="alone"><h1>This page does not exist</h1><Link className="button main" to="/">Go to the start</Link></div>
}
