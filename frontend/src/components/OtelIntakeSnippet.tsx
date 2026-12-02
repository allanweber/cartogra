import { Check, Copy } from 'lucide-react'
import { useState } from 'react'

import { Button } from '#/components/ui/button'

export function otelSnippet(origin: string, key: string): string {
  return [
    `OTEL_EXPORTER_OTLP_ENDPOINT=${origin}/api/otlp`,
    'OTEL_EXPORTER_OTLP_PROTOCOL=http/protobuf',
    `OTEL_EXPORTER_OTLP_HEADERS=X-Cartogra-Api-Key=${key}`,
    'OTEL_TRACES_SAMPLER=parentbased_traceidratio',
    'OTEL_TRACES_SAMPLER_ARG=0.01',
  ].join('\n')
}

/** Environment variables for an OpenTelemetry SDK. The key shows one time, so the parent clears it on close. */
export function OtelIntakeSnippet({ apiKey }: { apiKey: string }) {
  const [copied, setCopied] = useState(false)
  const snippet = otelSnippet(window.location.origin, apiKey)

  async function copy() {
    try {
      await navigator.clipboard.writeText(snippet)
      setCopied(true)
    } catch {
      setCopied(false)
    }
  }

  return (
    <div className="flex min-w-0 flex-col gap-2">
      <div className="flex items-center justify-between gap-2">
        <p className="text-sm font-medium">Environment variables</p>
        <Button type="button" variant="outline" size="sm" onClick={copy} className="gap-1.5">
          {copied ? <Check className="size-3.5" aria-hidden="true" /> : <Copy className="size-3.5" aria-hidden="true" />}
          {copied ? 'Copied' : 'Copy variables'}
        </Button>
      </div>
      <pre
        data-testid="otel-snippet"
        className="max-h-64 overflow-auto rounded-md bg-muted px-3 py-2 font-mono text-xs break-all whitespace-pre-wrap"
      >
        <code>{snippet}</code>
      </pre>
    </div>
  )
}
