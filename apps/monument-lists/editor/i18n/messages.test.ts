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

  // Of MediaWiki's form our own reader knows `$1` and `{{PLURAL:$1|…}}`, and in it `1=…`.
  test('have no form that is not read, in any language', () => {
    const files = import.meta.glob<Record<string, unknown>>(['./*.json', '!./qqq.json'], {
      eager: true,
      import: 'default'
    })
    expect(Object.keys(files)).toEqual(['./en.json', './uk.json'])
    const plural = /\{\{PLURAL:\$\d((?:\|(?:\d+=)?[^{}|=]+)+)\}\}/g
    for (const [name, file] of Object.entries(files)) {
      for (const [key, text] of Object.entries(texts(file))) {
        // One form without a number at least, for all other numbers.
        for (const [, all] of text.matchAll(plural)) expect(all, key).toMatch(/\|[^|=]+(?:\||$)/)
        const rest = text
          .replace(plural, (_, all: string) => all.replace(/\|\d+=/g, '|'))
          .replace(/\$\d(?!\d)/g, '')
        expect(rest, `${name} ${key}`).not.toMatch(/\{\{|\}\}|\$|\[\[|\d=/)
      }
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
    // The numbers go by the language of the text.
    language = 'ru'
    expect([1, 2, 21].map(n => msg('changes', n))).toEqual(['1 change', '2 changes', '21 changes'])
  })

  test('is in the nearest language that has texts', () => {
    const said = (language: string) => messagesIn(() => language)('changes', 5)
    expect(['uk-ua', 'UK', 'rue', 'en-gb', 'ru', 'constructor', ''].map(said)).toEqual([
      '5 змін',
      '5 змін',
      '5 змін',
      '5 changes',
      '5 changes',
      '5 changes',
      '5 changes'
    ])
  })

  test('has a form for one number alone', () => {
    const msg = messagesIn(() => 'uk')
    expect(msg('summary-add', 1, '99-999-0001')).toBe('новий рядок 99-999-0001')
    expect(msg('summary-add', 21, 'a')).toBe('нові рядки a')
  })

  test('takes its values as they are, never as markup', () => {
    const value = '<b>$1</b> {{PLURAL:1|a|b}} [[c]]'
    expect(messagesIn(() => 'en')('row-word', value, 'x')).toContain(value)
    // A value that looks like another's place, and one that replacing would read.
    expect(messagesIn(() => 'en')('row-word', '$2 $& $$', 'x')).toContain('$2 $& $$')
  })
})
