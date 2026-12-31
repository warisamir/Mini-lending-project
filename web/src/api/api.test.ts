import { describe, expect, it, vi } from 'vitest'
import { ApiError, httpTransport } from './client'
import { lendingApi } from './lending'

function apiThatGets(status: number, body?: unknown) {
  const fetched = vi.fn(async (_path: string, _request: RequestInit) =>
    new Response(body === undefined ? null : JSON.stringify(body), { status }))
  vi.stubGlobal('fetch', fetched)
  return { api: lendingApi(httpTransport(async () => 'token-1')), fetched }
}

describe('server calls', () => {
  it('sends the token and the payment key, and keeps the amount as text', async () => {
    const { api, fetched } = apiThatGets(201)
    await api.repay('loan-1', '45840.00', 'key-1')
    const [path, request] = fetched.mock.calls[0]!
    expect(path).toBe('/api/v1/payments')
    expect(request.headers).toMatchObject({ Authorization: 'Bearer token-1', 'Idempotency-Key': 'key-1' })
    expect(request.body).toBe('{"loanId":"loan-1","amount":"45840.00"}')
  })

  it('cannot be led to another address by a strange id', async () => {
    const { api, fetched } = apiThatGets(200, {})
    await api.application('../agents')
    expect(fetched.mock.calls[0]![0]).toBe('/api/v1/applications/..%2Fagents')
  })

  it('shows nothing for a missing loan, but reports a real failure', async () => {
    expect(await apiThatGets(404, { detail: 'This application has no loan' }).api.loan('a')).toBeNull()
    await expect(apiThatGets(500).api.loan('a')).rejects.toMatchObject({ status: 500 })
  })

  it('keeps the reason and the fields of a refusal', async () => {
    const problem = { detail: 'Invalid request', fields: [{ field: 'details.tenorMonths', message: 'must be at most 60' }] }
    await expect(apiThatGets(400, problem).api.submit('a')).rejects.toEqual(new ApiError(400, 'Invalid request', problem.fields))
  })
})
