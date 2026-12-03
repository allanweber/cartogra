import { ChevronDown } from 'lucide-react'

const FAQ = [
  {
    q: 'Must I update the catalog by hand?',
    a: 'No. Cartogra reads services from your repositories and your Kubernetes clusters, and dependencies from your traces. You can also register a service by hand.',
  },
  {
    q: 'What is drift?',
    a: 'Drift is a difference between the dependencies that a team declares and the calls that Cartogra observes in traces. An example is a declared dependency with no calls, or a call to a service that nobody declared.',
  },
  {
    q: 'Is Cartogra open source?',
    a: 'Yes. The source code is on GitHub under the Apache 2.0 license.',
  },
  {
    q: 'Can I run Cartogra on my own infrastructure?',
    a: 'Yes. The repository has Docker Compose files for local use and Helm charts for a deploy to Kubernetes.',
  },
  {
    q: 'Is Cartogra ready for production use?',
    a: 'Not yet. Cartogra is at an early stage. Expect breaking changes before version 1.0.',
  },
  {
    q: 'What data does the demo show?',
    a: 'The demo shows sample services, teams, and dependencies. You do not need an account.',
  },
]

export function LandingFaq() {
  return (
    <div className="divide-y divide-border border-y border-border">
      {FAQ.map((item) => (
        <details key={item.q} className="group">
          <summary className="flex min-h-11 cursor-pointer list-none items-center justify-between gap-4 rounded-lg py-4 text-base font-medium outline-none focus-visible:ring-3 focus-visible:ring-ring/50 [&::-webkit-details-marker]:hidden">
            {item.q}
            <ChevronDown
              className="size-4 shrink-0 text-muted-foreground transition-transform group-open:rotate-180 motion-reduce:transition-none"
              aria-hidden="true"
            />
          </summary>
          <p className="max-w-prose pb-5 text-base leading-relaxed text-muted-foreground">{item.a}</p>
        </details>
      ))}
    </div>
  )
}
