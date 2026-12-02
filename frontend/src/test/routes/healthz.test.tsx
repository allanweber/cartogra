import { describe, expect, it } from 'vitest'
import { healthz } from '#/routes/healthz'

describe('/healthz', () => {
  it('returns 200 ok as plain text and is not cached', async () => {
    const res = healthz()

    expect(res.status).toBe(200)
    expect(await res.text()).toBe('ok')
    expect(res.headers.get('content-type')).toBe('text/plain')
    expect(res.headers.get('cache-control')).toBe('no-store')
  })
})
