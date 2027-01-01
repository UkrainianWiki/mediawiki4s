// @vitest-environment node
import { describe, expect, test } from 'vitest'

import {
  checkPage,
  configFrom,
  differences,
  lacking,
  lines,
  mostFrequent,
  tallyUnnamed
} from './corpus.ts'

const config = { templates: { row: ['Row'], header: ['Head'] }, idFields: ['ID'] }

describe('the round trip', () => {
  test('gives the text of a sound page again and counts the rows with a problem', () => {
    const sound = '== A ==\r\n{{Head}}\n{{Row\n| ID = 1\n| name = a <!-- c -->\n| photo =\n}}\n{{Row|ID=2}}\n'
    const text = sound + '{{Row|x|name=b}}\n{{Row|a=1|a=2}}'
    expect(checkPage(text, config)).toEqual({
      rows: 4,
      problems: { positional: 1, 'duplicate-param': 1 },
      changed: 1,
      unfilled: 1,
      failures: []
    })
  })

  test('tells the rows that cannot be changed, and checks the others', () => {
    const found = checkPage('{{Row|a={{Row|a=1}}}}\n{{Row|a=2}}', config)
    expect(found.rows).toBe(3)
    expect(found.failures).toEqual([
      expect.stringMatching(/^Row 0 stands in a row or holds one/),
      expect.stringMatching(/^Row 1 stands in a row or holds one/)
    ])
  })
})

describe('the configuration', () => {
  const source = {
    country: 'xx',
    lang: 'en',
    project: 'wikipedia',
    rowTemplate: 'Row',
    primkey: 'id',
    fields: [{ source: 'No', dest: 'id' }]
  }

  test('is taken as it stands, naming no fields', () => expect(configFrom(config)).toBe(config))

  test('is a source even without a row template, to be told so', () => {
    const { rowTemplate: _, ...bare } = source
    expect(() => configFrom(bare)).toThrow('xx_en has no rowTemplate')
  })

  test('is made of a source and what is beside it, naming their fields', () => {
    expect(configFrom(source, { added: { extra: {} } })).toEqual({
      templates: { row: ['Row'], header: [], prefixes: ['Template'] },
      idFields: ['No'],
      named: ['No', 'extra']
    })
  })
})

test('the fields that are not named are counted by rows, the most frequent first', () => {
  const counts = new Map<string, number>()
  const named = new Set(['ID'])
  tallyUnnamed('{{Row|ID=1|b=|a=1|a=2}}\n{{Row|ID=2|b=x}}', config, named, counts)
  tallyUnnamed('{{Row|c=1}}{{Row|c=1}}{{Row|c=1}}', config, named, counts)
  expect(mostFrequent(counts)).toEqual([
    ['c', 3],
    ['b', 2],
    ['a', 1]
  ])
})

describe('the comparison with another reading', () => {
  const text = '{{Row|ID=1|name=a}}\n{{Row|ID=2|name=b}}'
  const same: [string, string][][] = [
    [['ID', '1'], ['name', 'a']],
    [['ID', '2'], ['name', 'b']]
  ]

  test('finds nothing in the same rows', () => expect(differences(text, same, config)).toEqual([]))

  test('names the field that differs', () =>
    expect(differences(text, [same[0]!, [['ID', '2'], ['name', 'c']]], config)).toEqual([
      'row 1: name: "b" here, "c" there'
    ]))

  test('keeps the rows after a missing one apart from it', () =>
    expect(differences(text, [same[1]!], config)).toEqual([
      '2 rows here, 1 there',
      'row 0 only here: {"ID":"1","name":"a"}'
    ]))

  test('shows a row of the other reading alone', () =>
    expect(differences(text, [...same, [['1', 'x']]], config)).toEqual([
      '2 rows here, 3 there',
      'row 2 only there: {"1":"x"}'
    ]))
})

test('the titles of the comparison that the folder lacks are told', () =>
  expect(lacking(['a', 'b', 'c'], new Set(['b']))).toEqual(['a', 'c']))

test('lines are split at line feeds alone', async () => {
  async function* chunks(): AsyncIterable<string> {
    yield 'a\u2028b\nc'
    yield 'd\n\ne'
  }
  const read: string[] = []
  for await (const line of lines(chunks())) read.push(line)
  expect(read).toEqual(['a\u2028b', 'cd', 'e'])
})
