import { createFileRoute } from '@tanstack/react-router'

// Probe target for Kubernetes. It does not render a page and does not call the gateway.
export function healthz(): Response {
  return new Response('ok', {
    status: 200,
    headers: { 'content-type': 'text/plain', 'cache-control': 'no-store' },
  })
}

export const Route = createFileRoute('/healthz')({
  server: {
    handlers: {
      GET: healthz,
    },
  },
})
