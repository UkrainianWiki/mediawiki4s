import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import atFirst from '../public/assets/theme.js?raw'
import page from '../index.html?raw'
import { setTheme, theme } from './theme'

const root = document.documentElement

/** Opens the page anew: the file that `index.html` runs first, then the page's own. */
async function opened(): Promise<string> {
  delete root.dataset['theme']
  new Function(atFirst)()
  vi.resetModules()
  return (await import('./theme')).theme.value
}

function keep(value: string): void {
  document.cookie = `metrics-theme=${value}; path=/`
}

function refuseCookies(): void {
  const refuse = (): never => {
    throw new Error('no cookies')
  }
  vi.spyOn(document, 'cookie', 'get').mockImplementation(refuse)
  vi.spyOn(document, 'cookie', 'set').mockImplementation(refuse)
}

beforeEach(() => setTheme('system'))
afterEach(() => vi.restoreAllMocks())

describe('The theme', () => {
  it('is the system\'s without a choice', async () => {
    document.cookie = 'metrics-theme=; path=/; max-age=0'
    expect(await opened()).toBe('system')
    expect(root.dataset['theme']).toBeUndefined()
  })

  it.each(['light', 'dark'] as const)('is the one chosen: %s', async (chosen) => {
    setTheme(chosen)
    expect(theme.value).toBe(chosen)
    expect(root.dataset['theme']).toBe(chosen)
    expect(await opened()).toBe(chosen)
    expect(root.dataset['theme']).toBe(chosen)
  })

  it('is the system\'s again when that is chosen', async () => {
    setTheme('dark')
    setTheme('system')
    expect(theme.value).toBe('system')
    expect(root.dataset['theme']).toBeUndefined()
    expect(await opened()).toBe('system')
  })

  it('is found among other cookies', async () => {
    document.cookie = 'metrics-theme-other=light; path=/'
    setTheme('dark')
    document.cookie = 'another=light; path=/'
    expect(await opened()).toBe('dark')
  })

  it.each(['', 'constructor', 'Dark', 'dark light', 'system', '%22dark%22'])(
    'is the system\'s when what is kept is "%s"',
    async (value) => {
      keep(value)
      expect(await opened()).toBe('system')
      expect(root.dataset['theme']).toBeUndefined()
    }
  )

  it('is the system\'s, and a choice still holds, when cookies are refused', async () => {
    setTheme('dark')
    refuseCookies()
    expect(await opened()).toBe('system')
    setTheme('dark')
    expect(root.dataset['theme']).toBe('dark')
  })

  it('is kept for a year for every port of the bot, and for no other site', () => {
    const kept = vi.spyOn(document, 'cookie', 'set')
    setTheme('dark')
    expect(kept).toHaveBeenCalledExactlyOnceWith(
      'metrics-theme=dark; path=/; max-age=31536000; SameSite=Strict'
    )
  })
})

it('What applies the choice at first holds up the first paint, and is no script in the page', () => {
  const head = new DOMParser().parseFromString(page, 'text/html').head
  const scripts = [...head.querySelectorAll('script')].map((one) => one.outerHTML)
  expect(scripts).toEqual(['<script src="/assets/theme.js"></script>'])
})
