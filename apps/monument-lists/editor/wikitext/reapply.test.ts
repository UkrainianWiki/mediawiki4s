import { describe, expect, test } from 'vitest'

import { applyChanges, takesAt, type Change, type Source } from './change.ts'
import { readPage, valueOf, type Page } from './page.ts'
import { unchangeable, workDone } from './follow.ts'
import { reapply, type Conflict, type RowRules } from './reapply.ts'

const T = { row: ['Row'], header: ['Head'] }
const ids = ['ID']
const plain: RowRules = { idFields: ids, commonFields: [] }
const source: Source = { kind: 'person' }
const page = (text: string): Page => readPage(text, T)
const row = (id: string, name = 'n', more = ''): string => `{{Row|ID=${id}|name=${name}${more}}}\n`

const set = (p: Page, at: number, field: string, to: string): Change => ({
  kind: 'set', row: at, field, from: valueOf(p.rows[at]!, field), to, source
})
const del = (at: number): Change => ({ kind: 'delete', row: at, source })
type Place = number | 'start' | null
const move = (at: number, after: Place, table = 0): Change => ({
  kind: 'move', row: at, after, table, source
})
const add = (after: Place, id: string, table = 0): Change => ({
  kind: 'add', after, table, values: [['ID', id]], source
})

/** The changes made on `before`, reapplied to `after`, with the versions saved in between. */
function over(
  before: string,
  after: string,
  make: (p: Page) => Change[],
  idFields = ids,
  between: string[] = []
) {
  const old = page(before)
  const fresh = page(after)
  const changes = make(old)
  const result = reapply(old, fresh, changes, { idFields, commonFields: [] }, between.map(page))
  const text = (): string => applyChanges(fresh, result.changes, { rowTemplate: 'Row', order: [] })
  return { ...result, made: changes, text, fresh }
}

const two = row('1', 'a') + row('2', 'b')
// With a field that stays, so that a new name does not leave the row in doubt.
const keep = (id: string, name: string): string => row(id, name, '|k=1')
const kept = keep('1', 'a') + keep('2', 'b')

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
    const r = over(kept, keep('1', 'theirs') + keep('2', 'b'), p => [set(p, 0, 'name', 'z')])
    expect(r.changes).toEqual([])
    const mine = { ...r.made[0], from: 'theirs' }
    expect(r.conflicts).toEqual([{ change: r.made[0], now: 'theirs', row: 0, reason: 'value', mine }])
  })

  test('the same field already at the wanted value drops the change', () => {
    const r = over(kept, keep('1', 'z') + keep('2', 'b'), p => [set(p, 0, 'name', ' z\n')])
    expect(r).toMatchObject({ changes: [], conflicts: [] })
  })

  test('of the sets of one field the last counts', () => {
    const r = over(two, row('0') + two, p => [set(p, 0, 'name', 'z'), set(p, 0, 'name', 'a')])
    expect(r).toMatchObject({ changes: [], conflicts: [] })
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
    expect(r.conflicts.map(c => c.reason)).toEqual(['row-broken', 'row-broken'])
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
    const r = over(row('1', 'a'), row('1', 'c') + row('1', 'd'), p => [set(p, 0, 'x', 'z'), del(0)])
    expect(r.changes).toEqual([])
    expect(r.conflicts.map(c => [c.reason, c.candidates])).toEqual([
      ['which-row', [0, 1]],
      ['which-row', [0, 1]]
    ])
  })

  test('which-row too when none of them holds the field as it was', () => {
    const r = over(row('1', 'a'), row('1', 'c') + row('1', 'd'), p => [set(p, 0, 'name', 'z')])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'which-row', candidates: [0, 1] }])
  })

  test('which-row when two rows of the old page claim one', () => {
    const r = over(twins, row('1', 'c'), p => [set(p, 0, 'x', 'z'), del(1)])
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
    expect(r.conflicts).toEqual([{ change: r.made[0], row: 1, reason: 'value', mine: r.made[0] }])
  })

  test('a delete of a row that is not found is never dropped', () => {
    const bare = '{{Row|name=a|k=1}}\n'
    for (const [before, after, at, offered] of [
      [two, row('1', 'a'), 1, {}],
      // The row with its name is told of, not taken for it.
      [bare, '{{Row|name=a|k=2}}\n', 0, { candidates: [0] }]
    ] as const) {
      const r = over(before, after, () => [del(at)])
      expect(r.changes).toEqual([])
      expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'row-gone', ...offered }])
    }
  })

  test('a move follows its row and the one it goes after', () => {
    const r = over(two, row('0') + two, () => [move(0, 1)])
    expect(r.conflicts).toEqual([])
    expect(r.text()).toBe(row('0') + row('2', 'b') + row('1', 'a'))
  })

  test('a move of a row gone, or after one, is a conflict', () => {
    const r = over(two, row('1', 'a'), () => [move(1, null), move(0, 1)])
    expect(r.conflicts.map(c => c.reason)).toEqual(['row-gone', 'which-section'])
  })
})

describe('add', () => {
  test('after its row', () => {
    const r = over(two, row('0') + two, () => [add(0, '3')])
    expect(r.changes).toMatchObject([{ after: 1, table: 0 }])
  })

  test('after a row that is gone, or cannot be told', () => {
    const r = over(two, row('1', 'c') + row('1', 'd'), () => [add(1, '3'), add(0, '4')])
    expect(r.conflicts.map(c => c.reason)).toEqual(['which-section', 'which-section'])
  })

  test('of an id that now exists is a conflict with that id', () => {
    const r = over(two, two + row('3'), () => [add(0, '3')])
    expect(r.changes).toEqual([])
    const mine = { ...r.made[0], after: 0 }
    expect(r.conflicts).toEqual([{ change: r.made[0], now: '3', reason: 'id-taken', mine }])
  })

  test('of an id that the page had already is kept', () => {
    const r = over(two, row('0') + two, () => [add(0, '2'), add(0, '')])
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

  test('missing: every table of the page is offered', () => {
    const after = '== C ==\n{{Head}}\n== D ==\n{{Head}}\n' + row('1')
    const r = over(tables, after, () => [add(null, '2', 2)])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'which-section', tables: [0, 1] }])
  })

  test('that may be one of several: those with its heading are offered', () => {
    const before = '== A ==\n{{Head}}\n== B ==\n{{Head}}\n'
    const after = '== B ==\n{{Head}}\n== A ==\n{{Head}}\n== B ==\n{{Head}}\n'
    const r = over(before, after, () => [add('start', '2', 1)])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'which-section', tables: [0, 2] }])
  })

  test('is row-gone where the page has no table left', () => {
    const r = over(tables, 'no list here\n', () => [add(null, '2', 2)])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'row-gone' }])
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

describe('a doubtful pairing is a question, never taken', () => {
  const monument = (id: string, name: string, city = 'P', more = ''): string =>
    `{{Row|ID=${id}|name=${name}|city=${city}|photo=${more}}}\n`
  const church = monument('1', 'church')
  const mill = monument('2', 'mill')
  const photo = (at: number) => (p: Page) => [set(p, at, 'photo', 'x.jpg')]
  const asked = (before: string, after: string, make: (p: Page) => Change[]): string[] => {
    const r = over(before, after, make)
    expect(r.changes).toEqual([])
    return r.conflicts.map(c => c.reason)
  }

  test('ids swapped', () =>
    expect(asked(church + mill, monument('2', 'church') + monument('1', 'mill'), photo(0))).toEqual([
      'which-row'
    ]))

  test('ids shifted after a row was inserted', () => {
    const after = monument('1', 'bridge') + monument('2', 'church') + monument('3', 'mill')
    const make = (p: Page): Change[] => [...photo(0)(p), ...photo(1)(p)]
    expect(asked(church + mill, after, make)).toEqual(['which-row', 'which-row'])
  })

  test('a shared id that another row got', () => {
    const sn = (name: string, year: string, city = 'P'): string =>
      `{{Row|ID=S/N|name=${name}|city=${city}|year=${year}|photo=}}\n`
    const before = sn('church', '1700') + sn('mill', '1800', 'Q')
    expect(asked(before, sn('bridge', '1900') + sn('mill', '1800', 'Q'), photo(0))).toEqual([
      'which-row'
    ])
  })

  test('a duplicate id corrected while its twin is edited', () => {
    const before = church + monument('1', 'mill', 'Q')
    const after = monument('3', 'church') + monument('1', 'watermill')
    expect(asked(before, after, photo(0))).toEqual(['which-row'])
  })

  test('a row with a problem now, beside a sound one with its id', () => {
    const after = monument('1', 'church', 'P', '|text') + monument('1', 'mill')
    expect(asked(church, after, photo(0))).toEqual(['which-row'])
  })

  test('another row of the old page took the id of a deleted one', () =>
    expect(asked(church + mill, monument('1', 'mill'), photo(0))).toEqual(['which-row']))

  test('no filled value shared', () =>
    expect(asked(church, monument('1', 'bridge', 'Q'), photo(0))).toEqual(['which-row']))

  const filled = (values: string): string =>
    `{{Row|ID=1|${[...values].map((value, i) => `f${i}=${value}`).join('|')}|photo=}}\n`

  test.each([
    ['abcd', 'axyz'],
    ['abcdef', 'abwxyz']
  ])('a third or less of four or more filled values left: %s to %s', (before, after) =>
    expect(asked(filled(before), filled(after), photo(0))).toEqual(['which-row'])
  )

  test.each([
    ['abcd', 'abyz'],
    ['abc', 'ayz'],
    ['abcdefg', 'abcwxyz']
  ])('but more than a third, or of three, is followed: %s to %s', (before, after) => {
    const r = over(filled(before), filled(after), photo(0))
    expect(r.changes).toHaveLength(1)
  })

  test('but an edit of one or two fields under an id of its own is followed', () => {
    const before = '{{Row|ID=1|name=a|city=P|year=1|photo=}}\n{{Row|ID=2|name=b|city=P|year=2|photo=}}\n'
    const r = over(before, before.replace('name=a', 'name=c').replace('year=1', 'year=3'), photo(0))
    expect(r.conflicts).toEqual([])
    expect(r.changes).toMatchObject([{ row: 0 }])
  })

  test('and so is a row with an id alone', () => {
    const r = over('{{Row|ID=1}}\n', '{{Row|ID=1|name=a}}\n', photo(0))
    expect(r.changes).toHaveLength(1)
  })
})

