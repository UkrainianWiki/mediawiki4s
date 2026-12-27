import { describe, expect, test } from 'vitest'

import { withOrder } from './references.ts'

const add = (value: string, key = '99-2020') => withOrder(value, 'нмку2', key, ['Шаблон'])

describe('an order chosen for a reference', () => {
  test('is appended to what the field holds, as its template', () => {
    expect(add('')).toBe('{{нмку2|99-2020}}')
    expect(add('<ref>A book.</ref>')).toBe('<ref>A book.</ref>{{нмку2|99-2020}}')
    expect(add('{{нмку2|100-2019}}')).toBe('{{нмку2|100-2019}}{{нмку2|99-2020}}')
  })

  test.each([
    '{{нмку2|99-2020}}',
    '{{Нмку2 | 99-2020 }}',
    '{{Шаблон:нмку2|1=99-2020}}',
    'see {{нмку2|99-2020|p. 5}}.'
  ])('is not added twice: %s', value => expect(add(value)).toBe(value))

  test('is not told by one that is only in a comment', () => {
    expect(add('<!--{{нмку2|99-2020}}-->')).toBe('<!--{{нмку2|99-2020}}-->{{нмку2|99-2020}}')
  })
})
