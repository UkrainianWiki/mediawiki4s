import { describe, expect, test } from 'vitest'

import en from './en.json'
import { messagesIn } from './messages.ts'
import qqq from './qqq.json'
import uk from './uk.json'

type Texts = Record<string, string>

function texts(file: Record<string, unknown>): Texts {
  return Object.fromEntries(Object.entries(file).filter(([key]) => key !== '@metadata')) as Texts
}

/** The number of forms of each `PLURAL` of a text. */
function forms(text: string): number[] {
  return [...text.matchAll(/\{\{PLURAL:([^{}]*)\}\}/g)].map(
    found => found[1]!.split('|').length - 1
  )
}

const values = (text: string): string[] => [...new Set(text.match(/\$\d/g) ?? [])].sort()

describe('the three files', () => {
  test('have the same keys, in the same order', () => {
    expect(Object.keys(texts(uk))).toEqual(Object.keys(texts(en)))
    expect(Object.keys(texts(qqq))).toEqual(Object.keys(texts(en)))
  })

  test('have three plural forms in Ukrainian wherever English has two', () => {
    const plurals = Object.entries(texts(en)).filter(([, text]) => text.includes('PLURAL'))
    expect(plurals).not.toEqual([])
    for (const [key, text] of plurals) {
      expect(forms(text), key).toEqual(forms(text).map(() => 2))
      expect(forms(texts(uk)[key]!), key).toEqual(forms(text).map(() => 3))
    }
  })

  test('take the same values, each explained', () => {
    for (const [key, text] of Object.entries(texts(en))) {
      expect(values(texts(uk)[key]!), key).toEqual(values(text))
      expect(values(texts(qqq)[key]!), key).toEqual(values(text))
    }
  })

  test('hold no markup', () => {
    for (const file of [en, uk]) {
      for (const [key, text] of Object.entries(texts(file))) expect(text, key).not.toMatch(/[<>]|\[\[/)
    }
  })
})

describe('a text', () => {
  test('is in the language asked for, with its plural, and in English for one without texts', () => {
    let language = 'en'
    const msg = messagesIn(() => language)
    expect([1, 2].map(n => msg('changes', n))).toEqual(['1 change', '2 changes'])
    language = 'uk'
    expect([1, 2, 5, 21].map(n => msg('changes', n))).toEqual(['1 зміна', '2 зміни', '5 змін', '21 зміна'])
    language = 'uk'
    expect([1, 2, 5, 21].map(n => msg('bulk-changes', n))).toEqual([
      'Зміниться 1 рядок.',
      'Зміняться 2 рядки.',
      'Зміниться 5 рядків.',
      'Зміниться 21 рядок.'
    ])
    language = 'nl'
    expect(msg('undo')).toBe(en.undo)
  })

  test('takes its values as they are, never as markup', () => {
    const value = '<b>$1</b> {{PLURAL:1|a|b}} [[c]]'
    expect(messagesIn(() => 'en')('row-word', value, 'x')).toContain(value)
  })
})
