import { expect, test } from 'vitest'

import { summaryOf, type Edited } from './summary.ts'

const set = (id: string, ...fields: string[]): Edited => ({ id, fields, marks: [] })

test('names the rows by id with their fields, then their number', () =>
  expect(summaryOf([set('1', 'name', 'town'), set('2', 'name')])).toBe('1: name, town; 2: name (∑ 2)'))

test('tells added, deleted and moved rows without words, and a row without an id', () =>
  expect(
    summaryOf([
      { id: '', fields: [], marks: ['add'] },
      { id: '2', fields: [], marks: ['delete'] },
      { id: '3', fields: ['name'], marks: ['move'] }
    ])
  ).toBe('?: +; 2: −; 3: name, ↕ (∑ 3)'))

test('names three rows at most, and ends with the link', () =>
  expect(
    summaryOf(
      ['1', '2', '3', '4'].map(id => set(id, 'a')),
      '([[Project:Editor]])'
    )
  ).toBe('1: a; 2: a; 3: a; … (∑ 4) ([[Project:Editor]])'))

test('is at most 500 characters, keeping the number and the link', () => {
  const long = summaryOf([set('1', 'ї'.repeat(600))], '[[L]]')
  expect([...long]).toHaveLength(500)
  expect(long.endsWith('… (∑ 1) [[L]]')).toBe(true)
  // Counted as the wiki does, by characters and not by UTF-16 units.
  expect([...summaryOf([set('1', '𐐀'.repeat(600))])]).toHaveLength(500)
})
