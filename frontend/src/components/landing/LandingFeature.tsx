import { cn } from '#/lib/utils'

import { LandingScreenshot } from './LandingScreenshot'

interface LandingFeatureProps {
  eyebrow: string
  title: string
  children: React.ReactNode
  image: { src: string; alt: string }
  reverse?: boolean
}

export function LandingFeature({ eyebrow, title, children, image, reverse = false }: LandingFeatureProps) {
  return (
    <article className="grid items-center gap-8 lg:grid-cols-12 lg:gap-12">
      <div className={cn('lg:col-span-4', reverse && 'lg:order-2')}>
        <p className="text-sm font-medium text-muted-foreground">{eyebrow}</p>
        <h3 className="mt-2 text-2xl font-semibold tracking-tight text-balance">{title}</h3>
        <div className="mt-4 space-y-3 text-base leading-relaxed text-muted-foreground">{children}</div>
      </div>
      <LandingScreenshot src={image.src} alt={image.alt} className={cn('lg:col-span-8', reverse && 'lg:order-1')} />
    </article>
  )
}
