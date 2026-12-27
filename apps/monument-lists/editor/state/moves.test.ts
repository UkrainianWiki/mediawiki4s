// The unsaved changes of a page that gets other titles: they are offered once, where the page is, and
// not again once they are saved; and nothing kept is gone before it stands elsewhere.
import { describe, expect, test } from 'vitest'

import { memoryWiki } from '../testing/memory.ts'
import { config, listOf, row } from './requests.testing.ts'
import { memory } from './testing.ts'
import { useList } from './useList.ts'

const [x, y, z] = ['List A', 'List B', 'List C'] as const
const rowsOf = (...names: string[]): string =>
  listOf(...names.map((name, at) => row(String(at + 1), name)))
const start = rowsOf('Mill', 'Church', 'School')
/** Where records were before they were known by the number of the page. */
const former = `monument-lists:${config.wiki}:${x}`
const numbered = (page: number): string => `monument-lists:${config.wiki}#${page}`

type List = ReturnType<typeof useList>

/** A wiki and a browser: page 101 is the list at `x`. */
function setting() {
  const wiki = memoryWiki({ [x]: start })
  const storage = memory()
  const room = { full: false }
  const set = storage.setItem
  storage.setItem = (key, value) => {
    if (room.full) throw new Error('full')
    set(key, value)
  }
  const info = async (title: string): Promise<{ pageid: number }> => {
    const answer = await wiki.get({ action: 'query', prop: 'info', titles: title })
    return (answer as { query: { pages: { pageid: number }[] } }).query.pages[0]!
  }
  const open = async (title: string, page?: number): Promise<List> => {
    const list = useList({ list: wiki, commons: wiki, wikidata: wiki }, config, title, storage, {
      page: page ?? (await info(title)).pageid
    })
    await list.ready
    return list
  }
  const names = async (title: string): Promise<string[]> =>
    (await open(title)).rows.value.map(one => one.values.get('name')!)
  return { wiki, storage, room, open, names }
}

const set = (list: List, at: number, to: string): void =>
  list.set(list.rows.value[at]!.key, 'name', to)
/** All that is offered, as changes, as questions and as text. */
const offered = (list: List): string[] =>
  [
    ...list.changes.value,
    ...list.conflicts.value.map(one => one.change),
    ...list.unapplied.value.flatMap(({ what }) => what.groups.flatMap(group => group.changes))
  ].map(change => (change.kind === 'set' ? change.to : change.kind))
const kept = (storage: Storage): string[] =>
  Array.from({ length: storage.length }, (_, at) => storage.key(at)!)

test('a page moved twice before the button is pressed has its changes under the third title', async () => {
  const { wiki, open } = setting()
  const list = await open(x)
  set(list, 0, 'mine')
  wiki.move(x, y)
  await list.save('s')
  expect(list.away.value).toMatchObject({ kind: 'moved', title: y, kept: 'kept' })
  wiki.move(y, z)
  expect((await open(z)).changes.value).toMatchObject([{ to: 'mine' }])
})

test('a page moved while the editor was closed has its changes there', async () => {
  const { wiki, storage, open, names } = setting()
  set(await open(x), 0, 'mine')
  wiki.move(x, y)
  const list = await open(y)
  expect(offered(list)).toEqual(['mine'])
  expect(await list.save('s')).toMatchObject({ kind: 'saved' })
  expect(await names(y)).toEqual(['mine', 'Church', 'School'])
  expect(kept(storage)).toEqual([])
})

describe('a page moved back after its changes were saved', () => {
  async function savedThere() {
    const all = setting()
    const old = await all.open(x)
    set(old, 0, 'mine')
    all.wiki.move(x, y)
    await old.save('s')
    expect(await (await all.open(y)).save('s')).toMatchObject({ kind: 'saved' })
    // Somebody made the value better since.
    all.wiki.change(y, text => text.replace('mine', 'better'))
    all.wiki.remove(x)
    all.wiki.move(y, x)
    return { ...all, old }
  }

  test('asks nothing, as it is opened', async () => {
    const { open } = await savedThere()
    expect(offered(await open(x))).toEqual([])
  })

  test('nor in the tab that was open all along, which goes on', async () => {
    const { old, names } = await savedThere()
    await old.reload()
    expect(old.away.value).toBeUndefined()
    expect(offered(old)).toEqual([])
    set(old, 1, 'more')
    expect(await old.save('s')).toMatchObject({ kind: 'saved' })
    expect(await names(x)).toEqual(['better', 'more', 'School'])
  })
})

