import { describe, expect, test } from 'vitest'

import { listConfig, type MoreConfig } from '../../config/lists.ts'
import moreWlm from '../../config/more/ua_uk.json' with { type: 'json' }
import sourceWlm from '../../config/sources/ua_uk.json' with { type: 'json' }
import type { Statement, WikidataItem } from '../wiki/lookups.ts'
import { compared } from './wikidata.ts'

const config = listConfig(sourceWlm, moreWlm as unknown as MoreConfig)

const of = (value: string, more: Partial<Statement> = {}): Statement => ({ value, ...more })
const item = (claims: Partial<WikidataItem['claims']>): WikidataItem => ({
  item: 'Q1',
  claims: { id: [], image: [], commonscat: [], coordinates: [], address: [], ...claims }
})
const at = (lat: number, lon: number): Statement => ({ value: `${lat}, ${lon}`, point: { lat, lon } })
const row = (values: Record<string, string>) =>
  new Map(Object.entries({ ID: '99-999-0001', ...values }))
const line = (values: Record<string, string>, claims: Partial<WikidataItem['claims']>, key: string) =>
  compared(row(values), config, item(claims)).lines.find(one => one.key === key)!

test('only the fields that the list ties to a property are compared', () => {
  expect(compared(row({}), config, item({})).lines.map(one => one.key)).toEqual([
    'id',
    'image',
    'commonscat',
    'coordinates',
    'address'
  ])
})

describe('a name of a file or a category', () => {
  test('is the same however it is written', () => {
    expect(line({ 'фото': 'file:a_mill.jpg' }, { image: [of('A mill.jpg')] }, 'image').state).toBe('same')
    expect(line({ 'галерея': 'Category:Mill' }, { commonscat: [of('Mill')] }, 'commonscat').state).toBe('same')
  })

  test('differs and can be taken, also into an empty field', () => {
    const found = line({ 'фото': '' }, { image: [of('A mill.jpg')] }, 'image')
    expect(found.state).toBe('differs')
    expect(found.values[0]!.writes).toEqual([['фото', 'A mill.jpg']])
  })
})

test('nothing on Wikidata is told apart, and nothing is offered', () => {
  expect(line({ 'галерея': 'Mill' }, {}, 'commonscat')).toMatchObject({ state: 'none', values: [] })
})

test('the wiki’s own names of the namespaces come from its config, beside the English ones', () => {
  const own = { ...config, filePrefixes: ['Datoteko'], categoryPrefixes: ['Kategorio'] }
  const state = (key: 'image' | 'commonscat', field: string, written: string) =>
    compared(row({ [field]: written }), own, item({ [key]: [of('Mill')] })).lines.find(
      one => one.key === key
    )!.state
  expect(state('image', 'фото', '[[datoteko:Mill]]')).toBe('same')
  expect(state('image', 'фото', 'Image:Mill')).toBe('same')
  expect(state('commonscat', 'галерея', '[[:Kategorio:Mill]]')).toBe('same')
  expect(state('commonscat', 'галерея', 'Category:Mill')).toBe('same')
})

describe('coordinates', () => {
  const here = { 'широта': '50.000000', 'довгота': '30.000000' }

  test('under 50 m apart are the same', () => {
    expect(line(here, { coordinates: [at(50.0004, 30)] }, 'coordinates').state).toBe('same')
  })

  test('further apart differ, with the distance, and are written together', () => {
    const found = line(here, { coordinates: [at(50.001, 30)] }, 'coordinates')
    expect(found.state).toBe('differs')
    expect(found.values[0]!.distance).toBe(111)
    expect(found.values[0]!.writes).toEqual([
      ['широта', '50.001'],
      ['довгота', '30']
    ])
  })

  test('are written with six decimals at most', () => {
    const found = line({}, { coordinates: [at(50.12345678, 30.1)] }, 'coordinates')
    expect(found.values[0]!.writes[0]).toEqual(['широта', '50.123457'])
  })
})

