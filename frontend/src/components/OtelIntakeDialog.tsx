import { createColumnHelper, tableFeatures, useTable } from '@tanstack/react-table'
import { Plus } from 'lucide-react'
import { useMemo, useState } from 'react'
import { toast } from 'sonner'

import { ApiKeyCreateDialog } from '#/components/ApiKeyCreateDialog'
import { ConfirmDialog } from '#/components/ConfirmDialog'
import { OtelIntakeSnippet } from '#/components/OtelIntakeSnippet'
import { OtelIntakeStatus } from '#/components/OtelIntakeStatus'
import { Alert, AlertDescription } from '#/components/ui/alert'
import { Badge } from '#/components/ui/badge'
import { Button } from '#/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '#/components/ui/dialog'
import { Skeleton } from '#/components/ui/skeleton'
import { useApiKeys, useRevokeApiKey } from '#/hooks/useApiKeys'
import { ApiError } from '#/lib/api'
import { relativeTime } from '#/lib/audit-format'
import { useCan } from '#/lib/permissions'
import type { ApiKey, ApiKeyStatus, CreatedApiKey } from '#/lib/registry-types'

const SPANS_WRITE = 'spans:write'
const NO_KEYS: ApiKey[] = []

const STATUS_VARIANT: Record<ApiKeyStatus, 'default' | 'secondary' | 'destructive'> = {
  active: 'default',
  expired: 'secondary',
  revoked: 'destructive',
}
const STATUS_LABEL: Record<ApiKeyStatus, string> = {
  active: 'Active',
  expired: 'Expired',
  revoked: 'Revoked',
}

const features = tableFeatures({})
const helper = createColumnHelper<typeof features, ApiKey>()

interface OtelIntakeDialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
}

export function OtelIntakeDialog({ open, onOpenChange }: OtelIntakeDialogProps) {
  const canManage = useCan()('apiKey.manage') === 'allow'
  const { data, isLoading, error } = useApiKeys(SPANS_WRITE)
  const revoke = useRevokeApiKey()
  const [createOpen, setCreateOpen] = useState(false)
  const [created, setCreated] = useState<CreatedApiKey | null>(null)
  const [revokeTarget, setRevokeTarget] = useState<ApiKey | null>(null)

  const keys = data?.items ?? NO_KEYS

  const columns = useMemo(() => {
    const base = [
      helper.accessor('name', {
        header: 'Name',
        cell: (ctx) => <span className="font-medium">{ctx.getValue()}</span>,
      }),
      helper.accessor('prefix', {
        header: 'Key',
        cell: (ctx) => <span className="font-mono text-xs">{ctx.getValue()}…</span>,
      }),
      helper.accessor('status', {
        header: 'Status',
        cell: (ctx) => <Badge variant={STATUS_VARIANT[ctx.getValue()]}>{STATUS_LABEL[ctx.getValue()]}</Badge>,
      }),
      helper.accessor((key) => new Date(key.createdAt).toLocaleDateString(), { id: 'createdAt', header: 'Created' }),
      helper.accessor((key) => (key.lastUsedAt ? relativeTime(key.lastUsedAt) : 'never'), {
        id: 'lastUsedAt',
        header: 'Last used',
      }),
    ]
    if (!canManage) return helper.columns(base)
    return helper.columns([
      ...base,
      helper.display({
        id: 'actions',
        header: () => <span className="sr-only">Actions</span>,
        cell: (ctx) =>
          ctx.row.original.status !== 'revoked' && (
            <Button type="button" variant="outline" size="sm" onClick={() => setRevokeTarget(ctx.row.original)}>
              Revoke
            </Button>
          ),
      }),
    ])
  }, [canManage])

  const table = useTable({ features, columns, data: keys })

  function handleOpenChange(next: boolean) {
    if (!next) setCreated(null)
    onOpenChange(next)
  }

  function confirmRevoke() {
    if (!revokeTarget) return
    revoke.mutate(revokeTarget.id, {
      onSuccess: () => {
        toast.success('API key revoked')
        setRevokeTarget(null)
      },
    })
  }

  return (
    <>
      <Dialog open={open} onOpenChange={handleOpenChange}>
        <DialogContent className="sm:max-w-160" onInteractOutside={created ? (e) => e.preventDefault() : undefined}>
          <DialogHeader>
            <DialogTitle>OpenTelemetry</DialogTitle>
            <DialogDescription>
              Send traces from your services. A key can send spans for any service of your tenant.
            </DialogDescription>
          </DialogHeader>

          {created ? (
            <div className="min-w-0 space-y-4">
              <p className="text-sm text-muted-foreground">
                This is the only time the full key is shown. Store it in a safe place now.
              </p>
              <OtelIntakeSnippet apiKey={created.key} />
              <DialogFooter>
                <Button type="button" onClick={() => setCreated(null)}>
                  Done
                </Button>
              </DialogFooter>
            </div>
          ) : (
            <div className="space-y-4">
              <OtelIntakeStatus />

              <div className="flex items-center justify-between">
                <h3 className="text-sm font-semibold">Keys</h3>
                {canManage && (
                  <Button size="sm" className="gap-1.5" onClick={() => setCreateOpen(true)}>
                    <Plus className="size-3.5" aria-hidden="true" />
                    Create key
                  </Button>
                )}
              </div>

              {isLoading && <Skeleton className="h-20 w-full rounded-lg" />}

              {error && (
                <Alert variant="destructive">
                  <AlertDescription>
                    Failed to load API keys.
                    {error instanceof ApiError && ` (trace: ${error.traceId})`}
                  </AlertDescription>
                </Alert>
              )}

              {data && keys.length === 0 && <p className="text-sm text-muted-foreground">No keys yet.</p>}

              {keys.length > 0 && (
                <table className="w-full text-sm">
                  <thead>
                    {table.getHeaderGroups().map((group) => (
                      <tr key={group.id} className="text-left text-xs text-muted-foreground">
                        {group.headers.map((header) => (
                          <th key={header.id} className="py-2 pr-4 font-medium">
                            {header.isPlaceholder ? null : <table.FlexRender header={header} />}
                          </th>
                        ))}
                      </tr>
                    ))}
                  </thead>
                  <tbody>
                    {table.getRowModel().rows.map((row) => (
                      <tr key={row.id} className="border-t">
                        {row.getAllCells().map((cell) => (
                          <td
                            key={cell.id}
                            className={cell.column.id === 'actions' ? 'py-2 text-right' : 'py-2 pr-4'}
                          >
                            <table.FlexRender cell={cell} />
                          </td>
                        ))}
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </div>
          )}
        </DialogContent>
      </Dialog>

      {canManage && (
        <>
          <ApiKeyCreateDialog
            open={createOpen}
            onOpenChange={setCreateOpen}
            onCreated={setCreated}
            fixedScope={SPANS_WRITE}
          />
          <ConfirmDialog
            open={revokeTarget !== null}
            onOpenChange={(next) => {
              if (!next) {
                setRevokeTarget(null)
                revoke.reset()
              }
            }}
            title="Revoke API key"
            description={`Revoke "${revokeTarget?.name ?? ''}"? Each request with this key fails at once. This cannot be undone.`}
            confirmLabel="Revoke"
            pendingLabel="Revoking…"
            isPending={revoke.isPending}
            error={revoke.error}
            onConfirm={confirmRevoke}
          />
        </>
      )}
    </>
  )
}
