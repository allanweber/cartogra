import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, fireEvent, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { AppLayout } from '#/components/AppLayout'
import { TooltipProvider } from '#/components/ui/tooltip'
import { useAuthStore } from '#/stores/useAuthStore'

const navigateMock = vi.fn()

const apiFetchMock = vi.fn()

vi.mock('#/lib/api', async () => {
  const actual = await vi.importActual('#/lib/api')
  return { ...actual, apiFetch: (path: string) => apiFetchMock(path) }
})

const TENANT = {
  id: 'a1b2',
  name: 'Cartogra',
  slug: 'cartogra',
  plan: { name: 'Business', slug: 'business' },
  usersUsed: 1,
  createdAt: '2026-11-01T00:00:00Z',
}

vi.mock('@tanstack/react-router', async () => {
  const actual = await vi.importActual('@tanstack/react-router')

  return {
    ...actual,
    Link: ({ children, to, className }: { children: React.ReactNode; to: string; className?: string }) => (
      <a className={className} href={to}>
        {children}
      </a>
    ),
    useRouterState: ({ select }: { select: (state: { location: { pathname: string } }) => unknown }) =>
      select({ location: { pathname: '/catalog' } }),
    useNavigate: () => navigateMock,
  }
})

vi.mock('#/components/ui/dropdown-menu', async () => {
  const { createContext, useContext, useState } = await import('react')

  type Ctx = { open: boolean; toggle: () => void }
  const Ctx = createContext<Ctx>({ open: false, toggle: () => {} })

  return {
    DropdownMenu: ({ children }: { children: React.ReactNode }) => {
      const [open, setOpen] = useState(false)
      return <Ctx.Provider value={{ open, toggle: () => setOpen((o) => !o) }}><div>{children}</div></Ctx.Provider>
    },
    DropdownMenuTrigger: ({ children }: { children: React.ReactNode }) => {
      const { toggle } = useContext(Ctx)
      return <div onClick={toggle}>{children}</div>
    },
    DropdownMenuContent: ({ children }: { children: React.ReactNode }) => {
      const { open } = useContext(Ctx)
      return open ? <div>{children}</div> : null
    },
    DropdownMenuItem: ({ children, onClick, className, disabled }: { children: React.ReactNode; onClick?: () => void; className?: string; disabled?: boolean }) => (
      <button onClick={onClick} className={className} disabled={disabled}>{children}</button>
    ),
    DropdownMenuLabel: ({ children, className }: { children: React.ReactNode; className?: string }) => (
      <div className={className}>{children}</div>
    ),
    DropdownMenuSeparator: () => <hr />,
  }
})

describe('AppLayout', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    apiFetchMock.mockImplementation((path: string) =>
      path === '/auth/tenant' ? Promise.resolve(TENANT) : Promise.resolve(null),
    )
  })

  it('renders the shell header and navigation', () => {
    const queryClient = new QueryClient()
    render(
      <QueryClientProvider client={queryClient}>
        <TooltipProvider>
          <AppLayout
            title="Catalog"
            description="A fast registry for service ownership and change-risk decisions."
          >
            <div>Shell content</div>
          </AppLayout>
        </TooltipProvider>
      </QueryClientProvider>,
    )

    expect(screen.getByRole('heading', { name: 'Catalog' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Operations/i })).toBeInTheDocument()
    expect(screen.getByText('Shell content')).toBeInTheDocument()
  })

  it('shows the under-development banner, with no way to close it, only on pages that declare one', () => {
    const shell = (underDevelopment?: 'mock' | 'placeholder') => (
      <QueryClientProvider client={new QueryClient()}>
        <TooltipProvider>
          <AppLayout title="Contracts" underDevelopment={underDevelopment}>
            <div>Shell content</div>
          </AppLayout>
        </TooltipProvider>
      </QueryClientProvider>
    )
    const { rerender } = render(shell())
    expect(screen.queryByText(/under development/i)).not.toBeInTheDocument()

    rerender(shell('placeholder'))
    expect(screen.getByText(/this is a placeholder.*under development and coming live soon/i)).toBeInTheDocument()

    rerender(shell('mock'))
    const banner = screen.getByText(/this is mock data.*under development and coming live soon/i)
    expect(within(banner).queryByRole('button')).not.toBeInTheDocument()
  })

  it('shows the tenant of the session, with no demo workspaces and a disabled "Add workspace"', async () => {
    render(
      <QueryClientProvider client={new QueryClient()}>
        <TooltipProvider>
          <AppLayout title="Catalog" description="desc">
            <div>Shell content</div>
          </AppLayout>
        </TooltipProvider>
      </QueryClientProvider>,
    )

    // The plan shows under the tenant name in the trigger of the menu.
    const plan = await screen.findByText('Business')
    const trigger = plan.closest('button')!
    expect(within(trigger).getByText('Cartogra')).toBeInTheDocument()

    fireEvent.click(trigger)

    expect(screen.getByRole('button', { name: /^CA\s*Cartogra$/ })).toBeInTheDocument()
    expect(screen.queryByText('Acme Fintech')).not.toBeInTheDocument()
    expect(screen.queryByText('Beta Corp')).not.toBeInTheDocument()
    expect(screen.queryByText('Gamma Ltd')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '+ Add workspace' })).toBeDisabled()
  })

  describe('guest session', () => {
    function renderAs(roles: string[]) {
      useAuthStore.getState().hydrateWith({
        id: 'u1',
        email: '',
        name: 'Demo guest',
        authProvider: roles.includes('GUEST') ? 'guest' : 'local',
        tenantId: 'ten-1',
        roles,
      })
      render(
        <QueryClientProvider client={new QueryClient()}>
          <TooltipProvider>
            <AppLayout title="Dashboard">
              <div>Shell content</div>
            </AppLayout>
          </TooltipProvider>
        </QueryClientProvider>,
      )
    }

    afterEach(() => useAuthStore.getState().clearAuth())

    it('shows the read-only banner and hides Settings for a guest', () => {
      renderAs(['GUEST'])
      expect(screen.getByRole('status')).toHaveTextContent(/read-only demo/i)
      expect(screen.queryByRole('link', { name: /^settings$/i })).not.toBeInTheDocument()
      fireEvent.click(screen.getByText('Demo guest'))
      expect(screen.queryByRole('link', { name: /profile/i })).not.toBeInTheDocument()
      expect(screen.getByRole('button', { name: /exit demo/i })).toBeInTheDocument()
    })

    it('shows no banner and keeps Settings for a member', () => {
      renderAs(['MEMBER'])
      expect(screen.queryByText(/read-only demo/i)).not.toBeInTheDocument()
      expect(screen.getByRole('link', { name: /^settings$/i })).toBeInTheDocument()
    })
  })
})