describe('the id', () => {
  test('of this monument is the same', () => {
    expect(line({}, { id: [of('UA-99-999-0001')] }, 'id').state).toBe('same')
    expect(compared(row({}), config, item({ id: [of('UA-99-999-0001')] })).other).toBeUndefined()
  })

  test('of another monument says so, and then nothing is offered', () => {
    const made = compared(
      row({}),
      config,
      item({ id: [of('UA-99-999-0002')], commonscat: [of('Mill')] })
    )
    expect(made.other).toEqual(['UA-99-999-0002'])
    expect(made.lines.flatMap(one => one.values.flatMap(value => value.writes))).toEqual([])
  })

  test('is never written over one that the row has, only into an empty one', () => {
    const empty = line({ ID: '' }, { id: [of('UA-99-999-0002')] }, 'id')
    expect(empty.values[0]!.writes).toEqual([['ID', '99-999-0002']])
  })
})

test('several values are all shown, and one that is the row’s makes it the same', () => {
  const found = line(
    { 'адреса': '[[Main street]], 1<ref>x</ref>' },
    { address: [of('Old street, 1', { qualified: true }), of('Main street, 1')] },
    'address'
  )
  expect(found.state).toBe('same')
  expect(found.values).toHaveLength(2)
  expect(found.values[0]!.qualified).toBe(true)
})

test('a value whose writing would drop markup says so', () => {
  const found = line({ 'адреса': '[[Main street]], 1' }, { address: [of('Old street, 1')] }, 'address')
  expect(found.marked).toBe(true)
})

describe('one thing written in another way is not told as differing', () => {
  test.each([
    '[[Файл:A mill.jpg|міні]]',
    '[[:File:A mill.jpg]]',
    'A%20mill.jpg',
    'A&#32;mill.jpg',
    'commons:File:A_mill.jpg'
  ])('a file: %s', written => {
    expect(line({ 'фото': written }, { image: [of('A mill.jpg')] }, 'image').state).toBe('same')
  })

  test.each([
    '[[:Category:Old & new]]',
    'commons:Category:Old & new',
    'Old &amp; new',
    'Old%20&%20new'
  ])('a category: %s', written => {
    const found = line({ 'галерея': written }, { commonscat: [of('Old & new')] }, 'commonscat')
    expect(found.state).toBe('same')
  })

  test.each([
    ['50°00′00″', '30°00′00″'],
    ['50°00′00″ пн. ш.', '30°00′00″ сх. д.'],
    ['50.0 N', '30.0 E'],
    ['50,0', '30,0']
  ])('a point: %s %s', (lat, lon) => {
    const found = line({ 'широта': lat, 'довгота': lon }, { coordinates: [at(50, 30)] }, 'coordinates')
    expect(found).toMatchObject({ state: 'same', values: [{ distance: 0 }] })
  })

  test.each([
    ['fifty', '30'],
    ['30 E', '50 N'],
    ['500', '30'],
    ['50.0', '']
  ])('what is no point, %s %s, is told as not read', (lat, lon) => {
    const found = line({ 'широта': lat, 'довгота': lon }, { coordinates: [at(50, 30)] }, 'coordinates')
    expect(found).toMatchObject({ state: 'differs', unread: true })
    expect(found.values[0]!.distance).toBeUndefined()
  })

  test('nothing written is no failure to read', () => {
    expect(line({}, { coordinates: [at(50, 30)] }, 'coordinates').unread).toBeUndefined()
  })
})

test.each(['-', '—', '?'])('an id written as %s is no id', none => {
  const found = compared(row({ ID: none }), config, item({ id: [of('UA-99-999-0002')] }))
  expect(found.other).toBeUndefined()
  expect(found.lines[0]!.values[0]!.writes).toEqual([['ID', '99-999-0002']])
})

test('a list that ties no property to its ids says that the item cannot be checked', () => {
  const { wikidataPrefix: _, ...without } = config
  const found = compared(row({}), without, item({ id: [of('UA-99-999-0002')] }))
  expect(found.unchecked).toBe(true)
  expect(compared(row({}), config, item({})).unchecked).toBeUndefined()
})
