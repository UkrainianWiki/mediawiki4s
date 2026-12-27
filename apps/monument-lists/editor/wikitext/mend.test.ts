import { expect, test } from 'vitest'

import { carried, mendedText, occurrences } from './mend.ts'

test('mends are made one after another, each in what the one before leaves', () => {
  const mends = [
    { at: 1, from: 'bc', to: 'BBCC' },
    { at: 5, from: 'd', to: '' }
  ]
  expect(mendedText('abcde', mends)).toBe('aBBCCe')
  expect(mendedText('abXde', mends)).toBeUndefined()
})

test('a mend is carried to the one place its stretch has in a newer text', () => {
  const mend = { at: 2, from: 'cd', to: 'x' }
  const was = 'abcd'
  expect(carried('abcde', mend, was)).toEqual(mend)
  expect(carried('NEW abcd', mend, was)).toEqual({ ...mend, at: 6 })
  expect(carried('ab', mend, was)).toBeUndefined()
  expect(carried('XYZ cd cd', mend, was)).toBeUndefined()
})

test('a stretch that stood twice is taken only at its own place, while both are there', () => {
  const mend = { at: 3, from: 'cd', to: '' }
  const was = 'cd cd'
  expect(carried(was, mend, was)).toEqual(mend)
  expect(carried('cd cd!', mend, was)).toEqual(mend)
  // Only the other one is left, and one that now stands where the mended one did.
  expect(carried('cd x', mend, was)).toBeUndefined()
  expect(carried('ab cd', mend, was)).toBeUndefined()
})

test('a piece is counted where it overlaps itself too', () => {
  expect(occurrences('aaa', 'aa')).toBe(2)
  expect(occurrences('aaa', '')).toBe(0)
})
