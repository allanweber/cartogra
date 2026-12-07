const DEFAULT_PATH = '/dashboard'

/**
 * Gives the path to open after sign-in. Only an app path is accepted: it starts with one "/".
 * A path to /login gives the default path, because a navigation from /login to /login does nothing.
 */
export function safeRedirectPath(redirect: string | undefined): string {
  if (!redirect || !redirect.startsWith('/') || redirect.startsWith('//')) return DEFAULT_PATH
  const pathname = redirect.split(/[?#]/)[0]
  if (pathname === '/login' || pathname.startsWith('/login/')) return DEFAULT_PATH
  return redirect
}