describe('an add or a move to the end of a table, when the headings changed', () => {
  const table = (...rows: string[]): string => '== A ==\n{{Head}}\n' + rows.map(id => row(id)).join('')

  test('goes to the table that holds its rows', () => {
    const r = over(table('1'), table('5') + table('1'), () => [add(null, '2')])
    expect(r.conflicts).toEqual([])
    expect(r.changes).toMatchObject([{ table: 1 }])
    const gone = over(table('1') + table('2') + table('3'), table('2') + table('3'), () => [
      add(null, '4', 1),
      move(0, null, 2)
    ])
    expect(gone.changes).toMatchObject([{ table: 0 }])
  })

  test.each([
    ['they are spread over two', table('1', '2'), table('1') + table('2'), 0],
    ['it had none', table() + table('1'), table('1'), 0],
    ['none is followed', table('1'), table('5') + table('6'), 0],
    ['that in its place holds only rows of another', table('1') + table('2'), table('2') + table('5'), 0],
    [
      'its rows may stand in another, and an empty one in its place',
      table() + '{{Row|ID=1|name=a}}\n' + table() + '{{Row|ID=3|name=b}}\n' + table(),
      table() + '{{Row|ID=1|name=b}}\n' + table() + table(),
      1
    ],
    [
      'that in its place holds rows that may be those of another',
      table() + table() + '{{Row|ID=2|name=a}}\n{{Row|ID=3|name=b}}\n',
      table() + '{{Row|ID=1|name=a}}\n{{Row|ID=2|name=b}}\n' + table() + '{{Row|ID=3|name=c}}\n',
      0
    ],
    ['they went to another table of the same number', table('1') + table('2'), table('3') + table('1'), 0]
  ])('is which-section when %s', (_, before, after, at) => {
    const r = over(before, after, () => [add(null, '9', at)])
    expect(r.conflicts.map(c => c.reason)).toEqual(['which-section'])
  })
})

describe('an id that now exists', () => {
  const part = (id: string, k: string, name: string, address: string, more = 'city=P|type=T') =>
    `{{Row|ID=${id}|k=${k}|name=${name}|address=${address}|${more}}}\n`
  const pair = ['ID', 'k']

  test('is seen with the other parts of the id as the row has them now', () => {
    const before = part('1', 'x', 'A', 'a')
    const corrected = part('9', 'x', 'A', 'a')
    const other = part('9', 'y', 'B', 'b', 'city=Q|type=U')
    const after = part('9', 'x', 'A2', 'a2') + other
    const r = over(before, after, p => [set(p, 0, 'k', 'y')], pair, [corrected])
    expect(r.changes).toEqual([])
    expect(r.conflicts).toMatchObject([{ reason: 'id-taken', now: '9 y', row: 0 }])
  })

  const taken = part('7', 'x', 'B', 'b') + part('7', 'x', 'C', 'c')
  const mine = part('1', 'x', 'A', 'a')

  test('is taken though two rows were just added with it, where there is no pattern', () => {
    const r = over(mine, mine + taken, p => [set(p, 0, 'ID', '7')], pair)
    expect(r.changes).toEqual([])
    expect(r.conflicts).toMatchObject([{ reason: 'id-taken', now: '7 x' }])
  })

  test('is taken though it stood twice in between, where there is no pattern', () => {
    const after = mine + part('7', 'x', 'B', 'b')
    const r = over(mine, after, p => [set(p, 0, 'ID', '7')], pair, [mine + taken])
    expect(r.changes).toEqual([])
    expect(r.conflicts).toMatchObject([{ reason: 'id-taken', now: '7 x' }])
  })

  test('is nobody’s where two rows of the old page had it and there is no pattern', () => {
    const before = mine + taken
    const make: Change = { kind: 'add', after: 0, table: 0, values: [['ID', '7'], ['k', 'x']], source }
    const r = over(before, before + part('7', 'x', 'D', 'd'), () => [make], pair)
    expect(r.conflicts).toEqual([])
  })

  test('held by a row that stays is not given, by the parts as the person saw them', () => {
    const before = part('1', 'x', 'A', 'a') + part('2', 'x', 'B', 'b')
    const after = part('1', 'x', 'A', 'a theirs') + part('2', 'z', 'B', 'b')
    const r = over(before, after, p => [del(0), set(p, 1, 'ID', '1')], pair)
    expect(r.changes).toEqual([])
    expect(r.conflicts.map(c => [c.reason, c.because])).toEqual([
      ['value', undefined],
      ['value', r.made[0]]
    ])
  })

  test('is not set on another row', () => {
    const r = over(two, two + row('3', 'c'), p => [set(p, 0, 'ID', '3')])
    expect(r.changes).toEqual([])
    expect(r.conflicts).toEqual([{ change: r.made[0], now: '3', row: 0, reason: 'id-taken', mine: r.made[0] }])
  })

  test('that the page had already is set', () => {
    const r = over(two, row('0') + two, p => [set(p, 0, 'ID', '2')])
    expect(r.changes).toMatchObject([{ row: 1 }])
  })
})

describe('an id set that conflicts holds what relies on the id it was to free', () => {
  const before = kept + keep('3', 'c')
  const added = before + keep('9', 'z')

  test('a set and an add of that id', () => {
    const r = over(before, added, p => [set(p, 1, 'ID', '9'), set(p, 0, 'ID', '2'), add(null, '2'), set(p, 2, 'name', 'y')])
    expect(r.changes).toMatchObject([{ row: 2, to: 'y' }])
    expect(r.conflicts.map(c => [r.made.indexOf(c.change), c.reason])).toEqual([
      [0, 'id-taken'],
      [1, 'id-taken'],
      [2, 'id-taken']
    ])
    expect(r.conflicts.map(c => [c.because && r.made.indexOf(c.because), c.row])).toEqual([
      [undefined, 1],
      [0, 0],
      [0, undefined]
    ])
  })

  test('chains included, whatever their order', () => {
    const r = over(before, added, p => [set(p, 2, 'ID', '1'), set(p, 0, 'ID', '2'), set(p, 1, 'ID', '9')])
    expect(r.changes).toEqual([])
    expect(r.conflicts).toHaveLength(3)
  })

  test('also when it was to clear the id, or its row is gone', () => {
    const cleared = over(before, keep('1', 'a') + keep('3', 'c'), p => [set(p, 1, 'ID', ''), set(p, 0, 'ID', '2')])
    expect(cleared.conflicts.map(c => c.reason)).toEqual(['row-gone', 'row-gone'])
  })

  test('but not when it applies', () => {
    const r = over(before, before + keep('8', 'z'), p => [set(p, 1, 'ID', '9'), set(p, 0, 'ID', '2')])
    expect(r.conflicts).toEqual([])
    expect(r.changes).toHaveLength(2)
  })
})

describe('a delete that conflicts holds what goes with it', () => {
  test('the changes of its row, and what brings its id', () => {
    const before = kept + keep('3', 'c')
    const after = keep('1', 'theirs') + keep('2', 'b') + keep('3', 'c')
    const r = over(before, after, p => [
      set(p, 0, 'name', 'z'),
      del(0),
      add(1, '1'),
      set(p, 2, 'ID', '1'),
      set(p, 1, 'name', 'y')
    ])
    expect(r.changes).toMatchObject([{ row: 1, to: 'y' }])
    expect(r.conflicts.map(c => [r.made.indexOf(c.change), c.reason])).toEqual([
      [0, 'value'],
      [1, 'value'],
      [2, 'value'],
      [3, 'value']
    ])
  })

  test('also when its row is gone', () => {
    const r = over(two, row('2', 'b'), () => [del(0), add(null, '1')])
    expect(r.conflicts.map(c => c.reason)).toEqual(['row-gone', 'row-gone'])
  })
})

describe('a row that stands in another', () => {
  const nested = row('1', 'a') + `{{Row|ID=2|name=b|x=${row('3', 'c').trim()}}}\n`

  test('is row-broken, and the rest is applied', () => {
    const before = two + row('3', 'c')
    const r = over(before, nested, p => [set(p, 1, 'name', 'y'), set(p, 2, 'name', 'z'), set(p, 0, 'name', 'x')])
    expect(r.conflicts.map(c => c.reason)).toEqual(['row-broken', 'row-broken'])
    expect(() => r.text()).not.toThrow()
  })

  test('is not added after at the end of its table', () => {
    const r = over(two, nested, () => [add(null, '9')])
    expect(r.conflicts.map(c => c.reason)).toEqual(['row-gone'])
  })
})

describe('rows equal in every value', () => {
  const twins = row('1') + row('1')

  test('are taken in order when both pages have as many', () => {
    const r = over(twins, row('0') + twins, p => [set(p, 1, 'name', 'z')])
    expect(r.conflicts).toEqual([])
    expect(r.changes).toMatchObject([{ row: 2 }])
  })

  test('are not told apart when their number differs', () => {
    const r = over(twins, row('0') + twins + row('1'), p => [set(p, 1, 'name', 'z')])
    expect(r.conflicts.map(c => c.reason)).toEqual(['which-row'])
  })
})

test('every change of an unchanged text is returned as it is', () => {
  const text = row('1') + row('1') + row('1')
  const r = over(text, text, p => [set(p, 0, 'name', 'z'), set(p, 0, 'name', 'n'), add(0, '1'), del(2)])
  expect(r.changes).toEqual(r.made)
  expect(r.conflicts).toEqual([])
})

