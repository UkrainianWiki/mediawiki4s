import { expect, test } from 'vitest'

import { readPage } from '../wikitext/page.ts'
import { addRow, setValue, type Sheet } from './rows.ts'
import { rowViews } from './views.ts'

const text = '== A ==\n{{Head}}\n{{Row|n=a}}\n{{Row|x|n=b}}\n'
const sheet: Sheet = { page: readPage(text, { row: ['Row'], header: ['Head'] }), first: 5 }

test('a row is told as it will be saved, and stays the same object until it changes', () => {
  const views = rowViews()
  const [a, b] = views(sheet, [])
  expect(a).toMatchObject({ key: 5, row: 0, table: 0, added: false })
  expect(b).toMatchObject({ key: 6, problem: 'positional' })
  const entries = addRow(sheet, setValue(sheet, [], [], 5, 'n', 'z'), 9, [['n', '']], null, 0)
  const [changed, same, added] = views(sheet, entries)
  expect(changed).not.toBe(a)
  expect(changed!.values.get('n')).toBe('z')
  expect(same).toBe(b)
  // A field left empty is none that the person changed.
  expect(added).toMatchObject({ key: 9, added: true, changed: new Set() })
  expect(views(sheet, entries)[2]).toBe(added)
})
