import { describe, expect, test } from 'vitest'

import { applyChanges, type Change, type Source } from './change.ts'
import { readPage, valueOf, type Page } from './page.ts'
import { reapply } from './reapply.ts'

const T = { row: ['Row'], header: ['Head'] }
const ids = ['ID']
const source: Source = { kind: 'person' }
const page = (text: string): Page => readPage(text, T)
const row = (id: string, name = 'n', more = ''): string => `{{Row|ID=${id}|name=${name}${more}}}\n`

const set = (p: Page, at: number, field: string, to: string): Change => ({
  kind: 'set', row: at, field, from: valueOf(p.rows[at]!, field), to, source
})
const del = (at: number): Change => ({ kind: 'delete', row: at, source })
const move = (at: number, after: number | null, table = 0): Change => ({
  kind: 'move', row: at, after, table, source
})
const add = (after: number | null, id: string, table = 0): Change => ({
  kind: 'add', after, table, values: [['ID', id]], source
})

/** The changes made on `before`, reapplied to `after`. */
function over(before: string, after: string, make: (p: Page) => Change[], idFields = ids) {
  const old = page(before)
  const fresh = page(after)
  const changes = make(old)
  const result = reapply(old, fresh, changes, idFields)
  const text = (): string => applyChanges(fresh, result.changes, { rowTemplate: 'Row', order: [] })
  return { ...result, made: changes, text }
}

const two = row('1', 'a') + row('2', 'b')

describe('set', () => {
  test('follows its row when rows are added above it', () => {
    const r = over(two, row('0') + two, p => [set(p, 1, 'name', 'z')])
    expect(r.conflicts).toEqual([])
    expect(r.changes).toEqual([{ ...r.made[0], row: 2 }])
    expect(r.text()).toBe(row('0') + row('1', 'a') + row('2', 'z'))
  })

  test('another field changed by somebody else is no conflict', () => {
    const r = over(two, row('1', 'a') + row('2', 'b', '|x=theirs'), p => [set(p, 1, 'name', 'z')])
    expect(r.conflicts).toEqual([])
    expect(r.text()).toBe(row('1', 'a') + row('2', 'z', '|x=theirs'))
  })

  test('the same field changed to another value is a conflict', () => {
    const r = over(two, row('1', 'theirs') + row('2', 'b'), p => [set(p, 0, 'name', 'z')])
    expect(r.changes).toEqual([])
    expect(r.conflicts).toEqual([{ change: r.made[0], now: 'theirs', reason: 'value' }])
  })

  test('the same field already at the wanted value drops the change', () => {
    const r = over(two, row('1', 'z') + row('2', 'b'), p => [set(p, 0, 'name', ' z\n')])
    expect(r).toMatchObject({ changes: [], conflicts: [] })
  })

  test('of the sets of one field the last counts', () => {
    const r = over(two, two, p => [set(p, 0, 'name', 'z'), set(p, 0, 'name', 'a')])
    expect(r).toMatchObject({ changes: [], conflicts: [] })
    expect(r.text()).toBe(two)
  })

  test('of an id field follows the row by its old id', () => {
    const r = over(two, row('0') + two, p => [set(p, 0, 'ID', '9'), set(p, 0, 'name', 'z')])
    expect(r.conflicts).toEqual([])
    expect(r.text()).toBe(row('0') + row('9', 'z') + row('2', 'b'))
  })

  test('of a row that is gone is a conflict', () => {
    const r = over(two, row('1', 'a'), p => [set(p, 1, 'name', 'z')])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'row-gone' }])
  })

  test('of a row that has a problem now is a conflict', () => {
    const r = over(two, row('1', 'a') + row('2', 'b', '|text'), p => [set(p, 1, 'name', 'z'), del(1)])
    expect(r.changes).toEqual([])
    expect(r.conflicts.map(c => c.reason)).toEqual(['row-gone', 'row-gone'])
  })
})

describe('rows with one id', () => {
  const twins = row('1', 'a') + row('1', 'b')

  test('the one whose other values agree is taken', () => {
    const r = over(twins, row('1', 'b') + row('1', 'a', '|x=theirs'), p => [set(p, 0, 'name', 'z')])
    expect(r.conflicts).toEqual([])
    expect(r.changes).toMatchObject([{ row: 1 }])
  })

  test('which-row when both agree equally', () => {
    const r = over(row('1', 'a'), row('1', 'c') + row('1', 'd'), p => [set(p, 0, 'name', 'z'), del(0)])
    expect(r.changes).toEqual([])
    expect(r.conflicts.map(c => c.reason)).toEqual(['which-row', 'which-row'])
  })

  test('which-row when two rows of the old page claim one', () => {
    const r = over(twins, row('1', 'c'), p => [set(p, 0, 'name', 'z'), del(1)])
    expect(r.conflicts.map(c => c.reason)).toEqual(['which-row', 'which-row'])
  })

  test('a delete is not dropped when the only likeness of its row is in doubt', () => {
    const old = row('1', 'a', '|x=p') + row('1', 'b')
    const r = over(old, row('1', 'a', '|x=q') + row('1', 'a', '|x=r'), () => [del(1)])
    expect(r.conflicts.map(c => c.reason)).toEqual(['which-row'])
  })

  test('two rows never land on one', () => {
    const r = over(twins, row('1', 'b'), p => [set(p, 0, 'name', 'z'), set(p, 1, 'name', 'y')])
    expect(r.changes).toMatchObject([{ row: 0, to: 'y' }])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'row-gone' }])
  })

  test('the ids of every id field count', () => {
    const a = '{{Row|ID=1|k=x|name=a}}\n{{Row|ID=1|k=y|name=a}}\n'
    const b = '{{Row|ID=1|k=y|name=a}}\n{{Row|ID=1|k=x|name=a}}\n'
    const r = over(a, b, p => [set(p, 0, 'name', 'z')], ['ID', 'k'])
    expect(r.changes).toMatchObject([{ row: 1 }])
  })
})

