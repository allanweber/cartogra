import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { OtelIntakeStatus } from '#/components/OtelIntakeStatus'
import { apiFetch } from '#/lib/api'

vi.mock('#/lib/api', () => ({
  apiFetch: vi.fn(),
  ApiError: class extends Error {},
}))

function mockData(perDay: number, lastSpanAt: string | null, edges = 34) {
  vi.mocked(apiFetch).mockImplementation((path: string) => {
    if (path.includes('/auth/tenant')) {
      return Promise.resolve({ plan: { otlpRequestsPerDay: perDay, otlpBurst: 10 } })
    }
    return Promise.resolve({ lastSpanAt, observedEdgeCount: edges, unresolvedServiceCount: 3 })
  })
}

function renderStatus() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <OtelIntakeStatus />
    </QueryClientProvider>,
  )
}

describe('OtelIntakeStatus', () => {
  beforeEach(() => vi.clearAllMocks())

  it('shows last span, counts, and limit', async () => {
    mockData(100, new Date(Date.now() - 2 * 3600 * 1000 - 60000).toISOString())
    renderStatus()
    expect(await screen.findByText('2 hours ago')).toBeInTheDocument()
    expect(screen.getByText('34')).toBeInTheDocument()
    expect(screen.getByText('3')).toBeInTheDocument()
    expect(screen.getByText('100/day')).toBeInTheDocument()
  })

  it('shows the limit per second for Business', async () => {
    mockData(4320000, null)
    renderStatus()
    expect(await screen.findByText('50/s')).toBeInTheDocument()
    expect(screen.getByText('No spans yet')).toBeInTheDocument()
  })

  it('shows the register hint when spans arrive with no edges', async () => {
    mockData(100, new Date().toISOString(), 0)
    renderStatus()
    expect(await screen.findByText('Spans arrive. Register a service to see edges.')).toBeInTheDocument()
  })

  it('hides the register hint when edges exist', async () => {
    mockData(100, new Date().toISOString(), 5)
    renderStatus()
    await screen.findByText('just now')
    expect(screen.queryByText(/Register a service/)).not.toBeInTheDocument()
  })
})
