import { Link } from '@tanstack/react-router'
import { ChevronDown, ChevronUp, X } from 'lucide-react'
import { useState } from 'react'

import { CycleBadge } from '#/components/CycleBadge'
import { DriftTab } from '#/components/DriftTab'
import { SpofBadge } from '#/components/SpofBadge'
import { Alert, AlertDescription } from '#/components/ui/alert'
import { Badge } from '#/components/ui/badge'
import { Button } from '#/components/ui/button'
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from '#/components/ui/card'
import { ScrollArea } from '#/components/ui/scroll-area'
import { Skeleton } from '#/components/ui/skeleton'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '#/components/ui/tabs'
import { ApiError } from '#/lib/api'
import { normalizeHealth } from '#/lib/registry-types'
import { cn } from '#/lib/utils'

import type { BlastRadius, BlastRadiusDirectionResult, BlastRadiusEntry, Cycle, Drift, GraphNode, Spof } from '#/lib/topology-types'

function noop() {}

function healthDotClass(healthStatus: GraphNode['healthStatus']): string {
  const health = normalizeHealth(healthStatus)
  if (health === 'down') return 'bg-critical'
  if (health === 'degraded') return 'bg-warning'
  if (health === 'unknown') return 'bg-muted-foreground'
  return 'bg-success'
}

function groupByDistance(entries: BlastRadiusEntry[]): [number, BlastRadiusEntry[]][] {
  const byDistance = new Map<number, BlastRadiusEntry[]>()
  entries.forEach((entry) => {
    const group = byDistance.get(entry.distance) ?? []
    group.push(entry)
    byDistance.set(entry.distance, group)
  })
  return [...byDistance.entries()].sort(([a], [b]) => a - b)
}

function countByTeam(entries: BlastRadiusEntry[], teamMap: Map<string, string>): [string, number][] {
  const counts = new Map<string, number>()
  entries.forEach((entry) => {
    const team = teamMap.get(entry.teamId ?? '') ?? 'Unassigned'
    counts.set(team, (counts.get(team) ?? 0) + 1)
  })
  return [...counts.entries()].sort(([, a], [, b]) => b - a)
}

// One badge per protocol; a protocol seen only in traffic is marked observed, since nobody declared it.
function connectionBadges(via: BlastRadiusEntry['via']): { protocol: string; label: string; observedOnly: boolean }[] {
  const byProtocol = new Map<string, Set<string>>()
  via.forEach((c) => byProtocol.set(c.protocol, (byProtocol.get(c.protocol) ?? new Set()).add(c.dependencyType)))
  return [...byProtocol.entries()].map(([protocol, types]) => ({
    protocol,
    label: `${protocol} ${[...types].map((t) => t.toLowerCase()).sort().join(' and ')}`,
    observedOnly: !types.has('DECLARED'),
  }))
}

function BlastRadiusEntryRow({ entry, teamMap }: { entry: BlastRadiusEntry; teamMap: Map<string, string> }) {
  const teamName = teamMap.get(entry.teamId ?? '') ?? 'Unassigned'
  return (
    <li className="flex items-center justify-between gap-3 rounded-lg border border-border px-3 py-2.5">
      <div className="flex min-w-0 items-center gap-2">
        <span className={cn('size-2 shrink-0 rounded-full', healthDotClass(entry.healthStatus))} aria-hidden="true" />
        {normalizeHealth(entry.healthStatus) === 'healthy' ? (
          <span className="sr-only">Health: healthy</span>
        ) : (
          <span className="shrink-0 text-xs font-medium capitalize text-muted-foreground">
            {normalizeHealth(entry.healthStatus)}
          </span>
        )}
        <Link
          to="/catalog/$serviceId"
          params={{ serviceId: entry.serviceId }}
          className="truncate text-sm font-medium hover:text-primary hover:underline"
        >
          {entry.name}
        </Link>
      </div>
      <div className="flex shrink-0 items-center gap-2">
        {connectionBadges(entry.via).map((badge) => (
          <span
            key={badge.protocol}
            title={badge.label}
            aria-label={`Connection: ${badge.label}`}
            className={cn(
              'rounded-md border border-border bg-background px-1.5 py-0.5 text-[10px] font-medium uppercase tracking-wide text-muted-foreground',
              badge.observedOnly && 'border-dashed',
            )}
          >
            {badge.protocol}
            {badge.observedOnly && <span className="normal-case"> · observed</span>}
          </span>
        ))}
        <span className="text-xs text-muted-foreground">{teamName}</span>
      </div>
    </li>
  )
}