test('a page moved back with nothing done meanwhile goes on as it was', async () => {
  const { wiki, open, names } = setting()
  const list = await open(x)
  set(list, 0, 'mine')
  wiki.move(x, y)
  await list.save('s')
  wiki.remove(x)
  wiki.move(y, x)
  expect(await list.save('s')).toEqual({ kind: 'stale' })
  expect(offered(list)).toEqual(['mine'])
  expect(await list.save('s')).toMatchObject({ kind: 'saved' })
  expect(await names(x)).toEqual(['mine', 'Church', 'School'])
})

describe('a new list at the old title', () => {
  test('is told nothing of what was saved', async () => {
    const { wiki, open } = setting()
    const list = await open(x)
    set(list, 0, 'mine')
    wiki.move(x, y)
    await list.save('s')
    await (await open(y)).save('s')
    wiki.remake(x, rowsOf('Another', 'Church', 'School'))
    expect(offered(await open(x))).toEqual([])
  })

  test('nor of what is unsaved yet, which stays for the page that moved', async () => {
    const { wiki, open } = setting()
    set(await open(x), 0, 'mine')
    wiki.move(x, y)
    wiki.remake(x, rowsOf('Another', 'Church', 'School'))
    const other = await open(x)
    expect(offered(other)).toEqual([])
    set(other, 1, 'here')
    expect(offered(await open(y))).toEqual(['mine'])
    expect(offered(await open(x))).toEqual(['here'])
  })

  test('is told of what was kept for a page that is no more, as text', async () => {
    const { wiki, storage, open } = setting()
    set(await open(x), 0, 'mine')
    wiki.remake(x, rowsOf('Another', 'Church', 'School'))
    const other = await open(x)
    expect(other.unapplied.value).toHaveLength(1)
    expect(offered(other)).toEqual(['mine'])
    expect(kept(storage)).toHaveLength(1)
    expect(offered(await open(x))).toEqual(['mine'])
  })
})

test('a page moved onto a title with changes of its own offers both, each once', async () => {
  const { wiki, open, names } = setting()
  wiki.remake(y, rowsOf('Mill', 'Bridge', 'School'))
  const there = await open(y)
  set(there, 1, 'theirs')
  const list = await open(x)
  set(list, 0, 'mine')
  wiki.remove(y)
  wiki.move(x, y)
  await list.save('s')
  const now = await open(y)
  expect(now.changes.value).toMatchObject([{ to: 'mine' }])
  expect(offered(now)).toEqual(['mine', 'theirs'])
  // The tab of the page that was there goes on with the one that took its title.
  await there.save('s')
  expect(offered(there)).toContain('theirs')
  expect(await now.save('s')).toMatchObject({ kind: 'saved' })
  expect((await names(y))[0]).toBe('mine')
  const last = await open(y)
  expect(offered(last)).toEqual(['theirs'])
})

