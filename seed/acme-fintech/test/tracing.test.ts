import { describe, expect, it, vi } from 'vitest'
import { exporterOptions, startTracing } from '../app/tracing.ts'

describe('tracing', () => {
  it('sends the API key header and skips the exporter without a key', async () => {
    expect(exporterOptions({ otlpEndpoint: 'http://gateway:8080/api/otlp/', apiKey: 'ck_123' })).toEqual({
      url: 'http://gateway:8080/api/otlp/v1/traces',
      headers: { 'X-Cartogra-Api-Key': 'ck_123' },
    })
    expect(exporterOptions({ otlpEndpoint: 'http://gateway:8080/api/otlp', apiKey: '' })).toBeNull()

    const warn = vi.fn()
    const tracing = startTracing({ serviceName: 'ledger', namespace: 'acme-fintech', otlpEndpoint: 'http://gateway:8080/api/otlp', apiKey: '' }, warn)
    tracing.dbSpan('ledger')
    await tracing.shutdown()
    expect(warn).toHaveBeenCalledTimes(1)
    expect(warn.mock.calls[0][0]).toContain('ACME_OTLP_API_KEY')
  })
})
