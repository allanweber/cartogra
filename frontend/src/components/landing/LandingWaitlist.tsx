import { useForm } from '@tanstack/react-form'
import { useMutation } from '@tanstack/react-query'
import { CircleCheck, Loader2 } from 'lucide-react'

import { Alert, AlertDescription } from '#/components/ui/alert'
import { Button } from '#/components/ui/button'
import { Input } from '#/components/ui/input'
import { Label } from '#/components/ui/label'
import { ApiError, apiMutate } from '#/lib/api'

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/

function waitlistErrorMessage(err: unknown): string {
  if (err instanceof ApiError && err.code === 'RATE_LIMITED') {
    return 'Too many requests from your network. Try again in a minute.'
  }
  if (err instanceof ApiError && err.code === 'NOT_FOUND') {
    return 'The waitlist is not available on this instance.'
  }
  return 'Could not add your email. Try again later.'
}

export function LandingWaitlist() {
  const join = useMutation({
    mutationFn: (email: string) => apiMutate<null>('/auth/waitlist', { email }),
  })

  const form = useForm({
    defaultValues: { email: '' },
    onSubmit: ({ value }) => join.mutate(value.email.trim()),
  })

  if (join.isSuccess) {
    return (
      <p role="status" className="flex items-center gap-2 text-base font-medium">
        <CircleCheck className="size-5 text-success" aria-hidden="true" />
        You are on the waitlist. We will send you an email when sign-up opens.
      </p>
    )
  }

  return (
    <form
      noValidate
      onSubmit={(e) => {
        e.preventDefault()
        form.handleSubmit()
      }}
      className="w-full max-w-md"
    >
      <form.Field
        name="email"
        validators={{
          onSubmit: ({ value }) =>
            !value.trim() ? 'Enter your email address.' : !EMAIL_PATTERN.test(value.trim()) ? 'Enter a valid email address.' : undefined,
        }}
      >
        {(field) => {
          const fieldError = field.state.meta.errors[0]
          return (
            <div>
              <Label htmlFor="waitlist-email">Work email</Label>
              <div className="mt-2 flex flex-col gap-3 sm:flex-row">
                <Input
                  id="waitlist-email"
                  type="email"
                  autoComplete="email"
                  inputMode="email"
                  placeholder="you@company.com"
                  value={field.state.value}
                  onChange={(e) => field.handleChange(e.target.value)}
                  onBlur={field.handleBlur}
                  aria-invalid={fieldError ? true : undefined}
                  aria-describedby={fieldError ? 'waitlist-email-error' : 'waitlist-email-hint'}
                  className="h-11 text-base sm:flex-1"
                />
                <Button type="submit" size="lg" className="h-11 px-5 text-base" disabled={join.isPending}>
                  {join.isPending && <Loader2 className="animate-spin" aria-hidden="true" />}
                  Join the waitlist
                </Button>
              </div>
              {fieldError ? (
                <p id="waitlist-email-error" className="mt-2 text-sm text-destructive">
                  {String(fieldError)}
                </p>
              ) : (
                <p id="waitlist-email-hint" className="mt-2 text-sm text-muted-foreground">
                  We use your email only to tell you when sign-up opens.
                </p>
              )}
            </div>
          )
        }}
      </form.Field>

      {join.isError && (
        <Alert variant="destructive" className="mt-4">
          <AlertDescription>
            {waitlistErrorMessage(join.error)}
            {join.error instanceof ApiError && join.error.traceId && (
              <span className="mt-1 block font-mono text-xs">(trace: {join.error.traceId})</span>
            )}
          </AlertDescription>
        </Alert>
      )}
    </form>
  )
}
