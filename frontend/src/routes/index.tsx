import { createFileRoute, redirect } from '@tanstack/react-router'
import type { QueryClient } from '@tanstack/react-query'

import { LandingPage } from '#/components/landing/LandingPage'
import { fetchSession } from '#/lib/session'
import { useAuthStore } from '#/stores/useAuthStore'

const TITLE = 'Cartogra: service catalog with owners, dependencies, and risks'
const DESCRIPTION =
  'Cartogra makes the map of your services from repositories, Kubernetes, and traces. See who owns each service and what breaks when it fails.'

async function hasSession(queryClient: QueryClient): Promise<boolean> {
  if (typeof window === 'undefined') return (await fetchSession()) !== null
  const { isHydrated, isAuthenticated } = useAuthStore.getState()
  if (isHydrated) return isAuthenticated
  const session = await queryClient.ensureQueryData({
    queryKey: ['session'],
    queryFn: fetchSession,
    staleTime: 5 * 60 * 1000,
  })
  return session !== null
}

export const Route = createFileRoute('/')({
  // A signed-in user goes to the dashboard. Other visitors see the landing page.
  beforeLoad: async ({ context }) => {
    if (await hasSession(context.queryClient)) throw redirect({ to: '/dashboard' })
  },
  head: () => ({
    meta: [
      { title: TITLE },
      { name: 'description', content: DESCRIPTION },
      { property: 'og:type', content: 'website' },
      { property: 'og:title', content: TITLE },
      { property: 'og:description', content: DESCRIPTION },
      { property: 'og:image', content: 'https://cartogra.dev/landing/og.png' },
      { name: 'twitter:card', content: 'summary_large_image' },
    ],
    links: [{ rel: 'preload', as: 'image', href: '/landing/dashboard.webp', fetchPriority: 'high' }],
  }),
  component: LandingPage,
})
