import { expect, test } from 'vitest'

import { listConfig } from '../config/lists.ts'
import { nextId, proposedId } from './ids.ts'

const config = listConfig(
  {
    country: 'xx',
    lang: 'en',
    project: 'wikipedia',
    rowTemplate: 'Row',
    headerTemplate: 'Head',
    primkey: 'id',
    fields: [{ source: 'ID', dest: 'id' }]
  },
  {
    idPrefixLength: 6,
    idSeparator: '-',
    idSeries: [
      { from: 1, to: 9, label: { en: 'ordinary' } },
      { from: 9001, to: 9999, label: { en: 'added' } }
    ]
  }
)

test('the next id follows the last of its series on the page', () => {
  const used = ['99-999-0001', '99-999-0003', '99-999-9001', '99-998-0007']
  expect(nextId('99-999-0001', used, config)).toBe('99-999-0004')
  expect(nextId('99-999-9001', used, config)).toBe('99-999-9002')
})

test('takes a gap where the series is at its end, and none where it is full', () => {
  expect(nextId('99-999-0009', ['99-999-0001', '99-999-0009'], config)).toBe('99-999-0002')
  const full = Array.from({ length: 9 }, (_, i) => `99-999-000${i + 1}`)
  expect(nextId('99-999-0001', full, config)).toBeUndefined()
})

test('is none for an id of no series', () => {
  expect(nextId('99-999-5000', [], config)).toBeUndefined()
  expect(nextId('other', [], config)).toBeUndefined()
})

test('a proposed id is of the series of the nearest row’s, else of the usual one', () => {
  const used = ['99-999-0001', '99-999-9004']
  expect(proposedId(['99-999-9004', '99-999-0001'], used, config)).toBe('99-999-9005')
  expect(proposedId(['99-999-0001', '99-999-9004'], used, config)).toBe('99-999-0002')
  // Of no series.
  expect(proposedId(['99-999-5000'], used, config)).toBe('99-999-0002')
})
