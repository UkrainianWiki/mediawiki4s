import { afterEach, describe, expect, it } from 'vitest'

import { decimalText } from './formats'
import { setLanguage } from './messages'

afterEach(() => setLanguage('en'))

describe('A decimal', () => {
  it.each([
    ['0.8', '0.8', '0,8'],
    ['1', '1', '1'],
    ['0', '0', '0'],
    ['10', '10', '10'],
    ['1e-7', '0.0000001', '0,0000001'],
    ['1.25E-7', '0.000000125', '0,000000125'],
    ['1.5e+21', '1,500,000,000,000,000,000,000', '1 500 000 000 000 000 000 000'],
    ['1.25e1', '12.5', '12,5'],
    ['0.99999999999999999', '0.99999999999999999', '0,99999999999999999'],
    ['0.0000000000000000000000012', '0.0000000000000000000000012', '0,0000000000000000000000012'],
    ['12345678901234567890.5', '12,345,678,901,234,567,890.5', '12 345 678 901 234 567 890,5']
  ])('of %s keeps every digit', (value, en, uk) => {
    setLanguage('en')
    expect(decimalText(value)).toBe(en)
    setLanguage('uk')
    expect(decimalText(value).replace(/\s/g, ' ')).toBe(uk)
  })
})
