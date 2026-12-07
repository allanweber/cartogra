import { fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { dismissedStorageKey } from '#/hooks/useRiskDismissals'
import { Route } from '#/routes/_authenticated/dashboard'
import { TooltipProvider } from '#/components/ui/tooltip'
import { apiFetch, ApiError } from '#/lib/api'

import type { AuditEvent, AuditEventsPage } from '#/lib/audit-types'
import type { PageResult, RegistryService } from '#/lib/registry-types'
import type { RisksPage } from '#/lib/topology-types'

vi.mock('@tanstack/react-router', async () => ({
  ...await vi.importActual('@tanstack/react-router'),
  createFileRoute: () => (opts: Record<string, unknown>) => opts,
  Link: ({ children, to, className }: { children: React.ReactNode; to: string; className?: string }) => (
    <a href={to} className={className}>{children}</a>
  ),
}))

vi.mock('#/lib/api', () => ({
  apiFetch: vi.fn(),
  ApiError: class extends Error {
    code: string
    traceId: string
    constructor(code: string, message: string, traceId: string) {
      super(message)
      this.code = code
      this.traceId = traceId
    }
  },
}))

vi.mock('#/components/AppLayout', () => ({
  AppLayout: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
}))

function makeService(overrides: Partial<RegistryService>): RegistryService {
  return {
    id: 'svc-1',
    tenantId: 't1',
    name: 'payments-api',
    description: null,
    teamId: null,
    repositoryUrl: null,
    techStack: null,
    metadata: null,
    healthStatus: 'HEALTHY',
    lastDeployedAt: null,
    createdAt: '2024-01-01T00:00:00Z',
    updatedAt: '2024-01-01T00:00:00Z',
    externalId: null,
    connectionId: null,
    source: null,
    repositoryRef: null,
    k8sCluster: null,
    k8sNamespace: null,
    k8sDeployment: null,
    healthEndpoint: null,
    lastCommitAt: null,
    lastCommitSha: null,
    healthCheckedAt: null,
    tier: null,
    tags: null,
    slaTarget: null,
    documentationUrl: null,
    runbookUrl: null,
    ...overrides,
  }
}

const NO_RISKS: RisksPage = { items: [], total: 0, limit: 200, offset: 0, truncated: false }
const NO_ACTIVITY: AuditEventsPage = { items: [], total: 0, limit: 5, offset: 0 }

function mockApi(services: unknown, risks: RisksPage = NO_RISKS, activity: AuditEventsPage = NO_ACTIVITY) {
  vi.mocked(apiFetch).mockImplementation(async (path: string) => {
    if (path.includes('/topology/risks')) return risks
    if (path.includes('/registry/audit-events')) return activity
    return services
  })
}

const EMPTY_SERVICES: PageResult<RegistryService> = { items: [], total: 0, limit: 200, offset: 0 }

function makeAuditEvent(overrides: Partial<AuditEvent>): AuditEvent {
  return {
    eventId: 'ev-1',
    entityType: 'service',
    entityId: 'svc-1',
    action: 'created',
    actorKind: 'user',
    actorId: 'u-1',
    actorName: 'alice@halcyon.dev',
    payload: { name: 'checkout-api' },
    occurredAt: new Date().toISOString(),
    ...overrides,
  }
}

function renderPage() {
  const Page = (Route as any).component
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <TooltipProvider>
        <Page />
      </TooltipProvider>
    </QueryClientProvider>,
  )
}

