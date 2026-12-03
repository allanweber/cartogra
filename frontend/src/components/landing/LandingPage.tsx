import { Link } from '@tanstack/react-router'
import { CircleCheck, CircleDashed, Compass, GitBranch, Network, Radio } from 'lucide-react'

import { Button } from '#/components/ui/button'
import { useAuthFeatures } from '#/hooks/useAuthFeatures'

import { LandingFaq } from './LandingFaq'
import { LandingFeature } from './LandingFeature'
import { LandingHeader } from './LandingHeader'
import { LandingScreenshot } from './LandingScreenshot'
import { LandingWaitlist } from './LandingWaitlist'

const GITHUB_URL = 'https://github.com/allanweber/cartogra'

const SOURCES = [
  {
    icon: GitBranch,
    title: 'Repositories',
    body: 'Connect GitHub or Azure DevOps. Cartogra reads the services and the dependencies that your teams declare.',
  },
  {
    icon: Network,
    title: 'Kubernetes clusters',
    body: 'Connect a cluster. Cartogra finds the workloads that run on it and adds them to the catalog.',
  },
  {
    icon: Radio,
    title: 'OpenTelemetry traces',
    body: 'Send spans to Cartogra. It records the calls between services and compares them with the declared dependencies.',
  },
]

const AVAILABLE = [
  'Service catalog and team ownership',
  'Discovery from GitHub, Azure DevOps, and Kubernetes',
  'Dependency graph, blast radius, and drift',
  'Risks: single points of failure, cycles, and services without an owner',
  'API contracts with breaking-change checks in CI',
  'Alerts for breaking changes in Slack, Teams, or email',
]

// Source: docs/roadmap.md, Phase 6 and Phase 7. Update this list when the roadmap changes.
const COMING_SOON = [
  {
    phase: 'Live SCM',
    items: [
      'Catalog updates in seconds from SCM webhooks',
      'A GitHub App, so you do not need a token',
      'Automatic service hooks for Azure DevOps',
      'The same service after a repository rename',
    ],
  },
  {
    phase: 'Intelligence',
    items: [
      'Anti-pattern findings with their evidence, for example a god service',
      'Questions about your system in natural language',
      'A health score and a weekly digest',
      'Breaking-change alerts only for the consumers that call the changed operation',
      'The contract version that runs in each cluster',
    ],
  },
]

