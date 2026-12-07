import { describe, expect, it } from 'vitest'

import { safeRedirectPath } from '#/lib/redirect'

describe('safeRedirectPath', () => {
  it('keeps an app path with its search', () => {
    expect(safeRedirectPath('/catalog?team=platform')).toBe('/catalog?team=platform')
  })

  it('gives /dashboard when there is no redirect', () => {
    expect(safeRedirectPath(undefined)).toBe('/dashboard')
    expect(safeRedirectPath('')).toBe('/dashboard')
  })

  it('gives /dashboard for /login, so that sign-in does not stay on the login page', () => {
    expect(safeRedirectPath('/login')).toBe('/dashboard')
    expect(safeRedirectPath('/login?redirect=%2Flogin')).toBe('/dashboard')
  })

  it('gives /dashboard for a path that is not in the app', () => {
    expect(safeRedirectPath('https://evil.example')).toBe('/dashboard')
    expect(safeRedirectPath('//evil.example')).toBe('/dashboard')
    expect(safeRedirectPath('catalog')).toBe('/dashboard')
  })

  it('keeps a path that only starts with the letters of login', () => {
    expect(safeRedirectPath('/loginhistory')).toBe('/loginhistory')
  })
})
