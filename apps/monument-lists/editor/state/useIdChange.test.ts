import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'

import { oneAtATime } from '../testing/locks.ts'
import { memoryWiki, type MemoryWiki } from '../testing/memory.ts'
import { WikiError, type Params } from '../wiki/api.ts'
import type { Sight } from '../wiki/uses.ts'
import { config } from './requests.testing.ts'
import { memory } from './testing.ts'
import { taskOf, useIdChange, type Found, type Task } from './useIdChange.ts'

const from = '01-001'
const to = '01-009'
const settings = { ...config, wiki: 'uk.wikipedia.org', photoTemplates: ['Monument'], summaryTag: '#Tag', changeTag: 'tag' }
const title = 'List of things'
const textOf = (id: string, more = ''): string => `About ${from}.\n{{Monument|${id}}}\n${more}`
const change = { from, to }

let commons: MemoryWiki
let list: MemoryWiki
let storage: Storage
const pages = (count = 3): Record<string, string> =>
  Object.fromEntries(Array.from({ length: count }, (_, at) => [`File:${at + 1}.jpg`, textOf(from)]))

beforeEach(() => {
  vi.useFakeTimers()
  commons = memoryWiki(pages(), { about: { 'File:1.jpg': { categories: ['Mill'] } } })
  list = memoryWiki({ [title]: `{{Row|ID=${to}}}`, 'File:Local.jpg': textOf(from) })
  storage = memory()
})
afterEach(() => void vi.useRealTimers())

const row: Sight = { id: to, photos: ['2.jpg'], categories: ['Mill'] }
let locks = oneAtATime()
beforeEach(() => (locks = oneAtATime()))

const open = (more: object = {}, rows: Sight[] = [row]) =>
  useIdChange({
    apis: { list, commons, wikidata: list, signed: commons },
    config: settings, title, storage, locks, page: () => 7, sights: () => rows, ...more
  })
type Tab = ReturnType<typeof open>
const tasks = (found: Found): Task[] => found.uses.map(({ use }) => taskOf(use, from, to))
/** All that is waited for is let through. */
const through = async (work: Promise<unknown>): Promise<void> => {
  await vi.runAllTimersAsync()
  await work
}
const now = async (wiki: MemoryWiki, name: string): Promise<string> =>
  (await wiki.get({ action: 'query', titles: name, prop: 'revisions', rvprop: 'content' })).query.pages[0].revisions[0].slots.main.content
const edits = (wiki: MemoryWiki): Params[] => {
  const made: Params[] = []
  const edit = wiki.edit
  wiki.edit = params => {
    made.push({ ...params, at: Date.now() })
    return edit(params)
  }
  return made
}
const titles = (all: { task: Task }[]): string[] => all.map(({ task }) => task.title)

describe('what is offered', () => {
  test('is the change that the save made, kept in the browser, until it is dismissed', () => {
    const tab = open()
    tab.offer([change], 'ExampleUser')
    tab.offer([change], 'ExampleUser')
    expect(tab.changes.value).toEqual([change])
    const later = open()
    expect(later.changes.value).toEqual([])
    later.refresh()
    expect(later.changes.value).toEqual([change])
    expect(storage.getItem('monument-lists-photos:uk.wikipedia.org#7')).not.toContain('Example')
    later.dismiss(change)
    expect(storage.length).toBe(0)
  })

  test('goes from what the photos have to what the list has, where an id is changed twice', () => {
    const tab = open()
    tab.offer([change])
    tab.offer([{ from: to, to: '01-010' }])
    expect(tab.changes.value).toEqual([{ from, to: '01-010' }, { from: to, to: '01-010' }])
    tab.offer([{ from: '01-010', to: from }])
    expect(tab.changes.value).toEqual([{ from: to, to: from }, { from: '01-010', to: from }])
    tab.offer([{ from }])
    expect(tab.changes.value).toEqual([{ from: to }, { from: '01-010' }, { from }])
  })

  test('takes the pages still to be edited to the newest id too', async () => {
    const tab = open()
    refuse(commons, 2, new WikiError('blocked', ''))
    await run(tab)
    tab.offer([{ from: to, to: '01-010' }])
    expect(tab.left.value.map(one => one.to)).toEqual(['01-010', '01-010', '01-010'])
    tab.offer([{ from: '01-010', to: from }])
    expect(tab.left.value).toEqual([])
  })

  test('is nothing for a list whose config names no template of photos', () => {
    const tab = open({ config })
    tab.offer([change])
    expect([tab.changes.value, storage.length]).toEqual([[], 0])
  })
})

