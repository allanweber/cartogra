import { createFileRoute, Link } from '@tanstack/react-router'
import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Activity, AlertTriangle, ArrowRight, Clock, Server, Users, X } from 'lucide-react'

import { AppLayout } from '#/components/AppLayout'
import { InlineQueryError } from '#/components/InlineQueryError'
import { Alert, AlertDescription } from '#/components/ui/alert'
import { Badge } from '#/components/ui/badge'
import { Button } from '#/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '#/components/ui/card'
import { Skeleton } from '#/components/ui/skeleton'
import { useRecentAuditEvents } from '#/hooks/useAuditEvents'
import { useRiskDismissals } from '#/hooks/useRiskDismissals'
import { formatAffected, useRisks, useServiceNames } from '#/hooks/useRisks'
import { ApiError, apiFetch } from '#/lib/api'
import {
  AUDIT_CATEGORY_COLORS,
  auditActor,
  auditCategory,
  auditMessage,
  auditSubject,
  relativeTime,
} from '#/lib/audit-format'
import { normalizeHealth } from '#/lib/registry-types'
import { cn } from '#/lib/utils'

import type { AuditEvent } from '#/lib/audit-types'
import type { PageResult, RegistryService, RegistryTeam } from '#/lib/registry-types'

export const Route = createFileRoute('/_authenticated/dashboard')({
  component: DashboardPage,
})

// Mirrors catalog.index.tsx's isStale — not exported there, so duplicated here per convention.
const SEVERITY_ORDER = { critical: 0, warning: 1, info: 2 } as const

function isStale(dateStr: string | null): boolean {
  if (!dateStr) return false
  return Date.now() - new Date(dateStr).getTime() > 14 * 86400 * 1000
}

