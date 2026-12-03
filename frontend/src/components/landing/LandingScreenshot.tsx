import { cn } from '#/lib/utils'

interface LandingScreenshotProps {
  src: string
  alt: string
  priority?: boolean
  className?: string
}

/** Screenshot of the product. All files in public/landing are 1406 x 680. */
export function LandingScreenshot({ src, alt, priority = false, className }: LandingScreenshotProps) {
  return (
    <div className={cn('overflow-hidden rounded-xl bg-card ring-1 ring-foreground/10', className)}>
      <img
        src={src}
        alt={alt}
        width={1406}
        height={680}
        loading={priority ? 'eager' : 'lazy'}
        fetchPriority={priority ? 'high' : 'auto'}
        decoding="async"
        className="block h-auto w-full"
      />
    </div>
  )
}
