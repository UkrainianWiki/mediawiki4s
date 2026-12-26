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
