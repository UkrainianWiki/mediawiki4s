import { expect, test } from 'vitest'

import { layoutOf, listConfig } from '../../config/lists.ts'
import { get, scripted } from '../testing/wiki.ts'
import { WikiError } from '../wiki/api.ts'
import { readPage } from '../wikitext/page.ts'
import { arrivalOf, readGroups, reapplyGroups, sameText, without } from './carry.ts'
import { leftOf } from './left.ts'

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
const fresh = { title: 'T', page: 101, id: 2, text }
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

test('changes of the newest revision are read without a request, others that do not fit put apart', async () => {
  const wiki = scripted()
  const groups = [
    { revision: 2, changes: [{ kind: 'delete', row: 3, source } as const] },
    { revision: 2, changes: [setName('b')] },
    { revision: 1, changes: [] }
  ]
  const result = await readGroups(wiki, 'T', config, fresh, page, groups, text)
  wiki.done()
  expect(result).toMatchObject({ arrived: true, apart: [groups[0]] })
  expect(result.read).toHaveLength(1)
})

test('of a group only the changes that name what is not there are put apart', async () => {
  const other = { ...setName('b'), from: 'z' }
  const groups = [{ revision: 2, changes: [setName('b'), other] }]
  const result = await readGroups(scripted(), 'T', config, fresh, page, groups)
  expect(result.apart).toEqual([{ revision: 2, changes: [other] }])
  expect(result.read[0]!.changes).toEqual([setName('b')])
})

test('of two identical rows the one mended is not taken for the other', () => {
  const same = '{{Row|name=a}}\n'
  const old = readPage(same + same, config.templates)
  const mend = { at: same.length, from: same.trimEnd(), to: '<!-- gone -->' }
  const read = [{ revision: 1, old, mends: [mend], changes: [], between: [] }]
  const on = (now: string) =>
    reapplyGroups({ page: readPage(now, config.templates), first: 0 }, read, config, layoutOf(config), () => 9)
  expect(on(`x\n${same}`)).toMatchObject({ mends: [], lost: [mend] })
  // Saved already.
  expect(on(`${same}<!-- gone -->\ny`)).toMatchObject({ mends: [], lost: [] })
})

test('a mend whose text stood elsewhere before is told as lost', () => {
  const old = readPage('b\na\n', config.templates)
  const read = [{ revision: 1, old, mends: [{ at: 2, from: 'a', to: 'b' }], changes: [], between: [] }]
  const now = { page: readPage('b\nc\n', config.templates), first: 0 }
  expect(reapplyGroups(now, read, config, layoutOf(config), () => 9).lost).toHaveLength(1)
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

const mine = '{{Row|ID=1|name=mine}}\n'
const sent = {
  text: mine,
  revision: 1,
  account: 'ExampleUser',
  summary: 'Name: 1',
  left: leftOf(page, { page, first: 0 }, [{ change: setName('mine') }], [], mine, config)
}
/** A candidate is read, whose text decides. */
const holding = (content: string) =>
  get(
    { action: 'query', revids: 2, prop: 'revisions', rvprop: 'ids|content', rvslots: 'main' },
    {
      query: {
        pages: [{ title: 'T', revisions: [{ revid: 2, slots: { main: { content } } }] }]
      }
    }
  )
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
  ['its summary, composed by the wiki, that holds what was sent', ' Name: 1 ', mine, 'arrived'],
  ['its summary that does not', 'Name: 1', text, 'unknown']
])('a newer revision of the account with %s', async (_, comment, content, kind) => {
  const revision = { revid: 2, user: 'ExampleUser', comment }
  const wiki = scripted(listed({ revid: 1 }, revision), holding(content))
  expect((await arrivalOf(wiki, 'T', config, sent, fresh)).kind).toBe(kind)
  wiki.done()
})

test.each([
  ['its summary hidden', 'ExampleUser', undefined, 'unknown'],
  ['its summary under another name', 'ExampleOther', 'Name: 1', 'not-arrived']
])('a newer revision with %s', async (_, user, comment, kind) => {
  const wiki = scripted(listed({ revid: 1 }, { revid: 2, user, comment }))
  expect((await arrivalOf(wiki, 'T', config, sent, fresh)).kind).toBe(kind)
  wiki.done()
})

test('an empty summary tells no save from another', async () => {
  const wiki = scripted(listed({ revid: 2, user: 'ExampleUser', comment: '' }))
  expect((await arrivalOf(wiki, 'T', config, { ...sent, summary: '' }, fresh)).kind).toBe('unknown')
})

test('where the revision that was saved over is gone, nothing is told', async () => {
  const gone = { ...listed(), error: new WikiError('nosuchrevid', 'gone') }
  expect((await arrivalOf(scripted(gone), 'T', config, sent, fresh)).kind).toBe('unknown')
})

test('what a save held is taken off once each, from the revision it was made on', () => {
  const change = setName('b')
  const group = { revision: 1, old: page, changes: [change, change], between: [] }
  const made = [JSON.stringify(change)]
  const save = { text: '', revision: 1, made }
  expect(without([group], save)[0]!.changes).toEqual([change])
  expect(without([group], { ...save, made: [...made, ...made] })).toEqual([])
  expect(without([group], { ...save, revision: 2 })).toEqual([group])
  expect(without([group], { ...save, made: undefined })).toEqual([group])
})
