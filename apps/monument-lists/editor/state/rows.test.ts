import { describe, expect, test } from 'vitest'

import { applyChanges } from '../wikitext/change.ts'
import { readPage, valueOf } from '../wikitext/page.ts'
import {
  addRow,
  layout,
  moveRow,
  removeRow,
  setValue,
  withField,
  type Entry,
  type Sheet
} from './rows.ts'

const templates = { row: ['Row'], header: ['Head'] }
const written = { rowTemplate: 'Row', order: ['n'] }
const rows = (...names: string[]): string => names.map(n => `{{Row\n| n = ${n}\n}}\n`).join('')
// Two tables with rows, and one with none.
const text = `== A ==\n{{Head}}\n${rows('a', 'b', 'c')}== B ==\n{{Head}}\n${rows('d', 'e')}== C ==\n{{Head}}\n`
const sheet: Sheet = { page: readPage(text, templates), first: 10 }

/** The names in the order the rows will stand in. */
const ordered = (entries: Entry[]): string[] =>
  layout(sheet, entries).flatMap(table =>
    table.map(({ row, entry }) => {
      if (row !== undefined) return valueOf(sheet.page.rows[row]!, 'n')
      const { change } = entry!
      return change.kind === 'add' ? new Map(change.values).get('n')! : ''
    })
  )

const saved = (entries: Entry[]): string[] => {
  const changes = entries.map(entry => entry.change)
  const read = readPage(applyChanges(sheet.page, changes, written), templates)
  return read.rows.map(row => valueOf(row, 'n'))
}

const keysOf = (entries: Entry[]): number[][] =>
  layout(sheet, entries).map(table =>
    table.map(slot => (slot.row === undefined ? slot.entry.key! : sheet.first + slot.row))
  )

/** The key of the row of the add or move that the second list has anew. */
function landed(before: Entry[], after: Entry[]): number | undefined {
  const made = after.find(entry => !before.some(old => old.change === entry.change))
  if (made === undefined) return undefined
  return made.change.kind === 'add' ? made.key : sheet.first + (made.change as { row: number }).row
}

/** Numbers below `n`, the same at every run. */
function random(seed: number): (n: number) => number {
  let state = seed
  return n => {
    state = (state * 48271) % 2147483647
    return state % n
  }
}

describe('the rows of a page', () => {
  test('stand as applyChanges writes them, whatever was done', () => {
    for (let seed = 1; seed <= 500; seed += 1) {
      const next = random(seed)
      let entries: Entry[] = []
      const done: string[] = []
      let key = 100
      for (let step = 0; step < 12; step += 1) {
        const keys = keysOf(entries).flat()
        const some = (): number => keys[next(keys.length)] ?? 0
        const anchors = [null, 'start' as const, some(), some(), some()]
        const anchor = anchors[next(anchors.length)]!
        const table = next(3)
        const kind = next(4)
        const before = entries
        done.push(`${['add', 'move', 'move', 'remove'][kind]} ${anchor} ${table}`)
        if (kind === 0) {
          entries = addRow(sheet, entries, key, [['n', `n${key}`]], anchor, table)
          key += 1
        } else if (kind === 3) entries = removeRow(sheet, entries, some())
        else entries = moveRow(sheet, entries, some(), anchor, table)
        const what = `seed ${seed}: ${done.join('; ')}`
        expect(saved(entries), what).toEqual(ordered(entries))
        // What was added or moved stands where it was asked to.
        const put = entries === before || kind === 3 ? undefined : landed(before, entries)
        if (put === undefined) continue
        const tables = keysOf(entries)
        const own = tables.find(t => t.includes(put))!
        if (anchor === 'start') expect(own[0], what).toBe(put)
        else if (anchor === null) expect(own.at(-1), what).toBe(put)
        else expect(own[own.indexOf(anchor) + 1], what).toBe(put)
      }
    }
  // Five hundred histories: more than the 5 s of a test on a busy machine.
  }, 30_000)

  test('are given back the same list when nothing changes', () => {
    const none: Entry[] = []
    expect(setValue(sheet, none, ['n'], 10, 'n', 'a')).toBe(none)
    expect(setValue(sheet, none, ['n'], 99, 'n', 'x')).toBe(none)
    expect(moveRow(sheet, none, 11, 10, 0)).toBe(none)
    expect(moveRow(sheet, none, 11, 11, 0)).toBe(none)
    expect(removeRow(sheet, none, 99)).toBe(none)
    expect(addRow(sheet, none, 100, [], null, 7)).toBe(none)
  })

  test('take a new field where the order of fields puts it', () => {
    const values: [string, string][] = [
      ['a', '1'],
      ['c', '3']
    ]
    const order = ['a', 'b', 'c']
    expect(withField(values, order, 'b', '2').map(([name]) => name)).toEqual(['a', 'b', 'c'])
    expect(withField(values, order, 'z', '2').map(([name]) => name)).toEqual(['a', 'c', 'z'])
  })
})
