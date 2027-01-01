import { describe, expect, test } from 'vitest'

import { layoutOf, listConfig } from '../../config/lists.ts'
import type { Change } from '../wikitext/change.ts'
import { readPage } from '../wikitext/page.ts'
import { reapplyGroups } from './carry.ts'
import { settle, withChange, type Choice, type State } from './conflicts.ts'
import type { Entry, Sheet } from './rows.ts'

const sheet: Sheet = {
  page: readPage('{{Head}}\n{{Row|n=a}}\n{{Row|n=b}}\n', { row: ['Row'], header: ['Head'] }),
  first: 0
}
const source = { kind: 'data', name: 'register' } as const

test('a change made later takes the place of those it undoes, and keeps its source', () => {
  const made: Parameters<typeof withChange>[2][] = [
    { kind: 'set', row: 0, field: 'n', from: 'a', to: 'x', source },
    { kind: 'move', row: 0, after: 1, table: 0, source },
    { kind: 'move', row: 0, after: null, table: 0, source },
    { kind: 'add', after: 0, table: 0, values: [], source }
  ]
  const entries = made.reduce<Entry[]>(
    (list, change) => withChange(sheet, list, change, [], () => 7),
    []
  )
  expect(entries.map(entry => entry.change)).toEqual([made[0], made[2], made[3]])
  const removal = { kind: 'delete', row: 0, source } as const
  expect(withChange(sheet, entries, removal, [], () => 8).map(e => e.change)).toEqual([
    made[3],
    removal
  ])
})

