import { describe, expect, test } from 'vitest'

import type { Apart, Stored } from './record.ts'
import { storeOf } from './store.ts'
import { memory } from './testing.ts'

const source = { kind: 'person' } as const
const empty: Stored = { revision: 5, changes: [], held: [] }
const mine: Stored = { ...empty, changes: [{ kind: 'delete', row: 1, source }] }
const theirs: Stored = { ...empty, changes: [{ kind: 'delete', row: 2, source }] }
const apart = (text: string) => ({ groups: [], rest: [text] })

function heard() {
  const told = {
    found: [] as Apart[],
    gone: [] as Apart[],
    hear: (found: Apart[], gone: Apart[]): void => {
      told.found.push(...found)
      told.gone.push(...gone)
    }
  }
  return told
}

const overwritten = (changes: Stored['changes']) => ({
  groups: [{ revision: 5, changes }],
  rest: [],
  other: true
})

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

  test('keeps its notes when a newer editor takes its place', () => {
    const storage = memory()
    const store = storeOf(storage, 'k')
    const noted = { ...mine, apart: [apart('a note')] }
    store.read()
    store.write(noted)
    storage.setItem('k', '{"version":99}')
    const told = heard()
    expect(store.write(noted, told.hear)).toBe(true)
    expect(told.gone).toEqual([])
    expect(storeOf(storage, 'k').read()?.stored?.apart).toEqual([apart('a note')])
  })

  test('keeps what another tab found that could not be put on the page', () => {
    const storage = memory()
    const store = storeOf(storage, 'k')
    store.write(mine)
    storage.setItem('k', '{cut')
    const told = heard()
    store.write(theirs, told.hear)
    expect(told.found).toEqual([apart('{cut')])
    expect(storeOf(storage, 'k').read()!.stored!.apart).toEqual([apart('{cut')])
  })

  test('sets apart the changes of another tab that it writes over, and tells them once', () => {
    const storage = memory()
    const [a, b] = [storeOf(storage, 'k'), storeOf(storage, 'k')]
    a.write(mine)
    const told = heard()
    b.write(theirs, told.hear)
    expect(told.found).toEqual([overwritten(mine.changes)])
    expect(storeOf(storage, 'k').read()!.stored).toEqual({ ...theirs, apart: told.found })
    // The other tab, writing again, is told of what it writes over, not of its own.
    const back = heard()
    a.write(mine, back.hear)
    expect(back.found).toEqual([overwritten(theirs.changes)])
    const again = heard()
    b.write({ ...theirs, apart: told.found }, again.hear)
    expect(again.found).toEqual([])
    expect(again.gone).toEqual([])
  })

  test('does not tell the changes that both tabs have', () => {
    const storage = memory()
    const [a, b] = [storeOf(storage, 'k'), storeOf(storage, 'k')]
    a.write({ ...empty, held: [{ revision: 5, changes: mine.changes }] })
    const told = heard()
    b.write(mine, told.hear)
    expect(told.found).toEqual([])
    expect(storeOf(storage, 'k').read()!.stored).toEqual(mine)
  })

  test('sets apart the texts and the lost mends of another tab too', () => {
    const storage = memory()
    const [a, b] = [storeOf(storage, 'k'), storeOf(storage, 'k')]
    const mend = { at: 1, from: 'a', to: 'b' }
    a.write({ ...empty, lost: [mend], drafts: [{ text: 't', sign: 0, from: 'f', alone: true }] })
    const told = heard()
    b.write(mine, told.hear)
    expect(told.found).toEqual([
      { groups: [{ revision: 5, changes: [], mends: [mend] }], rest: ['t'], other: true }
    ])
  })

  test('does not bring back a note that another tab dropped', () => {
    const storage = memory()
    const both = { ...mine, apart: [apart('x'), apart('y')] }
    storeOf(storage, 'k').write(both)
    const [a, b] = [storeOf(storage, 'k'), storeOf(storage, 'k')]
    a.read()
    const mineRead = b.read()!.stored!
    a.write({ ...mine, apart: [both.apart[1]!] })
    const told = heard()
    b.write(mineRead, told.hear)
    expect(told.gone).toEqual([apart('x')])
    expect(storeOf(storage, 'k').read()!.stored!.apart).toEqual([apart('y')])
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
    // The other tab's changes are what is set apart, not the note that was dropped here.
    expect(storeOf(storage, 'k').read()!.stored).toEqual({
      ...mine,
      apart: [overwritten(theirs.changes)]
    })
  })
})
