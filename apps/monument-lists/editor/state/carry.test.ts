import { expect, test } from 'vitest'

import { layoutOf, listConfig } from '../../config/lists.ts'
import { scripted } from '../testing/wiki.ts'
import { readPage } from '../wikitext/page.ts'
import { readGroups, reapplyGroups, sameText } from './carry.ts'

const config = listConfig({
  country: 'xx',
  lang: 'en',
  project: 'wikipedia',
  rowTemplate: 'Row',
  primkey: 'id',
  fields: [{ source: 'ID', dest: 'id' }, { source: 'name' }]
})
const source = { kind: 'person' } as const
const text = '{{Row|ID=1|name=a}}\n'
const page = readPage(text, config.templates)
const fresh = { title: 'T', id: 2, text }
const setName = (to: string) =>
  ({ kind: 'set', row: 0, field: 'name', from: 'a', to, source }) as const

test('the text of a saved page may have lost its end', () => {
  expect(sameText('a\n', 'a')).toBe(true)
  expect(sameText('a', 'b')).toBe(false)
})

test('the wiki stores a text composed, however it was typed', () => {
  // A letter with its accent as one code point, and as two.
  expect(sameText('caf\u00e9', 'cafe\u0301\n')).toBe(true)
})

test('changes of the newest revision are read without a request, others that do not fit dropped', async () => {
  const wiki = scripted()
  const groups = [
    { revision: 2, changes: [{ kind: 'delete', row: 3, source } as const] },
    { revision: 2, changes: [setName('b')] },
    { revision: 1, changes: [] }
  ]
  const result = await readGroups(wiki, 'T', config, fresh, page, groups, text)
  wiki.done()
  expect(result).toMatchObject({ arrived: true, dropped: true })
  expect(result.read).toHaveLength(1)
})

test('of two sets of a field the one of the later group stays', () => {
  const read = [setName('b'), setName('c')].map(change => ({
    revision: 2,
    old: page,
    changes: [change],
    between: []
  }))
  let key = 10
  const { entries } = reapplyGroups(
    { page, first: 0 },
    read,
    config,
    layoutOf(config),
    () => key++
  )
  expect(entries.map(entry => entry.change)).toEqual([setName('c')])
})
