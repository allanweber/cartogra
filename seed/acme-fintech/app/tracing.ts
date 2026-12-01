import { context, propagation, SpanKind, SpanStatusCode, trace, type Span } from '@opentelemetry/api'
import { OTLPTraceExporter } from '@opentelemetry/exporter-trace-otlp-http'
import { resourceFromAttributes } from '@opentelemetry/resources'
import { BatchSpanProcessor } from '@opentelemetry/sdk-trace-base'
import { NodeTracerProvider } from '@opentelemetry/sdk-trace-node'

export interface TracingConfig {
  serviceName: string
  namespace: string
  otlpEndpoint: string
  /** A spans:write key of the tenant. The gateway sets the tenant from the key (ADR-0035). */
  apiKey: string
}

export interface ExporterOptions {
  url: string
  headers: Record<string, string>
}

/** Returns null when there is no API key: the gateway refuses spans without a key. */
export function exporterOptions(config: Pick<TracingConfig, 'otlpEndpoint' | 'apiKey'>): ExporterOptions | null {
  if (!config.apiKey) return null
  return {
    url: `${config.otlpEndpoint.replace(/\/$/, '')}/v1/traces`,
    headers: { 'X-Cartogra-Api-Key': config.apiKey },
  }
}

export interface Tracing {
  clientCall: (target: string, serverAddress: string, run: (headers: Record<string, string>) => Promise<void>) => Promise<void>
  serverSpan: (headers: Record<string, string | string[] | undefined>, run: () => void) => void
  /** Spans only: no broker or database exists, Cartogra joins the halves on the destination name. */
  producerSpan: (destination: string) => void
  consumerSpan: (destination: string) => void
  dbSpan: (database: string) => void
  shutdown: () => Promise<void>
}

export function startTracing(config: TracingConfig, warn: (message: string) => void = console.warn): Tracing {
  const options = exporterOptions(config)
  if (!options) warn('ACME_OTLP_API_KEY is not set: no spans are sent. Create a spans:write key in Cartogra.')
  const provider = new NodeTracerProvider({
    resource: resourceFromAttributes({
      'service.name': config.serviceName,
      'service.namespace': config.namespace,
    }),
    spanProcessors: options ? [new BatchSpanProcessor(new OTLPTraceExporter(options), { scheduledDelayMillis: 1000 })] : [],
  })
  provider.register()
  const tracer = trace.getTracer('acme-fintech-service')

  return {
    async clientCall(target, serverAddress, run) {
      await tracer.startActiveSpan(
        `GET ${target}`,
        {
          kind: SpanKind.CLIENT,
          attributes: { 'http.request.method': 'GET', 'peer.service': target, 'server.address': serverAddress },
        },
        async (span: Span) => {
          try {
            const headers: Record<string, string> = {}
            propagation.inject(context.active(), headers)
            await run(headers)
          } catch (error) {
            span.setStatus({ code: SpanStatusCode.ERROR, message: String(error) })
            throw error
          } finally {
            span.end()
          }
        },
      )
    },
    serverSpan(headers, run) {
      const parent = propagation.extract(context.active(), headers)
      const span = tracer.startSpan('GET /work', { kind: SpanKind.SERVER, attributes: { 'http.request.method': 'GET' } }, parent)
      try {
        run()
      } finally {
        span.end()
      }
    },
    producerSpan(destination) {
      tracer.startSpan(`send ${destination}`, {
        kind: SpanKind.PRODUCER,
        attributes: { 'messaging.system': 'kafka', 'messaging.destination.name': destination, 'messaging.operation.type': 'send' },
      }).end()
    },
    consumerSpan(destination) {
      tracer.startSpan(`process ${destination}`, {
        kind: SpanKind.CONSUMER,
        attributes: { 'messaging.system': 'kafka', 'messaging.destination.name': destination, 'messaging.operation.type': 'process' },
        root: true,
      }).end()
    },
    dbSpan(database) {
      tracer.startSpan('SELECT entries', {
        kind: SpanKind.CLIENT,
        attributes: { 'db.system': 'postgresql', 'db.namespace': database, 'db.operation.name': 'SELECT' },
      }).end()
    },
    shutdown: () => provider.shutdown(),
  }
}
