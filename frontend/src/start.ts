import { createCsrfMiddleware, createStart } from '@tanstack/react-start'

// A server function call from another site gets 403. The browser sends Sec-Fetch-Site, so a same-origin call passes.
const csrfMiddleware = createCsrfMiddleware({
  filter: (ctx) => ctx.handlerType === 'serverFn',
})

export const startInstance = createStart(() => ({
  requestMiddleware: [csrfMiddleware],
}))
