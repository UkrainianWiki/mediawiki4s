import { describe, expect, test } from 'vitest'

import { readerSigns, type Sign } from './standin.ts'
import { config } from './testing.ts'

/** Where a row of a page would begin, to see that the places are those in the page. */
const offset = 100

const found = (wikitext: string, problem: 'unclosed' | 'positional' | 'duplicate-param') =>
  readerSigns(wikitext, 3, offset, problem, config)

const marked = (wikitext: string, sign: Sign): string[] =>
  sign.at.map(({ start, end }) => wikitext.slice(start - offset, end - offset))

describe('the signs made of what the reader tells', () => {
  test('point at the part that has no name, and name the field before it', () => {
    const wikitext = '{{Row\n| ID = 1\n| name = a.jpg|thumb\n| type = A\n}}\n'
    const [sign] = found(wikitext, 'positional')
    expect(sign).toMatchObject({ kind: 'positional', row: 3, field: 'name', text: '|thumb' })
    expect(marked(wikitext, sign!)).toEqual(['|thumb'])
  })

  test('point at both writings of a field, with their values', () => {
    const wikitext = '{{Row\n| name = a\n| ID = 1\n| name = b\n}}\n'
    const [sign] = found(wikitext, 'duplicate-param')
    expect(sign).toMatchObject({ kind: 'duplicate-param', field: 'name', values: ['a', 'b'] })
    expect(marked(wikitext, sign!)).toEqual(['| name = a', '| name = b'])
  })

  test('point at the bracket that is not closed, and name its field', () => {
    const wikitext = '{{Row\n| ID = 1\n| name = [[Mill\n| type = A\n}}\n'
    const [sign] = found(wikitext, 'unclosed')
    expect(sign).toMatchObject({ kind: 'unclosed', field: 'name', text: '[[' })
    expect(marked(wikitext, sign!)).toEqual(['[['])
  })

  test('tell no place where none is found', () => {
    const [sign] = found('{{Row\n| ID = 1\n| name = a\n', 'unclosed')
    expect(sign!.at).toEqual([])
  })
})