describe('two tabs of a page that was moved', () => {
  test('have the changes of each offered once, and none that was saved', async () => {
    const { wiki, storage, open, names } = setting()
    const [a, b] = [await open(x), await open(x)]
    set(a, 0, 'of a')
    set(b, 1, 'of b')
    wiki.move(x, y)
    await a.save('s')
    await b.save('s')
    const there = await open(y)
    expect(offered(there).toSorted()).toEqual(['of a', 'of b'])
    set(there, 2, 'more')
    // Again in both, before and after the save under the new title.
    await a.save('s')
    await b.save('s')
    expect(await there.save('s')).toMatchObject({ kind: 'saved' })
    await a.save('s')
    await b.save('s')
    const saved = await names(y)
    expect(saved).toContain('more')
    const last = await open(y)
    expect(offered(last)).toEqual(['of a', 'of b'].filter(one => !saved.includes(one)))
    await last.save('s')
    for (const one of last.unapplied.value) last.dropUnapplied(one)
    expect(offered(await open(y))).toEqual([])
    expect(kept(storage)).toEqual([])
  })

  test('the first to be pressed only after the save brings nothing back', async () => {
    const { wiki, storage, open } = setting()
    const old = await open(x)
    set(old, 0, 'mine')
    wiki.move(x, y)
    const there = await open(y)
    await there.save('s')
    wiki.change(y, text => text.replace('mine', 'better'))
    expect(await old.save('s')).toEqual({ kind: 'away' })
    expect(old.away.value).toMatchObject({ kept: 'none' })
    expect(kept(storage)).toEqual([])
    expect(offered(await open(y))).toEqual([])
  })

  test('the first to be pressed only after work there leaves that work as it is', async () => {
    const { wiki, storage, open } = setting()
    const old = await open(x)
    set(old, 0, 'mine')
    wiki.move(x, y)
    // The move has a revision of its own, to which the changes are carried.
    wiki.change(y, text => `${text}\n`)
    set(await open(y), 1, 'more')
    const record = storage.getItem(numbered(101))
    expect(await old.save('s')).toEqual({ kind: 'away' })
    expect(old.away.value).toMatchObject({ kept: 'kept' })
    expect(storage.getItem(numbered(101))).toBe(record)
    const last = await open(y)
    expect(last.changes.value).toMatchObject([{ to: 'mine' }, { to: 'more' }])
    expect(last.unapplied.value).toEqual([])
  })

  test('of which one goes on after the page is deleted too keep what the other has', async () => {
    const { wiki, storage, open } = setting()
    const [a, b] = [await open(x), await open(x)]
    set(a, 0, 'of a')
    set(b, 1, 'of b')
    wiki.move(x, y)
    wiki.remove(x)
    await a.save('s')
    wiki.remove(y)
    await a.save('s')
    expect(a.away.value).toEqual({ kind: 'deleted' })
    set(a, 2, 'more')
    const all = kept(storage).map(key => storage.getItem(key)).join()
    for (const one of ['of a', 'of b', 'more']) expect(all).toContain(one)
  })

  test('a second press leaves alone what is done under the new title', async () => {
    const { wiki, storage, open } = setting()
    const old = await open(x)
    set(old, 0, 'mine')
    wiki.move(x, y)
    await old.save('s')
    const there = await open(y)
    there.undo()
    set(there, 0, 'other')
    set(there, 2, 'more')
    const record = storage.getItem(numbered(101))
    expect(await old.save('s')).toEqual({ kind: 'away' })
    old.keepDrafts([{ text: 'late', from: 'x', sign: 0, alone: false }], true)
    expect(storage.getItem(numbered(101))).toBe(record)
    await there.save('s')
    expect(await old.save('s')).toEqual({ kind: 'away' })
    expect(old.away.value).toMatchObject({ kept: 'none' })
    expect(kept(storage)).toEqual([])
  })
})

describe('a browser that is full', () => {
  test('as the page is moved: what did not fit in is not said to be kept, and is once it does', async () => {
    const { wiki, room, open } = setting()
    const list = await open(x)
    set(list, 0, 'mine')
    room.full = true
    set(list, 1, 'second')
    wiki.move(x, y)
    await list.save('s')
    expect(list.away.value).toMatchObject({ kept: 'not' })
    room.full = false
    await list.save('s')
    expect(list.away.value).toMatchObject({ kept: 'kept' })
    expect(offered(await open(y))).toEqual(['mine', 'second'])
  })

  test('between the two steps of taking over a record leaves it where it is, and offers it', async () => {
    const { wiki, storage, room, open } = setting()
    set(await open(x), 0, 'mine')
    const record = storage.getItem(numbered(101))
    wiki.remake(x, rowsOf('Another', 'Church', 'School'))
    room.full = true
    const list = await open(x)
    expect(offered(list)).toEqual(['mine'])
    expect(list.storageFailed.value).toBe(true)
    expect(kept(storage)).toEqual([numbered(101)])
    expect(storage.getItem(numbered(101))).toBe(record)
    set(list, 1, 'here')
    expect(storage.getItem(numbered(101))).toBe(record)
    // With room again both stand in one place.
    room.full = false
    set(list, 2, 'more')
    expect(kept(storage)).toEqual([numbered(102)])
    expect(offered(await open(x)).toSorted()).toEqual(['here', 'mine', 'more'])
  })

  test('as the page of an open tab is made anew: another tab’s changes stay too', async () => {
    const { wiki, storage, room, open } = setting()
    const [a, b] = [await open(x), await open(x)]
    set(a, 0, 'of a')
    set(b, 1, 'of b')
    wiki.remake(x, start)
    room.full = true
    await a.reload()
    expect(offered(a)).toContain('of a')
    room.full = false
    set(a, 2, 'more')
    expect(kept(storage).map(key => storage.getItem(key)).join()).toContain('of b')
    const last = await open(x)
    expect(new Set(offered(last))).toEqual(new Set(['of a', 'of b', 'more']))
  })
})