describe('rows without an id', () => {
  const bare = '{{Row|name=a}}\n{{Row|name=b}}\n'

  test('are found by all their values', () => {
    const r = over(bare, '{{Row|name=b|x=}}\n{{Row|name=a}}\n', p => [set(p, 1, 'name', 'z')])
    expect(r.changes).toMatchObject([{ row: 0 }])
  })

  test('are gone when any value differs', () => {
    const r = over(bare, '{{Row|name=a}}\n{{Row|name=b|x=1}}\n', p => [set(p, 1, 'name', 'z')])
    expect(r.conflicts.map(c => c.reason)).toEqual(['row-gone'])
  })

  test('are not told apart when several fit', () => {
    const r = over(bare, bare + '{{Row|name=b}}\n', p => [set(p, 1, 'name', 'z')])
    expect(r.conflicts.map(c => c.reason)).toEqual(['which-row'])
  })
})

describe('delete and move', () => {
  test('a delete follows its row', () => {
    const r = over(two, row('0') + two, () => [del(1)])
    expect(r.text()).toBe(row('0') + row('1', 'a'))
  })

  test('a delete of a row changed meanwhile is a conflict', () => {
    const r = over(two, row('1', 'a') + row('2', 'b', '|x=theirs'), () => [del(1)])
    expect(r.changes).toEqual([])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'value' }])
  })

  test('a delete of a row already gone is dropped', () => {
    const r = over(two, row('1', 'a'), () => [del(1)])
    expect(r).toMatchObject({ changes: [], conflicts: [] })
  })

  test('a move follows its row and the one it goes after', () => {
    const r = over(two, row('0') + two, () => [move(0, 1)])
    expect(r.conflicts).toEqual([])
    expect(r.text()).toBe(row('0') + row('2', 'b') + row('1', 'a'))
  })

  test('a move of a row gone, or after one, is a conflict', () => {
    const r = over(two, row('1', 'a'), () => [move(1, null), move(0, 1)])
    expect(r.conflicts.map(c => c.reason)).toEqual(['row-gone', 'row-gone'])
  })
})

describe('add', () => {
  test('after its row', () => {
    const r = over(two, row('0') + two, () => [add(0, '3')])
    expect(r.changes).toMatchObject([{ after: 1, table: 0 }])
  })

  test('after a row that is gone, or cannot be told', () => {
    const r = over(two, row('1', 'c') + row('1', 'd'), () => [add(1, '3'), add(0, '4')])
    expect(r.conflicts.map(c => c.reason)).toEqual(['row-gone', 'which-row'])
  })

  test('of an id that now exists is a conflict with that id', () => {
    const r = over(two, two + row('3'), () => [add(0, '3')])
    expect(r.changes).toEqual([])
    expect(r.conflicts).toEqual([{ change: r.made[0], now: '3', reason: 'value' }])
  })

  test('of an id that the page had already is kept', () => {
    const r = over(two, two, () => [add(0, '2'), add(0, '')])
    expect(r.conflicts).toEqual([])
    expect(r.changes).toHaveLength(2)
  })
})

describe('tables', () => {
  const tables = '== A ==\n{{Head}}\n== B ==\n{{Head}}\n' + row('1') + '== B ==\n{{Head}}\n'

  test('are found by their heading and order', () => {
    const more = '== New ==\n{{Head}}\n' + tables
    const r = over(tables, more, () => [add(null, '2', 2), move(0, null, 0)])
    expect(r.conflicts).toEqual([])
    expect(r.changes).toMatchObject([{ table: 3 }, { table: 1, row: 0 }])
  })

  test('missing is row-gone', () => {
    const r = over(tables, '== A ==\n{{Head}}\n== B ==\n{{Head}}\n' + row('1'), () => [add(null, '2', 2)])
    expect(r.conflicts.map(c => c.reason)).toEqual(['row-gone'])
  })

  test('is that of the row followed', () => {
    const after = '== A ==\n{{Head}}\n' + row('1') + '== B ==\n{{Head}}\n'
    const r = over(tables, after, () => [add(0, '2', 1)])
    expect(r.changes).toMatchObject([{ after: 0, table: 0 }])
  })
})

test('the order of the changes is kept', () => {
  const r = over(two, row('0') + two, p => [del(1), add(0, '3'), set(p, 0, 'name', 'z')])
  expect(r.changes.map(c => c.kind)).toEqual(['delete', 'add', 'set'])
})
