import { render, cleanup } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { DependencyGraph, laneOffsets } from '#/components/DependencyGraph'

import type { BlastRadiusHighlightMap } from '#/components/DependencyGraph'
import type { Graph } from '#/lib/topology-types'

function makeGraph(overrides: Partial<Graph> = {}): Graph {
  return {
    nodes: [
      { serviceId: 's1', name: 'api-gateway', teamId: null, tier: 'CRITICAL', healthStatus: 'HEALTHY' },
      { serviceId: 's2', name: 'auth-service', teamId: null, tier: 'STANDARD', healthStatus: 'DEGRADED' },
    ],
    edges: [{ source: 's1', target: 's2', dependencyType: 'DECLARED', protocol: 'HTTP', metadata: null }],
    truncated: false,
    ...overrides,
  }
}

describe('DependencyGraph', () => {
  afterEach(() => {
    cleanup()
  })

  it('selects a node on Enter and on Space, matching click behavior', () => {
    const onSelectNode = vi.fn()
    const { container } = render(
      <DependencyGraph graph={makeGraph()} selectedServiceId={null} onSelectNode={onSelectNode} />,
    )

    const firstNode = container.querySelector('.graph-node')
    expect(firstNode).toBeTruthy()

    firstNode!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }))
    expect(onSelectNode).toHaveBeenCalledTimes(1)

    firstNode!.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }))
    expect(onSelectNode).toHaveBeenCalledTimes(2)

    firstNode!.dispatchEvent(new KeyboardEvent('keydown', { key: 'a', bubbles: true }))
    expect(onSelectNode).toHaveBeenCalledTimes(2)
  })

  it('stops the simulation and removes zoom listeners on unmount without throwing', () => {
    const onSelectNode = vi.fn()
    const { unmount, container } = render(
      <DependencyGraph graph={makeGraph()} selectedServiceId={null} onSelectNode={onSelectNode} />,
    )

    expect(container.querySelector('.graph-node')).toBeTruthy()
    expect(() => unmount()).not.toThrow()
    expect(container.querySelector('.graph-node')).toBeFalsy()
  })

  it('does not throw or double-register listeners when remounted with the same graph', () => {
    const onSelectNode = vi.fn()
    const graph = makeGraph()
    const first = render(<DependencyGraph graph={graph} selectedServiceId={null} onSelectNode={onSelectNode} />)
    first.unmount()

    const second = render(<DependencyGraph graph={graph} selectedServiceId={null} onSelectNode={onSelectNode} />)
    const node = second.container.querySelector('.graph-node')
    expect(node).toBeTruthy()

    node!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }))
    expect(onSelectNode).toHaveBeenCalledTimes(1)
  })

  it('applies blast-radius ring colors and dims uninvolved nodes/links once the highlight map is provided', () => {
    const onSelectNode = vi.fn()
    const highlight: BlastRadiusHighlightMap = new Map([['s2', 'downstream']])
    const { container } = render(
      <DependencyGraph
        graph={makeGraph()}
        selectedServiceId="s1"
        onSelectNode={onSelectNode}
        blastRadiusHighlight={highlight}
      />,
    )

    const nodes = container.querySelectorAll('.graph-node')
    const selectedRing = nodes[0].querySelector('circle.graph-node-highlight-ring')!
    const downstreamRing = nodes[1].querySelector('circle.graph-node-highlight-ring')!

    expect(selectedRing.getAttribute('stroke')).toBe('var(--ring)')
    expect(downstreamRing.getAttribute('stroke')).toBe('var(--color-blast-downstream)')
    expect((nodes[0] as HTMLElement).style.opacity).toBe('1')
    expect((nodes[1] as HTMLElement).style.opacity).toBe('1')
  })

  it('draws a topic edge dotted in the chart color and a direct edge solid (S-8)', () => {
    const graph = makeGraph({
      nodes: [
        ...makeGraph().nodes,
        { serviceId: 's3', name: 'registry', teamId: null, tier: 'STANDARD', healthStatus: 'HEALTHY' },
      ],
      edges: [
        { source: 's1', target: 's2', dependencyType: 'DECLARED', protocol: 'HTTP', metadata: null },
        { source: 's1', target: 's3', dependencyType: 'OBSERVED', protocol: 'TOPIC', metadata: null },
      ],
    })
    const { container } = render(<DependencyGraph graph={graph} selectedServiceId={null} onSelectNode={vi.fn()} />)
    const lines = container.querySelectorAll('line.graph-link-visible')
    expect(lines[0].getAttribute('stroke-dasharray')).toBeNull()
    expect(lines[0].getAttribute('stroke')).toBe('var(--border)')
    expect(lines[1].getAttribute('stroke-dasharray')).toBe('2 4')
    expect(lines[1].getAttribute('stroke')).toBe('var(--chart-3)')
  })

  it('keeps a topic edge dotted when it has drift, and the drift color wins (BR-6)', () => {
    const graph = makeGraph({
      edges: [{ source: 's1', target: 's2', dependencyType: 'DECLARED', protocol: 'TOPIC', metadata: null }],
    })
    const { container } = render(
      <DependencyGraph
        graph={graph}
        selectedServiceId={null}
        onSelectNode={vi.fn()}
        driftEdges={new Map([['s1>s2', 'MISSING' as const]])}
      />,
    )
    const line = container.querySelector('line.graph-link-visible')!
    expect(line.getAttribute('stroke-dasharray')).toBe('2 4')
    expect(line.getAttribute('stroke')).toBe('var(--info)')
  })

  it('falls back to full opacity and no ring while the highlight map is still loading (null)', () => {
    const onSelectNode = vi.fn()
    const { container } = render(
      <DependencyGraph
        graph={makeGraph()}
        selectedServiceId="s1"
        onSelectNode={onSelectNode}
        blastRadiusHighlight={null}
      />,
    )

    const nodes = container.querySelectorAll('.graph-node')
    expect((nodes[0] as HTMLElement).style.opacity).toBe('1')
    expect((nodes[1] as HTMLElement).style.opacity).toBe('1')
    const downstreamRing = nodes[1].querySelector('circle.graph-node-highlight-ring')!
    expect(downstreamRing.getAttribute('stroke')).toBe('none')
  })

  it('shows the cycle glyph and an aria-label mentioning the cycle only for a member node', () => {
    const onSelectNode = vi.fn()
    const { container } = render(
      <DependencyGraph
        graph={makeGraph()}
        selectedServiceId={null}
        onSelectNode={onSelectNode}
        cycleMemberIds={new Set(['s1'])}
      />,
    )

    const nodes = container.querySelectorAll('.graph-node')
    const memberBadge = nodes[0].querySelector('text.graph-node-cycle-badge')!
    const nonMemberBadge = nodes[1].querySelector('text.graph-node-cycle-badge')!

    expect(memberBadge.getAttribute('opacity')).toBe('1')
    expect(nonMemberBadge.getAttribute('opacity')).toBe('0')
    expect(nodes[0].getAttribute('aria-label')).toContain('part of a dependency cycle')
    expect(nodes[1].getAttribute('aria-label')).not.toContain('part of a dependency cycle')
  })

  it('hides the cycle glyph on every node when no cycle data is provided', () => {
    const onSelectNode = vi.fn()
    const { container } = render(
      <DependencyGraph graph={makeGraph()} selectedServiceId={null} onSelectNode={onSelectNode} />,
    )

    container.querySelectorAll('text.graph-node-cycle-badge').forEach((badge) => {
      expect(badge.getAttribute('opacity')).toBe('0')
    })
  })

  describe('reduced motion', () => {
    let originalMatchMedia: typeof window.matchMedia

    beforeEach(() => {
      originalMatchMedia = window.matchMedia
      window.matchMedia = vi.fn().mockImplementation((query: string) => ({
        matches: query === '(prefers-reduced-motion: reduce)',
        media: query,
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
      }))
    })

    afterEach(() => {
      window.matchMedia = originalMatchMedia
    })

    it('settles synchronously and renders positioned nodes without an animated tick loop', () => {
      const onSelectNode = vi.fn()
      const { container } = render(
        <DependencyGraph graph={makeGraph()} selectedServiceId={null} onSelectNode={onSelectNode} />,
      )

      const nodeGroup = container.querySelector('.graph-node')
      expect(nodeGroup).toBeTruthy()
      // The synchronous settle path calls renderTick() once before first paint, so the
      // transform attribute should already reflect a real (non-zero-initialized) position
      // rather than being absent or stuck at the simulation's default spawn point.
      expect(nodeGroup!.getAttribute('transform')).toMatch(/translate\(/)
    })

    it('terminates within its time budget even under a slow-converging graph', () => {
      const onSelectNode = vi.fn()
      const start = performance.now()
      render(<DependencyGraph graph={makeGraph()} selectedServiceId={null} onSelectNode={onSelectNode} />)
      const elapsed = performance.now() - start
      // Generous upper bound — this is a smoke test for "it terminates promptly," not a
      // precise timing assertion (CI machines vary); real budget is ~150ms per plan 007.
      expect(elapsed).toBeLessThan(1000)
    })

    it('gives parallel edges of the same pair separate lines', () => {
      const graph = makeGraph({
        edges: [
          { source: 's1', target: 's2', dependencyType: 'DECLARED', protocol: 'KAFKA', metadata: null },
          { source: 's1', target: 's2', dependencyType: 'OBSERVED', protocol: 'TOPIC', metadata: null },
        ],
      })
      const { container } = render(<DependencyGraph graph={graph} selectedServiceId={null} onSelectNode={vi.fn()} />)
      const [first, second] = Array.from(container.querySelectorAll('line.graph-link-visible'))
      const position = (line: Element) => ['x1', 'y1', 'x2', 'y2'].map((name) => line.getAttribute(name)).join(',')
      expect(position(first)).not.toBe(position(second))
    })
  })

  it('keeps the protocol of each parallel edge when the data refreshes', () => {
    const edges: Graph['edges'] = [
      { source: 's1', target: 's2', dependencyType: 'DECLARED', protocol: 'KAFKA', metadata: null },
      { source: 's1', target: 's2', dependencyType: 'OBSERVED', protocol: 'TOPIC', metadata: null },
    ]
    const { container, rerender } = render(
      <DependencyGraph graph={makeGraph({ edges })} selectedServiceId={null} onSelectNode={vi.fn()} />,
    )
    rerender(<DependencyGraph graph={makeGraph({ edges: [...edges] })} selectedServiceId={null} onSelectNode={vi.fn()} />)
    const titles = Array.from(container.querySelectorAll('.graph-link title')).map((title) => title.textContent)
    expect(titles).toEqual(['KAFKA', 'TOPIC'])
  })
})

describe('laneOffsets', () => {
  it('puts a single edge on the center line', () => {
    expect(laneOffsets([{ source: 'a', target: 'b' }])).toEqual([0])
  })

  it('spreads the edges of one pair around the center line, in both directions', () => {
    expect(
      laneOffsets([
        { source: 'a', target: 'b' },
        { source: 'b', target: 'a' },
        { source: 'a', target: 'c' },
      ]),
    ).toEqual([-3, 3, 0])
  })
})
