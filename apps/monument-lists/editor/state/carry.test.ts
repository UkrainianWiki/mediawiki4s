import { expect, test } from 'vitest'

import { layoutOf, listConfig } from '../../config/lists.ts'
import { get, scripted } from '../testing/wiki.ts'
import { WikiError } from '../wiki/api.ts'
import { readPage } from '../wikitext/page.ts'
import { arrivalOf, readGroups, reapplyGroups, sameText, without } from './carry.ts'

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

const sent = { text: 'mine', revision: 1, account: 'ExampleUser', summary: 'Name: 1' }
const since = {
  action: 'query',
  prop: 'revisions',
  titles: 'T',
  rvprop: 'ids|user|comment',
  rvdir: 'newer',
  rvstartid: 1,
  rvendid: 2,
  rvlimit: 'max'
}
const listed = (...revisions: object[]) =>
  get(since, { query: { pages: [{ title: 'T', revisions }] } })

test.each([
  ['its summary, composed by the wiki', 'ExampleUser', ' Name: 1 ', 'arrived'],
  ['its summary hidden', 'ExampleUser', undefined, 'unknown'],
  ['its summary under another name', 'ExampleOther', 'Name: 1', 'not-arrived']
])('a newer revision with %s', async (_, user, comment, kind) => {
  const wiki = scripted(listed({ revid: 1 }, { revid: 2, user, comment }))
  expect((await arrivalOf(wiki, 'T', sent, fresh)).kind).toBe(kind)
  wiki.done()
})

test('an empty summary tells no save from another', async () => {
  const wiki = scripted(listed({ revid: 2, user: 'ExampleUser', comment: '' }))
  expect((await arrivalOf(wiki, 'T', { ...sent, summary: '' }, fresh)).kind).toBe('unknown')
})

test('where the revision that was saved over is gone, nothing is told', async () => {
  const gone = { ...listed(), error: new WikiError('nosuchrevid', 'gone') }
  expect((await arrivalOf(scripted(gone), 'T', sent, fresh)).kind).toBe('unknown')
})

test('what a save held is taken off once each', () => {
  const change = setName('b')
  const group = { revision: 1, old: page, changes: [change, change], between: [] }
  const made = [JSON.stringify(change)]
  expect(without([group], made)[0]!.changes).toEqual([change])
  expect(without([group], [...made, ...made])).toEqual([])
  expect(without([group], undefined)).toEqual([group])
})
