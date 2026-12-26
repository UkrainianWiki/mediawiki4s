import { describe, expect, it } from 'vitest'

import addresses from '../api/samples/addresses.json'
import { isAddress } from './links'

describe('An address', () => {
  it.each(addresses.taken)('that the bot takes makes a link: %j', (address) => {
    expect(isAddress(address)).toBe(true)
    expect(new URL(address).protocol).toBe('https:')
  })

  it.each(addresses.refused)('that the bot refuses makes none: %j', (address) => {
    expect(isAddress(address)).toBe(false)
  })

  it('that the browser cannot read makes none either', () => {
    expect(isAddress('https://192.0.2.999/')).toBe(false)
  })
})
