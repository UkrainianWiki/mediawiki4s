import { describe, expect, test } from 'vitest'

import { listConfig } from '../../config/lists.ts'
import { messagesIn } from '../i18n/messages.ts'
import type { RowView } from '../state/useList.ts'
import { pastedLines } from '../paste.ts'
import { planPaste, planSet } from './bulk.ts'

const config = listConfig(
  {
    country: 'xx',
    lang: 'en',
    project: 'wikipedia',
    rowTemplate: 'Row',
    headerTemplate: 'Head',
    primkey: 'id',
    fields: [
      { source: 'ID', dest: 'id' },
      { source: 'name' },
      { source: 'photo', dest: 'image' },
      { source: 'lat', dest: 'lat' },
      { source: 'lon', dest: 'lon' }
    ]
  },
  {
    idPattern: '^\\d\\d-\\d\\d\\d$',
    filePrefixes: ['Datei'],
    fields: { name: { label: { en: 'Name' } } }
  }
)
const msg = messagesIn(() => 'en')

const view = (key: number, values: Record<string, string>, more: Partial<RowView> = {}): RowView => ({
  key,
  values: new Map(Object.entries(values)),
  table: 0,
  added: false,
  moved: false,
  changed: new Set(),
  ...more
})

const rows = [
  view(1, { ID: '01-001', name: 'Mill' }),
  view(2, { ID: '01-002', name: '' }),
  view(3, { ID: '01-003', name: 'Barn' }),
  view(4, { ID: '01-004', name: 'Kiln' })
]
const given = (more: Partial<Parameters<typeof planSet>[0]> = {}) => ({
  msg,
  config,
  rows,
  asText: new Set<number>(),
  numberOf: (key: number) => key,
  ...more
})

const set = (value: string, onlyEmpty = false, more: Partial<Parameters<typeof planSet>[0]> = {}) =>
  planSet(given(more), { targets: rows, field: 'name', value, onlyEmpty })

const writes = (plan: { writes: { key: number; field: string; from: string; to: string }[] }) =>
  plan.writes.map(one => [one.key, one.field, one.from, one.to])

describe('one value for the ticked rows', () => {
  test('goes to every row that has not got it, and tells what it replaces', () => {
    const plan = set('Barn')
    expect(writes(plan)).toEqual([
      [1, 'name', 'Mill', 'Barn'],
      [2, 'name', '', 'Barn'],
      [4, 'name', 'Kiln', 'Barn']
    ])
    expect(plan.same).toBe(1)
    expect(plan.rows).toBe(3)
    expect(plan.replaced.map(pair => [pair.number, pair.from, pair.to])).toEqual([
      [1, 'Mill', 'Barn'],
      [4, 'Kiln', 'Barn']
    ])
  })

  test('where it is to go only where empty, leaves the filled and counts them', () => {
    const plan = set('Barn', true)
    expect(writes(plan)).toEqual([[2, 'name', '', 'Barn']])
    expect([plan.filled, plan.same, plan.replaced.length]).toEqual([2, 1, 0])
  })

  test('leaves out, by number and reason, the rows that cannot take it', () => {
    const locked = [
      view(1, { name: 'a' }, { locked: { rows: ['{{Row}}'] } }),
      view(2, { name: 'b' }, { problem: 'unclosed' }),
      view(3, { name: 'c' }),
      view(4, { name: 'd' }, { locked: { rows: ['{{Row}}'], fields: new Set(['ID']) } })
    ]
    const plan = planSet(given({ rows: locked, asText: new Set([3]) }), {
      targets: locked,
      field: 'name',
      value: 'x',
      onlyEmpty: false
    })
    expect(writes(plan)).toEqual([[4, 'name', 'd', 'x']])
    expect(plan.out).toEqual({ locked: [1], broken: [2], text: [3] })
  })

  test('is cleaned as in a cell, and what was taken off is told', () => {
    const plan = planSet(given(), {
      targets: rows.slice(0, 1),
      field: 'photo',
      value: '[[File:Mill.jpg|thumb]]',
      onlyEmpty: true
    })
    expect(writes(plan)).toEqual([[1, 'photo', '', 'Mill.jpg']])
    expect(plan.told).toContain('Taken off')
  })

  test('that cannot be written is told and not written', () => {
    const plan = set('a | b')
    expect(plan.writes).toEqual([])
    expect(plan.problem).toContain('bar')
  })

  test('of a pair of coordinates fills both, and only rows where both are empty', () => {
    const points = [view(1, { lat: '', lon: '' }), view(2, { lat: '', lon: '30.0' })]
    const plan = planSet(given({ rows: points }), {
      targets: points,
      field: 'lat',
      value: '50.4501, 30.5234',
      onlyEmpty: true
    })
    expect(writes(plan)).toEqual([
      [1, 'lat', '', '50.4501'],
      [1, 'lon', '', '30.5234']
    ])
    expect(plan.filled).toBe(1)
    expect(plan.told).toContain('50.4501, 30.5234')
  })

  test('of nothing changes nothing where only the empty are filled', () => {
    expect(set('', true).writes).toEqual([])
  })
})

const paste = (
  text: string,
  { targets = rows, field = 'name', on = rows, ...more }: Record<string, unknown> & {
    targets?: RowView[]
    field?: string
    on?: RowView[]
  } = {}
) => planPaste(given({ rows: on, ...more }), { targets, field, lines: pastedLines(text) })

