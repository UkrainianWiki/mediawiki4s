import { beforeEach, describe, expect, it } from 'vitest'

import dark from '@wikimedia/codex-design-tokens/theme-wikimedia-ui-mode-dark.css?raw'
import light from '@wikimedia/codex-design-tokens/theme-wikimedia-ui.css?raw'

import { darkMode, inDarkMode } from './darkMode'

const root = document.documentElement

/** What a browser is: whether the system is dark, and whether it shows or prints the page. */
interface Browser {
  dark: boolean
  prints: boolean
}

const screen: Browser = { dark: false, prints: false }

/** Whether a query of the sheets holds; it fails for one that is not known here. */
function holds(query: string, { dark, prints }: Browser): boolean {
  return query.split(' and ').every((part) => {
    if (part === 'screen') return !prints
    if (part === '(prefers-color-scheme: dark)') return dark
    throw new Error(`the query ${part} is not known`)
  })
}

/** The value of `property` at the root: of the last rule that is for it, each later one being the more special. */
function value(property: string, browser: Browser): string | undefined {
  const rules = [...document.styleSheets].flatMap((sheet) => [...sheet.cssRules])
  return rules
    .flatMap((rule) => {
      if (!(rule instanceof CSSMediaRule)) return [rule]
      return holds(rule.media.mediaText, browser) ? [...rule.cssRules] : []
    })
    .filter((rule) => rule instanceof CSSStyleRule)
    .filter((rule) => root.matches(rule.selectorText))
    .map((rule) => rule.style.getPropertyValue(property))
    .filter((found) => found !== '')
    .at(-1)
}

describe('Codex\'s dark mode', () => {
  beforeEach(() => {
    delete root.dataset['theme']
    document.head.replaceChildren(
      ...[light, inDarkMode(dark)].map((text) => {
        const style = document.createElement('style')
        style.textContent = text
        return style
      })
    )
  })

  const background = (browser: Browser) => value('--background-color-base', browser)
  const lightOne = '#fff'
  const darkOne = '#101418'

  it('is as the system is without a choice, also when that changes', () => {
    expect(background(screen)).toBe(lightOne)
    expect(background({ ...screen, dark: true })).toBe(darkOne)
    expect(background(screen)).toBe(lightOne)
  })

  it.each([
    ['light', lightOne],
    ['dark', darkOne]
  ])('is as chosen, whatever the system is: %s', (theme, expected) => {
    root.dataset['theme'] = theme
    expect(background(screen)).toBe(expected)
    expect(background({ ...screen, dark: true })).toBe(expected)
  })

  it.each([undefined, 'light', 'dark'])('is never printed, the choice being %s', (theme) => {
    if (theme) root.dataset['theme'] = theme
    expect(background({ dark: true, prints: true })).toBe(lightOne)
  })

  it('is that of the browser\'s own controls too', () => {
    expect(value('color-scheme', { ...screen, dark: true })).toBe('dark')
    root.dataset['theme'] = 'dark'
    expect(value('color-scheme', screen)).toBe('dark')
    expect(value('color-scheme', { ...screen, prints: true })).toBeUndefined()
  })

  it('has every property that Codex gives it', () => {
    root.dataset['theme'] = 'dark'
    const given = [...dark.matchAll(/^\s*(--[\w-]+):\s*([^;]+);/gm)]
    expect(given.length).toBeGreaterThan(100)
    for (const [, name, expected] of given) expect(value(name!, screen), name).toBe(expected)
  })
})

it('A sheet of another form fails the build', () => {
  for (const other of ['', '.dark { --a: b }', ':root { --a: b } :root { --c: d }']) {
    expect(() => inDarkMode(other), other).toThrow('is not of one rule for :root')
  }
})

it('Only the sheet of the dark mode is changed', () => {
  const { transform } = darkMode()
  const folder = '/web/node_modules/@wikimedia/codex-design-tokens'
  const text = ':root { --a: b }'
  expect(transform(text, `${folder}/theme-wikimedia-ui-mode-dark.css`)).toBe(inDarkMode(text))
  expect(transform(text, `${folder}/theme-wikimedia-ui.css`)).toBeUndefined()
  expect(transform(text, '/web/src/theme-wikimedia-ui-mode-dark.css')).toBeUndefined()
})