describe('DashboardPage', () => {
  beforeEach(() => vi.clearAllMocks())

  it('shows skeletons while loading', () => {
    vi.mocked(apiFetch).mockReturnValue(new Promise(() => {}))
    renderPage()
    expect(document.querySelectorAll('[class*="animate-pulse"]').length).toBeGreaterThan(0)
  })

  it('shows error alert with traceId on fetch failure', async () => {
    vi.mocked(apiFetch).mockRejectedValue(new ApiError('SERVER_ERROR', 'registry unavailable', 'trace-dash-1'))
    renderPage()
    // Both the health-overview card and the stale-services card render their own
    // error Alert on failure, so multiple matches are expected here.
    expect((await screen.findAllByText(/registry unavailable/i)).length).toBeGreaterThan(0)
    expect((await screen.findAllByText(/trace-dash-1/i)).length).toBeGreaterThan(0)
  })

  it('renders health score and counts derived from live services, not mock data', async () => {
    const page: PageResult<RegistryService> = {
      items: [
        makeService({ id: 's1', healthStatus: 'HEALTHY', tier: 'CRITICAL' }),
        makeService({ id: 's2', healthStatus: 'DEGRADED' }),
        makeService({ id: 's3', healthStatus: 'UNHEALTHY', teamId: null }),
      ],
      total: 3,
      limit: 200,
      offset: 0,
    }
    mockApi(page)
    renderPage()

    // 1 healthy of 3 -> 33%
    expect(await screen.findByText('33%')).toBeInTheDocument()
    expect(screen.getByText(/1 of 3 services healthy/)).toBeInTheDocument()
  })

  it('renders live risks with resolved service names and severity counts', async () => {
    mockApi(
      { items: [makeService({ id: 's1', name: 'checkout-api' })], total: 1, limit: 200, offset: 0 },
      {
        items: [
          { id: 'r1', type: 'spof', severity: 'critical', title: 'SPOF: checkout-api', explanation: '', fix: '', affectedServices: ['s1'] },
          { id: 'r2', type: 'orphan', severity: 'warning', title: 'Orphan service', explanation: '', fix: '', affectedServices: ['s1'] },
        ],
        total: 2,
        limit: 200,
        offset: 0,
        truncated: false,
      },
    )
    renderPage()

    expect(await screen.findByText('SPOF: checkout-api')).toBeInTheDocument()
    expect(screen.getByText('1 critical · 1 warning')).toBeInTheDocument()
  })

  it('marks risk counts with + when the risk list was truncated', async () => {
    mockApi(
      { items: [makeService({ id: 's1', name: 'checkout-api' })], total: 1, limit: 200, offset: 0 },
      {
        items: [{ id: 'r1', type: 'spof', severity: 'critical', title: 'SPOF: checkout-api', explanation: '', fix: '', affectedServices: ['s1'] }],
        total: 1,
        limit: 200,
        offset: 0,
        truncated: true,
      },
    )
    renderPage()

    expect(await screen.findByText('1+ critical · 0+ warning')).toBeInTheDocument()
  })

  it('leaves risks dismissed on the Risks page out of the counts and the list', async () => {
    localStorage.setItem(dismissedStorageKey(undefined, undefined), JSON.stringify(['r1']))
    mockApi(
      { items: [makeService({ id: 's1', name: 'checkout-api' })], total: 1, limit: 200, offset: 0 },
      {
        items: [
          { id: 'r1', type: 'spof', severity: 'critical', title: 'SPOF: checkout-api', explanation: '', fix: '', affectedServices: ['s1'] },
          { id: 'r2', type: 'orphan', severity: 'warning', title: 'Orphan service', explanation: '', fix: '', affectedServices: ['s1'] },
        ],
        total: 2,
        limit: 200,
        offset: 0,
        truncated: false,
      },
    )
    renderPage()

    expect(await screen.findByText('Orphan service')).toBeInTheDocument()
    expect(screen.queryByText('SPOF: checkout-api')).not.toBeInTheDocument()
    expect(screen.getByText('0 critical · 1 warning')).toBeInTheDocument()
  })

  it('flags a service as stale when lastDeployedAt is older than 14 days', async () => {
    const oldDate = new Date(Date.now() - 20 * 86400 * 1000).toISOString()
    const page: PageResult<RegistryService> = {
      items: [makeService({ id: 's1', name: 'stale-svc', lastDeployedAt: oldDate })],
      total: 1,
      limit: 200,
      offset: 0,
    }
    mockApi(page)
    renderPage()

    expect(await screen.findByText('stale-svc')).toBeInTheDocument()
  })

  it('shows "No stale services" when nothing is stale', async () => {
    const page: PageResult<RegistryService> = {
      items: [makeService({ id: 's1', lastDeployedAt: new Date().toISOString() })],
      total: 1,
      limit: 200,
      offset: 0,
    }
    mockApi(page)
    renderPage()

    expect(await screen.findByText('No stale services.')).toBeInTheDocument()
  })

  it('shows a truncation banner when total exceeds the fetched page', async () => {
    const page: PageResult<RegistryService> = {
      items: [makeService({ id: 's1' }), makeService({ id: 's2' })],
      total: 250,
      limit: 200,
      offset: 0,
    }
    mockApi(page)
    renderPage()

    expect(await screen.findByText(/showing the first/i)).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /dismiss/i }))
    expect(screen.queryByText(/showing the first/i)).not.toBeInTheDocument()
  })

  it('does not show a truncation banner when total equals the fetched page', async () => {
    const page: PageResult<RegistryService> = {
      items: [makeService({ id: 's1' }), makeService({ id: 's2' })],
      total: 2,
      limit: 200,
      offset: 0,
    }
    mockApi(page)
    renderPage()

    await screen.findByText(/2 of 2 services healthy/)
    expect(screen.queryByText(/showing the first/i)).not.toBeInTheDocument()
  })

  it('shows an inline error on the teams stat when the teams query fails but services succeeds', async () => {
    vi.mocked(apiFetch).mockImplementation((path: string) => {
      if (path.includes('/registry/teams')) {
        return Promise.reject(new ApiError('SERVER_ERROR', 'teams unavailable', 'trace-teams-1'))
      }
      const page: PageResult<RegistryService> = { items: [], total: 0, limit: 200, offset: 0 }
      return Promise.resolve(page)
    })
    renderPage()

    expect(await screen.findByLabelText(/teams unavailable.*trace-teams-1/i)).toBeInTheDocument()
  })

  describe('Recent Activity', () => {
    it('requests the five most recent audit events', async () => {
      mockApi(EMPTY_SERVICES)
      renderPage()

      await screen.findByText('No activity recorded yet.')
      expect(vi.mocked(apiFetch)).toHaveBeenCalledWith('/v1/registry/audit-events?limit=5&offset=0')
    })

    it('shows skeletons while activity loads', async () => {
      vi.mocked(apiFetch).mockImplementation((path: string) =>
        path.includes('/registry/audit-events') ? new Promise(() => {}) : Promise.resolve(EMPTY_SERVICES),
      )
      renderPage()

      expect(await screen.findByLabelText('Loading activity')).toBeInTheDocument()
    })

    it('shows an error alert with traceId when audit events fail', async () => {
      vi.mocked(apiFetch).mockImplementation((path: string) =>
        path.includes('/registry/audit-events')
          ? Promise.reject(new ApiError('SERVER_ERROR', 'audit unavailable', 'trace-audit-1'))
          : Promise.resolve(path.includes('/topology/risks') ? NO_RISKS : EMPTY_SERVICES),
      )
      renderPage()

      expect(await screen.findByText(/audit unavailable.*trace-audit-1/)).toBeInTheDocument()
    })

    it('shows an empty state when no activity is recorded', async () => {
      mockApi(EMPTY_SERVICES)
      renderPage()

      expect(await screen.findByText('No activity recorded yet.')).toBeInTheDocument()
    })

    it('renders live audit events with subject, message and actor', async () => {
      mockApi(EMPTY_SERVICES, NO_RISKS, {
        items: [
          makeAuditEvent({ eventId: 'ev-1' }),
          makeAuditEvent({
            eventId: 'ev-2',
            entityType: 'drift',
            action: 'detected',
            actorKind: 'system',
            actorId: null,
            actorName: null,
            payload: { sourceName: 'orders', targetName: 'billing' },
          }),
        ],
        total: 2,
        limit: 5,
        offset: 0,
      })
      renderPage()

      expect(await screen.findAllByTestId('activity-event')).toHaveLength(2)
      expect(screen.getByText('checkout-api')).toBeInTheDocument()
      expect(screen.getByText(/Service created/)).toBeInTheDocument()
      expect(screen.getByText(/alice@halcyon\.dev/)).toBeInTheDocument()
      expect(screen.getByText('orders → billing')).toBeInTheDocument()
      expect(screen.getByText(/Drift detected/)).toBeInTheDocument()
    })
  })
})
