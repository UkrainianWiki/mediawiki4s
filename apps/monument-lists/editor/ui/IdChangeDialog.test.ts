import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, expect, describe, test, vi } from 'vitest'
import { nextTick } from 'vue'

import { hashOf } from '../state/photoRecord.ts'
import type { useList } from '../state/useList.ts'
import { oneAtATime } from '../testing/locks.ts'
import { memoryWiki, type MemoryWiki } from '../testing/memory.ts'
import { WikiError, type Params } from '../wiki/api.ts'
import { reviewButton, settle } from './review.testing.ts'
import { closeEditors, config, listOf, openEditor, row, shut, title } from './testing.ts'

const from = '01-001'
const to = '01-009'
const settings = { ...config, photoTemplates: ['Monument'], wikidataPrefix: 'XX-' }
const text = listOf(row(from, 'Mill'), row('01-002', 'Church'))
const photo = (id: string): string => `A mill.\n{{Monument|${id}}}\n`

let commons: MemoryWiki
let list: MemoryWiki
beforeEach(() => {
  commons = memoryWiki(
    { 'File:A.jpg': photo(from), 'File:B.jpg': photo(from), 'Category:Mill': photo(from) },
    { about: { 'File:A.jpg': { categories: ['Mill', 'Mills'], thumb: 'data:,a' } } }
  )
  list = memoryWiki({ [title]: text })
  Object.defineProperty(navigator, 'locks', { value: oneAtATime(), configurable: true })
})
afterEach(closeEditors)

const apis = (signed: MemoryWiki | undefined = commons) => ({
  list, commons, wikidata: list, ...(signed && { signed })
})
const open = async (given = {}) => {
  const { editor } = await openEditor(text, {
    wiki: list, settings, given: { apis: apis(), ...given }
  })
  return { editor, list: (editor.vm as unknown as { list: ReturnType<typeof useList> }).list }
}
const page = (): string => document.body.textContent!.replace(/\s+/g, ' ')
const buttons = (): HTMLButtonElement[] => [...document.body.querySelectorAll('button')]
const find = (label: string): HTMLButtonElement | undefined =>
  buttons().find(one => one.textContent!.trim() === label)
const press = async (label: string) => {
  const button = find(label)
  if (!button) throw new Error(`no button ${label}: ${buttons().map(b => b.textContent!.trim()).join(' | ')}`)
  button.click()
  await settle()
}
const boxes = (): HTMLInputElement[] => [...document.querySelectorAll<HTMLInputElement>('.ml-photos li input[type="checkbox"]')]
const box = (name: string): HTMLInputElement =>
  boxes().find(one => one.getAttribute('aria-label') === `Change the ID on ${name}`)!
const click = async (input: HTMLInputElement) => {
  input.click()
  await settle()
}
const now = async (wiki: MemoryWiki, name: string): Promise<string> =>
  (await wiki.get({ action: 'query', titles: name, prop: 'revisions', rvprop: 'content' })).query.pages[0].revisions[0].slots.main.content

async function save(editor: VueWrapper): Promise<void> {
  await reviewButton(editor).trigger('click')
  await settle()
  await press('Save')
}
/** The id is changed and saved, and the window of its photos opened. */
async function changed(given = {}) {
  const all = await open(given)
  all.list.set(all.list.rows.value[0]!.key, 'ID', to)
  await nextTick()
  await save(all.editor)
  await press('Close')
  return all
}
async function looked(given = {}) {
  const all = await changed(given)
  await press(`Photos with ${from}…`)
  return all
}

