import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { SpecDiscoveryProblems } from '#/components/SpecDiscoveryProblems'
import { apiFetch } from '#/lib/api'

import type { SpecProblem } from '#/lib/contract-types'

vi.mock('#/lib/api', () => ({
  apiFetch: vi.fn(),
  ApiError: class extends Error {},
}))

function renderCard() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <SpecDiscoveryProblems />
    </QueryClientProvider>,
  )
}

const REJECTED: SpecProblem = {
  repository: 'allanweber/cartogra#services/topology',
  filePath: 'docs/api/topology.openapi.yaml',
  problem: 'INVALID_SPEC',
  errors: ['error 1', 'error 2', 'error 3', 'error 4', 'error 5'],
  seenAt: new Date().toISOString(),
}

const PENDING: SpecProblem = {
  repository: 'allanweber/cartogra#services/topolgy',
  filePath: 'docs/api/topology.openapi.yaml',
  problem: 'NO_MATCHING_SERVICE',
  errors: [],
  seenAt: new Date().toISOString(),
}

describe('SpecDiscoveryProblems', () => {
  beforeEach(() => vi.clearAllMocks())

  it('shows nothing when discovery has no problems', async () => {
    vi.mocked(apiFetch).mockResolvedValue([])
    const { container } = renderCard()

    await waitFor(() => expect(apiFetch).toHaveBeenCalledWith('/v1/contracts/discovery-problems'))
    expect(container).toBeEmptyDOMElement()
  })

  it('shows the first three errors of an invalid spec and the count of the rest', async () => {
    vi.mocked(apiFetch).mockResolvedValue([REJECTED])
    renderCard()

    expect(await screen.findByText('Discovery problems (1)')).toBeInTheDocument()
    expect(screen.getByText('Invalid spec')).toBeInTheDocument()
    expect(screen.getByText('error 3')).toBeInTheDocument()
    expect(screen.queryByText('error 4')).not.toBeInTheDocument()
    expect(screen.getByText('and 2 more')).toBeInTheDocument()
  })

  it('names the external ID that no service has', async () => {
    vi.mocked(apiFetch).mockResolvedValue([PENDING])
    renderCard()

    expect(await screen.findByText('No matching service')).toBeInTheDocument()
    expect(screen.getAllByText('allanweber/cartogra#services/topolgy')).toHaveLength(2)
  })
})