function BlastRadiusDirectionSection({
  title,
  result,
  ringColorClassName,
  teamMap,
  maxDepth,
  showTeams = false,
}: {
  showTeams?: boolean
  title: string
  result: BlastRadiusDirectionResult
  ringColorClassName: string
  teamMap: Map<string, string>
  maxDepth: number
}) {
  const groups = groupByDistance(result.entries)
  const teamCounts = countByTeam(result.entries, teamMap)
  return (
    <div className="space-y-2">
      <p className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-widest text-muted-foreground">
        <span className={cn('size-2 rounded-full', ringColorClassName)} aria-hidden="true" />
        {title}
      </p>
      {showTeams && teamCounts.length > 0 && (
        <p className="text-xs text-muted-foreground">
          <span className="font-semibold text-foreground">
            {result.entries.length} impacted · {teamCounts.length} {teamCounts.length === 1 ? 'team' : 'teams'}:{' '}
          </span>
          {teamCounts.map(([team, count]) => `${team} (${count})`).join(' · ')}
        </p>
      )}
      {groups.length === 0 ? (
        <p className="rounded-lg border border-dashed border-border px-3 py-4 text-center text-sm text-muted-foreground">
          No affected services in this direction.
        </p>
      ) : (
        <div className="space-y-3">
          {groups.map(([distance, entries]) => (
            <div key={distance} className="space-y-1.5">
              <div className="flex items-center gap-2">
                <Badge variant="outline">
                  {distance} {distance === 1 ? 'hop' : 'hops'} away
                </Badge>
              </div>
              <ul className="space-y-1.5">
                {entries.map((entry) => (
                  <BlastRadiusEntryRow key={entry.serviceId} entry={entry} teamMap={teamMap} />
                ))}
              </ul>
            </div>
          ))}
        </div>
      )}
      {result.depthTruncated && (
        <Alert>
          <AlertDescription>
            Truncated at {maxDepth} hops — {result.nodesBeyondDepth}+ services beyond this depth aren&apos;t shown.
          </AlertDescription>
        </Alert>
      )}
      {result.nodeCapTruncated && (
        <Alert>
          <AlertDescription>
            Showing the closest {result.entries.length} services — {result.nodesBeyondCap} more exist beyond this
            list.
          </AlertDescription>
        </Alert>
      )}
    </div>
  )
}

function BlastRadiusTab({
  blastRadius,
  isLoading,
  error,
  teamMap,
}: {
  blastRadius: BlastRadius | undefined
  isLoading: boolean
  error: Error | null
  teamMap: Map<string, string>
}) {
  if (isLoading) {
    return (
      <div className="space-y-3">
        <Skeleton className="h-20 w-full rounded-lg" />
        <Skeleton className="h-20 w-full rounded-lg" />
      </div>
    )
  }

  if (error || !blastRadius) {
    return (
      <Alert variant="destructive">
        <AlertDescription>
          {error?.message ?? 'Failed to load the blast radius.'}
          {error instanceof ApiError && ` (trace: ${error.traceId})`}
        </AlertDescription>
      </Alert>
    )
  }

  return (
    <ScrollArea className="h-full [&>[data-slot=scroll-area-viewport]>div]:!block">
      <div className="space-y-5 pr-3">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-muted-foreground">
          <span className="flex items-center gap-1.5">
            <span className="size-2 rounded-full bg-ring" aria-hidden="true" />
            Selected
          </span>
          <span className="flex items-center gap-1.5">
            <span className="size-2 rounded-full border border-dashed border-blast-upstream" aria-hidden="true" />
            Upstream (dashed)
          </span>
          <span className="flex items-center gap-1.5">
            <span className="size-2 rounded-full bg-blast-downstream" aria-hidden="true" />
            Downstream
          </span>
        </div>

        <BlastRadiusDirectionSection
          title="Downstream — impacted if this service fails"
          result={blastRadius.downstream}
          ringColorClassName="bg-blast-downstream"
          showTeams
          teamMap={teamMap}
          maxDepth={blastRadius.maxDepth}
        />
        <BlastRadiusDirectionSection
          title="Upstream — what this service depends on"
          result={blastRadius.upstream}
          ringColorClassName="bg-blast-upstream"
          teamMap={teamMap}
          maxDepth={blastRadius.maxDepth}
        />
      </div>
    </ScrollArea>
  )
}

