import { afterEach, describe, expect, it } from 'vitest'

import { decimalText, moneyText, rateText } from './formats'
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

describe('A sum of money', () => {
  it.each([
    ['0', '0.00', '0,00'],
    ['1234.5', '1,234.50', '1 234,50'],
    ['1234.565', '1,234.57', '1 234,57'],
    ['1.005', '1.01', '1,01'],
    ['0.999', '1.00', '1,00'],
    ['0.004', '0.00', '0,00'],
    ['12345678901234567890.125', '12,345,678,901,234,567,890.13', '12 345 678 901 234 567 890,13']
  ])('of %s has two digits after the point, rounded half up', (amount, en, uk) => {
    setLanguage('en')
    expect(moneyText(amount)).toBe(en)
    setLanguage('uk')
    expect(moneyText(amount).replace(/\s/g, ' ')).toBe(uk)
  })

  it('below 0 has its sign, but for one that is rounded to 0', () => {
    expect(moneyText('-0.5')).toBe('-0.50')
    expect(moneyText('-1234.565')).toBe('-1,234.57')
    expect(moneyText('-0.004')).toBe('0.00')
  })

  it.each(['', 'x', '1,5', 'NaN'])('is never 0 for a text that is no number: “%s”', (words) => {
    expect(moneyText(words)).toBe('not known')
  })

  it.each([
    ['1.2345678901234', '1.2346'],
    ['41.5', '41.5'],
    ['2.00004', '2'],
    ['0.00001234', '0.00001234']
  ])('has a rate with four digits after the point at most: %s', (rate, words) => {
    expect(rateText(rate)).toBe(words)
  })
})
