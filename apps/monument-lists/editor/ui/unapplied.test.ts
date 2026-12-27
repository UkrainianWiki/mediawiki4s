// Stored changes that cannot be carried to the page never keep the list from being opened, and are
// neither written over nor deleted but by the person.
import { afterEach, describe, expect, test, vi } from 'vitest'
import { nextTick } from 'vue'

import { opened, settle, shownText, text } from './review.testing.ts'
import { closeEditors, shut } from './testing.ts'

const broken = vi.hoisted(() => ({ now: false }))
vi.mock('../state/carry.ts', async original => {
  const real = await original<typeof import('../state/carry.ts')>()
  const reapplyGroups: typeof real.reapplyGroups = (...given) => {
    if (broken.now && given[1].length > 0) throw new TypeError('cannot be reapplied')
    return real.reapplyGroups(...given)
  }
  return { ...real, reapplyGroups }
})

afterEach(() => {
  broken.now = false
  vi.restoreAllMocks()
  closeEditors()
})

const main = 'monument-lists:en.wikipedia.org:List of things'
const notes = () =>
  [...document.querySelectorAll<HTMLElement>('.ml-unapplied')].map(
    note => `${note.textContent} ${note.querySelector('textarea')?.value ?? ''}`
  )
const drop = async (at = 0) => {
  document.querySelectorAll<HTMLButtonElement>('.ml-unapplied__drop')[at]!.click()
  await settle()
}
const stored = (): string => Object.values({ ...localStorage }).join()

type Record = { revision: number; changes: object[] } & { [key: string]: unknown }

/** A record of one change, as `make` leaves it, opened again. */
async function reopened(make: (record: Record) => string) {
  const first = await opened()
  await first.change()
  shut(first.editor)
  localStorage.setItem(main, make(JSON.parse(localStorage.getItem(main)!)))
  const again = await opened(text, first.wiki)
  await settle()
  return again
}

const add = { kind: 'add', after: null, table: 9, source: { kind: 'person' }, values: [['name', 'Water mill']] }
const cases: [string, (record: Record) => string][] = [
  ['cut', r => JSON.stringify(r).slice(0, -20)],
  ['of a newer version', r => JSON.stringify({ ...r, version: 2 })],
  ['of a row the page lacks', r => JSON.stringify({ ...r, changes: [{ ...r.changes[0], row: 99 }] })],
  ['of a value the row had not', r => JSON.stringify({ ...r, changes: [{ ...r.changes[0], from: 'z' }] })],
  ['of a section the page lacks', r => JSON.stringify({ ...r, changes: [add] })],
  ['with a mend of no place', r => JSON.stringify({ ...r, mends: [{ at: 5, from: 'zzz', to: 'y' }] })],
  ['of a revision that is gone', r => JSON.stringify({ ...r, revision: 777 })]
]

describe.each(cases)('a record %s', (_, make) => {
  test('is told in words, stays through later work, and goes when it is dropped', async () => {
    const again = await reopened(make)
    const kept = stored()
    expect(again.list.status.value).toBe('ready')
    expect(again.list.rows.value).toHaveLength(2)
    expect(again.list.count.value).toBe(0)
    expect(document.body.textContent).not.toContain('can’t keep unsaved changes')
    expect(notes()).toHaveLength(1)
    expect(notes()[0]).toMatch(/Name: (“Mill” → |“z” → )?“?Water mill/)
    expect(stored()).toBe(kept)

    again.list.set(again.list.rows.value[1]!.key, 'name', 'Chapel')
    await nextTick()
    shut(again.editor)
    const third = await opened(text, again.wiki)
    await settle()
    expect(third.list.count.value).toBe(1)
    expect(notes()).toHaveLength(1)
    expect(notes()[0]).toContain('Water mill')

    await drop()
    expect(notes()).toHaveLength(0)
    expect(stored()).not.toContain('Water mill')
    third.list.set(third.list.rows.value[1]!.key, 'name', 'Barn')
    shut(third.editor)
    const last = await opened(text, again.wiki)
    await settle()
    expect(notes()).toHaveLength(0)
    expect(last.list.changes.value).toMatchObject([{ to: 'Barn' }])
  })
})