describe('what a conflict tells the screen', () => {
  const monument = (id: string, name: string, city = 'P'): string =>
    `{{Row|ID=${id}|name=${name}|city=${city}|photo=}}\n`
  const church = monument('1', 'church')
  const mill = monument('2', 'mill')

  test('the rows that it may be, the likeliest first, each of which takes the change', () => {
    const after = monument('2', 'church') + monument('1', 'mill')
    const r = over(church + mill, after, p => [set(p, 0, 'photo', 'x.jpg'), del(0), move(0, null)])
    expect(r.conflicts.map(c => [c.reason, c.candidates, c.row])).toEqual([
      ['which-row', [0, 1], undefined],
      ['which-row', [0, 1], undefined],
      ['which-row', [0, 1], undefined]
    ])
    for (const { change, candidates } of r.conflicts) {
      for (const candidate of candidates!) {
        // A set is put on what the row holds.
        const from = change.kind === 'set' ? valueOf(r.fresh.rows[candidate]!, change.field) : ''
        const put = { ...change, row: candidate, ...(change.kind === 'set' && { from }) } as Change
        expect(() => applyChanges(r.fresh, [put], { rowTemplate: 'Row', order: [] })).not.toThrow()
      }
    }
  })

  test('when the row to go after is in doubt, a row or a table is asked for', () => {
    const after = monument('1', 'c', 'X') + monument('1', 'd', 'Y') + mill
    const r = over(church + mill, after, () => [move(1, 0), add(0, '9')])
    expect(r.conflicts.map(c => [c.reason, c.candidates, c.tables, c.row])).toEqual([
      ['which-section', [0, 1], [0], 2],
      ['which-section', [0, 1], [0], undefined]
    ])
  })

  test('a row that may not be changed is no candidate', () => {
    const after = monument('1', 'church') + '{{Row|ID=1|name=church|city=P|photo=|text}}\n'
    const r = over(church, after, p => [set(p, 0, 'photo', 'x.jpg')])
    expect(r.conflicts.map(c => c.candidates)).toEqual([[0]])
  })

  const taken = (r: ReturnType<typeof over>, conflict: Conflict): string =>
    applyChanges(r.fresh, [conflict.mine!], { rowTemplate: 'Row', order: [] })

  test('a changed value or row is the person’s own on the row of the new page', () => {
    const after = row('0') + keep('1', 'theirs') + keep('2', 'b')
    const r = over(kept, after, p => [set(p, 0, 'name', 'z'), del(0)])
    expect(r.conflicts.map(c => c.mine)).toEqual([
      { ...r.made[0], row: 1, from: 'theirs' },
      { ...r.made[1], row: 1 }
    ])
    expect(taken(r, r.conflicts[0]!)).toBe(row('0') + keep('1', 'z') + keep('2', 'b'))
    expect(taken(r, r.conflicts[1]!)).toBe(row('0') + keep('2', 'b'))
  })

  test('a taken id is set on its row, or added at its place on the new page', () => {
    const before = '== A ==\n{{Head}}\n' + two
    const after = '== New ==\n{{Head}}\n' + row('3', 'c') + before
    const r = over(before, after, p => [set(p, 0, 'ID', '3'), add(1, '3'), add(null, '3')])
    expect(r.conflicts.map(c => [c.reason, c.mine])).toEqual([
      ['id-taken', { ...r.made[0], row: 1 }],
      ['id-taken', { ...r.made[1], after: 2, table: 1 }],
      ['id-taken', { ...r.made[2], table: 1 }]
    ])
    for (const conflict of r.conflicts) expect(() => taken(r, conflict)).not.toThrow()
  })

  test.each([
    ['the place is gone', two, row('1', 'a') + row('3', 'c'), 1, {}],
    ['the place is in doubt', row('1', 'a'), row('1', 'c') + row('1', 'd') + row('3'), 0,
      { candidates: [0, 1] }]
  ])('a taken id has nothing to apply when %s', (_, before, after, at, offered) => {
    const r = over(before, after, () => [add(at, '3')])
    const conflict = { change: r.made[0], reason: 'id-taken', now: '3', tables: [0], ...offered }
    expect(r.conflicts).toEqual([conflict])
  })

  test('what waits for another is as it would have been made', () => {
    const before = kept + keep('3', 'c')
    const after = row('0') + keep('1', 'theirs') + keep('2', 'b') + keep('3', 'c')
    const r = over(before, after, p => [
      del(0),
      add(1, '1'),
      set(p, 1, 'ID', '1'),
      move(0, 2),
      set(p, 0, 'k', '2')
    ])
    const [blocker, ...held] = r.conflicts
    expect(blocker).toEqual({ change: r.made[0], reason: 'value', row: 1, mine: { ...r.made[0], row: 1 } })
    expect(held.map(c => c.because)).toEqual([r.made[0], r.made[0], r.made[0], r.made[0]])
    expect(held.map(c => [c.row, c.mine])).toEqual([
      [undefined, { ...r.made[1], after: 2 }],
      [2, { ...r.made[2], row: 2 }],
      [1, { ...r.made[3], row: 1, after: 3 }],
      [1, { ...r.made[4], row: 1 }]
    ])
  })

  test('what waits has no candidates of its own', () => {
    const r = over(row('1', 'a'), row('1', 'c'), () => [del(0), add(null, '1')])
    expect(r.conflicts.map(c => [c.reason, c.candidates])).toEqual([
      ['which-row', [0]],
      ['which-row', undefined]
    ])
  })

  test('nothing is offered when a row or a place must be chosen first', () => {
    const before = '== A ==\n{{Head}}\n' + kept + '== D ==\n{{Head}}\n'
    const after = '== A ==\n{{Head}}\n' + keep('1', 'a')
    const r = over(before, after, p => [set(p, 1, 'name', 'z'), add(null, '9', 1), move(0, null, 1)])
    expect(r.conflicts).toEqual([
      { change: r.made[0], reason: 'row-gone' },
      { change: r.made[1], reason: 'which-section', tables: [0] },
      { change: r.made[2], reason: 'which-section', tables: [0], row: 0 }
    ])
    expect(r.conflicts.map(c => 'mine' in c && c.mine !== undefined)).toEqual([false, false, false])
  })

  test('an id that many rows share is not one that waits to be freed', () => {
    const sn = (name: string): string => keep('S/N', name)
    const before = sn('a') + sn('b') + sn('c')
    const after = before + keep('7', 'z')
    const r = over(before, after, p => [set(p, 0, 'ID', '7'), add(null, 'S/N')])
    expect(r.conflicts.map(c => c.reason)).toEqual(['id-taken'])
    expect(r.changes.map(c => c.kind)).toEqual(['add'])
  })
})

describe('an anchor that is taken though it cannot be changed', () => {
  const odd = ['{{Row|ID=9|text}}\n', '{{Row|ID=9|a=1|a=2}}\n']

  test.each(odd)('is followed while its text is the same: %s', anchor => {
    const before = row('1') + anchor
    const r = over(before, row('0') + before, () => [add(1, '5'), move(0, null), add(null, '6')])
    expect(r.conflicts).toEqual([])
    expect(r.changes).toMatchObject([{ after: 2 }, { row: 1, table: 0 }, { table: 0 }])
    expect(() => r.text()).not.toThrow()
  })

  test.each([
    ['its text changed', row('1') + '{{Row|ID=9|other}}\n'],
    ['its text is there twice', row('1') + odd[0]! + odd[0]!]
  ])('but not when %s', (_, after) => {
    const r = over(row('1') + odd[0]!, after, () => [add(1, '5'), add(null, '6')])
    expect(r.conflicts.map(c => c.reason)).toEqual(['which-section', 'which-section'])
  })
})

describe('a row put first in its table', () => {
  const list = (...ids: string[]): string => '== A ==\n{{Head}}\n' + ids.map(id => row(id)).join('')

  test('goes first in that table of the new page', () => {
    const before = list('1')
    const r = over(before, '== B ==\n{{Head}}\n' + list('2', '1'), () => [add('start', '3'), move(0, 'start')])
    expect(r.conflicts).toEqual([])
    expect(r.changes).toMatchObject([{ after: 'start', table: 1 }, { after: 'start', table: 1, row: 1 }])
  })

  test('is which-section when the table cannot be told', () => {
    const r = over(list('1'), list('5') + list('6'), () => [add('start', '3')])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'which-section', tables: [0, 1] }])
  })
})

describe('an id that the other person corrected', () => {
  const church = (id: string, more = 'year=1900|kind=A', name = 'church', city = 'P'): string =>
    `{{Row|ID=${id}|name=${name}|city=${city}|${more}|photo=}}\n`
  const mill = church('2', 'year=1800|kind=B', 'mill', 'Q')
  const photo = (at: number) => (p: Page) => [set(p, at, 'photo', 'x.jpg')]

  // A neighbour of the same city, so that the city tells nothing.
  const chapel = church('3', 'year=1700|kind=C', 'chapel')

  test.each([
    ['all of it is there', 'year=1900|kind=A'],
    ['three of four are, the name among them', 'year=1900|kind=B']
  ])('is followed where %s', (_, more) => {
    const r = over(church('1') + mill, mill + church('11', more), photo(0))
    expect(r.conflicts).toEqual([])
    expect(r.changes).toEqual([{ ...r.made[0], row: 1 }])
  })

  const six = (id: string, values: string): string =>
    `{{Row|ID=${id}|${[...values].map((value, i) => `f${i}=${value}`).join('|')}|photo=}}\n`

  test('at three quarters, and not under', () => {
    expect(over(six('1', 'abcdefgh'), six('9', 'abcdefxy'), photo(0)).changes).toHaveLength(1)
    expect(over(six('1', 'abcdefgh'), six('9', 'abcdexyz'), photo(0)).conflicts).toMatchObject([
      { reason: 'which-row', candidates: [0] }
    ])
  })

  test('for a row added or moved after it too', () => {
    const r = over(mill + church('1'), mill + church('11'), () => [add(1, '9'), move(0, 1)])
    expect(r.conflicts).toEqual([])
    expect(r.changes).toMatchObject([{ after: 1 }, { row: 0, after: 1 }])
  })

  test('a delete asks, since the row was changed', () => {
    const r = over(church('1'), church('11'), () => [del(0)])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'value', row: 0, mine: r.made[0] }])
  })

  test('an id set on the same row asks, with the id it has now', () => {
    const r = over(church('1'), church('11'), p => [set(p, 0, 'ID', '7')])
    const mine = { ...r.made[0], from: '11' }
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'value', now: '11', row: 0, mine }])
    expect(over(church('1'), church('11'), p => [set(p, 0, 'ID', '11')])).toMatchObject({
      changes: [],
      conflicts: []
    })
  })

  test('also when the row had none', () => {
    const r = over(church('') + mill, church('11') + mill, photo(0))
    expect(r.conflicts).toEqual([])
    expect(r.changes).toMatchObject([{ row: 0 }])
  })

  const asked = (before: string, after: string): [string, number[] | undefined][] => {
    const r = over(before, after, photo(0))
    expect(r.changes).toEqual([])
    return r.conflicts.map(c => [c.reason, c.candidates])
  }

  test.each([
    ['half of it is left', church('1'), church('11', 'year=2|kind=B'), [0]],
    [
      'two fit equally well',
      church('1'),
      church('11', 'year=1900|kind=B') + church('12', 'year=2|kind=A'),
      [0, 1]
    ],
    [
      'nothing that agrees is the row’s alone',
      church('1') + church('3'),
      church('11') + church('3'),
      [0]
    ],
    ['one value agrees that is the row’s alone', church('1'), church('11', 'year=2|kind=B', 'bridge'), [0]],
    ['two are all of it', church('1'), church('11') + church('12'), [0, 1]],
    ['another row whose id is gone fits it too', church('1') + church('2'), church('11'), [0]],
    [
      'only two values are filled',
      '{{Row|ID=1|name=a|city=P|photo=}}\n',
      '{{Row|ID=11|name=a|city=P|photo=}}\n',
      [0]
    ]
  ])('is a question when %s', (_, before, after, candidates) =>
    expect(asked(before, after)).toEqual([['which-row', candidates]])
  )

  test('a row without an id is not taken for a new one while an edited one is as like', () => {
    const edited = church('', 'year=1900|kind=A', 'church', 'Q')
    const after = edited + church('11', 'year=1900|kind=B')
    expect(asked(church(''), after)).toEqual([['which-row', [0, 1]]])
  })

  test('asks with the likeliest first', () => {
    const before = six('1', 'abcdefg')
    const after = six('8', 'xyzwefg') + six('9', 'abcdxyz')
    expect(asked(before, after)).toEqual([['which-row', [1, 0]]])
  })

  test.each([
    ['under half of it is left, none of it the row’s alone', church('11', 'year=2|kind=B', 'bridge')],
    ['the like row has an id of the old page', church('2')],
    ['the like row has no id', church('')],
    ['the like row cannot be changed', church('11', 'year=1900|kind=A|text')]
  ])('but not when %s', (_, after) => {
    const rest = (after.includes('ID=2') ? '' : mill) + chapel
    // Told of as one it may be, by its place and what it has of the row.
    expect(asked(church('1') + mill + chapel, after + rest)).toEqual([['row-gone', [0]]])
  })

  test('a row whose id still stands is decided as before', () => {
    const r = over(church('1'), church('1', 'year=2|kind=B', 'bridge', 'Q') + church('11'), photo(0))
    expect(r.conflicts.map(c => [c.reason, c.candidates])).toEqual([['which-row', [1, 0]]])
  })

  test('a row that is surely another one’s is no candidate', () => {
    const old = church('1') + church('2', 'year=1900|kind=B', 'chapel')
    const r = over(old, church('11'), () => [del(1)])
    expect(r.conflicts.map(c => [c.reason, c.candidates])).toEqual([['row-gone', undefined]])
  })
})

