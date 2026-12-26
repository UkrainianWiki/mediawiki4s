import { describe, expect, test } from 'vitest'

import { readRecord, writeRecord, type Stored } from './record.ts'
import { memory } from './testing.ts'

const source = { kind: 'person' } as const
const stored: Stored = {
  revision: 5,
  changes: [
    { kind: 'set', row: 0, field: 'a', from: '', to: 'b', source },
    { kind: 'add', after: 'start', table: 0, values: [['a', 'b']], source },
    { kind: 'delete', row: 1, source },
    { kind: 'move', row: 2, after: null, table: 0, source: { kind: 'data', name: 'register' } }
  ],
  held: [{ revision: 4, changes: [{ kind: 'delete', row: 0, source }] }],
  sent: 'text'
}

describe('the stored changes', () => {
  test('come back as written, and go when there is nothing to keep', () => {
    const storage = memory()
    expect(writeRecord(storage, 'k', stored)).toBe(true)
    expect(readRecord(storage, 'k')).toEqual({ stored })
    expect(writeRecord(storage, 'k', { revision: 5, changes: [], held: [] })).toBe(true)
    expect(storage.length).toBe(0)
    expect(readRecord(storage, 'k')).toEqual({})
  })

  test.each([
    'not json',
    'null',
    '{"version":2,"revision":5,"changes":[],"held":[]}',
    '{"version":1,"revision":"5","changes":[],"held":[]}',
    '{"version":1,"revision":5,"changes":[{"kind":"set","row":0}],"held":[]}',
    '{"version":1,"revision":5,"changes":[{"kind":"delete","row":-1,"source":{"kind":"person"}}],"held":[]}',
    '{"version":1,"revision":5,"changes":[],"held":[{"revision":4}]}',
    '{"version":1,"revision":5,"changes":[],"held":[],"sent":1}'
  ])('of another shape are told as damaged: %s', text => {
    const storage = memory()
    storage.setItem('k', text)
    expect(readRecord(storage, 'k')).toEqual({ failed: true })
  })

  test('that cannot be read or written are told, not thrown', () => {
    const storage = memory({ broken: true })
    expect(readRecord(storage, 'k')).toEqual({ failed: true })
    expect(writeRecord(storage, 'k', stored)).toBe(false)
    expect(writeRecord(storage, 'k', { revision: 5, changes: [], held: [] })).toBe(false)
  })
})