function DashboardPage() {
  const [bannerDismissed, setBannerDismissed] = useState(false)

  const { data: servicesPage, isLoading, error } = useQuery({
    queryKey: ['services', 'all'],
    queryFn: () => apiFetch<PageResult<RegistryService>>('/v1/registry/services?limit=200'),
  })

  const { data: risksPage, isLoading: risksLoading, error: risksError } = useRisks()

  const { data: teamsPage, error: teamsError } = useQuery({
    queryKey: ['teams', 'count'],
    queryFn: () => apiFetch<PageResult<RegistryTeam>>('/v1/registry/teams?limit=1'),
  })
  const totalTeams = teamsPage?.total ?? 0

  const { data: activityPage, isLoading: activityLoading, error: activityError } = useRecentAuditEvents(5)

  const services = servicesPage?.items ?? []
  const totalServices = servicesPage?.total ?? 0
  const truncated = (servicesPage?.total ?? 0) > (servicesPage?.items.length ?? 0)
  const criticalTier = services.filter((s) => s.tier === 'CRITICAL').length
  const staleServices = services.filter((s) => isStale(s.lastDeployedAt))
  const orphanServices = services.filter((s) => s.teamId === null)
  const { dismissed } = useRiskDismissals(risksPage?.items, !risksPage?.truncated)
  const risks = (risksPage?.items ?? []).filter((r) => !dismissed.has(r.id))
  const risksTruncated = !!risksPage?.truncated
  const more = risksTruncated ? '+' : ''
  const serviceNames = useServiceNames()
  const criticalRisks = risks.filter((r) => r.severity === 'critical').length
  const warningRisks = risks.filter((r) => r.severity === 'warning').length

  const healthyCount = services.filter((s) => normalizeHealth(s.healthStatus) === 'healthy').length
  const degradedCount = services.filter((s) => normalizeHealth(s.healthStatus) === 'degraded').length
  const downCount = services.filter((s) => normalizeHealth(s.healthStatus) === 'down').length
  const unknownCount = services.filter((s) => normalizeHealth(s.healthStatus) === 'unknown').length

  const healthScore = services.length > 0 ? Math.round((healthyCount / services.length) * 100) : 0

  const healthScoreClass = cn(
    healthScore >= 80 ? 'health-healthy' : healthScore >= 60 ? 'health-degraded' : 'health-down',
  )

  return (
    <AppLayout title="Dashboard" description="Architecture health overview">
      <div className="space-y-4">
        {truncated && !bannerDismissed && !isLoading && !error && (
          <Alert className="mb-4">
            <AlertDescription className="flex items-center justify-between gap-4">
              <span>
                Showing the first {servicesPage?.items.length} of {totalServices} services — health
                metrics below reflect only the services shown.
              </span>
              <Button variant="ghost" size="icon-sm" onClick={() => setBannerDismissed(true)}>
                <X className="size-3.5" />
                <span className="sr-only">Dismiss</span>
              </Button>
            </AlertDescription>
          </Alert>
        )}

        {/* Health overview panel — health score primary, secondary metrics compact strip */}
        {isLoading ? (
          <Skeleton className="h-44 w-full rounded-xl" />
        ) : error ? (
          <Alert variant="destructive">
            <AlertDescription>
              {error.message}
              {error instanceof ApiError && ` (trace: ${error.traceId})`}
            </AlertDescription>
          </Alert>
        ) : (
          <Card className="gap-0 overflow-hidden rounded-xl py-0">
            <div className="flex flex-col gap-4 p-5 sm:flex-row sm:items-center sm:gap-6">
              {/* Health score — primary signal */}
              <div className="shrink-0">
                <p className="text-xs font-medium uppercase tracking-widest text-muted-foreground">
                  Health Score
                </p>
                <p
                  className={cn('mt-1 text-4xl font-semibold tabular-nums leading-none', healthScoreClass)}
                  title="Health Score = healthy services ÷ total services"
                >
                  {healthScore}%
                </p>
                <p className="mt-1.5 text-xs text-muted-foreground">
                  {healthyCount} of {services.length} services healthy
                </p>
              </div>

              <div className="hidden h-16 w-px shrink-0 bg-border sm:block" />

              {/* Health bar + legend */}
              <div className="flex flex-1 flex-col gap-2.5">
                <div
                  className="flex h-2.5 overflow-hidden rounded-full bg-muted"
                  role="img"
                  aria-label={`Health: ${healthyCount} healthy, ${degradedCount} degraded, ${downCount} down, ${unknownCount} unknown`}
                >
                  <div
                    className="bg-success transition-all"
                    style={{ width: `${services.length > 0 ? (healthyCount / services.length) * 100 : 0}%` }}
                  />
                  <div
                    className="bg-warning transition-all"
                    style={{ width: `${services.length > 0 ? (degradedCount / services.length) * 100 : 0}%` }}
                  />
                  <div
                    className="bg-critical transition-all"
                    style={{ width: `${services.length > 0 ? (downCount / services.length) * 100 : 0}%` }}
                  />
                  <div
                    className="bg-muted-foreground transition-all"
                    style={{ width: `${services.length > 0 ? (unknownCount / services.length) * 100 : 0}%` }}
                  />
                </div>
                <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs">
                  <LegendItem colorClass="bg-success" label="Healthy" count={healthyCount} />
                  <LegendItem colorClass="bg-warning" label="Degraded" count={degradedCount} />
                  <LegendItem colorClass="bg-critical" label="Down" count={downCount} />
                  <LegendItem colorClass="bg-muted-foreground" label="Unknown" count={unknownCount} />
                  <Link
                    to="/catalog"
                    className="ml-auto flex items-center gap-1 text-primary hover:underline"
                  >
                    View all <ArrowRight className="size-3" />
                  </Link>
                </div>
              </div>
            </div>

            {/* Secondary metrics strip */}
            <div className="grid grid-cols-3 divide-x divide-border border-t border-border">
              <StatStrip
                icon={<Server className="size-3.5" />}
                value={String(totalServices)}
                label="services"
                sub={`${criticalTier} critical tier`}
              />
              <StatStrip
                icon={<AlertTriangle className="size-3.5" />}
                value={risksLoading || risksError ? '—' : `${criticalRisks + warningRisks}${more}`}
                label="risks"
                sub={risksLoading || risksError ? 'unavailable' : `${criticalRisks}${more} critical · ${warningRisks}${more} warning`}
                valueClass={risksLoading || risksError ? undefined : criticalRisks > 0 ? 'health-down' : 'health-healthy'}
                error={risksError}
              />
              <StatStrip
                icon={<Users className="size-3.5" />}
                value={String(totalTeams)}
                label="teams"
                sub={`${orphanServices.length} unowned`}
                error={teamsError}
              />
            </div>
          </Card>
        )}

        <div className="grid gap-4 md:grid-cols-2">
          {/* Active risks */}
          <Card>
            <CardHeader className="pb-2">
              <div className="flex items-center justify-between">
                <CardTitle className="text-sm font-medium">Active Risks</CardTitle>
                <Link to="/risks" className="flex items-center gap-1 text-xs text-primary hover:underline">
                  View all <ArrowRight className="size-3" />
                </Link>
              </div>
            </CardHeader>
            <CardContent className="space-y-2">
              {risksError ? (
                <Alert variant="destructive">
                  <AlertDescription>
                    {risksError.message}
                    {risksError instanceof ApiError && ` (trace: ${risksError.traceId})`}
                  </AlertDescription>
                </Alert>
              ) : risksLoading ? (
                Array.from({ length: 3 }).map((_, i) => <Skeleton key={i} className="h-14 w-full" />)
              ) : risks.length === 0 ? (
                <p className="py-4 text-center text-sm text-muted-foreground">No active risks</p>
              ) : (
                [...risks]
                  .sort((a, b) => SEVERITY_ORDER[a.severity] - SEVERITY_ORDER[b.severity])
                  .slice(0, 4)
                  .map((risk) => (
                  <div
                    key={risk.id}
                    className="flex items-start gap-3 rounded-lg bg-muted/40 p-3"
                  >
                    <div className="min-w-0 flex-1">
                      <p className="text-sm font-medium leading-tight">{risk.title}</p>
                      <p className="mt-0.5 text-xs text-muted-foreground">
                        {formatAffected(risk.affectedServices, serviceNames)}
                      </p>
                    </div>
                    <SeverityBadge severity={risk.severity} />
                  </div>
                ))
              )}
            </CardContent>
          </Card>

          {/* Stale services */}
          <Card>
            <CardHeader className="pb-2">
              <div className="flex items-center justify-between">
                <CardTitle className="text-sm font-medium">Stale Services</CardTitle>
                <Link to="/catalog" className="flex items-center gap-1 text-xs text-primary hover:underline">
                  All services <ArrowRight className="size-3" />
                </Link>
              </div>
              <p className="text-xs text-muted-foreground">No deploy in 14+ days</p>
            </CardHeader>
            <CardContent className="space-y-2">
              {isLoading ? (
                <div className="space-y-2">
                  {Array.from({ length: 3 }).map((_, i) => (
                    <Skeleton key={i} className="h-10 w-full" />
                  ))}
                </div>
              ) : error ? (
                <Alert variant="destructive">
                  <AlertDescription>
                    {error.message}
                    {error instanceof ApiError && ` (trace: ${error.traceId})`}
                  </AlertDescription>
                </Alert>
              ) : staleServices.length === 0 ? (
                <p className="text-sm text-muted-foreground">No stale services.</p>
              ) : (
                staleServices.map((svc) => <StaleServiceRow key={svc.id} service={svc} />)
              )}
            </CardContent>
          </Card>
        </div>

        {/* Activity timeline */}
        <Card>
          <CardHeader className="pb-2">
            <div className="flex items-center justify-between">
              <CardTitle className="text-sm font-medium flex items-center gap-2">
                <Activity className="size-4" />
                Recent Activity
              </CardTitle>
              <Link to="/timeline" className="flex items-center gap-1 text-xs text-primary hover:underline">
                View all <ArrowRight className="size-3" />
              </Link>
            </div>
            <p className="text-xs text-muted-foreground">Most recent events across all services</p>
          </CardHeader>
          <CardContent>
            {activityError ? (
              <Alert variant="destructive">
                <AlertDescription>
                  {activityError.message}
                  {activityError instanceof ApiError && ` (trace: ${activityError.traceId})`}
                </AlertDescription>
              </Alert>
            ) : activityLoading ? (
              <div className="space-y-2" aria-label="Loading activity">
                {Array.from({ length: 3 }).map((_, i) => (
                  <Skeleton key={i} className="h-10 w-full" />
                ))}
              </div>
            ) : (activityPage?.items.length ?? 0) === 0 ? (
              <p className="py-4 text-center text-sm text-muted-foreground">No activity recorded yet.</p>
            ) : (
              <ActivityList events={activityPage?.items ?? []} />
            )}
          </CardContent>
        </Card>
      </div>
    </AppLayout>
  )
}

