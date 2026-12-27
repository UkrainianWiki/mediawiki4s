// What happens to the page while it is edited: it gets another title, is deleted, protected or saved
// by others. Nothing is saved over any of it, and the changes are kept.
import { describe, expect, test } from 'vitest'

import { get, scripted, type Expected } from '../testing/wiki.ts'
import {
  config,
  first,
  key,
  latest,
  listing,
  listingOf,
  newest,
  now,
  pageid,
  saved,
  text,
  title
} from './requests.testing.ts'
import { memory } from './testing.ts'
import { useList } from './useList.ts'

const moved = 'List of other things'
const movedKey = `monument-lists:${config.wiki}:${moved}`
const missing = { query: { pages: [{ pageid, missing: true }] } }
const isGone = get({ action: 'query', prop: 'info', pageids: pageid }, missing)
const goneById = get({ ...now, pageids: pageid }, missing)

const listOver = (wiki: ReturnType<typeof scripted>, storage: Storage, page?: number) =>
  useList({ list: wiki, commons: wiki, wikidata: wiki }, config, title, storage, { page })

/** The first row has another name, and then `more` is asked. */
async function changed(...more: Expected[]) {
  const wiki = scripted(first(1, text), ...more)
  const storage = memory()
  const list = listOver(wiki, storage)
  await list.ready
  list.set(list.rows.value[0]!.key, 'name', 'x')
  return { wiki, storage, list }
}

const sent = text.replace('Mill', 'x')

describe('a page that got another title', () => {
  const asked = [latest(2, { title: moved }), newest(2, text, { title: moved })]

  test('is not saved, and its changes are kept for the new title too', async () => {
    const { wiki, storage, list } = await changed(...asked)
    const before = storage.getItem(key)
    expect(await list.save('s')).toEqual({ kind: 'away' })
    wiki.done()
    expect(list.away.value).toEqual({ kind: 'moved', title: moved, kept: 'copied' })
    expect(storage.getItem(movedKey)).toBe(before)
    expect(storage.getItem(key)).toBe(before)
    // More changes would be kept under the old title alone.
    list.set(list.rows.value[1]!.key, 'name', 'late')
    expect(list.changes.value).toHaveLength(1)
  })

  test('is found moved at the first reading, by the number of the page', async () => {
    const { storage } = await changed()
    const wiki = scripted(newest(2, text, { title: moved }))
    const again = listOver(wiki, storage, pageid)
    await again.ready
    wiki.done()
    expect(again.away.value).toMatchObject({ kind: 'moved', kept: 'copied' })
    expect(storage.getItem(movedKey)).toBe(storage.getItem(key))
  })

  test('has both where changes are kept there already, and twice adds nothing', async () => {
    const { storage, list } = await changed(...asked, ...asked)
    const theirs = {
      version: 1,
      revision: 1,
      changes: [{ kind: 'delete', row: 2, source: { kind: 'person' } }],
      held: []
    }
    storage.setItem(movedKey, JSON.stringify(theirs))
    await list.save('s')
    expect(list.away.value).toMatchObject({ kept: 'beside' })
    const record = storage.getItem(movedKey)!
    expect(JSON.parse(record)).toEqual({
      ...theirs,
      apart: [{ groups: [{ revision: 1, changes: list.changes.value }], rest: [] }]
    })
    await list.save('s')
    expect(list.away.value).toMatchObject({ kept: 'beside' })
    expect(storage.getItem(movedKey)).toBe(record)
  })

  test('leaves alone what a newer editor keeps there, and says that nothing was copied', async () => {
    const { storage, list } = await changed(...asked)
    storage.setItem(movedKey, '{"version":99}')
    await list.save('s')
    expect(list.away.value).toMatchObject({ kept: 'not' })
    expect(storage.getItem(movedKey)).toBe('{"version":99}')
  })

  test('has nothing to be kept after a save that arrived', async () => {
    const { storage, list } = await changed(
      latest(1),
      saved(1, sent),
      newest(12, sent, { title: moved })
    )
    expect(await list.save('s')).toMatchObject({ kind: 'saved' })
    expect(list.away.value).toEqual({ kind: 'moved', title: moved, kept: 'none' })
    expect(storage.getItem(movedKey)).toBeNull()
    expect(list.count.value).toBe(0)
  })

  test('is the same page again once it has its title back', async () => {
    const { list } = await changed(...asked, newest(3, text), listing(1, 3, [1, 3]))
    await list.save('s')
    await list.reload()
    expect(list.away.value).toBeUndefined()
    expect(list.count.value).toBe(1)
  })
})

test('a page that was made a redirect by hand is no list: the changes stay', async () => {
  const { wiki, storage, list } = await changed(
    latest(2),
    newest(2, '#REDIRECT [[Other]]', { redirect: true })
  )
  const before = storage.getItem(key)
  expect(await list.save('s')).toEqual({ kind: 'away' })
  wiki.done()
  expect(list.away.value).toEqual({ kind: 'redirect' })
  expect([list.count.value, list.rows.value.length]).toEqual([1, 3])
  expect(storage.getItem(key)).toBe(before)
})

test('a page that was deleted is said to be, and the save is tried anew the next time', async () => {
  const none = get({ ...now, titles: title }, { query: { pages: [{ title, missing: true }] } })
  const { wiki, list } = await changed(
    isGone,
    goneById,
    none,
    latest(1),
    saved(1, sent),
    newest(11, sent)
  )
  expect(await list.save('s')).toEqual({ kind: 'away' })
  expect(list.away.value).toEqual({ kind: 'deleted' })
  expect(list.count.value).toBe(1)
  // Restored meanwhile.
  expect(await list.save('s')).toEqual({ kind: 'saved', revision: 11 })
  expect(list.away.value).toBeUndefined()
  wiki.done()
})

