import { expect, it } from 'vitest'

import lock from '../package-lock.json'

const address = /[\w.+-]+@[\w-]+(\.[\w-]+)*\.[a-z]{2,}/i

/** Whether the JSON of a package holds what may name a person. */
function namesPeople(described: object): boolean {
  return 'funding' in described || 'deprecated' in described || address.test(JSON.stringify(described))
}

// Only the packages are named, so that a failure does not print an address either.
it('The lock file has no field and no address that names a person', () => {
  expect(namesPeople({ deprecated: 'old' })).toBe(true)
  expect(namesPeople({ funding: {} })).toBe(true)
  expect(namesPeople({ license: 'ask someone@example.org' })).toBe(true)
  const found = Object.entries(lock.packages).filter(([, described]) => namesPeople(described))
  expect(found.map(([name]) => name || 'the project itself')).toEqual([])
})
