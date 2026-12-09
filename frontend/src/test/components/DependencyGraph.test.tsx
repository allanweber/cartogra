import { render, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'

import {
  DependencyGraph,
  highlightRingAppearance,
  isCycleMember,
  linkOpacity,
  nodeAppearance,
  nodeOpacity,
  type BlastRadiusHighlightMap,
  type SimNode,
} from '#/components/DependencyGraph'

import type { Graph } from '#/lib/topology-types'

function node(overrides: Partial<SimNode> = {}): SimNode {
  return {
    serviceId: 's1',
    name: 'payments',
    teamId: null,
    tier: null,
    healthStatus: 'HEALTHY',
    ...overrides,
  }
}

describe('nodeAppearance', () => {
  it('describes a healthy node with no tier', () => {
    const appearance = nodeAppearance(node())
    expect(appearance.ariaLabel).toBe('payments, healthy')
    expect(appearance.fill).toBe('var(--color-success)')
    expect(appearance.strokeWidth).toBe(2)
    expect(appearance.strokeDasharray).toBeNull()
    expect(appearance.glyph).toBe('')
    expect(appearance.label).toBe('payments')
  })

  it('appends the lowercased tier to the label when present', () => {
    const appearance = nodeAppearance(node({ tier: 'CRITICAL' }))
    expect(appearance.ariaLabel).toBe('payments, healthy, critical tier')
  })

  it('marks a degraded node with a dashed stroke but no glyph', () => {
    const appearance = nodeAppearance(node({ healthStatus: 'DEGRADED' }))
    expect(appearance.ariaLabel).toBe('payments, degraded')
    expect(appearance.fill).toBe('var(--color-warning)')
    expect(appearance.strokeWidth).toBe(2)
    expect(appearance.strokeDasharray).toBe('3,2')
    expect(appearance.glyph).toBe('')
  })

  it.each(['UNKNOWN', 'PROBE_AUTH_FAILED'])('marks a %s node as unknown with a neutral fill and a dotted stroke', (status) => {
    const appearance = nodeAppearance(node({ healthStatus: status as 'UNKNOWN' }))
    expect(appearance.ariaLabel).toBe('payments, unknown')
    expect(appearance.fill).toBe('var(--color-muted-foreground)')
    expect(appearance.strokeDasharray).toBe('1,2')
    expect(appearance.glyph).toBe('')
  })

  it('marks a down node with a thicker stroke and an exclamation glyph', () => {
    const appearance = nodeAppearance(node({ healthStatus: 'UNHEALTHY', tier: 'STANDARD' }))
    expect(appearance.ariaLabel).toBe('payments, down, standard tier')
    expect(appearance.fill).toBe('var(--color-critical)')
    expect(appearance.strokeWidth).toBe(3)
    expect(appearance.strokeDasharray).toBeNull()
    expect(appearance.glyph).toBe('!')
  })
})

describe('highlightRingAppearance', () => {
  const map: BlastRadiusHighlightMap = new Map([
    ['s2', 'upstream'],
    ['s3', 'downstream'],
  ])

  it('gives the selected node the ring color regardless of the highlight map', () => {
    expect(highlightRingAppearance('s1', 's1', map)).toEqual({ stroke: 'var(--ring)', strokeWidth: 3, strokeDasharray: 'none' })
  })

  it('gives an upstream node the upstream color', () => {
    expect(highlightRingAppearance('s2', 's1', map)).toEqual({
      stroke: 'var(--color-blast-upstream)',
      strokeWidth: 2.5,
      strokeDasharray: '4 3',
    })
  })

  it('gives a downstream node the downstream color', () => {
    expect(highlightRingAppearance('s3', 's1', map)).toEqual({
      stroke: 'var(--color-blast-downstream)',
      strokeWidth: 2.5,
      strokeDasharray: 'none',
    })
  })

  it('returns null for a node in neither the map nor selected', () => {
    expect(highlightRingAppearance('s4', 's1', map)).toBeNull()
  })

  it('returns null when the map is null (loading or no selection)', () => {
    expect(highlightRingAppearance('s2', 's1', null)).toBeNull()
  })
})

describe('nodeOpacity', () => {
  const map: BlastRadiusHighlightMap = new Map([['s2', 'upstream']])

  it('is full opacity when nothing is selected', () => {
    expect(nodeOpacity('s5', null, map)).toBe(1)
  })

  it('is full opacity while the highlight map is still loading (null)', () => {
    expect(nodeOpacity('s5', 's1', null)).toBe(1)
  })

  it('is full opacity for the selected node', () => {
    expect(nodeOpacity('s1', 's1', map)).toBe(1)
  })

  it('is full opacity for a node in the highlight map', () => {
    expect(nodeOpacity('s2', 's1', map)).toBe(1)
  })

  it('dims a node outside the selection and the highlight map', () => {
    expect(nodeOpacity('s9', 's1', map)).toBe(0.25)
  })
})

describe('linkOpacity', () => {
  const map: BlastRadiusHighlightMap = new Map([['s2', 'upstream']])

  it('is full opacity when nothing is selected', () => {
    expect(linkOpacity('s9', 's8', null, map)).toBe(1)
  })

  it('is full opacity while the highlight map is still loading (null)', () => {
    expect(linkOpacity('s9', 's8', 's1', null)).toBe(1)
  })

  it('is full opacity when either endpoint is the selected node', () => {
    expect(linkOpacity('s1', 's9', 's1', map)).toBe(1)
  })

  it('is full opacity when either endpoint is in the highlight map', () => {
    expect(linkOpacity('s2', 's9', 's1', map)).toBe(1)
  })

  it('dims a link with neither endpoint involved', () => {
    expect(linkOpacity('s8', 's9', 's1', map)).toBe(0.1)
  })
})

describe('isCycleMember', () => {
  it('is true when the set contains the service id', () => {
    expect(isCycleMember('s1', new Set(['s1', 's2']))).toBe(true)
  })

  it('is false when the set does not contain the service id', () => {
    expect(isCycleMember('s9', new Set(['s1', 's2']))).toBe(false)
  })

  it('is false when the set is null (loading or no cycle data)', () => {
    expect(isCycleMember('s1', null)).toBe(false)
  })
})

function graph(): Graph {
  return {
    nodes: [
      { serviceId: 's1', name: 'api-gateway', teamId: null, tier: null, healthStatus: 'HEALTHY' },
      { serviceId: 's2', name: 'auth-service', teamId: null, tier: null, healthStatus: 'HEALTHY' },
    ],
    edges: [{ source: 's1', target: 's2', dependencyType: 'DECLARED', protocol: 'HTTP', metadata: null }],
    truncated: false,
  }
}

const originalMatchMedia = window.matchMedia

function mockReducedMotion(matches: boolean) {
  window.matchMedia = (query: string) => ({
    matches,
    media: query,
    onchange: null,
    addEventListener: () => {},
    removeEventListener: () => {},
    addListener: () => {},
    removeListener: () => {},
    dispatchEvent: () => false,
  })
}

afterEach(() => {
  window.matchMedia = originalMatchMedia
})

describe('DependencyGraph camera pan', () => {
  // Forces the synchronous reduced-motion settle path so the force simulation finishes
  // (and centerOnService can act on real positions) within the render itself, instead of
  // needing to wait on d3's async tick loop.
  beforeEach(() => mockReducedMotion(true))

  it('pans when selectedServiceId is set externally (a deep link), not by a click', () => {
    const { container, rerender } = render(
      <DependencyGraph graph={graph()} selectedServiceId={null} onSelectNode={() => {}} />,
    )
    const root = container.querySelector('.graph-root')!
    const initialTransform = root.getAttribute('transform')

    rerender(<DependencyGraph graph={graph()} selectedServiceId="s2" onSelectNode={() => {}} />)

    expect(root.getAttribute('transform')).not.toBe(initialTransform)
  })

  it('does not pan when selectedServiceId only echoes back a self-emitted click', () => {
    let selected: string | null = null
    const handleSelect = (id: string | null) => {
      selected = id
    }

    const { container, rerender } = render(
      <DependencyGraph graph={graph()} selectedServiceId={null} onSelectNode={handleSelect} />,
    )
    const root = container.querySelector('.graph-root')!

    const nodeCircle = container.querySelector('.graph-node circle')!
    const nodeGroup = nodeCircle.parentElement as unknown as SVGGElement
    nodeGroup.dispatchEvent(new MouseEvent('click', { bubbles: true }))
    expect(selected).toBe('s1')

    const transformAfterClick = root.getAttribute('transform')
    rerender(<DependencyGraph graph={graph()} selectedServiceId={selected} onSelectNode={handleSelect} />)

    expect(root.getAttribute('transform')).toBe(transformAfterClick)
  })
})

describe('DependencyGraph settled signal', () => {
  it('marks the svg settled after the synchronous reduced-motion layout', () => {
    mockReducedMotion(true)
    const { container } = render(<DependencyGraph graph={graph()} selectedServiceId={null} onSelectNode={() => {}} />)

    expect(container.querySelector('svg')!.getAttribute('data-settled')).toBe('true')
  })

  it('marks the svg unsettled while the animated simulation runs, then settled at its end', async () => {
    mockReducedMotion(false)
    const { container } = render(<DependencyGraph graph={graph()} selectedServiceId={null} onSelectNode={() => {}} />)
    const svg = container.querySelector('svg')!

    expect(svg.getAttribute('data-settled')).toBe('false')
    await waitFor(() => expect(svg.getAttribute('data-settled')).toBe('true'), { timeout: 10_000 })
  }, 15_000)
})