describe('through the versions saved in between', () => {
  const church = (id: string, more = 'year=1900|kind=A', name = 'church', city = 'P'): string =>
    `{{Row|ID=${id}|name=${name}|city=${city}|${more}|photo=}}\n`
  const mill = church('2', 'year=1800|kind=B', 'mill', 'Q')
  const chapel = church('3', 'year=1700|kind=C', 'chapel')
  const head = '{{Head}}\n'
  const photo = (at: number) => (p: Page) => [set(p, at, 'photo', 'x.jpg')]
  /** The result with the versions in between and the result without them. */
  const both = (versions: string[], make: (p: Page) => Change[] = photo(0)) => {
    const between = versions.slice(1, -1)
    const [before, after] = [versions[0]!, versions.at(-1)!]
    return { steps: over(before, after, make, ids, between), direct: over(before, after, make) }
  }
  const followed = (r: ReturnType<typeof over>, ...at: number[]): void => {
    expect(r.conflicts).toEqual([])
    expect(r.changes.map(c => ('row' in c ? c.row : undefined))).toEqual(at)
  }

  test('follows an id changed in one version and a name in the next', () => {
    const last = church('11', 'year=1950|kind=A', 'cathedral')
    const { steps, direct } = both([church('1') + mill, church('11') + mill, mill + last])
    expect(direct.conflicts).toMatchObject([{ reason: 'which-row' }])
    followed(steps, 1)
  })

  test('asks about a resembling monument that got the id of a deleted one', () => {
    const next = church('1', 'year=1950|kind=A')
    const { steps, direct } = both([church('1') + mill, mill, mill + next])
    followed(direct, 1)
    expect(steps.changes).toEqual([])
    expect(steps.conflicts).toEqual([
      { change: steps.made[0], reason: 'which-row', candidates: [1] }
    ])
  })

  test('finds the rows of a page that was emptied and restored', () => {
    const { steps } = both([church('1') + mill, head, chapel + church('1') + mill])
    followed(steps, 1)
  })

  test('asks about a row restored with other values than the person saw', () => {
    const changed = church('1', 'year=1950|kind=B', 'cathedral')
    const { steps } = both([church('1') + mill, church('1', 'year=1950|kind=A') + mill,
      changed + mill, head, chapel + changed + mill], p => [set(p, 0, 'photo', 'x.jpg')])
    expect(steps.changes).toEqual([])
    expect(steps.conflicts).toMatchObject([{ reason: 'which-row', candidates: [1] }])
  })

  test('finds a row that was spoilt, removed and restored as the person saw it', () => {
    const spoilt = church('1', 'year=0|kind=A', 'x')
    const { steps } = both([church('1') + mill, spoilt + mill, mill, chapel + church('1') + mill])
    followed(steps, 1)
  })

  test('finds a row that came back with a value left out and another filled in', () => {
    const before = church('1', 'year=1900|kind=A|type=s|lat=')
    const typed = church('1', 'year=1900|kind=A|type=|lat=5')
    const { steps } = both([before + mill, head + mill, mill + typed])
    followed(steps, 1)
  })

  test.each([
    ['one of its values is another', church('1', 'year=1901|kind=A')],
    ['too little of it is there', church('1', 'year=|kind=')]
  ])('asks about a row that came back where %s', (_, back) => {
    const { steps } = both([church('1') + mill, mill, mill + back])
    expect(steps.changes).toEqual([])
    expect(steps.conflicts).toMatchObject([{ reason: 'which-row', candidates: [1] }])
  })

  test('takes no other monument for a row that went, under its id', () => {
    const other = church('1', 'year=1700|kind=C', 'chapel')
    const { steps } = both([church('1') + mill, head, other + mill])
    expect(steps.changes).toEqual([])
  })

  test('asks about ids swapped in one version and back in the next', () => {
    const swapped = church('2') + church('1', 'year=1800|kind=B', 'mill', 'Q')
    const { steps } = both([church('1') + mill, swapped, church('1') + mill + chapel], p => [
      set(p, 0, 'photo', 'x.jpg'),
      set(p, 1, 'photo', 'y.jpg')
    ])
    expect(steps.changes).toEqual([])
    expect(steps.conflicts).toMatchObject([
      { reason: 'which-row', candidates: [0, 1] },
      { reason: 'which-row', candidates: [1, 0] }
    ])
  })

  test('finds a row that was broken in one version and mended in the next', () => {
    const broken = church('1', 'year=1900|kind=A|kind=Z')
    const { steps } = both([church('1') + mill, broken + mill, chapel + church('1') + mill])
    followed(steps, 1)
  })

  test('keeps a doubt, with the rows of the last version to choose from', () => {
    const half = church('1', 'year=2|kind=Z', 'church', 'Z')
    const twice = church('1', 'year=1900|kind=Z', 'x', 'Z') + half
    const { steps } = both([church('1') + mill, twice + mill, chapel + twice + mill])
    expect(steps.changes).toEqual([])
    expect(steps.conflicts).toMatchObject([{ reason: 'which-row', candidates: [1, 2] }])
  })

  test('a value changed and changed back is no conflict', () => {
    const year = church('1', 'year=1950|kind=A')
    const { steps } = both([church('1'), year, church('1') + mill], p => [set(p, 0, 'year', '2')])
    followed(steps, 0)
  })

  test('puts a row after the row it went after, and to the table of its rows', () => {
    const last = church('11', 'year=1950|kind=A', 'cathedral')
    const { steps } = both([church('1') + mill, church('11') + mill, mill + last], () => [
      add(0, '9'),
      add(null, '8'),
      move(1, 0)
    ])
    expect(steps.changes).toMatchObject([{ after: 1 }, { after: null }, { row: 0, after: 1 }])
  })

  test('asks for a table where the steps and the headings name other ones', () => {
    const table = (heading: string, rows = ''): string => `== ${heading} ==\n{{Head}}\n${rows}`
    const make = (): Change[] => [add('start', '9', 0), add(null, '8', 0)]
    const versions = [
      table('B', church('1') + mill) + table('A', chapel),
      table('B') + table('B', church('1') + mill) + table('A', chapel),
      table('B') + table('A', mill + chapel)
    ]
    const { steps } = both(versions, make)
    expect(steps.changes).toEqual([])
    expect(steps.conflicts).toMatchObject([{ reason: 'which-section' }, { reason: 'which-section' }])
  })

  /** A page of one table, a row written as `id,name,address,city,type,date`; a seventh spoils it. */
  const lines = (...rows: string[]): string =>
    head +
    rows
      .map(line => {
        const [id, name, address, city, type, date, stray] = line.split(',')
        const spoilt = stray ? '|stray' : ''
        return `{{Row|ID=${id}|name=${name}|address=${address}|city=${city}|type=${type}|date=${date}${spoilt}}}\n`
      })
      .join('')
  const [n2, n3, n4] = ['2,n2,a2,Q,U,1', '3,n3,a3,P,T,2', '4,n4,a4,P,U,2'] as const
  const [was2, was4] = ['4,n2,a2,Q,U,1', '2,n4,a4,P,U,2'] as const
  const fixed = '2,n2 fixed,a2,Q,U,1'
  /** The change of the row at `at` is asked, with these rows to choose from. */
  const asked = (versions: string[], candidates: number[], at = 0): void => {
    const { steps } = both(versions, photo(at))
    expect(steps.changes).toEqual([])
    expect(steps.conflicts).toEqual([{ change: steps.made[0], reason: 'which-row', candidates }])
  }

  test('A: asks with the rows of both when ids were swapped and a row broken since', () => {
    const versions = [
      lines(n2, n3, n4),
      lines(was2, n3, was4),
      lines(was2, n3, `${was4},x`),
      lines(was2, n3, was4)
    ]
    asked(versions, [2, 0], 2)
  })

  test.each([
    ['emptied and restored', [lines(n2, n3), head, lines(fixed, n3)]],
    [
      'broken, edited and mended',
      [lines(n2, n3), lines(`${n2},x`, n3), lines(`${fixed},x`, n3), lines(fixed, n3)]
    ]
  ])('B: asks about a row whose name was corrected on a page %s', (_, versions) => {
    asked(versions, [0])
  })

  test('C: asks about rows with swapped ids on a page emptied and restored', () => {
    const swapped = lines(was2, n3, was4)
    asked([lines(n2, n3, n4), swapped, head, swapped], [2, 0], 2)
  })

  const titled = (...tables: [string, string[]][]): string =>
    tables.map(([heading, at]) => `== ${heading} ==\n${lines(...at.map(id => `${id},n${id},a${id},c,t,1`))}`)
      .join('')
  test.each([
    [
      'D: a section added under the same heading, dropped, and its row moved away',
      1,
      [
        titled(['A', ['1']], ['B', ['5']]),
        titled(['A', ['1']], ['B', ['5']], ['B', ['8']]),
        titled(['A', ['5', '1']], ['B', []])
      ]
    ],
    [
      'E: a section dropped, its row moved, and the section restored',
      0,
      [
        titled(['B', ['5']], ['A', ['8']]),
        titled(['A', ['5', '8']]),
        titled(['B', ['6']], ['A', ['5', '8']])
      ]
    ]
  ])('%s: asks where the steps and the two ends name other tables', (_, table, versions) => {
    const { steps } = both(versions, () => [add('start', '9', table)])
    expect(steps.changes).toEqual([])
    expect(steps.conflicts).toMatchObject([{ change: steps.made[0], reason: 'which-section' }])
  })

  const other = '2,other,a2,Q,U,1'
  const nameless = '2,,a2,Q,U,1'
  test.each([
    ['F: another monument under the id, its name emptied since', [[other, n3], [nameless, n3]]],
    ['G: a name emptied, the row deleted, another monument under the id', [[nameless, n3], [n3], [other, n3]]]
  ])('%s: is asked, not taken', (_, later) => {
    const first = later[0]!.includes(nameless) ? [] : [[n3]]
    const versions = [[n2, n3], ...first, ...later].map(rows => lines(...rows))
    asked(versions, [0])
  })

  test.each([
    ['spoilt while the row was away', [[other, n3], [`${nameless},x`, n3], [nameless, n3]]],
    ['in doubt', [['2,other,b,R,V,9', n3], [nameless, n3]]]
  ])('F, the other monument %s: is asked, not taken', (_, later) => {
    asked([[n2, n3], [n3], ...later].map(rows => lines(...rows)), [0])
  })

  test('follows a spoilt row that is mended, and whose id is corrected afterwards', () => {
    // A pipe typed into the address: what stands after it is a positional parameter.
    const versions = [
      lines(n2, n3),
      lines('2,n2,a,Q,U,1,x', n3),
      lines(n2, n3),
      lines('7,n2,a2,Q,U,1', n3)
    ]
    followed(both(versions).steps, 0)
  })

  test('follows a spoilt row that comes back as it was', () => {
    const spoilt = `${n2},x`
    const versions = [lines(n3, spoilt), head, lines('9,n9,a9,Q,T,1', n3, spoilt)]
    const { steps } = both(versions, () => [add(1, '7'), add(null, '8')])
    expect(steps.conflicts).toEqual([])
    expect(steps.changes).toEqual([{ ...steps.made[0], after: 2 }, steps.made[1]])
  })

  test('takes no row for a nameless one that went, where nothing tells', () => {
    const versions = [lines('2,,,P,T,2', n3), lines(n3), lines('2,other,a9,P,T,2', n3)]
    const { steps } = both(versions)
    expect(steps.changes).toEqual([])
  })

  // A long page whose rows are all renumbered between the versions `renumber` says.
  const long = (count: number, mark: (v: number) => number, edited: string[]): string =>
    lines(
      ...edited,
      ...Array.from({ length: count }, (_, i) => `${mark(0)}-${i},n${i},a${i},c${i % 3},t${i % 2},d`)
    )
  /** The first row is deleted and another monument gets its id, which the versions tell. */
  const reused = (v: number): string[] => (v === 1 ? [] : [`x,${v ? 'other' : 'nx'},ax,c,t,d`])

  test('leaves out the versions in between where they would take too long, and says so', () => {
    const versions = Array.from({ length: 30 }, (_, v) => long(700, () => v, reused(v)))
    const { steps, direct } = both(versions)
    expect(direct.changes).toHaveLength(1)
    expect(steps.changes).toEqual(direct.changes)
    expect(steps.versionsIgnored).toBe(true)
    expect(direct.versionsIgnored).toBeUndefined()
  }, 30_000)

  test('stops within a step that has too many pairs of rows to compare', () => {
    // Every row under one id and every row edited, so each may be any.
    const version = (date: string): Page =>
      page(lines(...Array.from({ length: 1600 }, (_, i) => `S/N,n${i},a,c,t,${date}`)))
    const [before, between, after] = [version('1'), version('2'), version('3')]
    const run = (versions: Page[]) => {
      const start = workDone()
      const result = reapply(before, after, [set(before, 0, 'name', 'z')], plain, versions)
      return { result, work: workDone() - start }
    }
    const [direct, steps] = [run([]), run([between])]
    expect(steps.result).toEqual({ ...direct.result, versionsIgnored: true })
    // The limit, and the pair that passed it.
    expect(steps.work - direct.work).toBeLessThanOrEqual(2_000_001)
  }, 60_000)

  test('follows the versions when one of them alone renumbers a long page', () => {
    // And a row edited in each, so that no two versions are the same.
    const versions = Array.from({ length: 30 }, (_, v) =>
      long(1500, () => Math.min(v, 1), [...reused(v), `e,e${v},ae,c,t,d`])
    )
    const { steps } = both(versions)
    expect(steps.versionsIgnored).toBeUndefined()
    expect(steps.changes).toEqual([])
    expect(steps.conflicts).toMatchObject([{ reason: 'which-row' }])
  }, 30_000)

  test.each(['', 'the same page twice'])('no versions in between change nothing %s', () => {
    const before = church('1') + mill
    const after = mill + church('11')
    expect(over(before, after, photo(0), ids, []).changes).toEqual(
      over(before, after, photo(0)).changes
    )
    expect(over(before, after, photo(0), ids, [before, before, after]).changes).toEqual(
      over(before, after, photo(0)).changes
    )
  })
})

