import { expect, test } from 'vitest'

import { carried, mendedText } from './mend.ts'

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
  expect(carried('abcd', mend)).toEqual(mend)
  expect(carried('NEW abcd', mend)).toEqual({ ...mend, at: 6 })
  expect(carried('ab', mend)).toBeUndefined()
  expect(carried('XYZ cd cd', mend)).toBeUndefined()
})
