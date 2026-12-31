import Keycloak from 'keycloak-js'
import { httpTransport } from '../api/client'
import { lendingApi } from '../api/lending'
import type { Role } from '../api/types'
import type { Session } from './session'

const ROLES: Role[] = ['APPLICANT', 'ANALYST', 'APPROVER', 'AI_OWNER']
const RENEW_WHEN_LESS_THAN_SECONDS = 30

let starting: Promise<Session> | undefined

/**
 * Sends the person to the login server and back. Tokens stay in memory only: a reload signs in again through the login
 * server's own session, and nothing here can be stolen from browser storage. The server checks every right itself; the
 * roles below only decide which screens to show.
 */
export function signIn(): Promise<Session> {
  starting ??= start()
  return starting
}

async function start(): Promise<Session> {
  const { loginServer } = (await (await fetch('/config.json', { cache: 'no-store' })).json()) as { loginServer: string }
  const keycloak = new Keycloak({ url: loginServer, realm: 'lending', clientId: 'lending-web' })
  await keycloak.init({ onLoad: 'login-required', pkceMethod: 'S256', checkLoginIframe: false })
  const token = async () => {
    try {
      await keycloak.updateToken(RENEW_WHEN_LESS_THAN_SECONDS)
    } catch {
      await keycloak.login()
    }
    return keycloak.token ?? ''
  }
  const granted = keycloak.realmAccess?.roles ?? []
  const claims = keycloak.idTokenParsed ?? {}
  return {
    userId: keycloak.subject ?? '',
    name: String(claims.name ?? claims.preferred_username ?? 'Signed in'),
    roles: ROLES.filter((role) => granted.includes(role)),
    api: lendingApi(httpTransport(token)),
    signOut: () => void keycloak.logout({ redirectUri: `${window.location.origin}/` }),
  }
}
