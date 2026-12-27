import { describe, expect, test } from 'vitest'

import { applyChanges, type Change } from '../wikitext/change.ts'
import { readPage } from '../wikitext/page.ts'
import { layoutOf } from '../../config/lists.ts'
import { changedIds, offersAfter, sightsOf, type IdChange } from './idChange.ts'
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
const pairs = (...given: Parameters<typeof saved>) => saved(...given).map(({ row: _, ...one }) => one)

describe('the ids that a save changed', () => {
  test('are the old ones with the new, and those that went with their row', () => {
    expect(pairs([set(0, '01-009'), gone(1)])).toEqual([{ from: '01-001', to: '01-009' }, { from: '01-002' }])
  })

  test('are none where another value changed, or the config names no template of photos', () => {
    const other: Change = { kind: 'set', row: 0, field: 'name', from: 'A', to: 'X', source: person }
    expect(pairs([other])).toEqual([])
    expect(pairs([set(0, '01-009')], { ...own, photoTemplates: undefined } as never)).toEqual([])
  })

  test('are shared where another row has or had one of the two', () => {
    expect(pairs([set(2, '01-009')])).toEqual([{ from: '01-003', to: '01-009', shared: true }])
    expect(pairs([set(0, '01-002')])).toEqual([{ from: '01-001', to: '01-002', shared: true }])
    expect(pairs([set(0, '01-002'), set(1, '01-001')])).toEqual([
      { from: '01-001', to: '01-002', shared: true },
      { from: '01-002', to: '01-001', shared: true }
    ])
    // The one row gives its id to another.
    expect(pairs([set(0, '01-002'), set(1, '01-009')])).toEqual([
      { from: '01-001', to: '01-002', shared: true },
      { from: '01-002', to: '01-009', shared: true }
    ])
  })

  test('are not gone while another row has them', () => {
    expect(pairs([gone(2)])).toEqual([])
    expect(pairs([gone(2), set(3, '01-009')])).toEqual([{ from: '01-003', to: '01-009', shared: true }])
  })

  test('have nothing in their place where the new one is no id', () => {
    expect(pairs([set(0, 'none')])).toEqual([{ from: '01-001' }])
    expect(pairs([set(0, '')])).toEqual([{ from: '01-001' }])
  })

  test('are found of a row whose text was written anew', () => {
    const text = page.text.replace('01-001', '01-007')
    const mended = { page: readPage(text, own.templates), first: 10 }
    expect(changedIds(page, mended, [], text, own)).toEqual([
      { from: '01-001', to: '01-007', row: ['A', 'A'] }
    ])
  })
})

describe('the name of a changed row', () => {
  test('is told as it was and as it is, where it tells the row from the others with its id', () => {
    const other: Change = { kind: 'set', row: 2, field: 'name', from: 'C', to: 'X', source: person }
    expect(saved([set(2, '01-009'), other])).toEqual([
      { from: '01-003', to: '01-009', shared: true, row: ['C', 'X'] }
    ])
    const twins = readPage(listOf(row('01-003', 'C'), row('01-003', 'C')), own.templates)
    const one: Change = { ...set(2, '01-009'), row: 0 } as Change
    const text = applyChanges(twins, [one], layoutOf(own))
    expect(changedIds(twins, { page: twins, first: 1 }, [one], text, own)).toEqual([
      { from: '01-003', to: '01-009', shared: true }
    ])
  })
})

describe('the offers after one more save', () => {
  const [a, b, c] = ['01-001', '01-002', '01-003']
  const shared = true as const
  const first: IdChange = { from: a, to: b, shared, row: ['Mill', 'Mill'] }
  const mended = (name: string): IdChange => ({ from: b, to: c, shared, row: [name, name] })

  test('go on with their own row, and stay where it was the other one with the id', () => {
    expect(offersAfter([first], [mended('Church')])).toEqual([first, mended('Church')])
    expect(offersAfter([first], [mended('Mill')])).toEqual([{ ...first, to: c }, mended('Mill')])
  })

  test('stay where the name does not tell whose the id was, but for an id of one row alone', () => {
    const { row: _, ...plain } = first
    expect(offersAfter([plain], [mended('Mill')])).toEqual([plain, mended('Mill')])
    expect(offersAfter([plain], [{ from: b, to: c }])).toEqual([{ from: a, to: c, shared }, { from: b, to: c }])
  })

  test('are kept of two rows that had the same id', () => {
    const other: IdChange = { from: a, to: b, shared, row: ['Church', 'Church'] }
    expect(offersAfter([first, other], [mended('Mill')])).toEqual([{ ...first, to: c }, other, mended('Mill')])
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