describe('a long page', () => {
  const rows = (make: (i: number) => string, ...more: string[]): string =>
    `{{Head}}\n${[...Array.from({ length: 80 }, (_, i) => make(i)), ...more].join('')}`
  const line = (id: string, name: string, date = '1'): string =>
    `{{Row|ID=${id}|name=${name}|city=P|type=T|date=${date}}}\n`

  test('asks about a corrected id where a new row has much of the old one', () => {
    const before = rows(i => line(`${i}`, `n${i}`))
    const after = rows(
      i => line(`z${i}`, i === 0 ? 'n0 corrected' : `n${i}`),
      line('z99', 'n0', '2')
    )
    const result = over(before, after, p => [set(p, 0, 'photo', 'x.jpg')])
    expect(result.changes).toEqual([])
    expect(result.conflicts).toMatchObject([{ reason: 'which-row', candidates: [80, 0] }])
  })
})

describe('values that are common by nature', () => {
  const monument = (id: string, name: string, more = ''): string =>
    `{{Row|ID=${id}|name=${name}|city=Q|type=T|date=2${more}}}\n`
  const [before, after] = [page(monument('3', 'n3')), page(monument('5', 'n5', '|address=a'))]
  const changes = [set(before, 0, 'photo', 'x.jpg')]

  const common: RowRules = { idFields: ids, commonFields: ['city', 'type', 'date'] }

  test('tell no row by themselves', () => {
    expect(reapply(before, after, changes, plain).changes).toHaveLength(1)
    const result = reapply(before, after, changes, common)
    expect(result.changes).toEqual([])
    expect(result.conflicts).toMatchObject([{ reason: 'which-row', candidates: [0] }])
  })

  test('leave a corrected id followed where another value tells', () => {
    const corrected = page(monument('5', 'n3'))
    const result = reapply(before, corrected, changes, common)
    expect(result.changes).toMatchObject([{ row: 0 }])
  })

  test('tell no row that comes back', () => {
    const nameless = page(monument('3', ''))
    const back = page(monument('3', 'other'))
    const gone = page('{{Head}}\n')
    const make = [set(nameless, 0, 'photo', 'x.jpg')]
    const taken = reapply(nameless, back, make, plain, [gone])
    expect(taken.changes).toHaveLength(1)
    const result = reapply(nameless, back, make, common, [gone])
    expect(result.changes).toEqual([])
  })
})

describe('placeholder ids', () => {
  const monument = (id: string, name: string, address: string, type = 'T', date = '2'): string =>
    `{{Row|ID=${id}|name=${name}|address=${address}|city=V|type=${type}|date=${date}}}\n`
  const patterned: RowRules = { ...plain, idPattern: '^\\d+$' }
  const church = monument('S/N', 'church', 'a1')
  const well = monument('S/N', 'well', 'a3', 'W', '3')
  // Much like the church, so that nothing but the id would be against taking it for the church.
  const mill = monument('S/N', 'mill', 'a4')

  /** A field of the first row set, reapplied by these rules. */
  const photo = (before: string, after: string, rules: RowRules) => {
    const old = page(before)
    return reapply(old, page(after), [set(old, 0, 'photo', 'x.jpg')], rules)
  }

  test.each([
    ['is not of the pattern', patterned, '', ''],
    ['stands on two rows where there is no pattern', plain, well, well]
  ])('take no other row by an id that %s', (_, rules, before, after) => {
    const result = photo(church + before, mill + after, rules)
    expect(result.changes).toEqual([])
    expect(result.conflicts).toMatchObject([{ reason: 'which-row' }])
  })

  test.each([
    ['not of the pattern', patterned],
    ['on two rows where there is no pattern', plain]
  ])('find an edited row with an id %s by its other values', (_, rules) => {
    const result = photo(church + well, well + monument('S/N', 'chapel', 'a1'), rules)
    expect(result.conflicts).toEqual([])
    expect(result.changes).toMatchObject([{ row: 1 }])
  })

  test('an id of the pattern identifies its row, and one that stands once without a pattern', () => {
    const [before, after] = [monument('1', 'church', 'a1'), monument('1', 'mill', 'a1', 'U', '1')]
    expect(photo(before, after, patterned).changes).toHaveLength(1)
    expect(photo(before, after, plain).changes).toHaveLength(1)
  })

  test('adding a row with an id not of the pattern takes nobody’s id', () => {
    const before = monument('1', 'church', 'a1')
    const make = [add(0, 'S/N')]
    const result = reapply(page(before), page(before + mill), make, patterned)
    expect(result).toEqual({ changes: make.map(c => ({ ...c, table: 0 })), conflicts: [] })
  })
})

