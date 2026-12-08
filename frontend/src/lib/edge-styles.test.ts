import { describe, expect, it } from 'vitest'

import { edgeStyle } from '#/lib/edge-styles'

describe('edgeStyle', () => {
  it('draws a direct edge solid in the border color', () => {
    expect(edgeStyle('HTTP', undefined)).toEqual({
      stroke: 'var(--border)',
      dash: null,
    })
  })

  it('draws a topic edge dotted in the chart color', () => {
    expect(edgeStyle('TOPIC', undefined)).toEqual({
      stroke: 'var(--chart-3)',
      dash: '2 4',
    })
  })

  it('draws a missing direct edge dashed in the info color', () => {
    expect(edgeStyle('KAFKA', 'MISSING')).toEqual({
      stroke: 'var(--info)',
      dash: '6 4',
    })
  })

  it('draws an undeclared direct edge solid in the warning color', () => {
    expect(edgeStyle('DB', 'UNDECLARED')).toEqual({
      stroke: 'var(--warning)',
      dash: null,
    })
  })

  it('keeps a topic edge dotted when it has drift, and the drift color wins', () => {
    expect(edgeStyle('TOPIC', 'MISSING')).toEqual({
      stroke: 'var(--info)',
      dash: '2 4',
    })
    expect(edgeStyle('TOPIC', 'UNDECLARED')).toEqual({
      stroke: 'var(--warning)',
      dash: '2 4',
    })
  })
})
