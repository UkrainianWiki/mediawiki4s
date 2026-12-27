import { describe, expect, it } from 'vitest'

import cases from './publishedName.cases.json'
import { nameKey } from './publishedName'

// `KeptCellSpec` holds the bot against the same table.
describe('The key of a published name', () => {
  it.each(cases)('of $name is that of the bot', ({ name, key }) => {
    expect(nameKey(name)).toBe(key)
  })
})