describe('the offer', () => {
  test('comes once the list is saved, not before', async () => {
    const { editor, list: state } = await open()
    state.set(state.rows.value[0]!.key, 'ID', to)
    await settle()
    expect(find(`Photos with ${from}…`)).toBeUndefined()
    await save(editor)
    await press('Close')
    expect(page()).toContain(`The ID ${from} is now ${to} in the list.`)
    expect(find(`Photos with ${from}…`)).toBeDefined()
  })

  test('does not come after a refused save, nor of another value', async () => {
    const { editor, list: state } = await open()
    const { edit } = list
    list.edit = () => Promise.reject(new WikiError('protectedpage', 'No'))
    state.set(state.rows.value[0]!.key, 'ID', to)
    await nextTick()
    await save(editor)
    expect(document.querySelector('.ml-photo-offers')).toBeNull()
    list.edit = edit
    await press('Cancel')
    state.set(state.rows.value[0]!.key, 'ID', from)
    state.set(state.rows.value[0]!.key, 'name', 'x')
    await nextTick()
    await save(editor)
    expect(document.querySelector('.ml-photo-offers')).toBeNull()
  })

  test('comes with a save that the browser sent twice, told as saved', async () => {
    const { edit } = list
    list.edit = async params => {
      await edit(params)
      return { edit: { result: 'Success', nochange: true } }
    }
    const { editor, list: state } = await open()
    state.set(state.rows.value[0]!.key, 'ID', to)
    await nextTick()
    await save(editor)
    expect(page()).toContain('The page is saved.')
    expect(document.querySelector('.ml-review__outcome a')!.getAttribute('href')).toContain('Special:Diff/')
    await press('Close')
    expect(find(`Photos with ${from}…`)).toBeDefined()
  })

  test('comes too where another edit made the page so, which is told', async () => {
    const other = async (user: string, comment: string) => {
      list.edit = async params => {
        list.change(title, () => String(params.text), { user, comment })
        return { edit: { result: 'Success', nochange: true } }
      }
      const { editor, list: state } = await open()
      state.set(state.rows.value[0]!.key, 'ID', to)
      await nextTick()
      await save(editor)
      const said = page()
      await press('Cancel')
      expect(find(`Photos with ${from}…`)).toBeDefined()
      shut(editor)
      return said
    }
    expect(await other('ExampleOther', 'x')).toContain('Somebody else has saved the same meanwhile')
    list = memoryWiki({ [title]: text })
    localStorage.clear()
    expect(await other('ExampleUser', 'x')).toContain('The page has all these changes already')
  })

  test('stays after a reload, until it is dismissed', async () => {
    const { editor } = await changed()
    shut(editor)
    const again = await open()
    await settle()
    expect(find(`Photos with ${from}…`)).toBeDefined()
    again.editor.find('.ml-photo-offers__dismiss').element.dispatchEvent(new Event('click'))
    await settle()
    expect(find(`Photos with ${from}…`)).toBeUndefined()
  })
})

