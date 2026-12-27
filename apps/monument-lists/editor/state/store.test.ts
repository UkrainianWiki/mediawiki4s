import { describe, expect, test } from 'vitest'

import type { Stored } from './record.ts'
import { storeOf } from './store.ts'
import { memory } from './testing.ts'

const source = { kind: 'person' } as const
const empty: Stored = { revision: 5, changes: [], held: [] }
const mine: Stored = { ...empty, changes: [{ kind: 'delete', row: 1, source }] }
const theirs: Stored = { ...empty, changes: [{ kind: 'delete', row: 2, source }] }
const apart = (text: string) => ({ groups: [], rest: [text] })

describe('the record in the browser', () => {
  test('comes back as written, and goes when there is nothing to keep', () => {
    const storage = memory()
    const store = storeOf(storage, 'k')
    expect(store.write(mine)).toBe(true)
    expect(storeOf(storage, 'k').read()).toEqual({ stored: mine })
    expect(store.write(empty)).toBe(true)
    expect(storage.length).toBe(0)
    expect(store.read()).toEqual({ stored: undefined })
  })

  test('that cannot be read or written is told, not thrown', () => {
    const store = storeOf(memory({ broken: true }), 'k')
    expect(store.read()).toBeUndefined()
    expect(store.write(mine)).toBe(false)
    expect(store.write(empty)).toBe(false)
    expect(store.remove()).toBe(false)
  })

  test('is removed only while it is as this tab last had it', () => {
    const storage = memory()
    const [a, b] = [storeOf(storage, 'k'), storeOf(storage, 'k')]
    a.write(mine)
    b.write(theirs)
    a.remove()
    expect(storage.length).toBe(1)
    b.remove()
    expect(storage.length).toBe(0)
  })

  test('of a newer editor stays as it is, ours standing beside it', () => {
    const storage = memory()
    const store = storeOf(storage, 'k')
    store.write(mine)
    // The newer editor is in another tab, and writes meanwhile.
    const newer = '{"version":2}'
    storage.setItem('k', newer)
    store.write(theirs)
    expect(storage.getItem('k')).toBe(newer)
    const again = storeOf(storage, 'k')
    expect(again.read()).toEqual({ stored: theirs, newer: { apart: apart(newer), doubt: undefined } })
    again.write(mine)
    expect(storage.getItem('k')).toBe(newer)
    // What the newer editor wrote since is not what the person drops.
    storage.setItem('k', '{"version":2,"rows":[]}')
    again.dropNewer()
    expect(storage.getItem('k')).toContain('rows')
    storage.setItem('k', newer)
    expect(again.dropNewer()).toBe(true)
    expect(storage.getItem('k')).toBeNull()
    expect(storeOf(storage, 'k').read()).toEqual({ stored: mine })
  })

  test('keeps what another tab found that could not be put on the page', () => {
    const storage = memory()
    const store = storeOf(storage, 'k')
    store.write(mine)
    storage.setItem('k', '{cut')
    store.write(theirs)
    store.write(theirs)
    expect(storeOf(storage, 'k').read()!.stored!.apart).toEqual([apart('{cut')])
  })

  test('does not bring back what the person dropped, though another tab has it yet', () => {
    const storage = memory()
    const both = { ...mine, apart: [apart('x')] }
    storeOf(storage, 'k').write(both)
    const [a, b] = [storeOf(storage, 'k'), storeOf(storage, 'k')]
    a.read()
    b.read()
    b.write({ ...both, changes: theirs.changes })
    a.write(mine)
    expect(storeOf(storage, 'k').read()!.stored).toEqual(mine)
  })
})
