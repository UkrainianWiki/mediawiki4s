import { describe, expect, it } from 'vitest'

import addresses from '../api/samples/addresses.json'
import { contributionsOf, isAddress } from './links'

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

describe('The links to what an account did', () => {
  it('are one for each wiki, with the name as part of an address', () => {
    expect(contributionsOf('Example User/&?"', ['uk.wikipedia', 'commons.wikimedia'])).toEqual([
      {
        name: 'uk.wikipedia',
        address: 'https://uk.wikipedia.org/wiki/Special:Contributions/Example_User%2F%26%3F%22'
      },
      {
        name: 'commons.wikimedia',
        address: 'https://commons.wikimedia.org/wiki/Special:Contributions/Example_User%2F%26%3F%22'
      }
    ])
  })

  it('are none for what is no wiki', () => {
    const wikis = ['example.org/a', 'user@example', 'example', '', 'a:80.b', 'be-tarask.wikipedia']
    expect(contributionsOf('ExampleUser', wikis).map(({ name }) => name)).toEqual([
      'be-tarask.wikipedia'
    ])
  })
})
