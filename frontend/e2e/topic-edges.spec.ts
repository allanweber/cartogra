import { expect, test } from '@playwright/test'

import { waitForGraphSettled } from './graph'

import type { Page } from '@playwright/test'

function uniqueName(prefix: string) {
  return `${prefix}-${Date.now()}-${Math.floor(Math.random() * 1000)}`
}

async function registerService(page: Page, name: string) {
  await page.getByRole('button', { name: 'Register service' }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('Service name').fill(name)
  await dialog.getByRole('button', { name: 'Register service' }).click()
  await expect(dialog).not.toBeVisible()
  await expect(page.getByRole('link', { name })).toBeVisible()
}

async function declareDependency(page: Page, source: string, target: string, protocolLabel?: string) {
  await page.getByRole('link', { name: source }).click()
  await expect(page.locator('#main-content').getByRole('heading', { name: source })).toBeVisible()
  await page.getByRole('tab', { name: 'Dependencies' }).click()
  await page.getByRole('button', { name: 'Add dependency' }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByPlaceholder('Search services…').fill(target)
  await dialog.getByRole('option', { name: target }).click()
  if (protocolLabel) {
    await dialog.getByLabel('Protocol').click()
    await page.getByRole('option', { name: protocolLabel }).click()
  }
  await dialog.getByRole('button', { name: 'Add dependency' }).click()
  await expect(dialog).not.toBeVisible()
  await expect(page.getByRole('link', { name: target })).toBeVisible()
  await page.getByRole('link', { name: 'Catalog', exact: true }).click()
}

// BR-3 and BR-5: a declared TOPIC edge shows in the legend, but the blast radius of the target skips it.
test('a topic edge shows in the legend and is not in the blast radius', async ({ page }) => {
  const producer = uniqueName('audit-writer')
  const caller = uniqueName('http-caller')
  const target = uniqueName('registry')

  await page.goto('/catalog')
  await page.getByRole('button', { name: 'Skip setup' }).click()
  for (const name of [producer, caller, target]) await registerService(page, name)

  await declareDependency(page, producer, target, 'Topic (async)')
  await declareDependency(page, caller, target)

  // The graph reads a materialized view that a scheduler refreshes after a write (5 s tick, later under
  // load). The page has no refetch interval, so leave the graph and come back until the view has the edge.
  const legend = page.getByRole('list', { name: 'Graph legend' })
  await expect(async () => {
    await page.getByRole('link', { name: 'Catalog', exact: true }).click()
    await page.getByRole('link', { name: 'Graph', exact: true }).click()
    await expect(page.getByRole('group', { name: 'Service dependency graph' })).toBeVisible()
    await expect(legend.getByText('Direct call')).toBeVisible({ timeout: 2_000 })
    await expect(legend.getByText('Topic (async)')).toBeVisible({ timeout: 2_000 })
  }).toPass({ timeout: 40_000, intervals: [2_000] })

  await waitForGraphSettled(page)
  await page.getByRole('button', { name: new RegExp(`^${target},`) }).locator('circle.graph-node-hit').click()
  const panel = page.getByRole('tabpanel')
  // The HTTP caller is the control: it proves the panel loaded before the producer check.
  await expect(panel.getByText(caller).first()).toBeVisible()
  await expect(panel.getByText(producer)).toHaveCount(0)
})
