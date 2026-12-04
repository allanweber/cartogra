import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Plus, X } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { toast } from 'sonner'

import { Alert, AlertDescription } from '#/components/ui/alert'
import { Button } from '#/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '#/components/ui/card'
import { Input } from '#/components/ui/input'
import { Skeleton } from '#/components/ui/skeleton'
import { ApiError, apiFetch, apiMutate } from '#/lib/api'
import { useAuthStore } from '#/stores/useAuthStore'

export interface MonorepoService {
  repository: string
  folder: string
  serviceName: string
  specPath: string | null
}

interface MonorepoServices {
  services: MonorepoService[]
}

type Field = 'repository' | 'folder' | 'serviceName' | 'specPath'

interface Row {
  key: number
  repository: string
  folder: string
  serviceName: string
  specPath: string
}

export const MONOREPO_SERVICES_QUERY_KEY = ['ingestion', 'monorepo-services'] as const
const MAX_ROWS = 50

const COLUMNS: { field: Field; header: string; placeholder: string }[] = [
  { field: 'repository', header: 'Repository', placeholder: 'owner/name' },
  { field: 'folder', header: 'Folder', placeholder: 'services/registry' },
  { field: 'serviceName', header: 'Service', placeholder: 'registry' },
  { field: 'specPath', header: 'Spec file', placeholder: 'optional' },
]

export function MonorepoServicesCard() {
  const queryClient = useQueryClient()
  const isAdmin = useAuthStore((s) => s.user?.roles.includes('ADMIN') ?? false)
  const nextKey = useRef(0)
  const [rows, setRows] = useState<Row[]>([])
  const [errors, setErrors] = useState<Record<string, string>>({})

  const { data, isLoading, error } = useQuery({
    queryKey: MONOREPO_SERVICES_QUERY_KEY,
    queryFn: () => apiFetch<MonorepoServices>('/v1/ingestion/monorepo-services'),
  })

  useEffect(() => {
    if (!data) return
    setRows(
      data.services.map((s) => ({
        key: nextKey.current++,
        repository: s.repository,
        folder: s.folder,
        serviceName: s.serviceName,
        specPath: s.specPath ?? '',
      })),
    )
    setErrors({})
  }, [data])

  const saveMutation = useMutation({
    mutationFn: (list: Row[]) =>
      apiMutate<MonorepoServices>(
        '/v1/ingestion/monorepo-services',
        {
          services: list.map((r) => ({
            repository: r.repository.trim(),
            folder: r.folder.trim(),
            serviceName: r.serviceName.trim(),
            specPath: r.specPath.trim() === '' ? null : r.specPath.trim(),
          })),
        },
        'PUT',
      ),
    onSuccess: (saved) => {
      setErrors({})
      queryClient.setQueryData(MONOREPO_SERVICES_QUERY_KEY, saved)
      toast.success('Monorepo services saved')
    },
    onError: (err: Error) => {
      if (err instanceof ApiError && err.code === 'VALIDATION_ERROR') {
        setErrors(err.details)
        toast.error('Fix the errors in the list')
        return
      }
      toast.error(err.message, { description: err instanceof ApiError ? `Trace: ${err.traceId}` : undefined })
    },
  })

  function update(key: number, field: Field, value: string) {
    setRows((current) => current.map((r) => (r.key === key ? { ...r, [field]: value } : r)))
  }

  function addRow() {
    setRows((current) => [
      ...current,
      { key: nextKey.current++, repository: '', folder: '', serviceName: '', specPath: '' },
    ])
    setErrors({})
  }

  function removeRow(key: number) {
    setRows((current) => current.filter((r) => r.key !== key))
    setErrors({})
  }

  const listErrors = [errors['services']].filter(Boolean)

  return (
    <Card className="gap-3 rounded-lg py-4">
      <CardHeader className="px-5">
        <CardTitle className="text-sm font-semibold">Monorepo services</CardTitle>
        <CardDescription className="text-xs">
          A monorepo holds many services. Each row below gives one service for one folder of a repository.
          The sync then makes one service for each row, and none for the repository.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3 px-5">
        {isLoading && (
          <div className="space-y-2">
            <Skeleton className="h-6 w-full" />
            <Skeleton className="h-6 w-2/3" />
          </div>
        )}

        {error && (
          <Alert variant="destructive">
            <AlertDescription>
              {error.message}
              {error instanceof ApiError && ` (trace: ${error.traceId})`}
            </AlertDescription>
          </Alert>
        )}

        {data && (
          <>
            {rows.length === 0 ? (
              <p className="text-xs text-muted-foreground">No monorepo services.</p>
            ) : (
              <div role="table" aria-label="Monorepo services" className="space-y-1.5">
                <div role="row" className="grid grid-cols-[repeat(4,minmax(0,1fr))_2rem] gap-2">
                  {COLUMNS.map((c) => (
                    <div key={c.field} role="columnheader" className="text-xs font-medium text-muted-foreground">
                      {c.header}
                    </div>
                  ))}
                  <div role="columnheader" className="sr-only">Actions</div>
                </div>
                {rows.map((row, index) => {
                  const rowError = errors[`services[${index}]`]
                  return (
                    <div key={row.key} role="row" className="space-y-1">
                      <div className="grid grid-cols-[repeat(4,minmax(0,1fr))_2rem] items-start gap-2">
                        {COLUMNS.map((c) => {
                          const message = errors[`services[${index}].${c.field}`]
                          const id = `monorepo-${row.key}-${c.field}`
                          return (
                            <div key={c.field} role="cell" className="space-y-1">
                              <Input
                                aria-label={`${c.header} of row ${index + 1}`}
                                value={row[c.field]}
                                onChange={(e) => update(row.key, c.field, e.target.value)}
                                placeholder={c.placeholder}
                                readOnly={!isAdmin}
                                className="h-8 font-mono text-xs"
                                aria-invalid={message ? true : undefined}
                                aria-describedby={message ? id : undefined}
                              />
                              {message && (
                                <p id={id} role="alert" className="text-xs text-destructive">
                                  {message}
                                </p>
                              )}
                            </div>
                          )
                        })}
                        <div role="cell">
                          {isAdmin && (
                            <Button
                              type="button"
                              variant="ghost"
                              size="icon-sm"
                              className="size-8"
                              aria-label={`Remove row ${index + 1}`}
                              disabled={saveMutation.isPending}
                              onClick={() => removeRow(row.key)}
                            >
                              <X className="size-3.5" aria-hidden="true" />
                            </Button>
                          )}
                        </div>
                      </div>
                      {rowError && (
                        <p role="alert" className="text-xs text-destructive">
                          {rowError}
                        </p>
                      )}
                    </div>
                  )
                })}
              </div>
            )}

            {listErrors.map((message) => (
              <p key={message} role="alert" className="text-xs text-destructive">
                {message}
              </p>
            ))}

            {isAdmin ? (
              <div className="flex items-center gap-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  disabled={rows.length >= MAX_ROWS || saveMutation.isPending}
                  onClick={addRow}
                >
                  <Plus className="size-3.5" aria-hidden="true" />
                  Add row
                </Button>
                <Button type="button" size="sm" disabled={saveMutation.isPending} onClick={() => saveMutation.mutate(rows)}>
                  Save
                </Button>
                {rows.length >= MAX_ROWS && (
                  <p className="text-xs text-muted-foreground">You can add {MAX_ROWS} rows or fewer.</p>
                )}
              </div>
            ) : (
              <p className="text-xs text-muted-foreground">Only an admin can change the monorepo services.</p>
            )}
          </>
        )}
      </CardContent>
    </Card>
  )
}
