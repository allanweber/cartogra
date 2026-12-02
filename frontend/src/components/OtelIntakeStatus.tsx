import { useQuery } from '@tanstack/react-query'

import { Alert, AlertDescription } from '#/components/ui/alert'
import { Skeleton } from '#/components/ui/skeleton'
import { ApiError, apiFetch } from '#/lib/api'
import type { SpanIntakeStatus, TenantInfo } from '#/lib/registry-types'

const SECONDS_PER_DAY = 86400

/** "N/s" when the daily value divides by 86400, else "N/day". */
export function formatIntakeLimit(perDay: number): string {
  if (perDay > 0 && perDay % SECONDS_PER_DAY === 0) return `${perDay / SECONDS_PER_DAY}/s`
  return `${perDay}/day`
}

function plural(n: number, unit: string): string {
  return `${n} ${unit}${n === 1 ? '' : 's'} ago`
}

export function formatLastSpan(iso: string | null, now: number = Date.now()): string {
  if (!iso) return 'No spans yet'
  const mins = Math.max(0, Math.floor((now - new Date(iso).getTime()) / 60000))
  if (mins < 1) return 'just now'
  if (mins < 60) return plural(mins, 'minute')
  const hrs = Math.floor(mins / 60)
  if (hrs < 24) return plural(hrs, 'hour')
  return plural(Math.floor(hrs / 24), 'day')
}

export function OtelIntakeStatus() {
  const status = useQuery({
    queryKey: ['span-intake-status'],
    queryFn: () => apiFetch<SpanIntakeStatus>('/v1/topology/span-intake/status'),
    // The status shows if the setup works, so it must be fresh: reload on each open, and every 10 s while open.
    staleTime: 0,
    refetchOnMount: 'always',
    refetchInterval: 10_000,
  })
  const tenant = useQuery({
    queryKey: ['tenant-info'],
    queryFn: () => apiFetch<TenantInfo>('/auth/tenant'),
  })

  if (status.isLoading || tenant.isLoading) return <Skeleton className="h-16 w-full rounded-lg" />

  const error = status.error ?? tenant.error

  const items: { label: string; value: string }[] = [
    { label: 'Last span', value: status.data ? formatLastSpan(status.data.lastSpanAt) : '—' },
    { label: 'Observed edges', value: status.data ? String(status.data.observedEdgeCount) : '—' },
    { label: 'Unknown names', value: status.data ? String(status.data.unresolvedServiceCount) : '—' },
    { label: 'Limit', value: tenant.data ? formatIntakeLimit(tenant.data.plan.otlpRequestsPerDay) : '—' },
  ]

  return (
    <div className="space-y-2">
      {error && (
        <Alert variant="destructive">
          <AlertDescription>
            Failed to load intake status.
            {error instanceof ApiError && ` (trace: ${error.traceId})`}
          </AlertDescription>
        </Alert>
      )}
      <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4" data-testid="otel-intake-status">
        {items.map((item) => (
          <div key={item.label} className="rounded-md bg-muted/40 px-3 py-2">
            <dt className="text-xs text-muted-foreground">{item.label}</dt>
            <dd className="text-sm font-medium">{item.value}</dd>
          </div>
        ))}
      </dl>
      {status.data?.lastSpanAt && status.data.observedEdgeCount === 0 && (
        <p className="text-sm text-muted-foreground">Spans arrive. Register a service to see edges.</p>
      )}
    </div>
  )
}