describe('the window', () => {
  test('says what it edits, where, how many pages and as whom, before its button', async () => {
    list = memoryWiki({ [title]: text, 'File:Here.jpg': photo(from) })
    await looked()
    expect(page()).toContain('This edits other pages, not the list.')
    await click(box('File:A.jpg'))
    await click(box('File:Here.jpg'))
    expect(page()).toContain(
      '2 pages will be edited: 1 on Wikimedia Commons, 1 on en.wikipedia.org. Each is a separate edit by ExampleUser'
    )
    expect(find('Change on 2 pages')!.disabled).toBe(false)
  })

  test('shows each page with its picture and categories, as text', async () => {
    commons = memoryWiki({ 'File:<b>A.jpg': photo(from) }, { about: { 'File:<b>A.jpg': { categories: ['<i>x</i>'], thumb: 'data:,a' } } })
    await looked()
    const item = document.querySelector('.ml-photos li')!
    expect(item.textContent).toContain('File:<b>A.jpg')
    expect(item.textContent).toContain('<i>x</i>')
    expect(item.querySelector('img')!.getAttribute('src')).toBe('data:,a')
  })

  test('ticks a whole group at once', async () => {
    await looked()
    const group = document.querySelector<HTMLInputElement>('[data-group="unknown"] h3 input')!
    await click(group)
    expect(boxes().map(one => one.checked)).toEqual([true, true, true])
    await click(group)
    expect(boxes().some(one => one.checked)).toBe(false)
  })

  test('changes the pages ticked and no others', async () => {
    await looked()
    await click(box('File:B.jpg'))
    await press('Change on 1 page')
    expect(await now(commons, 'File:B.jpg')).toBe(photo(to))
    expect(await now(commons, 'File:A.jpg')).toBe(photo(from))
    expect(page()).toContain('Changed on 1 page.')
    expect(document.activeElement!.className).toContain('ml-photos__outcomes')
  })

  test('gives a photo another id, and refuses what is none', async () => {
    await looked()
    document.querySelector<HTMLButtonElement>('[aria-label="Another ID for File:B.jpg"]')!.click()
    await settle()
    const field = document.activeElement as HTMLInputElement
    expect(field.getAttribute('list')).toBe(document.querySelector('.ml-photos datalist')!.id)
    const type = async (value: string) => {
      field.value = value
      field.dispatchEvent(new Event('input'))
      await flushPromises()
    }
    for (const wrong of ['x', from]) {
      await type(wrong)
      expect(find('Change on 1 page')!.disabled, wrong).toBe(true)
    }
    await type('01-002')
    await press('Change on 1 page')
    expect(await now(commons, 'File:B.jpg')).toBe(photo('01-002'))
  })

  test('takes back a tick that typing an id set, and no other', async () => {
    await looked()
    await click(box('File:A.jpg'))
    const field = async (name: string) => {
      document.querySelector<HTMLButtonElement>(`[aria-label="Another ID for ${name}"]`)!.click()
      await settle()
      return document.activeElement as HTMLInputElement
    }
    for (const [name, before, after] of [
      ['File:B.jpg', false, false],
      ['File:A.jpg', true, true]
    ] as const) {
      const input = await field(name)
      expect(box(name).checked, name).toBe(before)
      for (const [value, ticked] of [['01-002', true], ['', after], ['01', true], [' ', after]] as const) {
        input.value = value
        input.dispatchEvent(new Event('input'))
        await flushPromises()
        expect(box(name).checked, `${name} ${value}`).toBe(ticked)
      }
    }
  })

  test('keeps a tick that the person set anew after typing', async () => {
    await looked()
    document.querySelector<HTMLButtonElement>('[aria-label="Another ID for File:B.jpg"]')!.click()
    await settle()
    const input = document.activeElement as HTMLInputElement
    const type = async (value: string) => {
      input.value = value
      input.dispatchEvent(new Event('input'))
      await flushPromises()
    }
    await type('01-002')
    await click(box('File:B.jpg'))
    await click(box('File:B.jpg'))
    await type('')
    expect(box('File:B.jpg').checked).toBe(true)
  })

  test('goes by the rows as saved, not by changes that are not', async () => {
    const { list: state } = await changed()
    state.set(state.rows.value[0]!.key, 'ID', '01-005')
    state.set(state.rows.value[1]!.key, 'ID', from)
    await nextTick()
    await press(`Photos with ${from}…`)
    expect(page()).not.toContain('Nothing is ticked')
    const options = [...document.querySelectorAll<HTMLOptionElement>('.ml-photos datalist option')]
    expect(options.map(one => one.value)).toEqual([to, '01-002'])
  })

  test('says that more than one row had an id that was handed on', async () => {
    const { editor, list: state } = await open()
    state.set(state.rows.value[0]!.key, 'ID', '01-002')
    state.set(state.rows.value[1]!.key, 'ID', to)
    await nextTick()
    await save(editor)
    await press('Close')
    await press(`Photos with ${from}…`)
    expect(page()).toContain('Nothing is ticked: more than one row has or had one of these IDs')
  })

  test('says what could not be asked, and still shows the photos', async () => {
    const busy = (wiki: MemoryWiki): MemoryWiki => ({
      ...wiki,
      get: params =>
        params.list === 'search' ? Promise.reject(new WikiError('cirrussearch-too-busy-error', '')) : wiki.get(params)
    })
    const { get } = list
    list.get = params =>
      params.list === 'search' ? Promise.reject(new WikiError('cirrussearch-too-busy-error', '')) : get(params)
    await looked({ apis: { ...apis(), wikidata: busy(list) } })
    expect(boxes()).toHaveLength(3)
    expect(page()).toContain(`Nothing is ticked: the search did not say whether other lists have ${from} too.`)
    expect(page()).toContain(`Wikidata did not say whether an item has ${from}.`)
  })

  test('that could not ask Wikidata is offered still, though it found no photo', async () => {
    commons = memoryWiki({})
    const wikidata = { ...list, get: () => Promise.reject(new WikiError('maxlag', '')) }
    await looked({ apis: { ...apis(), wikidata } })
    await press('Close')
    expect(find(`Photos with ${from}…`)).toBeDefined()
  })

  test('tells of a page that the account is blocked from alone', async () => {
    commons.edit = () => Promise.reject(new WikiError('blocked', 'No.', undefined, true))
    await looked()
    await click(box('File:A.jpg'))
    await press('Change on 1 page')
    expect(page()).toContain('your account is blocked from editing this page')
  })

  test('stops, keeps what is left through a reload, and goes on when asked', async () => {
    const { editor } = await looked()
    await click(document.querySelector<HTMLInputElement>('[data-group="unknown"] h3 input')!)
    find('Change on 3 pages')!.click()
    await settle()
    expect(page()).toContain('1 of 3')
    await press('Stop')
    expect(page()).toContain('Stopped.')
    expect(page()).toContain('Not changed yet: 2')
    shut(editor)

    const made = commons.asked.length
    await open()
    await settle()
    expect(page()).toContain('The ID is still to be changed on 2 pages of photos.')
    expect(commons.asked.length).toBe(made)
    await press('Show what is left…')
    expect(page()).toContain('2 pages will be edited: 2 on Wikimedia Commons.')
    expect(find('Go on')!.disabled).toBe(false)
    await press('Leave these as they are')
    expect(page()).not.toContain('still to be changed')
  })

  /** All three pages are chosen, and the first edit ends with a block. */
  async function blocked(given = {}) {
    const all = await looked(given)
    await click(document.querySelector<HTMLInputElement>('[data-group="unknown"] h3 input')!)
    const { edit } = commons
    commons.edit = () => Promise.reject(new WikiError('blocked', ''))
    await press('Change on 3 pages')
    commons.edit = edit
    return all
  }

  test('closes where what was left is dropped and no change was opened', async () => {
    const { editor } = await blocked()
    shut(editor)
    await open()
    await settle()
    await press('Show what is left…')
    await press('Leave these as they are')
    expect(page()).not.toContain('Looking for the photos')
    expect(document.querySelector('.ml-photos')).toBeNull()
    // The offer itself stays.
    expect(find(`Photos with ${from}…`)).toBeDefined()
  })

  test('looks for the photos once another tab has dropped what was left', async () => {
    await blocked()
    await press('Close')
    await press(`Photos with ${from}…`)
    expect(find('Go on')).toBeDefined()
    const key = Object.keys(localStorage).find(one => one.startsWith('monument-lists-photos:'))!
    localStorage.setItem(key, JSON.stringify({ ...JSON.parse(localStorage.getItem(key)!), left: [] }))
    window.dispatchEvent(new Event('storage'))
    await settle()
    expect(boxes()).toHaveLength(3)
  })

  test('does not take an offer for done whose pages were not looked at', async () => {
    const all = await open()
    const [one, two] = all.list.rows.value
    all.list.set(one!.key, 'ID', to)
    all.list.set(two!.key, 'ID', '01-008')
    await nextTick()
    await save(all.editor)
    await press('Close')
    await press(`Photos with ${from}…`)
    for (const input of boxes()) if (!input.checked) await click(input)
    const { edit } = commons
    commons.edit = () => Promise.reject(new WikiError('blocked', ''))
    await press('Change on 3 pages')
    commons.edit = edit
    await press('Close')
    await press('Photos with 01-002…')
    vi.useFakeTimers()
    try {
      find('Go on')!.click()
      await vi.runAllTimersAsync()
    } finally {
      vi.useRealTimers()
    }
    await settle()
    expect(page()).toContain('Changed on 3 pages.')
    await press('Close')
    expect(find('Photos with 01-002…')).toBeDefined()
  })

  /** Another tab saves the list with `record` as what it keeps of the photos then. */
  async function meanwhile(record: (now: { changes: object[]; left: object[] }) => object) {
    const key = Object.keys(localStorage).find(one => one.startsWith('monument-lists-photos:'))!
    localStorage.setItem(key, JSON.stringify({ version: 1, ...record(JSON.parse(localStorage.getItem(key)!)) }))
    window.dispatchEvent(new Event('storage'))
    await settle()
  }

  test('says that pages were taken out as the list has another ID, until it is closed', async () => {
    const { editor, list: state } = await blocked()
    await press('Close')
    state.set(state.rows.value[0]!.key, 'ID', '01-008')
    await nextTick()
    await save(editor)
    await press('Close')
    expect(find('Show what is left…')).toBeUndefined()
    await press(`Photos with ${from}…`)
    expect(page()).toContain('3 pages were taken out')
    await meanwhile(({ changes, left }) => ({ changes, left }))
    expect(page()).toContain('3 pages were taken out')
    await press('Close')
    await press(`Photos with ${from}…`)
    expect(page()).not.toContain('taken out')
  })

  test('does not look for the photos by an offer that is no more', async () => {
    await blocked()
    await press('Close')
    await press(`Photos with ${from}…`)
    await meanwhile(() => ({ changes: [{ from, to: '01-008' }, { from: to, to: '01-008' }], left: [], withdrawn: 3 }))
    expect(page()).toContain('3 pages were taken out')
    expect(page()).toContain('The list was saved again since')
    expect(boxes()).toEqual([])
    expect(page()).not.toContain('Looking for the photos')
  })

  test('counts pages, and dismisses an offer only once its own pages are done', async () => {
    commons = memoryWiki({ 'File:A.jpg': photo(from), 'File:X.jpg': `${photo('01-005')}${photo('01-006')}` })
    await looked()
    const { pageid } = (await commons.get({ action: 'query', titles: 'File:X.jpg', prop: 'info' })).query.pages[0]
    const text = `${photo('01-005')}${photo('01-006')}`
    const task = { wiki: 'commons', page: pageid, title: 'File:X.jpg', hash: hashOf(text) }
    await meanwhile(({ changes }) => ({ changes, left: [
      { ...task, from: '01-005', to: '01-105' }, { ...task, from: '01-006', to: '01-106' }
    ] }))
    vi.useFakeTimers()
    try {
      find('Go on')!.click()
      await vi.runAllTimersAsync()
    } finally {
      vi.useRealTimers()
    }
    await settle()
    expect(page()).toContain('Changed on 1 page.')
    await press('Close')
    expect(find(`Photos with ${from}…`)).toBeDefined()
  })

  test('changes nothing in a browser without locks, and says so', async () => {
    Object.defineProperty(navigator, 'locks', { value: undefined, configurable: true })
    await looked()
    await click(box('File:A.jpg'))
    await press('Change on 1 page')
    expect(page()).toContain('This browser cannot keep two tabs from changing photos at once')
    expect(await now(commons, 'File:B.jpg')).toBe(photo(from))
  })

  test('that the browser does not keep is told so', async () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('full')
    })
    await changed()
    expect(document.querySelector('.ml-photo-offers')!.textContent).toContain('This browser cannot keep')
  })

  test('lets nobody edit who is not logged in on Commons, and tells it first', async () => {
    commons.account = undefined
    await looked()
    expect(page()).toContain('You are not logged in on Wikimedia Commons, so nothing can be changed there.')
    await click(box('File:A.jpg'))
    expect(find('Change on 1 page')!.disabled).toBe(true)
    commons.account = 'ExampleUser'
    await press('Check again')
    expect(find('Change on 1 page')!.disabled).toBe(false)
  })

  test('nor under another name than the list was saved by', async () => {
    commons.account = 'ExampleOther'
    await looked()
    await click(box('File:A.jpg'))
    expect(page()).toContain('On Wikimedia Commons you are logged in as ExampleOther')
    expect(find('Change on 1 page')!.disabled).toBe(true)
  })

  test('gives a list, and no edits, of over 200 pages', async () => {
    commons = memoryWiki(
      Object.fromEntries(Array.from({ length: 201 }, (_, at) => [`File:${at}.jpg`, photo(from)]))
    )
    await looked()
    expect(page()).toContain('201 pages have this ID')
    const { value } = document.querySelector<HTMLTextAreaElement>('.ml-photos textarea')!
    expect(value.split('\n')).toHaveLength(201)
    expect(value).toContain('[[:File:7.jpg]]')
    expect([boxes().length, buttons().some(one => one.textContent!.includes('Change on'))]).toEqual([0, false])
  })

  test('only shows the pages of an id that went with its row', async () => {
    const { editor, list: state } = await open()
    state.remove(state.rows.value[0]!.key)
    await nextTick()
    await save(editor)
    await press('Close')
    await press(`Photos with ${from}…`)
    expect(page()).toContain('nothing is changed here')
    expect(document.querySelector<HTMLTextAreaElement>('.ml-photos textarea')!.value).toContain('[[:File:A.jpg]]')
    expect(boxes()).toEqual([])
  })

  test('shows the item of Wikidata with its new value, and sends it nothing', async () => {
    const sent: Params[] = []
    const { get } = list
    const wikidata: MemoryWiki = {
      ...list,
      get: async params =>
        String(params.srsearch).startsWith('haswbstatement')
          ? { query: { searchinfo: { totalhits: 1 }, search: [{ title: 'Q99999' }] } }
          : get(params),
      edit: async params => void sent.push(params)
    }
    await looked({ apis: { ...apis(), wikidata } })
    expect(document.querySelector('.ml-photos__items')!.textContent!.replace(/\s+/g, ' ')).toContain(
      'Q99999: XX-01-001 → XX-01-009'
    )
    expect(sent).toEqual([])
  })

  test('says that the photos could not be looked for, and looks again', async () => {
    const { get } = commons
    let fails = true
    commons.get = async params => {
      if (fails && params.generator === 'search') throw new WikiError('cirrussearch-too-busy-error', 'x')
      return get(params)
    }
    await looked()
    expect(page()).toContain('The photos could not be looked for: cirrussearch-too-busy-error.')
    fails = false
    await press('Try again')
    expect(boxes()).toHaveLength(3)
  })

  test('is offered still while some of the pages were not chosen, and no more once all are done', async () => {
    await looked()
    await click(box('File:B.jpg'))
    await press('Change on 1 page')
    await press('Close')
    expect(find(`Photos with ${from}…`)).toBeDefined()
    commons.change('Category:Mill', () => 'x')
    await press(`Photos with ${from}…`)
    // The pause of the state holds from the last edit; without it here.
    localStorage.removeItem('monument-lists-photos-last')
    await click(box('File:A.jpg'))
    await press('Change on 1 page')
    await press('Close')
    expect(document.querySelector('.ml-photo-offers')).toBeNull()
  })

  test('that finds nothing left is offered no more', async () => {
    commons = memoryWiki({})
    await looked()
    expect(page()).toContain(`No page of a file or a category was found with ${from}.`)
    await press('Close')
    expect(document.querySelector('.ml-photo-offers')).toBeNull()
  })
})

test('where the wiki failed within an edit, nothing says that no answer came', async () => {
  commons.edit = () => Promise.reject(new WikiError('internal_api_error_X', 'Caught X'))
  await looked()
  await click(box('File:B.jpg'))
  await press('Change on 1 page')
  expect(page()).toContain('The wiki failed at the last edit')
  expect(page()).toContain('may have been changed')
  expect(page().toLowerCase()).not.toContain('no answer')
})