test('that is no record at all is shown as it stands', async () => {
  const again = await reopened(() => 'null')
  expect(again.list.status.value).toBe('ready')
  expect(notes()[0]).toContain('null')
})

test('what can be put on the page is, beside what cannot', async () => {
  const again = await reopened(r =>
    JSON.stringify({ ...r, changes: [...r.changes, { ...r.changes[0], row: 99, to: 'Barn' }] })
  )
  expect(again.list.changes.value).toMatchObject([{ row: 0, to: 'Water mill' }])
  expect(notes()[0]).toContain('Barn')
  expect(notes()[0]).not.toContain('Water mill')
})

test('a second record that cannot be used does not push out the first', async () => {
  const again = await reopened(() => '{first')
  await again.change('Barn')
  shut(again.editor)
  const record = JSON.parse(localStorage.getItem(main)!)
  localStorage.setItem(main, JSON.stringify({ ...record, revision: 777 }))
  await opened(text, again.wiki)
  await settle()
  expect(notes()).toHaveLength(2)
  expect(notes()[0]).toContain('{first')
  expect(notes()[1]).toContain('Barn')
  await drop(0)
  expect(notes()).toHaveLength(1)
  expect(notes()[0]).toContain('Barn')
})

test('whatever fails while they are put on the page, the list opens and they are told', async () => {
  broken.now = true
  const again = await reopened(r => JSON.stringify(r))
  expect(again.list.status.value).toBe('ready')
  expect(again.list.rows.value).toHaveLength(2)
  expect(notes()[0]).toContain('Water mill')
})

test('a drop is a drop, and later changes are stored, though the browser is full', async () => {
  const set = Storage.prototype.setItem
  // Nothing larger than what is there fits in.
  vi.spyOn(Storage.prototype, 'setItem').mockImplementation(function (this: Storage, key, value) {
    if (full && value.length > (this.getItem(key) ?? '').length) throw new Error('full')
    set.call(this, key, value)
  })
  let full = false
  const again = await reopened(r => `${JSON.stringify(r)}${'x'.repeat(400)}`)
  full = true
  const kept = stored()
  await again.change('Barn')
  expect(stored()).toBe(kept)
  expect(document.body.textContent).toContain('can’t keep unsaved changes')
  await drop()
  expect(document.body.textContent).not.toContain('can’t keep unsaved changes')
  shut(again.editor)
  const last = await opened(text, again.wiki)
  await settle()
  expect(notes()).toHaveLength(0)
  expect(last.list.changes.value).toMatchObject([{ to: 'Barn' }])
})

describe('that held a save without an answer', () => {
  const doubt = { text: 'x', revision: 1, verdict: 'unknown' }

  test.each<[string, (record: Record) => string]>([
    ['cut', r => JSON.stringify({ ...r, doubt }).slice(0, -1)],
    ['of a newer version', r => JSON.stringify({ ...r, version: 2, sent: 'x' })],
    ['of a revision that is gone', r => JSON.stringify({ ...r, revision: 777, doubt: { ...doubt, revision: 777 } })],
    ['with the save damaged', r => JSON.stringify({ ...r, doubt: { a: 1 } })]
  ])('is told with it: %s', async (_, make) => {
    const again = await reopened(make)
    expect(again.list.status.value).toBe('ready')
    expect(document.querySelector('.ml-arrival')?.textContent).toContain('cannot be told')
  })

  test('and with the save damaged is sent again only behind the tick', async () => {
    const again = await reopened(r => JSON.stringify({ ...r, doubt: { a: 1 } }))
    expect(again.list.count.value).toBe(1)
    await again.review()
    expect(shownText()).toContain('cannot be told')
    expect((await again.list.save('x')).kind).toBe('doubt')
  })

  test('and is dropped leaves no doubt behind', async () => {
    const again = await reopened(r => JSON.stringify({ ...r, doubt }).slice(0, -1))
    await drop()
    await again.change('Barn')
    expect(again.list.arrival.value).toBeUndefined()
  })
})
