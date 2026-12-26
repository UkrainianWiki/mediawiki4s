import { expect, test } from 'vitest'

import { layoutOf, listConfig } from '../../config/lists.ts'
import { readPage } from '../wikitext/page.ts'
import { findingsOf } from './findings.ts'
import { setValue, type Entry, type Sheet } from './rows.ts'
import { rowViews } from './views.ts'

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

test('a refused change is told at its row and field', () => {
  expect(found([])).toEqual([])
  expect(found(setValue(sheet, [], [], 0, 'name', 'n'))).toEqual([
    { row: 0, field: 'name', kind: 'change-refused', reason: 'wikitext', stops: true }
  ])
})