test('a page deleted and made anew is as one that others saved, and is said to be new', async () => {
  const { wiki, list } = await changed(
    isGone,
    goneById,
    first(5, text.replace('School', 'Lyceum'), { pageid: 102 }),
    listingOf(1, 5, [{ revid: 5, user: 'ExampleOther' }])
  )
  expect(await list.save('s')).toEqual({ kind: 'stale' })
  wiki.done()
  expect(list.meanwhile.value).toEqual({ to: 5, names: ['ExampleOther'], all: true, remade: true })
  expect(list.rows.value.map(row => row.values.get('name'))).toEqual(['x', 'Church', 'Lyceum'])
})

test('a page that was protected is said to be, with the changes on it', async () => {
  const protection = [{ type: 'edit', level: 'sysop', expiry: 'infinity' }]
  const { list } = await changed(
    latest(2),
    newest(2, text, { protection, actions: { edit: false } }),
    listing(1, 2, [1, 2]),
    newest(3, text)
  )
  await list.save('s')
  expect(list.locked.value).toBe(true)
  expect(list.count.value).toBe(1)
  await list.reload()
  expect(list.locked.value).toBe(false)
})

describe('who saved the page meanwhile', () => {
  const newer = text.replace('School', 'Lyceum')
  const by = (revid: number, user = 'ExampleOther') => ({ revid, user })
  const others = { from: 1, to: 2, names: ['ExampleOther'], all: true }

  test('is told after a save that found the page newer, and is not kept', async () => {
    const { wiki, storage, list } = await changed(
      latest(2),
      newest(2, newer),
      listingOf(1, 2, [by(1), by(2)])
    )
    await list.save('s')
    wiki.done()
    expect(list.meanwhile.value).toEqual(others)
    list.set(list.rows.value[1]!.key, 'name', 'y')
    expect(storage.getItem(key)).not.toContain('ExampleOther')
  })

  test('is told as kept changes are found again on a newer page', async () => {
    const { storage } = await changed()
    const old = { action: 'query', revids: 1, prop: 'revisions', rvprop: 'ids|content', rvslots: 'main' }
    const page = { pageid, title, revisions: [{ revid: 1, slots: { main: { content: text } } }] }
    const wiki = scripted(
      first(2, newer),
      get(old, { query: { pages: [page] } }),
      listingOf(1, 2, [by(1), by(2)])
    )
    const again = listOver(wiki, storage)
    await again.ready
    wiki.done()
    expect(again.meanwhile.value).toEqual(others)
  })

  test('is not told of a page without changes, nor after the person has saved', async () => {
    const none = listOver(scripted(first(1, text), newest(2, newer)), memory())
    await none.ready
    await none.reload()
    expect(none.meanwhile.value).toBeUndefined()

    const made = newer.replace('Mill', 'x')
    const { list } = await changed(
      latest(2),
      newest(2, newer),
      listingOf(1, 2, [by(1), by(2)]),
      latest(2),
      saved(2, made),
      newest(12, made)
    )
    await list.save('s')
    expect(await list.save('s')).toMatchObject({ kind: 'saved' })
    expect(list.meanwhile.value).toBeUndefined()
  })
})

describe('the changes of another tab', () => {
  const theirs = sent.replace('Church', 'y')

  /** Two tabs open, then a change in each: the second has set that of the first apart. */
  async function tabs(...more: Expected[]) {
    const storage = memory()
    const a = listOver(scripted(first(1, text)), storage)
    const wiki = scripted(first(1, text), ...more)
    const b = listOver(wiki, storage)
    await Promise.all([a.ready, b.ready])
    a.set(a.rows.value[0]!.key, 'name', 'x')
    b.set(b.rows.value[1]!.key, 'name', 'y')
    return { wiki, storage, b }
  }

  test('are not told of once the page has them', async () => {
    const { wiki, storage, b } = await tabs(
      latest(2),
      newest(2, sent),
      listing(1, 2, [1, 2]),
      latest(2),
      saved(2, theirs),
      newest(12, theirs)
    )
    expect(b.unapplied.value).toMatchObject([{ what: { other: true } }])
    expect(await b.save('s')).toEqual({ kind: 'stale' })
    expect(b.unapplied.value).toEqual([])
    expect(await b.save('s')).toMatchObject({ kind: 'saved' })
    wiki.done()
    expect(storage.getItem(key)).toBeNull()
  })

  test('are told of still while the page lacks one of them', async () => {
    const { b } = await tabs(
      latest(2),
      newest(2, text.replace('School', 'Lyceum')),
      listing(1, 2, [1, 2])
    )
    await b.save('s')
    expect(b.unapplied.value).toMatchObject([{ what: { other: true } }])
  })

  test('are looked for again when the person comes back to the tab', async () => {
    const { wiki, storage, b } = await tabs(
      newest(1, text),
      newest(2, sent),
      listing(1, 2, [1, 2])
    )
    await b.lookAgain()
    expect(b.unapplied.value).toMatchObject([{ what: { other: true } }])
    await b.lookAgain()
    expect(b.unapplied.value).toEqual([])
    // Its own change is as it was, on the page as this tab has read it.
    expect(b.count.value).toBe(1)
    expect(b.revision.value?.id).toBe(1)
    expect(storage.getItem(key)).not.toContain('"other"')
    // With nothing told of another tab the wiki is not asked.
    await b.lookAgain()
    wiki.done()
  })

  test('stay told where the wiki does not answer', async () => {
    const { b } = await tabs()
    await b.lookAgain()
    expect(b.unapplied.value).toMatchObject([{ what: { other: true } }])
  })
})