describe('the photos', () => {
  test('are found on both wikis, each with its group', async () => {
    const { uses, many, lists, by, untold } = await open().look(change)
    expect(uses.map(({ use, group }) => [use.title, group])).toEqual([
      ['File:1.jpg', 'likely'], ['File:2.jpg', 'likely'], ['File:3.jpg', 'unknown'], ['File:Local.jpg', 'unknown']
    ])
    expect({ many, lists, by, untold }).toEqual({ many: false, lists: [], by: 'none', untold: undefined })
  })

  test('are not told to be of the row while another one has the old id', async () => {
    const other: Sight = { id: from, photos: [], categories: [] }
    expect((await open({}, [row, other]).look(change)).untold).toBe('shared')
    expect((await open({}, [row, row]).look(change)).untold).toBe('shared')
    expect((await open({}, []).look(change)).untold).toBe('no-row')
    list = memoryWiki({ [title]: from, 'Other list': from })
    expect(await open().look(change)).toMatchObject({ untold: 'lists', lists: ['Other list'] })
  })

  test('are shown where the lists or Wikidata could not be asked, which is told, and nothing is ticked without the lists', async () => {
    const failing = (wiki: MemoryWiki): MemoryWiki => ({
      ...wiki,
      get: params =>
        params.list === 'search' ? Promise.reject(new WikiError('cirrussearch-too-busy-error', '')) : wiki.get(params)
    })
    const no = await open({ apis: { list: failing(list), commons, wikidata: list } }).look(change)
    expect(no).toMatchObject({ untold: 'unasked', unasked: ['lists'], lists: [] })
    expect(no.uses).toHaveLength(4)
    const wikidata = failing(list)
    const known = { config: { ...settings, wikidataPrefix: 'XX-' }, apis: { list, commons, wikidata } }
    const some = await open(known).look(change)
    expect([some.untold, some.unasked, some.items]).toEqual([undefined, ['items'], []])
  })

  test('of a name that the list’s wiki has a file of too are not told by the name', async () => {
    list = memoryWiki({ [title]: `{{Row|ID=${to}}}`, 'File:2.jpg': 'Another picture.' })
    const { uses } = await open().look(change)
    expect(uses.map(({ use, group }) => [use.title, group])).toEqual([
      ['File:1.jpg', 'likely'], ['File:2.jpg', 'unknown'], ['File:3.jpg', 'unknown']
    ])
  })

  test('are looked for with no more searches than are used', async () => {
    await open().look(change)
    const searches = [...list.asked, ...commons.asked].filter(one => one.list === 'search')
    expect(searches.map(one => String(one.srsearch))).toEqual([`insource:"${from}" hastemplate:"Row"`])
  })

  test('are too many over 200', async () => {
    commons = memoryWiki(pages(200))
    expect((await open().look(change)).many).toBe(true)
    list = memoryWiki({})
    expect((await open().look(change)).many).toBe(false)
  })
})

