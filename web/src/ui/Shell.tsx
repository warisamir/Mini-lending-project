import { NavLink, Outlet, Link } from 'react-router-dom'
import { useSession } from '../auth/session'
import type { Role } from '../api/types'

const LINKS: { to: string; text: string; roles: Role[] }[] = [
  { to: '/app/applications', text: 'My applications', roles: ['APPLICANT'] },
  { to: '/app/desk', text: 'Review desk', roles: ['ANALYST', 'APPROVER'] },
  { to: '/app/policy', text: 'Ask the policy', roles: ['ANALYST', 'APPROVER'] },
  { to: '/app/product', text: 'Product', roles: ['ANALYST', 'APPROVER'] },
  { to: '/app/agents', text: 'AI agents', roles: ['AI_OWNER'] },
]

export const linksFor = (roles: Role[]) => LINKS.filter((link) => link.roles.some((role) => roles.includes(role)))

export function Wordmark() {
  return (
    <Link to="/" className="wordmark">
      <svg viewBox="0 0 24 20" aria-hidden="true"><path d="M0 0h6v16H0z" /><path d="M7 5h6v11H7z" /><path d="M14 10h6v6h-6z" /><path d="M0 18h24v2H0z" className="water" /></svg>
      B2B Lending
    </Link>
  )
}

export function Shell() {
  const { name, roles, signOut } = useSession()
  return (
    <div className="shell">
      <a className="skip" href="#content">Skip to content</a>
      <header className="bar">
        <Wordmark />
        <small className="pilot">Pilot, made-up details only</small>
        <nav aria-label="Main">
          {linksFor(roles).map((link) => <NavLink key={link.to} to={link.to}>{link.text}</NavLink>)}
        </nav>
        <div className="who">
          <span>{name}</span>
          <button type="button" className="plain-link" onClick={signOut}>Sign out</button>
        </div>
      </header>
      <main id="content"><Outlet /></main>
      <footer>Payments are simulated and no money moves.</footer>
    </div>
  )
}
