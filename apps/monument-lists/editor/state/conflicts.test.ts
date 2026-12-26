import { expect, test } from 'vitest'

import { readPage } from '../wikitext/page.ts'
import { withChange } from './conflicts.ts'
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
