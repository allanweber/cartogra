import type { PageResult, ServiceHealthStatus, ServiceTierValue } from '#/lib/registry-types'

export type DependencyType = 'DECLARED' | 'OBSERVED'
export type EdgeMode = DependencyType | 'ALL' | 'DRIFT'
export type DependencyProtocol = 'HTTP' | 'GRPC' | 'KAFKA' | 'DB' | 'TOPIC'

export interface GraphNode {
  serviceId: string
  name: string
  teamId: string | null
  tier: ServiceTierValue | null
  healthStatus: ServiceHealthStatus
}

export interface GraphEdge {
  source: string
  target: string
  dependencyType: DependencyType
  protocol: DependencyProtocol
  metadata: string | null
}

export interface Graph {
  nodes: GraphNode[]
  edges: GraphEdge[]
  truncated: boolean
}

export interface DependencyDirectionEntry {
  id: string
  serviceId: string
  name: string
  teamId: string | null
  tier: ServiceTierValue | null
  healthStatus: ServiceHealthStatus
  protocol: DependencyProtocol
  metadata: string | null
  createdAt: string
  updatedAt: string
}

export interface ServiceDependencies {
  upstream: DependencyDirectionEntry[]
  downstream: DependencyDirectionEntry[]
}

export interface DependencyResponse {
  id: string
  sourceServiceId: string
  targetServiceId: string
  type: DependencyType
  protocol: DependencyProtocol
  metadata: string | null
  createdAt: string
  updatedAt: string
}

export interface DeclareDependencyRequest {
  sourceServiceId: string
  targetServiceId: string
  protocol: DependencyProtocol
  metadata: string | null
}

export type BlastRadiusDirection = 'UPSTREAM' | 'DOWNSTREAM'

export interface BlastRadiusEntry {
  serviceId: string
  name: string
  teamId: string | null
  tier: ServiceTierValue | null
  healthStatus: ServiceHealthStatus
  distance: number
  via: BlastRadiusConnection[]
}

export interface BlastRadiusConnection {
  dependencyType: DependencyType
  protocol: DependencyProtocol
}

export interface BlastRadiusDirectionResult {
  entries: BlastRadiusEntry[]
  depthTruncated: boolean
  nodesBeyondDepth: number
  nodeCapTruncated: boolean
  nodesBeyondCap: number
}

export interface BlastRadius {
  serviceId: string
  upstream: BlastRadiusDirectionResult
  downstream: BlastRadiusDirectionResult
  maxDepth: number
}

export interface Cycle {
  members: string[]
  length: number
}

export interface Cycles {
  cycles: Cycle[]
  truncated: boolean
}

export interface Spof {
  serviceId: string
  name: string
  teamId: string | null
  tier: ServiceTierValue | null
  healthStatus: ServiceHealthStatus
  fanIn: number
  severity: RiskSeverity
}

export interface Spofs {
  threshold: number
  rationale: string
  items: Spof[]
}

export type RiskSeverity = 'critical' | 'warning' | 'info'
export type RiskType = 'spof' | 'cycle' | 'orphan' | 'drift'

export interface RisksPage extends PageResult<Risk> {
  truncated: boolean
}

export interface Risk {
  id: string
  type: RiskType
  severity: RiskSeverity
  title: string
  explanation: string
  fix: string
  affectedServices: string[]
}

export type DriftType = 'UNDECLARED' | 'MISSING'
export type DriftAction = 'ACCEPT_OBSERVED' | 'REMOVE_DECLARED' | 'DISMISS'
export type DriftResolution = 'ACCEPTED' | 'REMOVED' | 'DISMISSED' | 'AUTO'

export interface Drift {
  id: string
  type: DriftType
  sourceServiceId: string
  targetServiceId: string
  detectedAt: string
  resolvedAt: string | null
  resolution: DriftResolution | null
}

export type DriftsPage = PageResult<Drift>

export type UnresolvedResolution = 'DISMISSED' | 'REGISTERED'

export interface UnresolvedSpanService {
  id: string
  name: string
  firstSeenAt: string
  lastSeenAt: string
  seenCount: number
  resolvedAt: string | null
  resolution: UnresolvedResolution | null
}

export type UnresolvedSpanServicesPage = PageResult<UnresolvedSpanService>
