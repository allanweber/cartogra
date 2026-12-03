import { Link } from '@tanstack/react-router'
import { Compass, Moon, Sun } from 'lucide-react'

import { Button } from '#/components/ui/button'
import { useThemeStore } from '#/stores/useThemeStore'

interface LandingHeaderProps {
  guestEnabled: boolean
}

const SECTIONS = [
  { href: '#features', label: 'What it finds' },
  { href: '#sources', label: 'Data sources' },
  { href: '#status', label: 'Roadmap' },
  { href: '#faq', label: 'FAQ' },
]

export function LandingHeader({ guestEnabled }: LandingHeaderProps) {
  const { theme, toggleTheme } = useThemeStore()

  return (
    <header className="sticky top-0 z-40 border-b border-border bg-background/90 backdrop-blur supports-[backdrop-filter]:bg-background/75">
      <div className="mx-auto flex h-16 max-w-6xl items-center gap-6 px-4 sm:px-6">
        <Link to="/" className="flex items-center gap-2 rounded-lg font-semibold outline-none focus-visible:ring-3 focus-visible:ring-ring/50">
          <Compass className="size-5 text-primary" aria-hidden="true" />
          Cartogra
        </Link>

        <nav aria-label="Page sections" className="hidden md:block">
          <ul className="flex items-center gap-1">
            {SECTIONS.map((s) => (
              <li key={s.href}>
                <a
                  href={s.href}
                  className="rounded-lg px-2.5 py-1.5 text-sm text-muted-foreground outline-none hover:text-foreground focus-visible:ring-3 focus-visible:ring-ring/50"
                >
                  {s.label}
                </a>
              </li>
            ))}
          </ul>
        </nav>

        <div className="ml-auto flex items-center gap-2">
          <Button
            variant="ghost"
            size="icon"
            onClick={toggleTheme}
            aria-label={theme === 'dark' ? 'Use light mode' : 'Use dark mode'}
          >
            {theme === 'dark' ? <Sun aria-hidden="true" /> : <Moon aria-hidden="true" />}
          </Button>
          <Button variant="ghost" asChild>
            <Link to="/login">Sign in</Link>
          </Button>
          {guestEnabled && (
            <Button asChild className="hidden sm:inline-flex">
              <Link to="/demo">Open the live demo</Link>
            </Button>
          )}
        </div>
      </div>
    </header>
  )
}
