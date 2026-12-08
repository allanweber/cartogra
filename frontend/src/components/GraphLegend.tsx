import {
  DIRECT_STYLE,
  DRIFT_STYLE,
  PROTOCOL_LABEL,
  TOPIC_STYLE,
  type EdgeStyle,
} from '#/lib/edge-styles'

interface GraphLegendProps {
  hasTopic: boolean
  hasDrift: boolean
}

interface LegendItem {
  label: string
  style: EdgeStyle
  width: number
}

export function GraphLegend({ hasTopic, hasDrift }: GraphLegendProps) {
  const items: LegendItem[] = [
    { label: 'Direct call', style: DIRECT_STYLE, width: 2 },
    ...(hasTopic
      ? [{ label: PROTOCOL_LABEL.TOPIC, style: TOPIC_STYLE, width: 2 }]
      : []),
    ...(hasDrift
      ? [
          { label: 'Undeclared', style: DRIFT_STYLE.UNDECLARED, width: 2.5 },
          { label: 'Missing', style: DRIFT_STYLE.MISSING, width: 2.5 },
        ]
      : []),
  ]
  return (
    <ul
      aria-label="Graph legend"
      className="flex items-center gap-3 text-xs text-muted-foreground"
    >
      {items.map(({ label, style, width }) => (
        <li key={label} className="flex items-center gap-1.5">
          <svg width="20" height="6" aria-hidden="true">
            <line
              x1="0"
              y1="3"
              x2="20"
              y2="3"
              stroke={style.stroke}
              strokeWidth={width}
              strokeDasharray={style.dash ?? undefined}
            />
          </svg>
          {label}
        </li>
      ))}
    </ul>
  )
}