describe('a row that stands there broken', () => {
  const church = row('99-999-0001', 'church')
  const mill = row('99-999-0002', 'mill', '|photo=')
  // A file pasted with its size, and a template that nobody closed.
  const thumb = row('99-999-0002', 'mill', '|photo=Example.jpg|thumb')
  const unclosed = '{{Row|ID=99-999-0002|name=mill|photo={{Example}}\n'
  const changes = (p: Page): Change[] => [set(p, 1, 'name', 'z'), del(1), move(1, 'start')]

  test.each([
    ['with a positional parameter', thumb],
    ['and never closed', unclosed]
  ])('is told as broken, where it is %s', (_, broken) => {
    const r = over(church + mill, church + broken, changes)
    expect(r.changes).toEqual([])
    expect(r.conflicts).toEqual(r.made.map(change => ({ change, reason: 'row-broken', row: 1 })))
  })

  test('is told by the first of two broken rows with its id', () => {
    const old = page(church + mill)
    const fresh = page(church + thumb + thumb)
    const result = reapply(old, fresh, [del(1)], { ...plain, idPattern: '^\\d\\d-\\d{3}-\\d{4}$' })
    expect(result.conflicts).toEqual([{ change: del(1), reason: 'row-broken', row: 1 }])
  })

  const numbered = { ...plain, idPattern: '^\\d\\d-\\d{3}-\\d{4}$' }
  const school = row('99-999-0003', 'school')
  const park = row('99-999-0004', 'park')
  /** A broken row whose id does not tell which it is. */
  const spoilt = (id: string): string => row(id, 'mill', '|photo=Example.jpg|thumb')
  const reasons = (before: string, after: string, ...gone: number[]) =>
    reapply(page(before), page(after), gone.map(del), numbered).conflicts.map(c => [c.reason, c.row])

  test.each(['', '99-999-000', '99-999- 0002', 'S/N'])(
    'and with the id "%s" is told by its place and its name',
    id => {
      const three = church + mill + school
      expect(reasons(three, church + spoilt(id) + school, 1)).toEqual([['row-broken', 1]])
      // Between a followed row and the start or the end of its table.
      expect(reasons(church + mill, church + spoilt(id), 1)).toEqual([['row-broken', 1]])
      expect(reasons(mill + school, spoilt(id) + school, 0)).toEqual([['row-broken', 0]])
    }
  )

  test.each([
    ['another broken row stands there too', church + spoilt('') + spoilt('') + school],
    ['a sound row that nothing was followed to does', church + spoilt('') + park + school],
    ['the broken row has another id', church + spoilt('99-999-0009') + school],
    ['the broken row stands elsewhere', spoilt('') + church + school],
    ['no row beside it is followed', spoilt('')]
  ])('and without its id is row-gone where %s', (_, after) => {
    expect(reasons(church + mill + school, after, 1)).toEqual([['row-gone', undefined]])
  })

  test('and without its id is row-gone where two rows are lost for one broken one', () => {
    const before = church + mill + park + school
    const lost = [['row-gone', undefined], ['row-gone', undefined]]
    expect(reasons(before, church + spoilt('') + school, 1, 2)).toEqual(lost)
  })

  test.each(['99-999-0002', 'S/N'])(
    'is row-gone where the broken row in the place of "%s" has another name',
    id => {
      // Another monument's row, added where the lost one stood.
      const mine = row(id, 'mill')
      const other = row('S/N', 'barn', '|photo=Example.jpg|thumb')
      const gone = [['row-gone', undefined]]
      expect(reasons(church + mine + school, church + other + school, 1)).toEqual(gone)
      expect(reasons(church + mine, church + other, 1)).toEqual(gone)
    }
  )

  test.each([
    ['its name, though fields are common', ['city'], '|name=mill|city=Q', 'row-broken'],
    ['a common value alone', ['city'], '|name=barn|city=P', 'row-gone'],
    ['a value that another row has too', [], '|name=barn|city=P', 'row-gone']
  ])('beside its place a row is told by %s', (_, commonFields, values, reason) => {
    const made = (id: string, rest: string, more = ''): string => `{{Row|ID=${id}${rest}${more}}}
`
    const before = [made('99-999-0001', '|name=church|city=P'), made('S/N', '|name=mill|city=P')]
    const after = [before[0]!, made('S/N', values, '|photo=Example.jpg|thumb')]
    const rules = { ...numbered, commonFields }
    const result = reapply(page(before.join('')), page(after.join('')), [del(1)], rules)
    expect(result.conflicts.map(c => c.reason)).toEqual([reason])
  })

  test.each([
    ['a name of its own', 'mill', 'row-broken'],
    ['a name that further rows have', 'house', 'row-gone']
  ])('beside its place a row and a broken one with %s', (_, name, reason) => {
    // With fields named as common, so that the name is not one of them.
    const rules = { ...numbered, commonFields: ['city'] }
    const further = row('99-999-0003', 'house') + row('99-999-0004', 'house')
    const before = church + row('S/N', name) + school + further
    const after = church + row('S/N', name, '|photo=Example.jpg|thumb') + school + further
    const result = reapply(page(before), page(after), [del(1)], rules)
    expect(result.conflicts.map(c => c.reason)).toEqual([reason])
  })

  test('lists the broken row that a generic name leaves in doubt', () => {
    const further = row('99-999-0003', 'house') + row('99-999-0004', 'house')
    const before = church + row('S/N', 'house') + school + further
    const after = church + row('S/N', 'house', '|photo=Example.jpg|thumb') + school + further
    const result = reapply(page(before), page(after), [del(1)], numbered)
    expect(result.conflicts).toEqual([{ change: del(1), reason: 'row-gone', candidates: [1] }])
  })

  test('is row-gone for a row that the page as read lacks', () => {
    const old = page(church + mill)
    const changes: Change[] = [
      { kind: 'delete', row: 9, source },
      { kind: 'move', row: 9, after: 'start', table: 0, source },
      { kind: 'set', row: 9, field: 'name', from: '', to: 'z', source }
    ]
    const result = reapply(old, page(church + thumb), changes, numbered)
    expect(result.conflicts.map(c => c.reason)).toEqual(['row-gone', 'row-gone', 'row-gone'])
  })

  test('is told beside the sound rows that the change’s row may be', () => {
    const twin = (name: string): string => row('99-999-0002', name)
    const before = church + twin('mill')
    const after = church + thumb + twin('barn') + twin('shed')
    const result = reapply(page(before), page(after), [del(1), move(1, 'start')], numbered)
    const offered = { reason: 'which-row', candidates: [2, 3], row: 1 }
    expect(result.conflicts).toEqual([
      { change: del(1), ...offered },
      { change: move(1, 'start'), ...offered }
    ])
  })
})

describe('the rows that a row not found may be', () => {
  const full = (id: string, values: string): string => `{{Row|ID=${id}${values}}}\n`
  const church = full('1', '|name=church|street=A|view=a')
  const park = full('3', '|name=park|street=P|view=p')
  const mill = full('2', '|name=mill|street=S|view=V|date=1900|type=T|photo=m.jpg')
  const conflicts = (before: string, after: string, changes: Change[], commonFields: string[] = []) =>
    reapply(page(before), page(after), changes, { idFields: ids, commonFields }).conflicts

  test('are a renamed and renumbered one where it stood', () => {
    const after = church + full('9', '|name=barn') + park
    const changes = [del(1), move(1, 'start')]
    expect(conflicts(church + mill + park, after, changes)).toEqual(
      changes.map(change => ({ change, reason: 'row-gone', candidates: [1] }))
    )
  })

  test('are ordered by place and value, then value, then place', () => {
    const followed = full('4', '|name=hall|street=H|view=V')
    const before = church + mill + park + followed
    const there = full('5', '|name=x') + full('6', '|name=y|street=S')
    const elsewhere = full('7', '|name=z|street=S') + full('8', '|name=w|street=S|view=V')
    const [conflict] = conflicts(before, church + there + park + followed + elsewhere, [del(1)])
    // Not the row that another of the old page was followed to, though it shares a value.
    expect(conflict).toEqual({ change: del(1), reason: 'row-gone', candidates: [2, 6, 5, 1] })
  })

  test('are not those elsewhere that share with it one value that many rows have', () => {
    const house = (id: string, more = ''): string => full(id, `|name=house${more}`)
    const mine = house('2', '|street=S|view=V|date=1900|type=T|photo=m.jpg')
    // Twelve of the same name, and two that have its street too, after a row that stayed.
    const others = Array.from({ length: 12 }, (_, i) => house(`${20 + i}`, '|street=Z')).join('')
    const same = house('40', '|street=S') + house('41', '|street=S')
    const before = church + mine + park
    const after = church + house('5') + park + others + same
    const [conflict] = conflicts(before, after, [del(1)])
    expect(conflict).toEqual({ change: del(1), reason: 'row-gone', candidates: [1, 15, 16] })
  })

  test.each([
    ['nothing stands there and no value is shared', park, []],
    ['only a common value is shared', park + full('9', '|name=barn|street=S'), ['street']]
  ])('are not told where %s', (_, rest, commonFields) => {
    const [conflict] = conflicts(church + mill + park, church + rest, [del(1)], commonFields)
    expect(conflict!.reason).toBe('row-gone')
    expect(conflict).not.toHaveProperty('candidates')
  })
})