export function InspectorPanel({
  node,
  teamMap,
  blastRadius,
  isBlastRadiusLoading,
  blastRadiusError,
  cycles,
  cyclesTruncated,
  spofs,
  spofThreshold,
  spofRationale,
  nodesById,
  onClose,
  expanded,
  onToggleExpanded,
  selectedDriftId = null,
  onSelectDrift = noop,
}: {
  selectedDriftId?: string | null
  onSelectDrift?: (drift: Drift | null) => void
  onClose?: () => void
  expanded?: boolean
  onToggleExpanded?: () => void
  node: GraphNode
  teamMap: Map<string, string>
  blastRadius: BlastRadius | undefined
  isBlastRadiusLoading: boolean
  blastRadiusError: Error | null
  cycles: Cycle[]
  cyclesTruncated?: boolean
  spofs: Spof[]
  spofThreshold?: number
  spofRationale?: string
  nodesById: Map<string, { name: string }>
}) {
  const [activeTab, setActiveTab] = useState<'details' | 'blast-radius' | 'drift'>('blast-radius')
  const teamName = teamMap.get(node.teamId ?? '') ?? null

  return (
    <Card className="h-full">
      <CardHeader className="shrink-0 flex flex-row items-center gap-2 pb-2 pt-5">
        <CardTitle className="text-sm font-semibold">{node.name}</CardTitle>
        <CycleBadge
          cycles={cycles}
          nodesById={nodesById}
          onlyForServiceId={node.serviceId}
          truncated={cyclesTruncated}
        />
        <SpofBadge
          spofs={spofs}
          nodesById={nodesById}
          onlyForServiceId={node.serviceId}
          threshold={spofThreshold}
          rationale={spofRationale}
        />
        {onToggleExpanded && (
          <Button
            variant="ghost"
            size="icon-sm"
            className="ml-auto lg:hidden"
            onClick={onToggleExpanded}
            aria-expanded={!!expanded}
          >
            {expanded ? <ChevronDown className="size-3.5" aria-hidden="true" /> : <ChevronUp className="size-3.5" aria-hidden="true" />}
            <span className="sr-only">{expanded ? 'Collapse panel' : 'Expand panel'}</span>
          </Button>
        )}
        {onClose && (
          <Button variant="ghost" size="icon-sm" className={onToggleExpanded ? 'lg:ml-auto' : 'ml-auto'} onClick={onClose}>
            <X className="size-3.5" aria-hidden="true" />
            <span className="sr-only">Close inspector</span>
          </Button>
        )}
      </CardHeader>
      <CardContent className="flex min-h-0 flex-1 flex-col pb-3 pt-0">
        <Tabs
          value={activeTab}
          onValueChange={(value) => setActiveTab(value as 'details' | 'blast-radius' | 'drift')}
          className="h-full min-h-0"
        >
          <TabsList className="shrink-0">
            <TabsTrigger value="details">Details</TabsTrigger>
            <TabsTrigger value="blast-radius">Blast Radius</TabsTrigger>
            <TabsTrigger value="drift">Drift</TabsTrigger>
          </TabsList>
          <TabsContent value="details" className="space-y-4 pt-3 text-sm">
            <div className="space-y-1">
              <p className="text-xs uppercase tracking-wide text-muted-foreground">Health</p>
              <p className="capitalize">{normalizeHealth(node.healthStatus)}</p>
            </div>
            {node.tier && (
              <div className="space-y-1">
                <p className="text-xs uppercase tracking-wide text-muted-foreground">Tier</p>
                <p className="capitalize">{node.tier.toLowerCase()}</p>
              </div>
            )}
            <div className="space-y-1">
              <p className="text-xs uppercase tracking-wide text-muted-foreground">Team</p>
              <p>{teamName ?? 'Unassigned'}</p>
            </div>
          </TabsContent>
          <TabsContent value="blast-radius" className="min-h-0 pt-3">
            <BlastRadiusTab
              blastRadius={blastRadius}
              isLoading={isBlastRadiusLoading}
              error={blastRadiusError}
              teamMap={teamMap}
            />
          </TabsContent>
          <TabsContent value="drift" className="min-h-0 overflow-y-auto pt-3">
            <DriftTab
              nodesById={nodesById}
              serviceId={node.serviceId}
              selectedDriftId={selectedDriftId}
              onSelectDrift={onSelectDrift}
            />
          </TabsContent>
        </Tabs>
      </CardContent>
      <CardFooter className="shrink-0">
        <Link to="/catalog/$serviceId" params={{ serviceId: node.serviceId }} className="text-sm text-primary hover:underline">
          View in catalog →
        </Link>
      </CardFooter>
    </Card>
  )
}
