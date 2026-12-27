// Every kind of sign and of fix has a sentence that names its piece, in both languages.
import { describe, expect, test } from 'vitest'

import { messagesIn } from '../i18n/messages.ts'
import type { Fix, Sign } from '../signs.ts'
import { fixLabel, signText } from './broken.ts'

const at = { at: [], row: 0 }
const signs: Record<Exclude<Sign['kind'], 'commented-out'>, Sign> = {
  unclosed: { ...at, kind: 'unclosed', field: 'name', text: '{{' },
  positional: { ...at, kind: 'positional', field: 'name', text: '| stray' },
  'duplicate-param': {
    ...at,
    kind: 'duplicate-param',
    field: 'name',
    text: 'name = b',
    values: { first: 'a', second: 'b', same: false }
  },
  'photo-form': { ...at, kind: 'photo-form', field: 'photo', text: '|thumb' },
  'lost-bar': { ...at, kind: 'lost-bar', field: 'name', name: 'town', text: 'town =' },
  'unknown-field': { ...at, kind: 'unknown-field', field: 'nmae', near: 'name', text: 'nmae' },
  unbalanced: { ...at, kind: 'unbalanced', field: 'name', text: ']]' },
  'stray-close': { ...at, kind: 'stray-close', text: '}}' },
  'text-after': { ...at, kind: 'text-after', text: 'extra' },
  'no-header': { ...at, kind: 'no-header', text: '{{Row' },
  swallowed: { ...at, kind: 'swallowed', count: 2, text: '<ref>' },
  'row-name': { ...at, kind: 'row-name', name: 'name = x', text: 'name = x' }
}

/** A piece that the sentence of each kind must name. */
const named: Record<keyof typeof signs, string> = {
  unclosed: '{{',
  positional: 'stray',
  'duplicate-param': 'name',
  'photo-form': '|thumb',
  'lost-bar': 'town',
  'unknown-field': 'name',
  unbalanced: ']]',
  'stray-close': '}}',
  'text-after': 'extra',
  'no-header': '',
  swallowed: '<ref>',
  'row-name': 'name = x'
}

const fixes: Record<Fix['kind'], Fix> = {
  remove: { kind: 'remove', edits: [], safe: true, loses: '}}' },
  'keep-first': { kind: 'keep-first', edits: [], safe: false, values: { value: 'kept' } },
  'keep-second': { kind: 'keep-second', edits: [], safe: false, values: { value: 'kept' } },
  join: { kind: 'join', edits: [], safe: false, values: { field: 'kept' } },
  'add-equals': { kind: 'add-equals', edits: [], safe: false, values: { field: 'kept' } },
  'add-bar': { kind: 'add-bar', edits: [], safe: true, values: { field: 'kept' } },
  close: { kind: 'close', edits: [], safe: false, values: { text: 'kept' } },
  unopen: { kind: 'unopen', edits: [], safe: false, values: { text: 'kept' } },
  comment: { kind: 'comment', edits: [], safe: false },
  rename: { kind: 'rename', edits: [], safe: true, values: { from: 'nmae', to: 'kept' } }
}

describe.each(['en', 'uk'])('in %s', language => {
  const msg = messagesIn(() => language)

  test.each(Object.entries(signs))('a sign of %s names its piece', (kind, sign) => {
    const text = signText(msg, sign)
    expect(text).toContain(named[kind as keyof typeof signs])
    expect(text).not.toMatch(/\$\d|sign-|PLURAL|undefined/)
    expect(text).not.toBe(msg('broken-other'))
  })

  test.each(Object.values(fixes))('a fix of kind $kind says what it does', fix => {
    const text = fixLabel(msg, signs['stray-close'], fix)
    expect(text).not.toMatch(/\$\d|fix-|undefined/)
    if (fix.values) expect(text).toContain('kept')
  })

  test('says by itself what stands for a photo and what for an address', () => {
    const photo = (text: string) => signText(msg, { ...signs['photo-form'], text })
    expect(new Set([photo('|thumb'), photo('[[File:'), photo('http://x')]).size).toBe(3)
  })

  test('says of an opening that it is not closed, and by what', () => {
    const open = (text: string) => signText(msg, { ...signs.unbalanced, text })
    expect(open('<ref name=x>')).toContain('</ref>')
    expect(open('[[')).toContain(']]')
  })
})
