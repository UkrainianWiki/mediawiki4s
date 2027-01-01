import { mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'

import en from './en.json'
import { language, msg, setLanguage } from './messages'
import qqq from './qqq.json'
import uk from './uk.json'

type Texts = Record<string, string>

function texts(file: Record<string, unknown>): Texts {
  return Object.fromEntries(
    Object.entries(file).filter(([key]) => key !== '@metadata')
  ) as Texts
}

/** The number of forms of each `PLURAL` of a text. */
function forms(text: string): number[] {
  return [...text.matchAll(/\{\{PLURAL:([^{}]*)\}\}/g)].map(
    (found) => found[1]!.split('|').length - 1
  )
}

function values(text: string): string[] {
  return [...new Set(text.match(/\$\d/g) ?? [])].sort()
}

/** Keeps `value` as the choice, or nothing without one. */
function keep(value?: string): void {
  document.cookie = `metrics-language=${value ?? ''}; path=/; max-age=${value ? 60 : 0}`
}

beforeEach(() => {
  setLanguage('en')
  keep()
})

describe('The three files', () => {
  it('have the same keys, in the same order', () => {
    expect(Object.keys(texts(uk))).toEqual(Object.keys(texts(en)))
    expect(Object.keys(texts(qqq))).toEqual(Object.keys(texts(en)))
  })

  it('have three plural forms in Ukrainian wherever English has two', () => {
    const plurals = Object.entries(texts(en)).filter(([, text]) => text.includes('PLURAL'))
    expect(plurals).not.toEqual([])
    for (const [key, text] of plurals) {
      expect(forms(text), key).toEqual(forms(text).map(() => 2))
      expect(forms(texts(uk)[key]!), key).toEqual(forms(text).map(() => 3))
    }
  })

  it('take the same values, each explained', () => {
    const [ukrainian, notes] = [texts(uk), texts(qqq)]
    for (const [key, text] of Object.entries(texts(en))) {
      expect(values(ukrainian[key]!), key).toEqual(values(text))
      expect(values(notes[key]!), key).toEqual(values(text))
    }
  })
})

describe('A text', () => {
  it('has its values filled in, with the plural of the language', () => {
    expect(msg('problems-in-file', 1, 'rules.tsv')).toBe('1 problem in rules.tsv')
    expect(msg('problems-in-file', 2, 'rules.tsv')).toBe('2 problems in rules.tsv')
    setLanguage('uk')
    const told = [1, 2, 5, 11, 21, 22, 25].map((count) => msg('problems-in-file', count, 'a.tsv'))
    expect(told).toEqual([
      '1 помилка у файлі a.tsv',
      '2 помилки у файлі a.tsv',
      '5 помилок у файлі a.tsv',
      '11 помилок у файлі a.tsv',
      '21 помилка у файлі a.tsv',
      '22 помилки у файлі a.tsv',
      '25 помилок у файлі a.tsv'
    ])
  })

  it('shows markup in a value as text', () => {
    const value = '<b>$1</b> {{PLURAL:1|a|b}} [[c]] & "d"'
    const shown = mount(defineComponent(() => () => h('p', msg('problems-in-file', 2, value))))
    expect(shown.text()).toBe(`2 problems in ${value}`)
    expect(shown.element.children).toHaveLength(0)
  })

  it('changes with the language', async () => {
    const shown = mount(defineComponent(() => () => h('p', msg('tab-results'))))
    expect(shown.text()).toBe(en['tab-results'])
    setLanguage('uk')
    await nextTick()
    expect(shown.text()).toBe(uk['tab-results'])
    expect(document.documentElement.lang).toBe('uk')
  })
})

describe('The first language', () => {
  async function first(browser: string): Promise<string> {
    vi.spyOn(navigator, 'language', 'get').mockReturnValue(browser)
    vi.resetModules()
    return (await import('./messages')).language.value
  }

  it.each([
    ['uk', 'uk'],
    ['uk-UA', 'uk'],
    ['en-GB', 'en'],
    ['fr', 'en'],
    ['ukx', 'en']
  ])('of a browser in %s is %s', async (browser, expected) => {
    expect(await first(browser)).toBe(expected)
  })

  it('is the one chosen before', async () => {
    setLanguage('uk')
    expect(await first('en')).toBe('uk')
    setLanguage('en')
    expect(await first('uk')).toBe('en')
  })

  it('is found among other cookies', async () => {
    document.cookie = 'metrics-language-other=en; path=/'
    setLanguage('uk')
    document.cookie = 'another=en; path=/'
    expect(await first('en')).toBe('uk')
  })

  it.each(['constructor', 'fr', ''])(
    'is the browser\'s when what is kept, "%s", is no language of the page',
    async (value) => {
      document.cookie = `metrics-language=${value}; path=/`
      expect(await first('uk')).toBe('uk')
    }
  )

  it('is the browser\'s, and a choice still holds, when cookies are refused', async () => {
    const refuse = (): never => {
      throw new Error('no cookies')
    }
    vi.spyOn(document, 'cookie', 'get').mockImplementation(refuse)
    vi.spyOn(document, 'cookie', 'set').mockImplementation(refuse)
    expect(await first('uk')).toBe('uk')
    setLanguage('uk')
    expect(language.value).toBe('uk')
  })
})

describe('A value that ends with a point', () => {
  it('ends the sentence too, as a day in Ukrainian does', () => {
    setLanguage('uk')
    expect(msg('spent-until', '20 грудня 2026 р.')).toMatch(/2026 р\.$/)
    expect(msg('spent-until', '20 грудня')).toMatch(/грудня\.$/)
  })
})

describe('A choice', () => {
  it('is kept for a year for every port of the bot, and for no other site', () => {
    const kept = vi.spyOn(document, 'cookie', 'set')
    setLanguage('uk')
    expect(kept).toHaveBeenCalledExactlyOnceWith(
      'metrics-language=uk; path=/; max-age=31536000; SameSite=Strict'
    )
  })
})
