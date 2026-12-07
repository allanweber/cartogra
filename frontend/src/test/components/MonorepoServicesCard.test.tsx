import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { MonorepoServicesCard } from '#/components/MonorepoServicesCard'
import { ApiError, apiFetch, apiMutate } from '#/lib/api'
import { useAuthStore } from '#/stores/useAuthStore'

vi.mock('#/lib/api', () => ({
  apiFetch: vi.fn(),
  apiMutate: vi.fn(),
  ApiError: class extends Error {
    code: string
    traceId: string
    details: Record<string, string>
    constructor(code: string, message: string, traceId: string, details: Record<string, string> = {}) {
      super(message)
      this.code = code
      this.traceId = traceId
      this.details = details
    }
  },
}))

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }))

const ROW = { repository: 'halcyon/platform', folder: 'services/registry', serviceName: 'registry', specPath: null }

function setRoles(roles: string[]) {
  useAuthStore.setState({
    user: { id: 'u1', email: 'a@b.c', name: null, authProvider: 'local', tenantId: 't1', roles },
    isAuthenticated: true,
  })
}

function renderCard() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <MonorepoServicesCard />
    </QueryClientProvider>,
  )
}

describe('MonorepoServicesCard', () => {
  beforeEach(() => {
    vi.mocked(apiFetch).mockResolvedValue({ services: [] })
  })

  afterEach(() => {
    vi.resetAllMocks()
  })

  it('saves the rows', async () => {
    setRoles(['ADMIN'])
    vi.mocked(apiMutate).mockResolvedValue({
      services: [{ ...ROW, specPath: 'docs/api/registry.openapi.yaml' }],
    })
    renderCard()

    fireEvent.click(await screen.findByRole('button', { name: 'Add row' }))
    fireEvent.change(screen.getByLabelText('Repository of row 1'), { target: { value: ' halcyon/platform ' } })
    fireEvent.change(screen.getByLabelText('Folder of row 1'), { target: { value: 'services/registry' } })
    fireEvent.change(screen.getByLabelText('Service of row 1'), { target: { value: 'registry' } })
    fireEvent.change(screen.getByLabelText('Spec file of row 1'), {
      target: { value: 'docs/api/registry.openapi.yaml' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() =>
      expect(apiMutate).toHaveBeenCalledWith(
        '/v1/ingestion/monorepo-services',
        {
          services: [
            {
              repository: 'halcyon/platform',
              folder: 'services/registry',
              serviceName: 'registry',
              specPath: 'docs/api/registry.openapi.yaml',
            },
          ],
        },
        'PUT',
      ),
    )
    expect(apiFetch).toHaveBeenCalledWith('/v1/ingestion/monorepo-services')
    await waitFor(() =>
      expect(screen.getByLabelText('Spec file of row 1')).toHaveValue('docs/api/registry.openapi.yaml'),
    )
  })

  it('sends a blank spec file as null', async () => {
    setRoles(['ADMIN'])
    vi.mocked(apiFetch).mockResolvedValue({ services: [ROW] })
    vi.mocked(apiMutate).mockResolvedValue({ services: [ROW] })
    renderCard()

    await screen.findByLabelText('Service of row 1')
    fireEvent.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() =>
      expect(apiMutate).toHaveBeenCalledWith('/v1/ingestion/monorepo-services', { services: [ROW] }, 'PUT'),
    )
  })

  it('shows the duplicate service error', async () => {
    setRoles(['ADMIN'])
    vi.mocked(apiFetch).mockResolvedValue({ services: [ROW] })
    vi.mocked(apiMutate).mockRejectedValue(
      new ApiError('VALIDATION_ERROR', 'Validation failed', 'trace-1', {
        'services[1].serviceName': 'is a duplicate',
      }),
    )
    renderCard()

    await screen.findByLabelText('Service of row 1')
    fireEvent.click(screen.getByRole('button', { name: 'Add row' }))
    fireEvent.change(screen.getByLabelText('Repository of row 2'), { target: { value: 'halcyon/platform' } })
    fireEvent.change(screen.getByLabelText('Folder of row 2'), { target: { value: 'services/other' } })
    fireEvent.change(screen.getByLabelText('Service of row 2'), { target: { value: 'Registry' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('is a duplicate')
    expect(screen.getByLabelText('Service of row 2')).toHaveAttribute('aria-describedby', alert.id)
    expect(screen.getByLabelText('Service of row 1')).not.toHaveAttribute('aria-invalid')
  })

  it('is read-only for a non-admin', async () => {
    setRoles(['MEMBER'])
    vi.mocked(apiFetch).mockResolvedValue({ services: [ROW] })
    renderCard()

    expect(await screen.findByLabelText('Service of row 1')).toHaveValue('registry')
    expect(screen.queryByRole('button', { name: 'Save' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add row' })).not.toBeInTheDocument()
    expect(screen.getByText('Only an admin can change the monorepo services.')).toBeInTheDocument()
  })

  it('shows the trace id when the load fails', async () => {
    setRoles(['ADMIN'])
    vi.mocked(apiFetch).mockRejectedValue(new ApiError('INTERNAL_ERROR', 'Boom', 'trace-123'))
    renderCard()

    expect(await screen.findByText(/Boom/)).toHaveTextContent('(trace: trace-123)')
  })
})
