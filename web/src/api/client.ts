interface Problem {
  detail?: string
  fields?: { field: string; message: string }[]
}

/** A refused request, with the server's own words. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
    readonly fields: { field: string; message: string }[] = [],
  ) {
    super(message)
  }

  static of(cause: unknown): ApiError {
    return cause instanceof ApiError ? cause : new ApiError(0, 'The server could not be reached. Check your connection and try again.')
  }
}

export interface Call {
  method?: 'GET' | 'POST' | 'PUT'
  json?: unknown
  form?: FormData
  headers?: Record<string, string>
}

export interface Transport {
  send(path: string, call: Call): Promise<Response>
}

/** Same address as the page, so no other site is ever asked to accept our requests. */
export function httpTransport(token: () => Promise<string>): Transport {
  return {
    async send(path, { method = 'GET', json, form, headers }) {
      return fetch(`/api/v1${path}`, {
        method,
        headers: {
          Authorization: `Bearer ${await token()}`,
          ...(json === undefined ? {} : { 'Content-Type': 'application/json' }),
          ...headers,
        },
        body: json === undefined ? form : JSON.stringify(json),
        cache: 'no-store',
      })
    },
  }
}

export async function ask(transport: Transport, path: string, call: Call = {}): Promise<Response> {
  const response = await transport.send(path, call)
  if (response.ok) return response
  const problem = (await response.json().catch(() => ({}))) as Problem
  const fallback =
    response.status === 413 ? 'The file is too large.'
    : response.status >= 500 ? 'Something went wrong on our side. Reload this page to see what was saved before you try again.'
    : 'This request was refused.'
  throw new ApiError(response.status, problem.detail ?? fallback, problem.fields)
}