test('a record that was copied and not yet removed as the browser closed is offered once', async () => {
  const { wiki, storage, open } = setting()
  set(await open(x), 0, 'mine')
  const record = storage.getItem(numbered(101))!
  wiki.remake(x, rowsOf('Another', 'Church', 'School'))
  storage.setItem(numbered(102), record)
  expect(offered(await open(x))).toEqual(['mine'])
  expect(kept(storage)).toEqual([numbered(102)])
})

test('a page made anew under an open tab takes its changes and its record along', async () => {
  const { wiki, storage, open } = setting()
  const list = await open(x)
  set(list, 0, 'mine')
  wiki.remake(x, start)
  await list.reload()
  expect(offered(list)).toEqual(['mine'])
  expect(kept(storage)).toEqual([numbered(102)])
  expect(await list.save('s')).toMatchObject({ kind: 'saved' })
  expect(kept(storage)).toEqual([])
})

test('two tabs of a page made anew keep what each has, whichever is first to go on', async () => {
  const { wiki, storage, open } = setting()
  const [a, b] = [await open(x), await open(x)]
  set(a, 0, 'of a')
  set(b, 1, 'of b')
  wiki.remake(x, start)
  await a.save('s')
  await b.save('s')
  set(b, 2, 'more')
  const all = kept(storage).map(key => storage.getItem(key)).join()
  for (const one of ['of a', 'of b', 'more']) expect(all).toContain(one)
  expect(new Set(offered(await open(x)))).toEqual(new Set(['of a', 'of b', 'more']))
})

describe('a record written before it was known by the page’s number', () => {
  /** As it stood under the title, of an editor before. */
  async function older() {
    const all = setting()
    set(await all.open(x), 0, 'mine')
    const { title: _, ...record } = JSON.parse(all.storage.getItem(numbered(101))!)
    all.storage.clear()
    all.storage.setItem(former, JSON.stringify(record))
    return all
  }

  test('is read, and lies under the number from then on', async () => {
    const { storage, open } = await older()
    expect((await open(x)).changes.value).toMatchObject([{ to: 'mine' }])
    expect(kept(storage)).toEqual([numbered(101)])
  })

  test('is found as the page is found moved at its first reading', async () => {
    const { wiki, storage, open } = await older()
    wiki.move(x, y)
    expect((await open(x, 101)).away.value).toMatchObject({ kind: 'moved', kept: 'kept' })
    expect(kept(storage)).toEqual([numbered(101)])
    expect(offered(await open(y))).toEqual(['mine'])
  })

  test('stays where a newer editor has its own under the number, beside which it goes', async () => {
    const { storage, open } = await older()
    storage.setItem(numbered(101), '{"version":99}')
    const list = await open(x)
    expect(offered(list)).toEqual(['mine'])
    expect(storage.getItem(numbered(101))).toBe('{"version":99}')
    expect(kept(storage).toSorted()).toEqual([numbered(101), `${numbered(101)}#1`])
  })
})

test('whether a page is gone is not known: what is kept for it stays, and the list opens', async () => {
  const { wiki, storage, open } = setting()
  set(await open(x), 0, 'mine')
  wiki.remake(x, start)
  const get = wiki.get
  wiki.get = params =>
    params.pageids === 101 ? Promise.reject(new Error('offline')) : get(params)
  const list = await open(x, 102)
  expect(list.status.value).toBe('ready')
  expect(offered(list)).toEqual([])
  expect(kept(storage)).toEqual([numbered(101)])
})

test.each(['deleted', 'a redirect'])(
  'the first opening of a page that is %s meanwhile tells what is kept, as text',
  async what => {
    const { wiki, storage, open } = setting()
    const before = await open(x)
    set(before, 0, 'mine')
    before.keepDrafts([{ text: 'half', from: 'x', sign: 0, alone: false }], true)
    const record = storage.getItem(numbered(101))
    if (what === 'deleted') wiki.remove(x)
    else wiki.change(x, () => '#REDIRECT [[Other]]')
    const list = await open(x, 101)
    expect(offered(list)).toEqual(['mine'])
    expect(list.unapplied.value[0]!.what.rest).toEqual(['half'])
    // A second try tells it once.
    await list.reload()
    expect(offered(list)).toEqual(['mine'])
    expect(storage.getItem(numbered(101))).toBe(record)
  }
)
