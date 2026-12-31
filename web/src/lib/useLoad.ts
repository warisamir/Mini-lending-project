import { useCallback, useEffect, useState } from 'react'
import { ApiError } from '../api/client'

export interface Loaded<T> {
  data?: T
  error?: ApiError
  reload: () => Promise<void>
}

/** Loads when the key changes. The old data stays on screen during a reload. */
export function useLoad<T>(key: string, load: () => Promise<T>): Loaded<T> {
  const [state, setState] = useState<{ key: string; data?: T; error?: ApiError }>({ key })
  const reload = useCallback(async () => {
    try {
      const data = await load()
      setState({ key, data })
    } catch (cause) {
      setState({ key, error: ApiError.of(cause) })
    }
  }, [key])
  useEffect(() => {
    let current = true
    load().then(
      (data) => current && setState({ key, data }),
      (cause) => current && setState({ key, error: ApiError.of(cause) }),
    )
    return () => {
      current = false
    }
  }, [key])
  return state.key === key ? { ...state, reload } : { reload }
}
