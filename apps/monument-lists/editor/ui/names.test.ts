import { describe, expect, test } from 'vitest'

import { configFor, countries } from '../../config/lists.ts'
import { columnsOf } from '../fields.ts'
import { namesOf } from '../state/review.ts'
import { brokenRow } from './broken.ts'

const nl = configFor('nl.wikipedia.org', ['Tabelrij rijksmonument'])!

/** Every field of a list with its own name as its value, so that it is seen which one is taken. */
const filled = (fields: { name: string }[]) => new Map(fields.map(({ name }) => [name, name]))

describe('the name of a row', () => {
  const nameOf = { ua_uk: 'назва', 'ua-wle_uk': 'назва', nl_nl: 'objectnaam' }

  test('is the monument’s in the lists of every country', () => {
    const names = countries.map(config => [config.id, namesOf(filled(config.fields), config).name])
    expect(Object.fromEntries(names)).toEqual(nameOf)
  })

  test('is one of the columns, however many are shown', () => {
    for (const config of countries) {
      for (const all of [false, true]) {
        const names = columnsOf(config, 'en', all).filter(column => column.isName)
        expect(names.map(column => column.field.name)).toEqual([nameOf[config.id as 'nl_nl']])
      }
    }
  })

  test('is told of a broken row too', () => {
    const row = {
      key: 0,
      row: 0,
      values: new Map([['objrijksnr', '99999'], ['prov-iso', 'NL-XX'], ['objectnaam', 'Molen']]),
      table: 0,
      added: false,
      moved: false,
      changed: new Set<string>()
    }
    const read = { wikitext: () => '', offset: () => 0, signs: () => [] }
    expect(brokenRow(row, columnsOf(nl, 'en', true), 'en', read).known).toBe('No.: 99999 · Object: Molen')
  })
})
