import { TriangleAlert } from 'lucide-react'

import { Badge } from '#/components/ui/badge'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '#/components/ui/card'
import { useSpecDiscoveryProblems } from '#/hooks/useContracts'
import { relativeTime } from '#/lib/audit-format'
import type { SpecProblem } from '#/lib/contract-types'

const SHOWN_ERRORS = 3

const HEADER = 'px-4 py-3 text-left text-xs font-semibold uppercase tracking-wide text-muted-foreground'

export function SpecDiscoveryProblems() {
  const { data } = useSpecDiscoveryProblems()
  if (!data || data.length === 0) return null

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <TriangleAlert className="size-4 text-warning" aria-hidden />
          Discovery problems ({data.length})
        </CardTitle>
        <CardDescription>
          The sync found these OpenAPI files, but they gave no contract. Fix the file or the service, then sync again.
        </CardDescription>
      </CardHeader>
      <CardContent className="p-0">
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead>
              <tr className="border-y border-border bg-muted/50">
                <th className={HEADER}>File</th>
                <th className={HEADER}>Problem</th>
                <th className={HEADER}>Details</th>
                <th className={HEADER}>Found</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border">
              {data.map((problem) => (
                <tr key={`${problem.repository}/${problem.filePath}`}>
                  <td className="px-4 py-3 align-top">
                    <div className="font-mono text-sm font-medium">{problem.filePath}</div>
                    <div className="font-mono text-xs text-muted-foreground">{problem.repository}</div>
                  </td>
                  <td className="px-4 py-3 align-top">
                    <Badge variant="outline" className="border-current text-warning">
                      {problem.problem === 'INVALID_SPEC' ? 'Invalid spec' : 'No matching service'}
                    </Badge>
                  </td>
                  <td className="px-4 py-3 align-top">
                    <ProblemDetails problem={problem} />
                  </td>
                  <td className="whitespace-nowrap px-4 py-3 align-top text-muted-foreground">
                    {relativeTime(problem.seenAt)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </CardContent>
    </Card>
  )
}

function ProblemDetails({ problem }: { problem: SpecProblem }) {
  if (problem.problem === 'NO_MATCHING_SERVICE') {
    return (
      <span className="text-muted-foreground">
        No service has the external ID <span className="font-mono">{problem.repository}</span>.
      </span>
    )
  }
  const hidden = problem.errors.length - SHOWN_ERRORS
  return (
    <ul className="space-y-1 font-mono text-xs">
      {problem.errors.slice(0, SHOWN_ERRORS).map((message) => (
        <li key={message}>{message}</li>
      ))}
      {hidden > 0 && <li className="font-sans text-muted-foreground">and {hidden} more</li>}
    </ul>
  )
}