describe('the edits', () => {
  test('change the id alone, one by one with a pause, as the account that saved the list', async () => {
    const [there, here] = [edits(commons), edits(list)]
    const tab = open()
    tab.offer([change], 'ExampleUser')
    await run(tab)
    expect(await now(commons, 'File:3.jpg')).toBe(textOf(to))
    expect(titles(tab.done.value)).toEqual(['File:1.jpg', 'File:2.jpg', 'File:3.jpg', 'File:Local.jpg'])
    expect([tab.left.value, tab.passed.value, tab.halt.value]).toEqual([[], [], undefined])
    const times = [...there, ...here].map(one => Number(one.at))
    times.slice(1).forEach((at, n) => expect(at - times[n]!).toBeGreaterThanOrEqual(5000))
    expect(there[0]).toMatchObject({
      action: 'edit', pageid: 101, baserevid: 1, nocreate: true, assert: 'user', assertuser: 'ExampleUser',
      summary: `Monument ID ${from} → ${to}, while editing the list [[:w:uk:${title}|${title}]] #Tag`
    })
    expect(Object.keys(there[0]!)).not.toEqual(expect.arrayContaining(['bot']))
    expect(there[0]!.tags).toBeUndefined()
    expect(here[0]).toMatchObject({ tags: 'tag', summary: expect.stringContaining(`[[${title}]]`) })
  })

  test('take the old call out where the new id is there already', async () => {
    const both = `{{Monument|${from}}}\n{{Monument|${to}}}\nx`
    commons = memoryWiki({ 'File:1.jpg': both })
    const made = edits(commons)
    await run(open(), 1)
    expect(await now(commons, 'File:1.jpg')).toBe(`{{Monument|${to}}}\nx`)
    expect(made[0]!.summary).toMatch(/^Monument ID 01-001 removed/)
  })

  test('pass over a page changed, protected, renamed or deleted meanwhile, and go on', async () => {
    commons = memoryWiki(pages(6))
    const tab = open()
    const all = tasks(await tab.look(change))
    commons.change('File:1.jpg', text => `${text}more`)
    commons.allow('File:2.jpg', false)
    commons.move('File:3.jpg', 'File:Moved.jpg')
    commons.remove('File:4.jpg')
    commons.change('File:5.jpg', text => text.replace(`|${from}`, `|${to}`))
    await through(tab.run(all))
    expect(tab.passed.value.map(({ task, why }) => [task.title, why])).toEqual([
      ['File:1.jpg', 'changed'], ['File:2.jpg', 'protected'], ['File:3.jpg', 'moved'], ['File:4.jpg', 'gone']
    ])
    expect(tab.done.value.map(({ task, already }) => [task.title, already])).toEqual([
      ['File:5.jpg', true], ['File:6.jpg', undefined], ['File:Local.jpg', undefined]
    ])
    expect(await now(commons, 'File:1.jpg')).toBe(`${textOf(from)}more`)
  })

  test('go on after one refusal, and tell the wiki’s words', async () => {
    const made = edits(commons)
    refuse(commons, 1, new WikiError('abusefilter-disallowed', 'Not this.'))
    const tab = open()
    const began = Date.now()
    await run(tab)
    expect(tab.passed.value).toMatchObject([{ why: 'refused', message: 'Not this.' }])
    expect(tab.done.value).toHaveLength(3)
    // What the wiki refuses counts for the pause as well.
    expect(Number(made[0]!.at) - began).toBeGreaterThanOrEqual(5000)
  })

  test.each([
    ['blocked', 'blocked'], ['globalblocking-ipblocked', 'blocked'], ['ratelimited', 'too-often'],
    ['readonly', 'busy'], ['assertnameduserfailed', 'logged-out']
  ])('end with %s, and the page stays to be edited', async (code, halt) => {
    refuse(commons, 2, new WikiError(code, ''))
    const tab = open()
    await run(tab)
    expect(tab.halt.value).toBe(halt)
    expect(titles(tab.done.value)).toEqual(['File:1.jpg'])
    expect(tab.left.value.map(one => [one.title, one.sent])).toEqual([
      ['File:2.jpg', undefined], ['File:3.jpg', undefined], ['File:Local.jpg', undefined]
    ])
  })

  test('pass over a page that the account is blocked from alone, and go on', async () => {
    refuse(commons, 2, new WikiError('blocked', 'Not here.', undefined, true))
    const tab = open()
    await run(tab)
    expect(tab.halt.value).toBeUndefined()
    expect(tab.passed.value).toMatchObject([{ task: { title: 'File:2.jpg' }, why: 'blocked', message: 'Not here.' }])
    expect(tab.done.value).toHaveLength(3)
  })

  test('of a page with two ids go one after the other', async () => {
    commons = memoryWiki({ 'File:1.jpg': `{{Monument|${from}}}{{Monument|01-002}}` })
    const tab = open()
    const [{ use }] = (await tab.look(change)).uses as [Found['uses'][0]]
    await through(tab.run([taskOf(use, from, to), taskOf(use, '01-002', '01-008')]))
    expect(await now(commons, 'File:1.jpg')).toBe(`{{Monument|${to}}}{{Monument|01-008}}`)
  })
})

