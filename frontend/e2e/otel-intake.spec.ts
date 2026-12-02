import { randomUUID } from 'node:crypto'
import { readFile } from 'node:fs/promises'
import path from 'node:path'

import { expect, request as playwrightRequest, test } from '@playwright/test'
import type { Page } from '@playwright/test'

const otlpTracesUrl = process.env.E2E_OTLP_TRACES_URL ?? 'http://localhost:8080/api/otlp/v1/traces'
const runId = Date.now()
const keyName = `e2e-otel-${runId}`

function hexId(bytes: number) {
  return Array.from({ length: bytes }, () => Math.floor(Math.random() * 256).toString(16).padStart(2, '0')).join('')
}

async function openOtelDialog(page: Page) {
  await page.getByRole('button', { name: 'Set up' }).click()
  const dialog = page.getByRole('dialog', { name: 'OpenTelemetry' })
  await expect(dialog).toBeVisible()
  return dialog
}

// S-19, S-21, BR-2, BR-5, BR-16. The span goes to the gateway with only the API key. The fixture
// carries a random tenant id: the gateway must overwrite it with the tenant of the key.
test('an admin creates an OTLP key, sends a span, sees the intake status, and revokes the key', async ({ page }) => {
  const source = `otel-src-${runId}`
  const target = `otel-dst-${runId}`
  for (const name of [source, target]) {
    const created = await page.request.post('/api/v1/registry/services', { data: { name } })
    expect(created.status()).toBe(201)
  }

  await page.goto('/settings/connections')
  // The e2e tenant has no connection and no cluster, so the onboarding wizard always opens. Close it.
  await page.getByRole('button', { name: 'Skip setup' }).click()
  await expect(page.getByRole('dialog')).toHaveCount(0)

  const baselineRes = await page.request.get('/api/v1/topology/span-intake/status')
  expect(baselineRes.ok()).toBe(true)
  const baselineEdges = ((await baselineRes.json()) as { data: { observedEdgeCount: number } }).data.observedEdgeCount

  // Create the key from the OpenTelemetry dialog.
  const otel = await openOtelDialog(page)
  await otel.getByRole('button', { name: 'Create key' }).click()
  const create = page.getByRole('dialog', { name: 'Create API key' })
  await create.getByLabel('Name').fill(keyName)
  await create.getByRole('button', { name: 'Create key' }).click()

  // The snippet shows the key one time, with the endpoint, the header, and the sampler.
  const snippet = otel.getByTestId('otel-snippet')
  await expect(snippet).toContainText(`${new URL(page.url()).origin}/api/otlp`)
  await expect(snippet).toContainText('X-Cartogra-Api-Key=cgk_')
  await expect(snippet).toContainText('OTEL_TRACES_SAMPLER=parentbased_traceidratio')
  const fullKey = /X-Cartogra-Api-Key=(\S+)/.exec((await snippet.textContent()) ?? '')?.[1] ?? ''
  expect(fullKey).toMatch(/^cgk_/)

  await otel.getByRole('button', { name: 'Done' }).click()
  await expect(otel.getByTestId('otel-snippet')).toHaveCount(0)
  await expect(otel.getByText(fullKey)).toHaveCount(0)
  await expect(otel.getByRole('row').filter({ hasText: keyName })).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(otel).toHaveCount(0)

  // Post the fixture with a random tenant. A clean context sends no session cookie, so the key is the only credential.
  const template = await readFile(path.join(import.meta.dirname, 'fixtures', 'client-peer-service.json'), 'utf8')
  const payload = template
    .replaceAll('__TENANT__', randomUUID())
    .replaceAll('__SOURCE__', source)
    .replaceAll('__TARGET__', target)
    .replaceAll('__TRACE__', hexId(16))
    .replaceAll('__CLIENT_SPAN__', hexId(8))
  const sender = await playwrightRequest.newContext()
  try {
    const sent = await sender.post(otlpTracesUrl, {
      data: payload,
      headers: { 'Content-Type': 'application/json', 'X-Cartogra-Api-Key': fullKey },
    })
    expect(sent.status(), await sent.text()).toBe(200)

    // The status loads when the dialog opens, so close and open it again until Topology has the span.
    await expect(async () => {
      // A failed try can leave the dialog open. Close it first, so that "Set up" is clickable.
      if ((await page.getByRole('dialog', { name: 'OpenTelemetry' }).count()) > 0) {
        await page.keyboard.press('Escape')
        await expect(page.getByRole('dialog', { name: 'OpenTelemetry' })).toHaveCount(0)
      }
      const dialog = await openOtelDialog(page)
      const status = dialog.getByTestId('otel-intake-status')
      await expect(status.getByText('No spans yet')).toHaveCount(0, { timeout: 2_000 })
      await expect(status.locator('div').filter({ hasText: /^Observed edges/ })).toContainText(
        String(baselineEdges + 1),
        { timeout: 2_000 },
      )
      await expect(status.locator('div').filter({ hasText: /^Last span/ })).toContainText(/just now|minute/, {
        timeout: 2_000,
      })
      await page.keyboard.press('Escape')
      await expect(dialog).toHaveCount(0)
    }).toPass({ timeout: 45_000, intervals: [3_000] })

    // Revoke the key from the dialog.
    const dialog = await openOtelDialog(page)
    const row = dialog.getByRole('row').filter({ hasText: keyName })
    await row.getByRole('button', { name: 'Revoke' }).click()
    await page.getByRole('dialog', { name: 'Revoke API key' }).getByRole('button', { name: 'Revoke' }).click()
    // The dialog keeps a revoked key in the list, without the Revoke control.
    await expect(row.getByRole('button', { name: 'Revoke' })).toHaveCount(0)
    await expect(row.getByText('Revoked')).toBeVisible()

    // A revoked key gets 401 on the next post.
    await expect(async () => {
      const denied = await sender.post(otlpTracesUrl, {
        data: payload,
        headers: { 'Content-Type': 'application/json', 'X-Cartogra-Api-Key': fullKey },
      })
      expect(denied.status()).toBe(401)
    }).toPass({ timeout: 15_000, intervals: [1_000] })
  } finally {
    await sender.dispose()
  }
})
