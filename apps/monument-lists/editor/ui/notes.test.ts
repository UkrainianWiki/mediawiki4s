import { expect, test } from 'vitest'

import { messagesIn } from '../i18n/messages.ts'
import type { RowView } from '../state/useList.ts'
import { asking } from './asking.ts'
import { findingText, idIn } from './notes.ts'
import { config } from './testing.ts'

test('the id in a row’s text is read without its comments', () => {
  expect(idIn('{{Row|ID=<!-- old 7 -->01-001<!-- a | b -->|name=x}}', config)).toBe('01-001')
  expect(idIn('{{Row\n| ID = 01-001 <!-- unfinished\n| name = x\n}}', config)).toBe('01-001')
})

test('a removal refused after all names the row, which is gone from sight', () => {
  const msg = messagesIn(() => 'en')
  const finding = { kind: 'change-refused', reason: 'held', stops: true, gone: '99-001' } as const
  expect(findingText(msg, finding, () => 0)).toContain('Row 99-001 could not be removed')
})

test('an id changed or gone tells where else it is', () => {
  const msg = messagesIn(() => 'en')
  const use = { lists: ['Other list'], pages: 0, photos: 3, files: 1, items: [] }
  const finding = { kind: 'id-changed', id: '01-001', use, stops: false } as const
  const where = 'also used elsewhere: lists Other list; 3 files on Commons; 1 file on this wiki.'
  expect(findingText(msg, finding, () => 0)).toBe(`The row had the ID 01-001, which is ${where}`)
  expect(findingText(msg, { ...finding, gone: '01-001' }, () => 0)).toBe(
    `The ID 01-001 goes with its row, and is ${where}`
  )
})

test.each([
  [2, 1, [], 'Is on Commons.'],
  [2, 0, ['Q1'], 'Is on Commons and in Wikidata.'],
  [0, 1, [], 'Is in files of this wiki.'],
  [0, 1, ['Q1'], 'Is in files of this wiki and in Wikidata.'],
  [0, 0, ['Q1'], 'Is in Wikidata.']
])('files on this wiki alone are not said to be on Commons: %i, %i, %j', (photos, files, items, told) => {
  const use = { lists: [], pages: 0, photos, files, items }
  const finding = { kind: 'id-used', id: '01-001', use, stops: false, calm: true } as const
  expect(findingText(messagesIn(() => 'en'), finding, () => 0)).toBe(told)
})

test('the next id offered to a twin passes over one that has a comment by it', () => {
  const view = (key: number, id: string) => ({ key, values: new Map([['ID', id]]) }) as unknown as RowView
  const rows = [view(1, '01-001'), view(2, '01-001 <!-- old -->'), view(3, '01-002<!-- new -->')]
  const { ask } = asking({
    findings: () => [{ row: 2, field: 'ID', kind: 'id-twice', stops: false, other: 1 }],
    rows: () => rows,
    config: {
      ...config,
      idSeries: [{ from: 1, to: 999, label: { en: 'all' } }],
      idPrefixLength: 2,
      idSeparator: '-'
    },
    msg: messagesIn(() => 'en'),
    numberOf: key => key,
    offers: () => [],
    apply: () => {},
    commit: () => {},
    go: () => {}
  })
  expect(ask(2, new Set(['ID']), 'ID').map(action => action.label)).toContain('Take “01-003”, free on this page (others not checked)')
})