/** The `nth` edit fails, before it is made or, with `made`, after. */
function refuse(wiki: MemoryWiki, nth: number, error: Error, made = false): void {
  const edit = wiki.edit
  let count = 0
  wiki.edit = async params => {
    count += 1
    if (count === nth && made) await edit(params)
    if (count === nth) throw error
    return edit(params)
  }
}
async function run(tab: Tab, count = 9): Promise<void> {
  const all = tasks(await tab.look(change)).slice(0, count)
  await through(tab.run(all))
}

describe('after a lost answer', () => {
  test.each([
    ['of an edit that was made', true],
    ['of one that was not', false]
  ])('%s all ends, and the page is read before anything is sent', async (_, arrived) => {
    refuse(commons, 2, new Error('timeout'), arrived)
    const made = edits(commons)
    const tab = open()
    tab.offer([change], 'ExampleUser')
    await run(tab)
    expect(tab.halt.value).toBe('unknown')
    expect(tab.left.value[0]).toMatchObject({ title: 'File:2.jpg', sent: true })

    // The browser was closed, and nothing begins by itself.
    const later = open()
    later.refresh()
    await vi.runAllTimersAsync()
    expect(made).toHaveLength(2)
    expect(later.left.value.map(one => one.title)).toEqual(['File:2.jpg', 'File:3.jpg', 'File:Local.jpg'])
    await through(later.run())
    expect(titles(later.done.value)).toEqual(['File:2.jpg', 'File:3.jpg', 'File:Local.jpg'])
    expect(later.done.value.some(({ already }) => already)).toBe(false)
    expect(made).toHaveLength(arrived ? 3 : 4)
    expect(await now(commons, 'File:2.jpg')).toBe(textOf(to))
  })

  test('or a failure within the wiki it is not said that the wiki refused', async () => {
    refuse(commons, 1, new WikiError('internal_api_error_DBQueryError', 'x'), true)
    const tab = open()
    await run(tab)
    expect([tab.halt.value, tab.passed.value]).toEqual(['failed', []])
    expect(tab.left.value[0]).toMatchObject({ title: 'File:1.jpg', sent: true })
    await through(tab.run())
    expect(titles(tab.done.value)).toEqual(['File:1.jpg', 'File:2.jpg', 'File:3.jpg', 'File:Local.jpg'])
  })

  test('a page at which the wiki fails each time is passed over, and the others go on', async () => {
    const edit = commons.edit
    commons.edit = async params => {
      if (params.pageid === 102) throw new WikiError('internal_api_error_X', 'Caught X')
      return edit(params)
    }
    const made = edits(commons)
    const tab = open()
    await run(tab)
    expect(tab.halt.value).toBe('failed')
    await through(tab.run())
    expect(tab.halt.value).toBeUndefined()
    expect(tab.passed.value).toMatchObject([{ task: { title: 'File:2.jpg' }, why: 'failed', message: 'Caught X' }])
    expect(titles(tab.done.value)).toEqual(['File:1.jpg', 'File:3.jpg', 'File:Local.jpg'])
    expect(tab.left.value).toEqual([])
    // The pause holds after the failure too.
    const at = made.map(one => Number(one.at))
    expect(at.slice(1).every((time, n) => time - at[n]! >= 5000)).toBe(true)
  })

  test('a page to which no answer comes again stays, and is not said to have failed', async () => {
    const lost = async (): Promise<never> => {
      throw new Error('timeout')
    }
    commons.edit = lost
    const tab = open()
    await run(tab)
    await through(tab.run())
    expect([tab.halt.value, tab.passed.value]).toEqual(['unknown', []])
    expect(tab.left.value[0]).toMatchObject({ title: 'File:1.jpg', sent: true })
  })

  test('to a read nothing was sent, which is not told as unknown', async () => {
    const tab = open()
    const all = tasks(await tab.look(change))
    const get = commons.get
    commons.get = async params => {
      if (params.pageids === 102 && params.prop === 'info') throw new Error('offline')
      return get(params)
    }
    await through(tab.run(all))
    expect(tab.halt.value).toBe('no-answer')
    expect(tab.left.value[0]!.sent).toBeUndefined()
  })
})

