import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render as rtlRender, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { LandingPage } from './LandingPage'

const features = vi.fn()
const apiMutate = vi.fn()

vi.mock('#/lib/api', async () => {
  const actual = await vi.importActual('#/lib/api')
  return { ...actual, apiMutate: (...args: unknown[]) => apiMutate(...args) }
})

function render(ui: React.ReactElement) {
  return rtlRender(<QueryClientProvider client={new QueryClient()}>{ui}</QueryClientProvider>)
}

vi.mock('#/hooks/useAuthFeatures', () => ({ useAuthFeatures: () => features() }))

vi.mock('@tanstack/react-router', async () => {
  const actual = await vi.importActual('@tanstack/react-router')
  return {
    ...actual,
    Link: ({ children, to, className }: { children: React.ReactNode; to: string; className?: string }) => (
      <a className={className} href={to}>
        {children}
      </a>
    ),
  }
})

describe('LandingPage', () => {
  beforeEach(() => {
    features.mockReset()
    apiMutate.mockReset()
  })

  it('links the main action to the demo when the guest demo is on', () => {
    features.mockReturnValue({ data: { guestEnabled: true, signupEnabled: false } })
    render(<LandingPage />)

    const demoLinks = screen.getAllByRole('link', { name: 'Open the live demo' })
    expect(demoLinks.length).toBeGreaterThan(0)
    demoLinks.forEach((link) => expect(link).toHaveAttribute('href', '/demo'))
    expect(screen.queryByRole('link', { name: 'Create an account' })).not.toBeInTheDocument()
  })

  it('shows sign in instead of the demo when the guest demo is off', () => {
    features.mockReturnValue({ data: { guestEnabled: false, signupEnabled: true } })
    render(<LandingPage />)

    expect(screen.queryByRole('link', { name: 'Open the live demo' })).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Create an account' })).toHaveAttribute('href', '/register')
  })

  it('has one h1', () => {
    features.mockReturnValue({ data: undefined })
    render(<LandingPage />)

    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1)
  })

  it('shows the waitlist when sign-up is off and the waitlist is on', async () => {
    features.mockReturnValue({ data: { guestEnabled: true, signupEnabled: false, waitlistEnabled: true } })
    apiMutate.mockResolvedValue(null)
    render(<LandingPage />)

    fireEvent.click(screen.getByRole('button', { name: 'Join the waitlist' }))
    expect(await screen.findByText('Enter your email address.')).toBeInTheDocument()
    expect(apiMutate).not.toHaveBeenCalled()

    fireEvent.change(screen.getByLabelText('Work email'), { target: { value: ' ana@example.com ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Join the waitlist' }))

    await waitFor(() => expect(apiMutate).toHaveBeenCalledWith('/auth/waitlist', { email: 'ana@example.com' }))
    expect(await screen.findByRole('status')).toHaveTextContent('You are on the waitlist.')
  })

  it('shows the rate limit message on a 429', async () => {
    const { ApiError } = await import('#/lib/api')
    features.mockReturnValue({ data: { guestEnabled: false, signupEnabled: false, waitlistEnabled: true } })
    apiMutate.mockRejectedValue(new ApiError('RATE_LIMITED', 'Too many requests', 'abc123'))
    render(<LandingPage />)

    fireEvent.change(screen.getByLabelText('Work email'), { target: { value: 'ana@example.com' } })
    fireEvent.click(screen.getByRole('button', { name: 'Join the waitlist' }))

    expect(await screen.findByText(/Too many requests from your network/)).toBeInTheDocument()
    expect(screen.getByText('(trace: abc123)')).toBeInTheDocument()
  })

  it('hides the waitlist when sign-up is on', () => {
    features.mockReturnValue({ data: { guestEnabled: true, signupEnabled: true, waitlistEnabled: true } })
    render(<LandingPage />)

    expect(screen.queryByRole('button', { name: 'Join the waitlist' })).not.toBeInTheDocument()
  })
})
