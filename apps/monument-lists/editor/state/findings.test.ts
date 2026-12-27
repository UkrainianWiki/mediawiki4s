import { expect, test } from 'vitest'

import { layoutOf, listConfig } from '../../config/lists.ts'
import { readPage } from '../wikitext/page.ts'
import { findingsOf } from './findings.ts'
import { setValue, type Entry, type Sheet } from './rows.ts'
import { rowViews } from './views.ts'

const source = { kind: 'person' as const }
const config = listConfig({
  country: 'xx',
  lang: 'en',
  project: 'wikipedia',
  rowTemplate: 'Row',
  primkey: 'id',
  fields: [{ source: 'ID', dest: 'id' }, { source: 'name' }]
})
const sheet: Sheet = {
  page: readPage('{{Row|ID=1|x}}\n{{Row|ID=2}}\n', config.templates),
  first: 0
}
const found = (entries: Entry[]) =>
  findingsOf(
    sheet,
    rowViews()(sheet, entries),
    entries,
    layoutOf(config),
    config,
    { missingFiles: new Set() }
  )

// The part without a name in the first row is a sign, told beside what the checks say.
const stray = expect.objectContaining({ row: 0, kind: 'positional' })

test('a refused change is told at its row and field', () => {
  expect(found([])).toEqual([stray])
  expect(found(setValue(sheet, [], [], 0, 'name', 'n'))).toEqual([
    stray,
    { row: 0, field: 'name', kind: 'change-refused', reason: 'wikitext', stops: true }
  ])
})

test('rows keep their findings by key after rows were added, moved and removed', () => {
  const rows = (of: string[]) => of.map(row => `{{Row|${row}}}\n`).join('')
  const page = readPage(rows(['ID=1', 'ID=2|y', 'ID=3', 'ID=1']), config.templates)
  const moved: Sheet = { page, first: 40 }
  const made: Entry[] = [
    { change: { kind: 'add', table: 0, after: 'start', values: [['ID', '3']], source }, key: 99 },
    { change: { kind: 'delete', row: 0, source } },
    { change: { kind: 'move', row: 3, table: 0, after: 'start', source } }
  ]
  const told = findingsOf(
    moved,
    rowViews()(moved, made),
    made,
    layoutOf(config),
    config,
    { missingFiles: new Set() }
  )
  expect(
    told.map(({ row, kind, other }) => [row, kind, other]).sort()
  ).toEqual([
    // The positional part is in the second row of the page, whose key is 41.
    [41, 'positional', undefined],
    [42, 'id-twice', 99],
    [99, 'id-twice', 42]
  ])
})

test('a refused delete is told where there is a place for it, its row being gone from view', () => {
  const page = readPage('{{Row|ID=1|name=a<ref>}}\n{{Row|ID=2}}\n{{Row|ID=3|name=<ref>b</ref>}}\n', config.templates)
  const held: Sheet = { page, first: 0 }
  const gone: Entry[] = [{ change: { kind: 'delete', row: 0, source } }]
  const made = findingsOf(held, rowViews()(held, gone), gone, layoutOf(config), config, {
    missingFiles: new Set()
  })
  const told = made.filter(finding => finding.kind === 'change-refused')
  expect(told).toEqual([{ kind: 'change-refused', reason: 'held', stops: true, gone: '1' }])
})
