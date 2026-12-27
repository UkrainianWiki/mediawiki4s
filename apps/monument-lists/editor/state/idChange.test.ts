import { describe, expect, test } from 'vitest'

import { applyChanges, type Change } from '../wikitext/change.ts'
import { readPage } from '../wikitext/page.ts'
import { layoutOf } from '../../config/lists.ts'
import { changedIds, sightsOf } from './idChange.ts'
import { config, listOf, row } from './requests.testing.ts'

const own = { ...config, idPattern: '^\\d\\d-\\d\\d\\d$', photoTemplates: ['Monument'] }
const person = { kind: 'person' } as const
const page = readPage(
  listOf(row('01-001', 'A'), row('01-002', 'B'), row('01-003', 'C'), row('01-003', 'D')),
  own.templates
)
const set = (at: number, to: string): Change => ({
  kind: 'set', row: at, field: 'ID', from: page.rows[at]!.params[0]!.value, to, source: person
})
const gone = (at: number): Change => ({ kind: 'delete', row: at, source: person })
const saved = (changes: Change[], settings = own) => {
  const text = applyChanges(page, changes, layoutOf(own))
  return changedIds(page, { page, first: 10 }, changes, text, settings)
}

describe('the ids that a save changed', () => {
  test('are the old ones with the new, and those that went with their row', () => {
    expect(saved([set(0, '01-009'), gone(1)])).toEqual([{ from: '01-001', to: '01-009' }, { from: '01-002' }])
  })

  test('are none where another value changed, or the config names no template of photos', () => {
    const other: Change = { kind: 'set', row: 0, field: 'name', from: 'A', to: 'X', source: person }
    expect(saved([other])).toEqual([])
    expect(saved([set(0, '01-009')], { ...own, photoTemplates: undefined } as never)).toEqual([])
  })

  test('are shared where another row has or had one of the two', () => {
    expect(saved([set(2, '01-009')])).toEqual([{ from: '01-003', to: '01-009', shared: true }])
    expect(saved([set(0, '01-002')])).toEqual([{ from: '01-001', to: '01-002', shared: true }])
    expect(saved([set(0, '01-002'), set(1, '01-001')])).toEqual([
      { from: '01-001', to: '01-002', shared: true },
      { from: '01-002', to: '01-001', shared: true }
    ])
    // The one row gives its id to another.
    expect(saved([set(0, '01-002'), set(1, '01-009')])).toEqual([
      { from: '01-001', to: '01-002', shared: true },
      { from: '01-002', to: '01-009', shared: true }
    ])
  })

  test('are not gone while another row has them', () => {
    expect(saved([gone(2)])).toEqual([])
    expect(saved([gone(2), set(3, '01-009')])).toEqual([{ from: '01-003', to: '01-009', shared: true }])
  })

  test('have nothing in their place where the new one is no id', () => {
    expect(saved([set(0, 'none')])).toEqual([{ from: '01-001' }])
    expect(saved([set(0, '')])).toEqual([{ from: '01-001' }])
  })

  test('are found of a row whose text was written anew', () => {
    const text = page.text.replace('01-001', '01-007')
    const mended = { page: readPage(text, own.templates), first: 10 }
    expect(changedIds(page, mended, [], text, own)).toEqual([{ from: '01-001', to: '01-007' }])
  })
})

test('a row tells its photos, categories, point and area', () => {
  const kinds = {
    idFields: ['ID'],
    areaField: 'area',
    fields: (['id', 'photo', 'photo', 'commonscat', 'lat', 'lon', 'wikidata', 'text'] as const).map((kind, at) => ({
      name: ['ID', 'photo', 'plan', 'category', 'lat', 'lon', 'item', 'area'][at]!, label: {}, kind
    }))
  }
  const values = new Map([
    ['ID', '01-001<!-- x -->'], ['photo', 'A.jpg'], ['plan', ''], ['category', 'Mill'],
    ['lat', '50.5'], ['lon', '30'], ['item', 'Q42'], ['area', '1,5']
  ])
  expect(sightsOf([{ values }, { values, removed: true }], kinds)).toEqual([
    { id: '01-001', photos: ['A.jpg'], categories: ['Mill'], point: [50.5, 30], hectares: 1.5, item: 'Q42' }
  ])
  expect(sightsOf([{ values: new Map([['ID', '1'], ['lat', '50'], ['item', 'x']]) }], kinds)).toEqual([
    { id: '1', photos: [], categories: [] }
  ])
  for (const area of ['-5', '0', '9'.repeat(400)]) {
    expect(sightsOf([{ values: new Map([['ID', '1'], ['area', area]]) }], kinds)).toEqual([
      { id: '1', photos: [], categories: [] }
    ])
  }
})