export function LandingPage() {
  const { data: features } = useAuthFeatures()
  // Show the demo button until the API says no: the demo is the main action of the page.
  const guestEnabled = features?.guestEnabled ?? true
  const signupEnabled = features?.signupEnabled ?? false
  const showWaitlist = !signupEnabled && (features?.waitlistEnabled ?? false)

  return (
    <div className="min-h-screen bg-background text-foreground">
      <LandingHeader guestEnabled={guestEnabled} />

      <main id="main-content">
        {/* Hero */}
        <section className="mx-auto max-w-6xl px-4 pt-16 pb-12 sm:px-6 sm:pt-24">
          <div className="max-w-3xl">
            <p className="text-sm font-medium text-muted-foreground">
              Service catalog for platform and engineering teams
            </p>
            <h1 className="mt-4 text-4xl font-semibold tracking-tight text-balance sm:text-5xl">
              See who owns each service, and what breaks when it fails.
            </h1>
            <p className="mt-6 max-w-2xl text-lg leading-relaxed text-muted-foreground">
              Cartogra makes the map of your services from your repositories, your Kubernetes clusters, and your
              traces. Owners, dependencies, and risks stay current without a wiki page.
            </p>
            <div className="mt-8 flex flex-wrap items-center gap-3">
              {guestEnabled ? (
                <Button asChild size="lg" className="h-11 px-5 text-base">
                  <Link to="/demo">Open the live demo</Link>
                </Button>
              ) : (
                <Button asChild size="lg" className="h-11 px-5 text-base">
                  <Link to="/login">Sign in</Link>
                </Button>
              )}
              <Button asChild variant="outline" size="lg" className="h-11 px-5 text-base">
                <a href={GITHUB_URL}>View the source on GitHub</a>
              </Button>
            </div>
            {guestEnabled && (
              <p className="mt-3 text-sm text-muted-foreground">The demo uses sample data. You do not need an account.</p>
            )}
          </div>

          <LandingScreenshot
            src="/landing/dashboard.webp"
            alt="The Cartogra dashboard: a health score of 100% for 21 services, 6 active risks, and the recent activity of the SCM sync."
            priority
            className="mt-14"
          />
        </section>

        {/* What it finds */}
        <section id="features" aria-labelledby="features-title" className="scroll-mt-20 border-t border-border py-20">
          <div className="mx-auto max-w-6xl space-y-20 px-4 sm:px-6">
            <h2 id="features-title" className="max-w-2xl text-3xl font-semibold tracking-tight text-balance">
              The answers you need before a change, and during an incident.
            </h2>

            <LandingFeature
              eyebrow="Blast radius"
              title="Select a service. See what fails with it."
              image={{
                src: '/landing/graph-blast-radius.webp',
                alt: 'The dependency graph. The ledger-service node is selected, and a panel lists the 14 services in 6 teams that fail if it goes down.',
              }}
            >
              <p>
                The graph shows each service that depends on the selected service, the type of each call, and the
                team that owns it.
              </p>
              <p>Filter by team, or show only the declared or the observed dependencies.</p>
            </LandingFeature>

            <LandingFeature
              eyebrow="Risks"
              title="Fix the most dangerous problems first."
              reverse
              image={{
                src: '/landing/risks.webp',
                alt: 'The Risks page with 3 critical, 3 warning, and 2 info risks, for example a single point of failure in ledger-service.',
              }}
            >
              <p>
                Cartogra finds single points of failure, circular dependencies, services without an owner, and drift.
              </p>
              <p>Each risk has a severity, the services that it affects, and a fix.</p>
            </LandingFeature>

            <LandingFeature
              eyebrow="Catalog"
              title="One catalog that stays current."
              image={{
                src: '/landing/catalog.webp',
                alt: 'The Service Catalog with 21 services. Each card shows the tier, the team, the stack, and the health.',
              }}
            >
              <p>Each service shows its team, its tier, its stack, and its health.</p>
              <p>A service without an owner gets a clear mark, so nobody must guess who to call.</p>
            </LandingFeature>
          </div>
        </section>

        {/* Data sources */}
        <section id="sources" aria-labelledby="sources-title" className="scroll-mt-20 border-t border-border bg-muted/50 py-20">
          <div className="mx-auto grid max-w-6xl gap-12 px-4 sm:px-6 lg:grid-cols-12">
            <div className="lg:col-span-4">
              <h2 id="sources-title" className="text-3xl font-semibold tracking-tight text-balance">
                Data from the systems you already use.
              </h2>
              <p className="mt-4 text-base leading-relaxed text-muted-foreground">
                Cartogra compares what teams declare with what it observes. A difference shows as drift.
              </p>
            </div>
            <ol className="space-y-8 lg:col-span-7 lg:col-start-6">
              {SOURCES.map((s, i) => (
                <li key={s.title} className="flex gap-4">
                  <span className="flex size-10 shrink-0 items-center justify-center rounded-lg bg-card ring-1 ring-foreground/10">
                    <s.icon className="size-5 text-foreground" aria-hidden="true" />
                  </span>
                  <div>
                    <h3 className="text-lg font-semibold">
                      <span className="mr-2 font-mono text-sm text-muted-foreground">{String(i + 1).padStart(2, '0')}</span>
                      {s.title}
                    </h3>
                    <p className="mt-1 text-base leading-relaxed text-muted-foreground">{s.body}</p>
                  </div>
                </li>
              ))}
            </ol>
          </div>
        </section>

        {/* Status and roadmap */}
        <section id="status" aria-labelledby="status-title" className="scroll-mt-20 border-t border-border py-20">
          <div className="mx-auto grid max-w-6xl gap-12 px-4 sm:px-6 lg:grid-cols-12">
            <div className="lg:col-span-5">
              <h2 id="status-title" className="text-3xl font-semibold tracking-tight">
                What works today
              </h2>
              <p className="mt-4 text-base leading-relaxed text-muted-foreground">
                Cartogra is at an early stage. This list shows the real state of each part.
              </p>
              <ul className="mt-8 space-y-3">
                {AVAILABLE.map((item) => (
                  <li key={item} className="flex gap-3 text-base">
                    <CircleCheck className="mt-1 size-4 shrink-0 text-success" aria-hidden="true" />
                    <span>
                      <span className="sr-only">Available: </span>
                      {item}
                    </span>
                  </li>
                ))}
              </ul>
            </div>

            <div className="lg:col-span-6 lg:col-start-7">
              <h2 id="roadmap-title" className="text-3xl font-semibold tracking-tight">
                Coming soon
              </h2>
              <p className="mt-4 text-base leading-relaxed text-muted-foreground">
                The next items on the{' '}
                <a
                  href={`${GITHUB_URL}/blob/main/docs/roadmap.md`}
                  className="rounded font-medium text-primary underline-offset-4 hover:underline focus-visible:outline-none focus-visible:ring-3 focus-visible:ring-ring/50"
                >
                  public roadmap
                </a>
                . There are no dates.
              </p>
              <div className="mt-8 space-y-8">
                {COMING_SOON.map((group) => (
                  <div key={group.phase}>
                    <h3 className="text-sm font-medium text-muted-foreground">{group.phase}</h3>
                    <ul className="mt-3 space-y-3">
                      {group.items.map((item) => (
                        <li key={item} className="flex gap-3 text-base">
                          <CircleDashed className="mt-1 size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                          <span>
                            <span className="sr-only">Coming soon: </span>
                            {item}
                          </span>
                        </li>
                      ))}
                    </ul>
                  </div>
                ))}
              </div>
            </div>
          </div>
        </section>

        {/* FAQ */}
        <section id="faq" aria-labelledby="faq-title" className="scroll-mt-20 border-t border-border py-20">
          <div className="mx-auto grid max-w-6xl gap-10 px-4 sm:px-6 lg:grid-cols-12">
            <h2 id="faq-title" className="text-3xl font-semibold tracking-tight lg:col-span-4">
              Questions
            </h2>
            <div className="lg:col-span-8">
              <LandingFaq />
            </div>
          </div>
        </section>

        {/* Closing call to action */}
        <section id="waitlist" aria-labelledby="cta-title" className="scroll-mt-20 border-t border-border py-20">
          <div className="mx-auto grid max-w-6xl gap-10 px-4 sm:px-6 lg:grid-cols-12 lg:items-end">
            <div className="lg:col-span-6">
              <h2 id="cta-title" className="text-3xl font-semibold tracking-tight text-balance">
                {showWaitlist ? 'Sign-up is closed for now.' : 'Look at the map of a sample system.'}
              </h2>
              <p className="mt-3 text-base leading-relaxed text-muted-foreground">
                {showWaitlist
                  ? 'Join the waitlist, and we will send you one email when sign-up opens. Until then, open the demo or run Cartogra on your own infrastructure.'
                  : signupEnabled
                    ? 'Then connect your own repositories.'
                    : 'Then run Cartogra on your own infrastructure.'}
              </p>
              {showWaitlist && guestEnabled && (
                <Button asChild variant="outline" size="lg" className="mt-6 h-11 px-5 text-base">
                  <Link to="/demo">Open the live demo</Link>
                </Button>
              )}
            </div>
            <div className="lg:col-span-6">
              {showWaitlist ? (
                <LandingWaitlist />
              ) : (
                <div className="flex flex-wrap gap-3 lg:justify-end">
                  {guestEnabled && (
                    <Button asChild size="lg" className="h-11 px-5 text-base">
                      <Link to="/demo">Open the live demo</Link>
                    </Button>
                  )}
                  {signupEnabled && (
                    <Button asChild variant="outline" size="lg" className="h-11 px-5 text-base">
                      <Link to="/register">Create an account</Link>
                    </Button>
                  )}
                </div>
              )}
            </div>
          </div>
        </section>
      </main>

      <footer className="border-t border-border">
        <div className="mx-auto flex max-w-6xl flex-col gap-4 px-4 py-8 text-sm text-muted-foreground sm:flex-row sm:items-center sm:justify-between sm:px-6">
          <p className="flex items-center gap-2">
            <Compass className="size-4" aria-hidden="true" />
            Cartogra · Apache 2.0 license
          </p>
          <ul className="flex flex-wrap gap-x-5 gap-y-2">
            <li>
              <a href={GITHUB_URL} className="rounded hover:text-foreground focus-visible:outline-none focus-visible:ring-3 focus-visible:ring-ring/50">
                GitHub
              </a>
            </li>
            <li>
              <a href={`${GITHUB_URL}/discussions`} className="rounded hover:text-foreground focus-visible:outline-none focus-visible:ring-3 focus-visible:ring-ring/50">
                Discussions
              </a>
            </li>
            <li>
              <Link to="/login" className="rounded hover:text-foreground focus-visible:outline-none focus-visible:ring-3 focus-visible:ring-ring/50">
                Sign in
              </Link>
            </li>
          </ul>
        </div>
      </footer>
    </div>
  )
}
