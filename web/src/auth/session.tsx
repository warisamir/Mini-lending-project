import { createContext, useContext } from 'react'
import type { LendingApi } from '../api/lending'
import type { Role } from '../api/types'

export interface Session {
  userId: string
  name: string
  roles: Role[]
  api: LendingApi
  signOut: () => void
}

const SessionContext = createContext<Session | null>(null)
export const SessionProvider = SessionContext.Provider

export function useSession(): Session {
  const session = useContext(SessionContext)
  if (!session) throw new Error('No session')
  return session
}