describe('a stop', () => {
  test('ends the pause at once and leaves the others, for another day', async () => {
    const tab = open()
    const work = tab.run(tasks(await tab.look(change)))
    await vi.advanceTimersByTimeAsync(100)
    expect(titles(tab.done.value)).toEqual(['File:1.jpg'])
    tab.stop()
    await vi.advanceTimersByTimeAsync(0)
    await work
    expect(tab.halt.value).toBe('stopped')
    expect(tab.left.value).toHaveLength(3)
    // The pause holds from the last edit, by another tab too.
    const later = open()
    const more = later.run()
    await vi.advanceTimersByTimeAsync(4000)
    expect(later.done.value).toEqual([])
    await through(more)
    expect(later.done.value).toHaveLength(3)
    // The time of the last edit alone is kept.
    expect([storage.length, storage.key(0)]).toEqual([1, 'monument-lists-photos-last'])
  })

  test('while an edit is on its way waits for its end', async () => {
    let answer = (): void => {}
    const edit = commons.edit
    commons.edit = async params => {
      await new Promise<void>(resolve => (answer = resolve))
      return edit(params)
    }
    const tab = open()
    const work = tab.run(tasks(await tab.look(change)))
    await vi.advanceTimersByTimeAsync(100)
    tab.stop()
    expect(tab.running.value).toMatchObject({ title: 'File:1.jpg' })
    answer()
    await through(work)
    expect(titles(tab.done.value)).toEqual(['File:1.jpg'])
    expect(tab.halt.value).toBe('stopped')
  })

  test('is not needed to forget what is left', async () => {
    const tab = open()
    refuse(commons, 1, new WikiError('blocked', ''))
    await run(tab)
    tab.forget()
    expect([tab.left.value, storage.key(0), storage.length]).toEqual([[], 'monument-lists-photos-last', 1])
  })
})

describe('the pause', () => {
  const gaps = (made: Params[]): number[] =>
    made.slice(1).map((one, n) => Number(one.at) - Number(made[n]!.at))
  const five = (made: Params[], count: number): void => {
    expect(made).toHaveLength(count)
    for (const gap of gaps(made)) expect(gap).toBeGreaterThanOrEqual(5000)
  }

  test('holds after a lost answer', async () => {
    refuse(commons, 1, new Error('timeout'))
    const made = edits(commons)
    const tab = open()
    await run(tab, 1)
    expect(tab.halt.value).toBe('unknown')
    await through(tab.run())
    five(made, 2)
  })

  test('holds once all is done, for another choice, another tab and another list', async () => {
    commons = memoryWiki(pages(4))
    const made = edits(commons)
    const all = tasks(await open().look(change))
    const tab = open()
    await through(tab.run(all.slice(0, 1)))
    await through(tab.run(all.slice(1, 2)))
    await through(open().run(all.slice(2, 3)))
    await through(open({ page: () => 8 }).run(all.slice(3, 4)))
    five(made, 4)
  })

  test('holds where the browser keeps nothing', async () => {
    const made = edits(commons)
    const tab = open({ storage: memory({ broken: true }) })
    const all = tasks(await tab.look(change))
    await through(tab.run(all.slice(0, 1)))
    await through(tab.run(all.slice(1, 2)))
    five(made, 2)
  })
})