describe('a pasted column', () => {
  test('goes to the rows in turn, an empty line leaving its row', () => {
    const plan = paste('One\n\nThree\nFour', {})
    expect(writes(plan)).toEqual([
      [1, 'name', 'Mill', 'One'],
      [3, 'name', 'Barn', 'Three'],
      [4, 'name', 'Kiln', 'Four']
    ])
    expect([plan.lines, plan.targets, plan.empty, plan.mismatch]).toEqual([4, 4, 1, false])
    expect(plan.pairs.map(pair => [pair.number, pair.id, pair.name, pair.from, pair.to])).toEqual([
      [1, '01-001', 'Mill', 'Mill', 'One'],
      [3, '01-003', 'Barn', 'Barn', 'Three'],
      [4, '01-004', 'Kiln', 'Kiln', 'Four']
    ])
  })

  test.each([
    ['fewer', 'a\nb'],
    ['more', 'a\nb\nc\nd\ne']
  ])('of %s lines than rows changes nothing, and shows the pairs there are', (_, text) => {
    const plan = paste(text)
    expect(plan.mismatch).toBe(true)
    expect(plan.writes).toEqual([])
    expect(plan.pairs.length).toBeGreaterThan(0)
  })

  test('keeps a row’s line where the row cannot take it', () => {
    const some = [rows[0]!, view(2, { name: '' }, { problem: 'unclosed' }), rows[2]!]
    const plan = paste('a\nb\nc', { targets: some, on: some })
    expect(writes(plan)).toEqual([
      [1, 'name', 'Mill', 'a'],
      [3, 'name', 'Barn', 'c']
    ])
    expect(plan.out.broken).toEqual([2])
  })

  test('refuses a value that cannot be written and tells its row', () => {
    const plan = paste('a | b\nb\nc\nd')
    expect(plan.writes.map(one => one.key)).toEqual([2, 3, 4])
    expect(plan.refused).toEqual([{ number: 1, text: expect.stringContaining('bar') }])
  })

  test('with ids in its first column is matched by them, in any order', () => {
    const plan = paste('01-004\tD\n 01-001 \tA\n\n01-999\tZ', { targets: rows.slice(0, 1) })
    expect(plan.byId).toBe(true)
    expect(writes(plan)).toEqual([
      [4, 'name', 'Kiln', 'D'],
      [1, 'name', 'Mill', 'A']
    ])
    expect(plan.unknown).toEqual(['01-999'])
    expect(plan.mismatch).toBe(false)
  })

  test('gives no value to an id that stands twice, on the page or in the text', () => {
    const twice = [...rows, view(5, { ID: '01-001', name: 'Copy' })]
    const plan = paste('01-001\ta\n01-002\tb\n01-002\tc\n01-003\td', { on: twice })
    expect(writes(plan)).toEqual([[3, 'name', 'Barn', 'd']])
    expect(plan.twicePage).toEqual(['01-001'])
    expect(plan.twiceText).toEqual(['01-002'])
  })

  test('of two columns that are not ids and values changes nothing, and says why', () => {
    expect(paste('ID\tName\n01-001\ta').error).toEqual({ kind: 'not-ids', text: 'ID' })
    expect(paste('a\tb\tc\nd').error).toEqual({ kind: 'columns', count: 3 })
    expect(paste('ID\tName\n01-001\ta').writes).toEqual([])
  })

  test('cleans each value, and tells what was taken off by row', () => {
    const plan = paste('File:A.jpg\nB.jpg|thumb', { field: 'photo', targets: rows.slice(0, 2) })
    expect(writes(plan)).toEqual([
      [1, 'photo', '', 'A.jpg'],
      [2, 'photo', '', 'B.jpg']
    ])
    expect(plan.told.map(one => one.number)).toEqual([1, 2])
  })
})

describe('an id written with a comment', () => {
  const commented = [
    view(1, { ID: '01-001<!-- moved -->', name: 'Mill' }),
    view(2, { ID: '01-002', name: 'Barn' }),
    view(3, { ID: '01-002<!-- twin -->', name: 'Kiln' })
  ]
  const byId = (...lines: string[][]) =>
    planPaste(given({ rows: commented }), { targets: [], field: 'name', lines })

  test('is the id without it, as the checks of the table read it', () => {
    const plan = byId(['01-001', 'X'], ['01-001<!-- pasted so -->', 'Y'])
    expect(plan.twiceText).toEqual(['01-001'])
    const one = byId(['01-001', 'X'])
    expect(writes(one)).toEqual([[1, 'name', 'Mill', 'X']])
    expect(one.unknown).toEqual([])
    expect(one.pairs.map(pair => pair.id)).toEqual(['01-001'])
  })

  test('counts as standing twice beside the id without one', () => {
    const plan = byId(['01-002', 'X'])
    expect(plan.twicePage).toEqual(['01-002'])
    expect(writes(plan)).toEqual([])
  })
})

test('a row is told by its name as the review tells it, without its footnote', () => {
  const noted = [view(1, { ID: '01-001', name: '[[Mill]]<ref>Of 1900</ref>', photo: 'B.jpg' })]
  const plan = planSet(given({ rows: noted }), {
    targets: noted,
    field: 'photo',
    value: 'A.jpg',
    onlyEmpty: false
  })
  expect(plan.replaced.map(pair => pair.name)).toEqual(['Mill'])
})