function LegendItem({ colorClass, label, count }: { colorClass: string; label: string; count: number }) {
  return (
    <div className="flex items-center gap-1.5">
      <div className={cn('size-2 rounded-full', colorClass)} />
      <span className="text-muted-foreground">
        {label} <span className="font-medium text-foreground">{count}</span>
      </span>
    </div>
  )
}

function StatStrip({
  icon,
  value,
  label,
  sub,
  valueClass,
  error,
}: {
  icon: React.ReactNode
  value: string
  label: string
  sub: string
  valueClass?: string
  error?: unknown
}) {
  return (
    <div className="flex items-center gap-3 px-5 py-3">
      <span className="shrink-0 text-muted-foreground">{icon}</span>
      <div className="min-w-0">
        <div className="flex items-baseline gap-1">
          <span className={cn('text-base font-semibold tabular-nums', valueClass)}>{value}</span>
          <span className="text-xs text-muted-foreground">{label}</span>
          {error ? <InlineQueryError error={error} /> : null}
        </div>
        <p className="truncate text-xs text-muted-foreground">{sub}</p>
      </div>
    </div>
  )
}

function StaleServiceRow({ service }: { service: RegistryService }) {
  return (
    <div className="flex items-center gap-3 rounded-lg bg-muted/50 px-3 py-2">
      <div className="min-w-0 flex-1">
        <p className="text-sm font-medium">{service.name}</p>
        <p className="text-xs text-muted-foreground">{service.teamId ? 'Owned' : 'No owner'}</p>
      </div>
      <div className="flex items-center gap-1 text-xs text-warning">
        <Clock className="size-3" />
        {service.lastDeployedAt ? new Date(service.lastDeployedAt).toLocaleDateString() : 'Never deployed'}
      </div>
    </div>
  )
}

