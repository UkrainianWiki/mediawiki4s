import { expect, it } from 'vitest'

import { divided } from './paymentSums'

it('The rest of a payment is told in whole cents while its parts are typed', () => {
  expect(divided('400', ['', ''])).toEqual({
    amounts: [undefined, undefined],
    rest: '400.00',
    over: undefined,
    isWhole: false
  })
  expect(divided('0.3', ['0.1', '0.2'])).toMatchObject({ rest: '0.00', isWhole: true })
  expect(divided('400', ['350,5', ''])).toMatchObject({ rest: '49.50', isWhole: false })
  expect(divided('400', ['350', '60'])).toMatchObject({ rest: undefined, over: '10.00', isWhole: false })
})

it('A sum is typed with a comma or a point, and with spaces between the thousands', () => {
  expect(divided('1234.5', ['1 200', '34,50'])).toMatchObject({
    amounts: ['1200', '34.50'],
    isWhole: true
  })
  // Neither one thousand nor one and a bit for certain.
  for (const typed of ['1,234', '1,234.50', '-5', '0', '0.00', 'ten', '1.', '1e3']) {
    const [given] = divided('1234.5', [typed]).amounts
    expect(given, typed).toBe(typed === '1.' ? '1' : undefined)
  }
})

it('The parts of a refund have its sign, and one with thousandths can be divided to the last', () => {
  expect(divided('-50', ['20', '30'])).toMatchObject({ amounts: ['-20', '-30'], isWhole: true })
  expect(divided('1.005', ['1', '0.005'])).toMatchObject({ rest: '0.000', isWhole: true })
  expect(divided('1.005', ['1', '0.01'])).toMatchObject({ over: '0.005', isWhole: false })
})
