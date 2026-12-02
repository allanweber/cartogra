import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { OtelIntakeDialog } from '#/components/OtelIntakeDialog'
import { apiFetch, apiMutate } from '#/lib/api'

let allow = 'allow'
vi.mock('#/lib/permissions', () => ({ useCan: () => () => allow }))
vi.mock('#/lib/api', () => ({
  apiFetch: vi.fn(),
  apiMutate: vi.fn(),
  ApiError: class extends Error {},
}))

const KEY = {
  id: 'k1',
  name: 'otel-prod',
  prefix: 'cgk_abc',
  scopes: ['spans:write'],
  status: 'active',
  expiresAt: null,
  lastUsedAt: null,
  createdAt: '2026-11-25T00:00:00Z',
}

function renderDialog() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <OtelIntakeDialog open onOpenChange={() => {}} />
    </QueryClientProvider>,
  )
}

describe('OtelIntakeDialog', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    allow = 'allow'
    vi.mocked(apiFetch).mockImplementation((path: string) => {
      if (path.includes('/api-keys')) return Promise.resolve({ items: [KEY], total: 1, limit: 200, offset: 0 })
      if (path.includes('/auth/tenant')) return Promise.resolve({ plan: { otlpRequestsPerDay: 100, otlpBurst: 10 } })
      return Promise.resolve({ lastSpanAt: null, observedEdgeCount: 0, unresolvedServiceCount: 0 })
    })
  })

  it('lists keys, creates one, and shows the snippet once', async () => {
    vi.mocked(apiMutate).mockResolvedValue({ ...KEY, id: 'k2', name: 'e2e-otel', key: 'cgk_secret-value' })
    renderDialog()

    expect(await screen.findByText('otel-prod')).toBeInTheDocument()
    expect(vi.mocked(apiFetch)).toHaveBeenCalledWith(expect.stringContaining('scope=spans%3Awrite'))

    fireEvent.click(screen.getByRole('button', { name: 'Create key' }))
    fireEvent.change(await screen.findByLabelText(/Name/), { target: { value: 'e2e-otel' } })
    fireEvent.click(screen.getAllByRole('button', { name: 'Create key' }).at(-1)!)

    const snippet = await screen.findByTestId('otel-snippet')
    expect(snippet).toHaveTextContent(`OTEL_EXPORTER_OTLP_ENDPOINT=${window.location.origin}/api/otlp`)
    expect(snippet).toHaveTextContent('OTEL_EXPORTER_OTLP_HEADERS=X-Cartogra-Api-Key=cgk_secret-value')
    expect(snippet).toHaveTextContent('OTEL_TRACES_SAMPLER=parentbased_traceidratio')
    expect(snippet).toHaveTextContent('OTEL_TRACES_SAMPLER_ARG=0.01')
    expect(vi.mocked(apiMutate).mock.calls[0][1]).toMatchObject({ name: 'e2e-otel', scopes: ['spans:write'] })

    fireEvent.click(screen.getByRole('button', { name: 'Done' }))
    await waitFor(() => expect(screen.queryByTestId('otel-snippet')).not.toBeInTheDocument())
    expect(screen.queryByText(/cgk_secret-value/)).not.toBeInTheDocument()
  })

  it('shows no create or revoke control to a member', async () => {
    allow = 'deny'
    renderDialog()
    expect(await screen.findByText('otel-prod')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Create key' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Revoke' })).not.toBeInTheDocument()
  })

  it('shows the status of each key', async () => {
    vi.mocked(apiFetch).mockImplementation((path: string) => {
      if (path.includes('/api-keys')) {
        return Promise.resolve({
          items: [KEY, { ...KEY, id: 'k3', name: 'otel-old', status: 'revoked' }],
          total: 2,
          limit: 200,
          offset: 0,
        })
      }
      if (path.includes('/auth/tenant')) return Promise.resolve({ plan: { otlpRequestsPerDay: 100, otlpBurst: 10 } })
      return Promise.resolve({ lastSpanAt: null, observedEdgeCount: 0, unresolvedServiceCount: 0 })
    })
    renderDialog()
    expect(await screen.findByText('otel-old')).toBeInTheDocument()
    expect(screen.getByText('Revoked')).toBeInTheDocument()
    expect(screen.getByText('Active')).toBeInTheDocument()
  })
})
