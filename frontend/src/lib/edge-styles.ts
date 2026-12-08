import type { DependencyProtocol, DriftType } from '#/lib/topology-types'

export interface EdgeStyle {
  stroke: string
  dash: string | null
}

export const DIRECT_STYLE: EdgeStyle = { stroke: 'var(--border)', dash: null }
export const TOPIC_STYLE: EdgeStyle = { stroke: 'var(--chart-3)', dash: '2 4' }
export const DRIFT_STYLE: Record<DriftType, EdgeStyle> = {
  UNDECLARED: { stroke: 'var(--warning)', dash: null },
  MISSING: { stroke: 'var(--info)', dash: '6 4' },
}

export const PROTOCOL_LABEL: Record<DependencyProtocol, string> = {
  HTTP: 'HTTP',
  GRPC: 'GRPC',
  KAFKA: 'KAFKA',
  DB: 'DB',
  TOPIC: 'Topic (async)',
}

// A drift color wins over the topic color, but a topic edge stays dotted.
export function edgeStyle(
  protocol: DependencyProtocol,
  drift: DriftType | undefined,
): EdgeStyle {
  const base = protocol === 'TOPIC' ? TOPIC_STYLE : DIRECT_STYLE
  if (!drift) return base
  return {
    stroke: DRIFT_STYLE[drift].stroke,
    dash: base.dash ?? DRIFT_STYLE[drift].dash,
  }
}
