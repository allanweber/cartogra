import { expect, test } from '@playwright/test'
import type { Page, Response } from '@playwright/test'

function isGet(path: string) {
  return (r: Response) =>
    r.ok() && r.request().method() === 'GET' && new URL(r.url()).pathname === `/api${path}`
}

async function itemCount(response: Response): Promise<number> {
  const body = (await response.json()) as { data: { items: unknown[] } }
  return body.data.items.length
}

/** Same wait as settings-spec-paths.spec.ts: close the onboarding wizard only when it will open. */
async function openScmConfiguration(page: Page) {
  const connections = page.waitForResponse(isGet('/v1/ingestion/scm-connections'))
  const clusters = page.waitForResponse(isGet('/v1/ingestion/k8s/clusters'))
  await page.goto('/settings/scm')
  const [connectionsRes, clustersRes] = await Promise.all([connections, clusters])
  if ((await itemCount(connectionsRes)) === 0 && (await itemCount(clustersRes)) === 0) {
    await page.getByRole('button', { name: 'Skip setup' }).click()
  }
  await expect(page.getByRole('dialog')).toHaveCount(0)
  await expect(page.getByText('Monorepo services', { exact: true }).first()).toBeVisible()
}

test('an admin saves a monorepo service, sees it after a reload, and gets the duplicate error', async ({ page }) => {
  await openScmConfiguration(page)

  await page.getByRole('button', { name: 'Add row' }).click()
  await page.getByLabel('Repository of row 1').fill('halcyon/platform')
  await page.getByLabel('Folder of row 1').fill('services/registry')
  await page.getByLabel('Service of row 1').fill('registry')
  await page.getByLabel('Spec file of row 1').fill('docs/api/registry.openapi.yaml')
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByText('Monorepo services saved')).toBeVisible()

  await openScmConfiguration(page)
  await expect(page.getByLabel('Service of row 1')).toHaveValue('registry')
  await expect(page.getByLabel('Spec file of row 1')).toHaveValue('docs/api/registry.openapi.yaml')

  await page.getByRole('button', { name: 'Add row' }).click()
  await page.getByLabel('Repository of row 2').fill('halcyon/platform')
  await page.getByLabel('Folder of row 2').fill('services/other')
  await page.getByLabel('Service of row 2').fill('Registry')
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByRole('alert').filter({ hasText: 'duplicate' })).toBeVisible()

  // Clean up: remove all rows and save, so the tenant has no monorepo services.
  await page.getByRole('button', { name: 'Remove row 2' }).click()
  await page.getByRole('button', { name: 'Remove row 1' }).click()
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByText('No monorepo services.')).toBeVisible()
})