describe('a row to put after one that is not there to go after', () => {
  const head = '{{Head}}\n'
  const [a, b, c, d] = ['1', '2', '3', '4'].map(n => row(`99-999-000${n}`, `n${n}`, `|photo=p${n}`))
  const section = (...rows: string[]): string => `== A ==\n${head}${rows.join('')}`
  const before = section(a!) + section(b!, c!)
  const thumb = row('99-999-0003', 'n3', '|photo=Example.jpg|thumb')
  const unclosed = '{{Row|ID=99-999-0003|name=n3|photo={{Example}}\n'

  test.each([
    ['is gone', section(a!) + section(b!)],
    ['is broken', section(a!) + section(b!, thumb)],
    ['was never closed', section(a!) + section(b!, unclosed)]
  ])('is offered tables, that where it stood first, when it %s', (_, after) => {
    const r = over(before, after, () => [add(2, '9', 1), move(0, 2, 1)])
    expect(r.changes).toEqual([])
    expect(r.conflicts).toEqual([
      { change: r.made[0], reason: 'which-section', tables: [1, 0] },
      { change: r.made[1], reason: 'which-section', tables: [1, 0], row: 0 }
    ])
  })

  test('is offered the rows it may go after, and tables, when that row is in doubt', () => {
    const [one, other] = [row('99-999-0005', 'n3'), row('99-999-0006', 'n3')]
    const old = section(a!) + section(row('99-999-0003', 'n3'))
    const after = section(a!) + section(one, other)
    const r = over(old, after, () => [add(1, '9', 1), move(0, 1, 1), add(1, '99-999-0005', 1)])
    const offered = { reason: 'which-section', tables: [1, 0], candidates: [1, 2] }
    expect(r.conflicts).toEqual([
      { change: r.made[0], ...offered },
      { change: r.made[1], ...offered, row: 0 },
      { change: r.made[2], ...offered, reason: 'id-taken', now: '99-999-0005' }
    ])
  })

  test('is offered no rows when the row it went after is gone', () => {
    const r = over(before, section(a!) + section(b!), () => [add(2, '9', 1)])
    expect(r.conflicts[0]).not.toHaveProperty('candidates')
  })

  test('is row-gone where no table takes a row', () => {
    const r = over(before, 'no list here\n', () => [add(2, '9', 1)])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'row-gone' }])
  })

  test('where the section is known and takes no row, every table that does is offered', () => {
    const three = section(a!) + section(b!) + `== B ==\n${head}${d}`
    const after = section(unclosed) + section(b!) + `== B ==\n${head}${d}`
    const r = over(three, after, () => [add(null, '9', 0)])
    expect(r.conflicts).toEqual([{ change: r.made[0], reason: 'which-section', tables: [1, 2] }])
  })

  test('an add of a taken id is offered tables too', () => {
    const split = section(a!) + section(b!)
    const r = over(section(a!, b!), split + row('99-999-0009'), () => [add(null, '99-999-0009', 0)])
    expect(r.conflicts).toEqual([
      { change: r.made[0], reason: 'id-taken', now: '99-999-0009', tables: [0, 1] }
    ])
  })
})

// Random edits by another person, against a model that knows which monument each row is, which the
// text does not tell. Two things no rule over the text can see, so they are told apart, as the
// known limit: a monument added under an id of an old row, and one given the id of a deleted row
// and rewritten at once.

const fields = ['ID', 'name', 'address', 'city', 'type', 'photo'] as const
type Field = (typeof fields)[number]
type Monument = { key: number; spoilt?: boolean } & Record<Field, string>
interface Section { key: number; heading: string; rows: Monument[] }

const ordinary = ['edit', 'delete', 'add', 'move']
const corrections = [...ordinary, 'correct']
const everything = [...corrections, 'recreate', 'share', 'swap', 'renumber', 'reuse', 'newTable', 'dropTable']
const stepped = [...everything, 'resemble', 'break', 'mend']
const values = ['name', 'address', 'city', 'type', 'photo'] as const

const render = (list: Section[]): string =>
  list
    .map(section => {
      const rows = section.rows.map(m => {
        const stray = m.spoilt ? '|stray' : ''
        return `{{Row|${fields.map(f => `${f}=${m[f]}`).join('|')}${stray}}}\n`
      })
      return `== ${section.heading} ==\n{{Head}}\n${rows.join('')}`
    })
    .join('')

/** mulberry32: the same numbers on every run. */
function random(seed: number): (below: number) => number {
  let state = seed
  return below => {
    state = (state + 0x6d2b79f5) | 0
    let t = Math.imul(state ^ (state >>> 15), 1 | state)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) % below
  }
}

/** A page of lists, what another person made of it, and the changes of a person who read the first. */
function scene(pick: (below: number) => number, operations: string[], stepped = false) {
  let last = 0
  const one = <T>(from: readonly T[]): T => from[pick(from.length)]!
  const monument = (id?: string): Monument => {
    const key = ++last
    const usual = pick(8) === 0 ? 'S/N' : pick(8) === 0 ? '' : String(key)
    return {
      key,
      ID: id ?? usual,
      name: `n${key}`,
      address: pick(4) ? `a${key}` : '',
      city: one(['P', 'Q']),
      type: one(['T', 'U']),
      photo: pick(3) ? '' : `p${key}`
    }
  }
  const section = (rows: Monument[]): Section => ({ key: ++last, heading: one(['A', 'A', 'B']), rows })
  const all = (list: Section[]): Monument[] => list.flatMap(s => s.rows)
  const old = Array.from({ length: 1 + pick(3) }, () =>
    section(Array.from({ length: pick(4) }, () => monument()))
  )
  if (all(old).length === 0) old[0]!.rows.push(monument())
  let fresh = structuredClone(old)
  const edit = (): void => {
    const rows = all(fresh)
    const operation = one(operations)
    const some = rows.length ? one(rows) : undefined
    const gone = all(old).filter(o => !rows.some(m => m.key === o.key))
    const remove = (gone: Monument): void =>
      fresh.forEach(s => (s.rows = s.rows.filter(m => m !== gone)))
    const put = (m: Monument): void => {
      if (!fresh.length) fresh.push(section([]))
      const to = one(fresh).rows
      to.splice(pick(to.length + 1), 0, m)
    }
    if (operation === 'add') put(monument(String(last + 1)))
    else if (operation === 'reuse') put(monument(one([...all(old).map(m => m.ID), 'S/N'])))
    // A monument like one that is gone, under its id: the same but for the name.
    else if (operation === 'resemble') {
      if (gone.length) put({ ...one(gone), key: ++last, name: `n${last}` })
    }
    else if (operation === 'newTable') {
      fresh.splice(pick(fresh.length + 1), 0, section(pick(2) ? [monument()] : []))
    } else if (operation === 'dropTable') fresh.splice(pick(fresh.length), 1)
    else if (operation === 'renumber') rows.forEach((m, i) => (m.ID = String(i + 1)))
    else if (operation === 'mend') rows.forEach(m => delete m.spoilt)
    else if (some === undefined) return
    else if (operation === 'recreate') {
      remove(some)
      put({ ...some, key: ++last, ID: String(last) })
    }
    else if (operation === 'edit') {
      for (let n = pick(2); n >= 0; n -= 1) {
        const field = one(values)
        if (field === 'city') some.city = one(['P', 'Q'])
        else if (field === 'type') some.type = one(['T', 'U'])
        else some[field] = `${field}${++last}`
      }
    } else if (operation === 'delete') remove(some)
    else if (operation === 'break') some.spoilt = true
    else if (operation === 'move') {
      remove(some)
      put(some)
    } else if (operation === 'correct') some.ID = `c${++last}`
    else if (operation === 'share') some.ID = one([...rows.map(m => m.ID), 'S/N'])
    else if (operation === 'swap') {
      const other = one(rows)
      ;[some.ID, other.ID] = [other.ID, some.ID]
    }
  }
  const version = (): void => {
    for (let edits = 1 + pick(3); edits > 0; edits -= 1) edit()
  }
  /** The versions saved between the old page and the fresh one. */
  const between: Section[][] = []
  version()
  for (let steps = stepped ? pick(5) : 0; steps > 0; steps -= 1) {
    between.push(structuredClone(fresh))
    // Somebody empties the page, and somebody else brings it back.
    if (pick(8) === 0) {
      between.push(fresh.map(s => ({ ...s, rows: [] })))
      fresh = structuredClone(fresh)
      if (pick(2)) continue
      between.push(structuredClone(fresh))
    }
    version()
  }

  const olds = all(old)
  const changes: Change[] = []
  const set = new Set<string>()
  for (let c = 0, count = 1 + pick(4); c < count; c += 1) {
    // Each change has a source of its own, by which it is known again in the result.
    const source: Source = { kind: 'data', name: String(changes.length) }
    const at = pick(olds.length)
    const table = pick(old.length)
    const anchor: Place =
      old[table]!.rows.length && pick(2) ? olds.indexOf(one(old[table]!.rows)) : one([null, 'start'] as const)
    const kind = one(['set', 'set', 'setId', 'delete', 'move', 'add'])
    if (kind === 'set' || kind === 'setId') {
      const field = kind === 'setId' ? 'ID' : one(values)
      const to = kind === 'setId' ? one([`w${c}`, one(olds).ID]) : one([`z${c}`, 'P', ''])
      const from = olds[at]![field]
      if (to === from || set.has(`${at} ${field}`)) continue
      set.add(`${at} ${field}`)
      changes.push({ kind: 'set', row: at, field, from, to, source })
    } else if (kind === 'delete') changes.push({ kind: 'delete', row: at, source })
    else if (kind === 'move') changes.push({ kind: 'move', row: at, after: anchor, table, source })
    else changes.push({ kind: 'add', after: anchor, table, values: [['ID', `new${c}`]], source })
  }
  return { old, fresh, changes, between }
}