function ActivityList({ events }: { events: AuditEvent[] }) {
  return (
    <div className="space-y-0">
      {events.map((event, idx) => {
        const category = auditCategory(event.entityType)
        return (
          <div key={event.eventId} className="flex gap-3" data-testid="activity-event">
            <div className="flex flex-col items-center">
              <div
                className={cn('size-2.5 rounded-full', category ? AUDIT_CATEGORY_COLORS[category] : 'bg-muted-foreground')}
              />
              {idx < events.length - 1 && <div className="w-px flex-1 bg-border" />}
            </div>
            <div className="min-w-0 pb-4">
              <p className="text-sm">
                <span className="font-medium">{auditSubject(event)}</span> · {auditMessage(event)}
              </p>
              <p className="mt-0.5 text-xs text-muted-foreground">
                {auditActor(event)} ·{' '}
                <time dateTime={event.occurredAt} title={new Date(event.occurredAt).toLocaleString()}>
                  {relativeTime(event.occurredAt)}
                </time>
              </p>
            </div>
          </div>
        )
      })}
    </div>
  )
}

function SeverityBadge({ severity }: { severity: string }) {
  return (
    <Badge
      variant="outline"
      className={cn('shrink-0 border-current text-xs font-semibold uppercase', `severity-${severity}`)}
    >
      {severity}
    </Badge>
  )
}
