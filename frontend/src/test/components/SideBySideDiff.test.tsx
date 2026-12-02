import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'

import { SideBySideDiff } from '#/components/SideBySideDiff'
import type { DiffLine } from '#/lib/contract-types'

const LINES: DiffLine[] = [
  { kind: 'same', left: 'keep', right: 'keep', leftNo: 1, rightNo: 1 },
  { kind: 'changed', left: 'old', right: 'new', leftNo: 2, rightNo: 2 },
]

function cells(kind: string) {
  const row = screen.getByRole('table').querySelector(`tr[data-kind="${kind}"]`) as HTMLElement
  const tds = within(row).getAllByRole('cell')
  return { left: tds[1], right: tds[3] }
}

describe('SideBySideDiff', () => {
  it('gives the line state to a screen reader', () => {
    render(<SideBySideDiff lines={LINES} fromLabel="1.0.0" toLabel="1.1.0" />)

    const changed = cells('changed')
    expect(changed.left).toHaveTextContent('removed')
    expect(changed.left).not.toHaveTextContent('added')
    expect(changed.right).toHaveTextContent('added')
    expect(changed.right).not.toHaveTextContent('removed')

    const same = cells('same')
    expect(same.left).not.toHaveTextContent(/removed|added/)
    expect(same.right).not.toHaveTextContent(/removed|added/)
  })
})
