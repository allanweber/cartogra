import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it } from 'vitest'

import { GraphLegend } from '#/components/GraphLegend'

describe('GraphLegend', () => {
  afterEach(() => cleanup())

  it('shows the direct call item only when there is no topic edge and no drift', () => {
    render(<GraphLegend hasTopic={false} hasDrift={false} />)
    expect(screen.getByText('Direct call')).toBeTruthy()
    expect(screen.queryByText('Topic (async)')).toBeNull()
    expect(screen.queryByText('Undeclared')).toBeNull()
    expect(screen.queryByText('Missing')).toBeNull()
  })

  it('shows the topic item when the graph has a topic edge, and no drift items', () => {
    render(<GraphLegend hasTopic hasDrift={false} />)
    expect(screen.getByText('Direct call')).toBeTruthy()
    expect(screen.getByText('Topic (async)')).toBeTruthy()
    expect(screen.queryByText('Undeclared')).toBeNull()
  })

  it('shows the drift items when the graph has a drift edge', () => {
    render(<GraphLegend hasTopic={false} hasDrift />)
    expect(screen.getByText('Undeclared')).toBeTruthy()
    expect(screen.getByText('Missing')).toBeTruthy()
    expect(screen.queryByText('Topic (async)')).toBeNull()
  })
})
