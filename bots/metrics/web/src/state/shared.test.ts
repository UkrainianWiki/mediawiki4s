import { describe, expect, it } from 'vitest'

import { shared } from './shared'

describe('What is shared of two reports', () => {
  const before = { list: [{ n: 1 }, { n: 2 }], one: { of: null as number | null }, name: 'a' }

  it('is the earlier one where nothing changed', () => {
    expect(shared(before, structuredClone(before))).toBe(before)
  })

  it('is every part that says the same, beside what changed', () => {
    const now = structuredClone(before)
    now.list[1]!.n = 3
    const found = shared(before, now)
    expect(found).toEqual(now)
    expect(found).not.toBe(before)
    expect(found.list[0]).toBe(before.list[0])
    expect(found.one).toBe(before.one)
  })

  it('has nothing of the earlier one that is gone, and all that is new', () => {
    const list = [{ n: 1 }, { n: 2 }]
    expect(shared(list, [{ n: 1 }])).toEqual([{ n: 1 }])
    expect(shared<object>({ a: 1, b: 2 }, { a: 1 })).toEqual({ a: 1 })
    expect(shared<object>({ a: 1, b: undefined }, { a: 1, c: undefined })).toStrictEqual({
      a: 1,
      c: undefined
    })
    expect(shared<unknown>({ a: null }, { a: { b: 1 } })).toEqual({ a: { b: 1 } })
    expect(shared<unknown>([], {})).toEqual({})
    expect(shared(undefined, list)).toBe(list)
  })
})
