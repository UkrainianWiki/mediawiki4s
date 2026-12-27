import { describe, expect, test } from 'vitest'

import { readRecord, type Stored } from './record.ts'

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

const read = (record: unknown): Stored => {
  const found = readRecord(JSON.stringify(record))
  if (!('stored' in found)) throw new Error('told as of a newer editor')
  return found.stored
}
const set = stored.changes[0]!
const gone = stored.changes[2]!

describe('a record', () => {
  test('comes back as written', () => {
    expect(read({ version: 1, ...stored })).toEqual(stored)
  })

  test.each(['not json', 'null', '[1]', '{"revision":5}'])(
    'that is none is given as it stands: %s',
    text => {
      expect(readRecord(text)).toEqual({
        stored: { revision: 0, changes: [], held: [], apart: [{ groups: [], rest: [text] }] }
      })
    }
  )

  test('that was cut is told by the changes that can be read in it, and by its open save', () => {
    const text = JSON.stringify({ version: 1, ...stored, held: [], sent: 'x "sent": {' }).slice(0, -2)
    const found = readRecord(text)
    expect(found).toMatchObject({
      stored: {
        changes: [],
        apart: [{ groups: [{ revision: 0, changes: stored.changes }], rest: [text] }],
        doubt: { verdict: 'unknown' }
      }
    })
    // The name of a save in somebody's value is no save.
    const value = JSON.stringify({ version: 1, revision: 1, changes: [{ ...set, to: '"sent":' }] })
    expect(readRecord(value.slice(0, -1))).not.toHaveProperty('stored.doubt')
  })

  test('of a newer editor is told so, with what can be read of it', () => {
    const text = JSON.stringify({ version: 2, rows: [set], doubt: {} })
    expect(readRecord(text)).toEqual({
      newer: { groups: [{ revision: 0, changes: [set] }], rest: [text] },
      doubt: { text: '', revision: 0, verdict: 'unknown' }
    })
  })

  const base = { version: 1, revision: 5, changes: [set, gone], held: [] }
  const mend = { at: 0, from: 'a', to: 'b' }
  const draft = { text: 'half', sign: 0, from: '', alone: true }

  test.each<[string, object, Partial<Stored>, unknown]>([
    ['a change', { ...base, changes: [{ ...set, to: 1 }, gone] }, { changes: [gone] }, { ...set, to: 1 }],
    ['a lost mend', { ...base, lost: [mend, { at: 1 }] }, { lost: [mend] }, { at: 1 }],
    ['a text', { ...base, drafts: [{ text: 5 }, draft] }, { drafts: [draft] }, { text: 5 }],
    ['a held group', { ...base, held: [7, { revision: 4, changes: [gone] }] }, { held: [{ revision: 4, changes: [gone] }] }, 7]
  ])('keeps what is whole beside %s that is not', (_, record, whole, damaged) => {
    const { apart, ...found } = read(record)
    expect(found).toEqual({ revision: 5, changes: [set, gone], held: [], ...whole })
    expect(apart).toEqual([{ groups: [], rest: [JSON.stringify(damaged)] }])
  })

  test.each<[string, object]>([
    ['revision', { ...base, revision: '5' }],
    ['mends', { ...base, mends: [{ at: 0 }] }],
    ['name of a part', { ...base, mands: [mend] }]
  ])('puts no change on the page whose %s is damaged', (_, record) => {
    const { changes, apart } = read(record)
    expect(changes).toEqual([])
    expect(apart![0]!.groups[0]).toMatchObject({ changes: [set, gone] })
  })

  test('with a damaged save says that there was one', () => {
    const open = { text: '', revision: 0, verdict: 'unknown' }
    expect(read({ ...base, sent: 1 }).doubt).toEqual(open)
    expect(read({ ...base, doubt: { a: 1 } }).doubt).toEqual(open)
    expect(read({ ...base, doubt: { text: 'x' } }).doubt).toEqual({ ...open, text: 'x' })
    // The text alone still tells the save.
    expect(read({ ...base, sent: 'x', about: 7 })).toMatchObject({ sent: 'x' })
  })
})