/** Throws unless what a conflict tells the screen can be done on the new page. */
function takes(fresh: Page, conflict: Conflict): void {
  const { change, reason, candidates, tables, because, row, mine } = conflict
  const apply = (put: Change): void => {
    applyChanges(fresh, [put], { rowTemplate: 'Row', order: [] })
  }
  if (mine !== undefined) apply(mine)
  const placing = change.kind === 'add' || change.kind === 'move'
  if (reason === 'which-row' && because === undefined) expect(candidates!.length).toBeGreaterThan(0)
  else if (reason !== 'row-gone' && (!placing || !['which-section', 'id-taken'].includes(reason))) {
    expect(candidates).toBeUndefined()
  } else if (candidates !== undefined) expect(candidates.length).toBeGreaterThan(0)
  if (reason === 'which-section') expect(tables!.length).toBeGreaterThan(0)
  else if (reason !== 'id-taken') expect(tables).toBeUndefined()
  for (const table of tables ?? []) {
    if (change.kind !== 'add' && change.kind !== 'move') {
      throw new Error(`No section to choose for a ${change.kind}`)
    }
    // In place of a row, the start of the table or its end, whichever takes a row.
    const at = typeof change.after === 'number' ? undefined : change.after
    const after = at !== undefined ? at : takesAt(fresh, table, null) ? null : 'start'
    if (change.kind === 'add') apply({ ...change, after, table })
    else apply({ ...change, row: row!, after, table })
  }
  const chosen = ['which-row', 'which-section', 'row-gone', 'row-broken'].includes(reason)
  if (because === undefined && chosen) {
    expect(mine).toBeUndefined()
  }
  if (reason === 'value') expect(mine).toBeDefined()
  const broken = unchangeable(fresh)
  for (const candidate of candidates ?? []) {
    if (reason === 'row-gone' && broken.has(candidate)) continue
    const table = fresh.tables.findIndex(t => t.rows.includes(candidate))
    if (change.kind === 'add') apply({ ...change, after: candidate, table })
    else if (change.kind === 'set') {
      apply({ ...change, row: candidate, from: valueOf(fresh.rows[candidate]!, change.field) })
    } else if (change.kind === 'delete') apply({ ...change, row: candidate })
    else if (row === undefined || reason !== 'which-section' && reason !== 'id-taken') apply({ ...change, row: candidate, after: null, table })
    else apply({ ...change, row, after: candidate, table })
  }
}

/** Whether a monument of a version is one that the text cannot tell from one of an older. */
function hiddenBetween(olds: Monument[], news: Monument[], m: Monument): boolean | 'recreated' {
  const holders = olds.filter(o => o.ID === m.ID)
  const was = olds.find(o => o.key === m.key)
  // Nothing tells a new monument written like an old one from it.
  const copy = olds.some(o => o.ID === m.ID && values.every(f => o[f] === m[f]))
  if (was === undefined && copy) return 'recreated'
  if (m.ID === '') return false
  // A new monument with a new id and much of one that is gone may be taken for it.
  const inPlace = (o: Monument): boolean => {
    const filled = values.filter(f => o[f] !== '')
    const gone = o.ID === '' || !news.some(n => n.ID === o.ID)
    const agreed = filled.filter(f => o[f] === m[f]).length
    return gone && agreed >= 3 && agreed * 4 >= filled.length * 3
  }
  if (was === undefined) return holders.length > 0 || (olds.some(inPlace) && 'recreated')
  const rewritten = was.ID !== m.ID && values.some(f => was[f] !== m[f])
  return rewritten && holders.some(o => !news.some(n => n.key === o.key))
}

type Versions = 'one step' | 'used' | 'unused'
function compare(seed: number, cases: number, operations: string[], versions: Versions = 'one step') {
  const pick = random(seed)
  const all = (list: Section[]): Monument[] => list.flatMap(s => s.rows)
  const count = { changes: 0, kept: 0, dropped: 0, conflicts: 0, limits: 0, offered: 0, recreated: 0 }
  // Faults that only one step, not the two ends, makes a case of the known limit.
  let steps = 0
  // Changes of a row with an id of its own that is still there, and how many came back asked.
  const there = { changes: 0, asked: 0 }
  // Changes of a row that is still there under another id, its own standing nowhere now.
  const corrected = { changes: 0, followed: 0 }
  const wrong: string[] = []
  for (let i = 0; i < cases; i += 1) {
    const { old, fresh, changes, between } = scene(pick, operations, versions !== 'one step')
    const before = render(old)
    const after = render(fresh)
    // Nothing tells the rows of equal texts apart.
    if (before === after) continue
    const olds = all(old)
    const news = all(fresh)
    const passed = versions === 'used' ? between.map(list => page(render(list))) : []
    const result = reapply(page(before), page(after), changes, plain, passed)
    const nameOf = (change: Change): string => (change.source as { name: string }).name
    const kept = new Map(result.changes.map(change => [nameOf(change), change]))
    const conflicts = new Map(result.conflicts.map(c => [nameOf(c.change), c.reason]))
    const mine = new Map(result.conflicts.map(c => [nameOf(c.change), c.mine]))
    applyChanges(page(after), result.changes, { rowTemplate: 'Row', order: [] })
    for (const conflict of result.conflicts) takes(page(after), conflict)

    // A row may be handed to another monument between any two of the versions that are seen.
    const seen = versions === 'used' ? [old, ...between, fresh].map(all) : []
    const hidden = (m: Monument | undefined): boolean | 'recreated' | 'step' => {
      if (m === undefined) return false
      const ends = hiddenBetween(olds, news, m)
      if (ends !== false) return ends
      for (let at = 1; at < seen.length; at += 1) {
        const there = seen[at]!.find(o => o.key === m.key)
        if (there !== undefined && hiddenBetween(seen[at - 1]!, seen[at]!, there)) return 'step'
      }
      // Or it is written as the row meant was in some version.
      const returned = seen.some(list =>
        list.some(
          o =>
            o.key !== m.key &&
            olds.some(was => was.key === o.key) &&
            fields.every(f => o[f] === m[f])
        )
      )
      return returned && 'step'
    }
    changes.forEach((change, at) => {
      count.changes += 1
      const meant = 'row' in change ? olds[change.row]! : undefined
      const reason = conflicts.get(String(at))
      const alone = meant && olds.filter(m => m.ID === meant.ID).length === 1 && meant.ID !== ''
      if (alone && news.some(m => m.key === meant.key)) {
        there.changes += 1
        if (['which-row', 'row-gone', 'row-broken'].includes(reason!)) there.asked += 1
      }
      const got = kept.get(String(at))
      const renamed = meant && meant.ID !== '' && !news.some(m => m.ID === meant.ID)
      if (renamed && news.some(m => m.key === meant.key)) {
        corrected.changes += 1
        if (!['which-row', 'row-gone', 'row-broken'].includes(reason!)) corrected.followed += 1
      }
      const offered = mine.get(String(at))
      const fault = (
        what: string,
        taken: (Monument | undefined)[],
        limit: 'limits' | 'offered' = 'limits'
      ): void => {
        const told = taken.map(hidden)
        if (told.includes(true)) count[limit] += 1
        else if (told.includes('recreated')) count.recreated += 1
        else if (told.includes('step')) steps += 1
        else wrong.push(`${what} in case ${i}: ${JSON.stringify({ before, after, change })}`)
      }
      const reaches = (got: Change, limit: 'limits' | 'offered'): void => {
      if ('row' in got && news[got.row]!.key !== meant!.key) fault('wrong row', [news[got.row]], limit)
      const placed = got.kind === 'add' || got.kind === 'move'
      if (placed && (change.kind === 'add' || change.kind === 'move')) {
        if (typeof change.after === 'number') {
          const anchor = news[Number(got.after)]
          if (anchor?.key !== olds[change.after]!.key) fault('after a wrong row', [anchor], limit)
        } else {
          const was = old[change.table]!
          const is = fresh[got.table]!
          const mine = new Set(was.rows.map(m => m.key))
          const others = new Set(olds.map(m => m.key).filter(key => !mine.has(key)))
          // A table is nothing but its rows: with none of them left, any empty of others' will do.
          const left = news.some(m => mine.has(m.key))
          const right =
            is.key === was.key ||
            (left
              ? is.rows.some(m => mine.has(m.key))
              : !is.rows.some(m => others.has(m.key)))
          if (got.after !== change.after || !right) fault('wrong table', is.rows, limit)
        }
      }
      }
      if (offered !== undefined) reaches(offered, 'offered')
      if (got === undefined && reason !== undefined) count.conflicts += 1
      else if (got === undefined) {
        count.dropped += 1
        // Only a set of a value that its monument has already may vanish.
        const now = news.find(m => m.key === meant!.key)
        const done = change.kind === 'set' && now?.[change.field as Field] === change.to
        // Through versions a row may reach, under another identity, the value it is to get.
        const got = (m: Monument): boolean =>
          versions === 'used' && change.kind === 'set' && m[change.field as Field] === change.to
        if (!done) fault('vanished', news.filter(m => m.ID === meant!.ID || got(m)))
      } else {
        count.kept += 1
        reaches(got, 'limits')
      }
    })
  }
  return { count, there, corrected, wrong, steps }
}

describe('against a model that knows each row', () => {
  const seeds = [1, 2, 3, 4, 5]

  test.each(seeds)(
    'seed %i: no change reaches another row or vanishes, but where the text cannot tell',
    seed => {
      const { count, wrong } = compare(seed, 2000, everything)
      expect(wrong).toEqual([])
      expect(count.kept).toBeGreaterThan(2000)
      expect(count.limits).toBeLessThanOrEqual(16)
      expect(count.offered).toBeLessThanOrEqual(8)
      // A monument made anew under a new id is taken for the deleted one, by the rule.
      expect(count.recreated).toBeLessThanOrEqual(300)
    },
    30_000
  )

  test.each(seeds)('seed %i: no versions in between is as no argument', seed => {
    const pick = random(seed)
    for (let i = 0; i < 2000; i += 1) {
      const { old, fresh, changes } = scene(pick, everything)
      const [before, after] = [page(render(old)), page(render(fresh))]
      expect(reapply(before, after, changes, plain, [])).toEqual(
        reapply(before, after, changes, plain)
      )
    }
  })

  test.each(seeds)(
    'seed %i: through versions no change reaches another row but where the text cannot tell',
    seed => {
      const through = compare(seed, 2000, stepped, 'used')
      const direct = compare(seed, 2000, stepped, 'unused')
      expect(through.wrong).toEqual([])
      expect(through.steps).toBeLessThanOrEqual(60)
      expect(through.count.limits).toBeLessThan(direct.count.limits)
      expect(through.count.offered).toBeLessThan(direct.count.offered)
    },
    60_000
  )

  test.each(seeds)(
    'seed %i: a corrected id is followed, and nothing is wrong',
    seed => {
      const { count, corrected, wrong } = compare(seed, 2000, corrections)
      expect(wrong).toEqual([])
      expect(count.limits + count.offered).toBe(0)
      expect(corrected.followed / corrected.changes).toBeGreaterThan(0.5)
    },
    30_000
  )

  test.each(seeds)(
    'seed %i: after ordinary edits nothing is wrong and little is asked',
    seed => {
      const { count, there, wrong } = compare(seed, 2000, ordinary)
      expect(wrong).toEqual([])
      expect(count.limits).toBe(0)
      expect(count.offered).toBe(0)
      expect(there.asked / there.changes).toBeLessThan(0.05)
    },
    30_000
  )
})