describe('a row that was not found for sure', () => {
  const config = listConfig(
    {
      country: 'xx',
      lang: 'en',
      project: 'wikipedia',
      rowTemplate: 'Row',
      headerTemplate: 'Head',
      primkey: 'id',
      fields: [{ source: 'ID', dest: 'id' }, { source: 'name' }, { source: 'street' }]
    },
    {}
  )
  // Ids of one form, so that rows with the same id are not taken for rows without one.
  const settings = { ...config, idPattern: '^[0-9]+$' }
  const written = layoutOf(settings)
  const row = (id: string, name: string, street: string, more = ''): string =>
    `{{Row|ID=${id}|name=${name}|street=${street}${more}}}\n`
  const church = row('1', 'Church', 'A')
  const park = row('3', 'Park', 'P')
  const listOf = (...rows: string[]): string => `{{Head}}\n${rows.join('')}`
  const before = listOf(church, row('2', 'Mill', 'S'), park)
  /** Renamed, renumbered and moved to another street: only its place tells that it may be it. */
  const renamed = listOf(church, row('9', 'Barn', 'T'), park)
  const broken = listOf(church, row('9', 'Barn', 'T', '|street=U'), park)
  const two = listOf(
    church,
    row('2', 'Mill', 'S'),
    row('2', 'Mill', 'S'),
    park
  )

  const read = (text: string) => readPage(text, settings.templates)
  const set = (field: string, from: string, to: string): Change => ({
    kind: 'set',
    row: 1,
    field,
    from,
    to,
    source: { kind: 'person' }
  })
  const rename = set('name', 'Mill', 'Windmill')
  const readdress = set('street', 'S', 'R')
  const move: Change = {
    kind: 'move',
    row: 1,
    after: null,
    table: 0,
    source: { kind: 'person' }
  }

  /** What a reading of `newer` makes of changes made on `before`. */
  function reading(newer: string, changes: Change[]) {
    let key = 100
    const newKey = (): number => key++
    const sheet: Sheet = { page: read(newer), first: 0 }
    const carried = [{ revision: 1, old: read(before), changes, between: [] }]
    const state: State = reapplyGroups(sheet, carried, settings, written, newKey)
    const answer = (state: State, at: number, side: 'mine' | 'theirs', choice?: Choice) =>
      settle(sheet, state, state.pending[at]!.conflict, side, choice, written, newKey)
    return { state, answer }
  }
  const made = (state: State | undefined) => state?.entries.map(entry => entry.change)

  test('is asked for among the rows that it may be, and the set is made on the chosen', () => {
    const { state, answer } = reading(listOf(church, row('9', 'Barn', 'S'), park), [readdress])
    expect(state.pending[0]!.conflict).toMatchObject({ reason: 'which-row', candidates: [1] })
    const needs = { resolution: { kind: 'needs-row', candidates: [1] } }
    expect(answer(state, 0, 'mine')).toEqual(needs)
    expect(answer(state, 0, 'mine', { row: 2 })).toEqual(needs)
    const { resolution, next } = answer(state, 0, 'mine', { row: 1 })
    expect(resolution).toEqual({ kind: 'done' })
    expect(made(next)).toMatchObject([{ kind: 'set', row: 1, from: 'S', to: 'R' }])
    expect(next!.pending).toEqual([])
  })

  test('that holds another value is asked about that before the set is made', () => {
    const { state, answer } = reading(renamed, [rename])
    const { resolution, next } = answer(state, 0, 'mine', { row: 1 })
    expect(resolution).toEqual({ kind: 'done', stayed: [rename] })
    expect(made(next)).toEqual([])
    expect(next!.pending.map(p => p.conflict)).toMatchObject([
      { change: rename, reason: 'value', row: 1, now: 'Barn', mine: { row: 1, from: 'Barn' } }
    ])
    const insisted = answer(next!, 0, 'mine')
    expect(insisted.resolution).toEqual({ kind: 'done' })
    expect(made(insisted.next)).toMatchObject([{ row: 1, from: 'Barn', to: 'Windmill' }])
  })

  test('is dropped by theirs with every change of it', () => {
    const { state, answer } = reading(renamed, [rename, move, readdress])
    const { next } = answer(state, 0, 'theirs')
    expect(next).toEqual({ entries: [], pending: [] })
  })

  test('keeps a change that the page would refuse, and makes the rest', () => {
    const barred = set('street', 'S', 'a|b')
    const newer = listOf(church, row('9', 'Windmill', 'S'), park)
    const { state, answer } = reading(newer, [rename, barred])
    const { resolution, next } = answer(state, 0, 'mine', { row: 1 })
    expect(resolution).toEqual({ kind: 'done', stayed: [barred] })
    expect(next!.pending).toEqual([state.pending[1]])
    // Asked about by itself, the refusal is the answer.
    expect(answer(next!, 0, 'mine', { row: 1 }).resolution).toEqual({
      kind: 'refused',
      reason: 'value'
    })
  })

  test('keeps a set of an id that another row has as id-taken', () => {
    const newId = set('ID', '2', '3')
    const { state, answer } = reading(two, [rename, newId])
    const { resolution, next } = answer(state, 0, 'mine', { row: 1 })
    expect(resolution).toEqual({ kind: 'done', stayed: [newId] })
    expect(made(next)).toMatchObject([{ field: 'name' }])
    expect(next!.pending.map(p => p.conflict)).toMatchObject([
      { change: newId, reason: 'id-taken', now: '3', row: 1, mine: { row: 1, from: '2' } }
    ])
  })

  test('takes an id for taken though a comment stands by it', () => {
    const newer = two.replace('ID=3', 'ID=3<!-- kept -->')
    const { state, answer } = reading(newer, [rename, set('ID', '2', '3')])
    expect(answer(state, 0, 'mine', { row: 1 }).next!.pending.map(p => p.conflict.reason)).toEqual([
      'id-taken'
    ])
  })

  test('cannot be insisted on where no row may be it', () => {
    const { state, answer } = reading(listOf(church, park), [rename])
    expect(state.pending[0]!.conflict.candidates).toBeUndefined()
    expect(answer(state, 0, 'mine', { row: 1 })).toEqual({ resolution: { kind: 'impossible' } })
  })

  test('is to be mended first where the chosen row is broken', () => {
    const { state, answer } = reading(broken, [rename, readdress])
    expect(answer(state, 0, 'mine', { row: 1 })).toEqual({
      resolution: { kind: 'needs-mending', row: 1 }
    })
    // Once the row is sound, the same answer goes through.
    const mended = reading(renamed, [rename, readdress])
    const { resolution, next } = mended.answer(mended.state, 0, 'mine', { row: 1 })
    // The row is chosen; it holds other values than the person saw, which are asked about.
    expect(resolution).toEqual({ kind: 'done', stayed: [rename, readdress] })
    expect(next!.pending.map(p => p.conflict)).toMatchObject([
      { reason: 'value', now: 'Barn' },
      { reason: 'value', now: 'T' }
    ])
  })

  test.each([
    ['like none but one', listOf(church, row('9', 'Mill', 'S'), park), 'which-row', 1],
    ['one of two', two, 'which-row', 2]
  ])('is asked for once for all its changes: %s', (_, newer, reason, at) => {
    const { state, answer } = reading(newer, [rename, readdress])
    expect(state.pending.map(p => p.conflict.reason)).toEqual([reason, reason])
    const { resolution, next } = answer(state, 1, 'mine', { row: at })
    expect(resolution).toEqual({ kind: 'done' })
    expect(next!.pending).toEqual([])
    expect(made(next)).toMatchObject([
      { row: at, to: 'Windmill' },
      { row: at, to: 'R' }
    ])
  })

  test('and not found at all is chosen once, and every value of it asked about', () => {
    const { state, answer } = reading(renamed, [rename, readdress])
    expect(state.pending.map(p => p.conflict.reason)).toEqual(['row-gone', 'row-gone'])
    const { next } = answer(state, 1, 'mine', { row: 1 })
    expect(next!.pending.map(p => p.conflict)).toMatchObject([
      { reason: 'value', row: 1, now: 'Barn' },
      { reason: 'value', row: 1, now: 'T' }
    ])
  })

  test('and moved is then asked for its place, its other changes being made', () => {
    const newer = listOf(church, row('9', 'Barn', 'S'), park)
    const { state, answer } = reading(newer, [move, readdress])
    const first = answer(state, 0, 'mine', { row: 1 })
    expect(first.resolution).toEqual({ kind: 'needs-place', tables: [0] })
    expect(made(first.next)).toMatchObject([{ kind: 'set', row: 1 }])
    expect(first.next!.pending.map(p => p.conflict)).toMatchObject([
      { reason: 'which-section', row: 1 }
    ])
    // Chosen for the set, the row is not asked for again by the move.
    const second = answer(state, 1, 'mine', { row: 1 })
    expect(second.resolution).toEqual({ kind: 'done' })
    expect(second.next!.pending.map(p => p.conflict)).toMatchObject([
      { reason: 'which-section', row: 1 }
    ])
    const placed = answer(second.next!, 0, 'mine', { after: null, table: 0 })
    expect(made(placed.next)).toMatchObject([{ kind: 'set' }, { kind: 'move', row: 1 }])
  })

  test('and removed meanwhile drops all its changes', () => {
    const { state, answer } = reading(renamed, [rename, move])
    const removal: Change = { kind: 'delete', row: 1, source: { kind: 'person' } }
    const removed = { ...state, entries: [{ change: removal }] }
    const { resolution, next } = answer(removed, 0, 'mine', { row: 1 })
    expect(resolution).toEqual({ kind: 'removed' })
    expect(next).toEqual({ entries: removed.entries, pending: [] })
  })
})