describe('two tabs', () => {
  test('do not edit at once', async () => {
    const made = edits(commons)
    const [a, b] = [open(), open()]
    const all = tasks(await a.look(change))
    const work = a.run(all)
    await vi.advanceTimersByTimeAsync(100)
    await b.run(all)
    expect(b.halt.value).toBe('other-tab')
    await through(work)
    expect(made).toHaveLength(3)
    // What the first has made is found made.
    await through(b.run(all))
    expect(b.done.value.every(({ already }) => already)).toBe(true)
    expect(made).toHaveLength(3)
  })

  test('make no edits where the browser has no locks, which is told', async () => {
    const made = edits(commons)
    const tab = open({ locks: null })
    const all = tasks(await tab.look(change))
    await through(tab.run(all))
    expect([tab.halt.value, made, tab.left.value]).toEqual(['no-locks', [], []])
  })

  const next = '01-010'
  const onward = { from: to, to: next }
  /** Does `what` once, as the second page is asked for so: before the answer comes. */
  const onceAsked = (asked: (params: Params) => boolean, what: () => void): void => {
    const { get } = commons
    let still = true
    commons.get = async params => {
      if (still && asked(params)) {
        still = false
        what()
      }
      return get(params)
    }
  }
  const second = (params: Params): boolean => params.pageids === 102 || params.titles === 'File:2.jpg'
  const textsNow = async (): Promise<string[]> =>
    Promise.all([1, 2, 3].map(at => now(commons, `File:${at}.jpg`)))

  test('go by the newest id that another tab’s save gives, from the pause on', async () => {
    const [a, b] = [open(), open()]
    const work = a.run(tasks(await a.look(change)))
    await vi.advanceTimersByTimeAsync(100)
    b.offer([onward])
    await through(work)
    expect(await textsNow()).toEqual([to, next, next].map(id => textOf(id)))
    expect(a.done.value.map(({ task }) => task.to)).toEqual([to, next, next, next])
    expect([a.left.value, a.passed.value, a.halt.value]).toEqual([[], [], undefined])
  })

  test.each([
    ['read', (params: Params) => second(params) && String(params.prop).includes('revisions')],
    ['looked at the last time before its edit', (params: Params) => second(params) && params.prop === 'info']
  ])('send no old goal where it changes while the page is %s', async (_, asked) => {
    const made = edits(commons)
    const [a, b] = [open(), open()]
    const all = tasks(await a.look(change))
    onceAsked(asked, () => b.offer([onward]))
    await through(a.run(all))
    expect(made.map(one => String(one.text))).toEqual([to, next, next].map(id => textOf(id)))
    expect(titles(a.done.value)).toEqual(['File:1.jpg', 'File:2.jpg', 'File:3.jpg', 'File:Local.jpg'])
    expect([a.left.value, a.passed.value]).toEqual([[], []])
  })

  test('take a page on from the id that it was just given, where the goal changes during its edit', async () => {
    const [a, b] = [open(), open()]
    const all = tasks(await a.look(change))
    const { edit } = commons
    commons.edit = async params => {
      if (params.pageid === 102 && String(params.text) === textOf(to)) b.offer([onward])
      return edit(params)
    }
    await through(a.run(all))
    expect(await textsNow()).toEqual([to, next, next].map(id => textOf(id)))
    expect([a.left.value, a.passed.value, a.halt.value]).toEqual([[], [], undefined])
  })

  test('leave a page that another tab has dropped, while it is read too', async () => {
    const made = edits(commons)
    const [a, b] = [open(), open()]
    const all = tasks(await a.look(change))
    onceAsked(second, () => b.forget())
    await through(a.run(all))
    expect(made).toHaveLength(1)
    expect([titles(a.done.value), a.passed.value, a.halt.value]).toEqual([['File:1.jpg'], [], undefined])
  })

  test('do not begin with a choice made for an id that the list has no more', async () => {
    const made = edits(commons)
    const [a, b] = [open(), open()]
    a.offer([change])
    b.refresh()
    const all = tasks(await b.look(change))
    a.offer([onward])
    await through(b.run(all, change))
    expect([b.halt.value, made, b.left.value]).toEqual(['outdated', [], []])
    await through(b.run(all.map(one => ({ ...one, to: next })), b.changes.value[0]))
    expect(b.halt.value).toBeUndefined()
    expect(made).toHaveLength(3)
  })
})
