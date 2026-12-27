// A wikitext that the person has begun and not applied: kept in the browser with the changes, and
// never out of sight while it is.
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'

import { memoryWiki, type MemoryWiki } from '../testing/memory.ts'
import { closeEditors, listOf, openEditor, row, rows, shut, title } from './testing.ts'
import { button } from './inputs/testing.ts'

afterEach(() => {
  vi.restoreAllMocks()
  closeEditors()
  document.body.innerHTML = ''
})

const stray = '| stray\n'
const broken = (id: string, name: string): string => row(id, name).replace('}}\n', `${stray}}}\n`)
const page = listOf(broken('01-001', 'Mill'), row('01-002', 'Barn'))

const idle = async (): Promise<void> => {
  for (let i = 0; i < 10; i += 1) await new Promise(resolve => setTimeout(resolve, 2))
  await flushPromises()
}

const open = async (wiki: MemoryWiki = memoryWiki({ [title]: page })) => {
  const opened = await openEditor('', { wiki })
  await idle()
  return opened
}

/** Shuts the editor and opens the page anew, as a person who comes back does. */
async function reopen(editor: VueWrapper, wiki: MemoryWiki) {
  shut(editor)
  return (await open(wiki)).editor
}

const area = (editor: VueWrapper) => editor.find<HTMLTextAreaElement>('.ml-broken textarea')
const above = (editor: VueWrapper) =>
  editor.findAll<HTMLTextAreaElement>('.ml-lost textarea').map(one => one.element.value)

async function byHand(editor: VueWrapper): Promise<void> {
  await editor.find('.ml-broken .ml-quickfix button').trigger('click')
  await flushPromises()
  const items = editor.findAll('.cdx-menu-item')
  await items.find(one => one.text().startsWith('Fix by hand'))!.trigger('click')
  await flushPromises()
}

async function write(editor: VueWrapper, more = 'half a thought'): Promise<string> {
  await byHand(editor)
  const made = `${area(editor).element.value.trimEnd()}\n${more}`
  await area(editor).setValue(made)
  return made
}

async function press(editor: VueWrapper, label: string): Promise<void> {
  await button(editor, label).trigger('click')
  await flushPromises()
}

const stored = (): string => [...Array(localStorage.length)].map((_, i) => localStorage.getItem(localStorage.key(i)!)).join()

describe('a text that was not applied', () => {
  test('is kept as it is typed', async () => {
    const { editor } = await open()
    await write(editor)
    expect(stored()).toContain('half a thought')
  })

  test('comes back to its row at the next opening', async () => {
    const { editor, wiki } = await open()
    const made = await write(editor)
    await area(editor).trigger('keydown', { key: 'Escape' })
    const again = await reopen(editor, wiki)
    expect(area(again).element.value).toBe(made)
    expect(above(again)).toEqual([])
  })

  test('comes back a second time, though nothing was done in between', async () => {
    const { editor, wiki } = await open()
    const made = await write(editor)
    const again = await reopen(await reopen(editor, wiki), wiki)
    expect(area(again).element.value).toBe(made)
  })

  test('finds its row by the id where the row was changed meanwhile', async () => {
    const { editor, wiki } = await open()
    const made = await write(editor)
    shut(editor)
    wiki.change(title, text => text.replace('name = Mill', 'name = Windmill'))
    const again = (await open(wiki)).editor
    expect(area(again).element.value).toBe(made)
    expect(again.text()).toContain('has changed')
  })

  test('is shown above the table to be copied where its row is gone, until dismissed', async () => {
    const { editor, wiki } = await open()
    const made = await write(editor)
    shut(editor)
    wiki.change(title, () => listOf(row('01-002', 'Barn')))
    const again = (await open(wiki)).editor
    expect(above(again)).toEqual([made])
    const third = await reopen(again, wiki)
    expect(above(third)).toEqual([made])
    await press(third, 'Dismiss')
    expect(above(await reopen(third, wiki))).toEqual([])
    expect(localStorage.length).toBe(0)
  })

  test('is not given to another row of its id where the id stood twice', async () => {
    const two = listOf(broken('01-001', 'Mill'), row('01-001', 'Barn'))
    const { editor, wiki } = await open(memoryWiki({ [title]: two }))
    const made = await write(editor)
    shut(editor)
    wiki.change(title, text => text.replace('name = Mill', 'name = Windmill'))
    expect(above((await open(wiki)).editor)).toEqual([made])
  })

  test('is gone when it is given up', async () => {
    const { editor, wiki } = await open()
    await write(editor)
    await press(editor, 'Cancel')
    expect(localStorage.length).toBe(0)
    expect(area(await reopen(editor, wiki)).exists()).toBe(false)
  })

  test('is gone once it is applied', async () => {
    const { editor, wiki } = await open()
    await write(editor, '')
    await area(editor).setValue(row('01-001', 'Water mill'))
    await press(editor, 'Apply')
    const again = await reopen(editor, wiki)
    expect(area(again).exists()).toBe(false)
    expect(above(again)).toEqual([])
    expect(again.text()).toContain('Water mill')
  })

  test('is not kept where nothing was written', async () => {
    const { editor } = await open()
    await byHand(editor)
    expect(localStorage.length).toBe(0)
  })

  test('stays when the other changes are saved', async () => {
    const { editor, wiki } = await open()
    const vm = editor.vm as unknown as {
      list: { set(row: number, field: string, to: string): void; rows: { value: { key: number }[] }; save(summary: string): Promise<unknown> }
    }
    const made = await write(editor)
    vm.list.set(vm.list.rows.value[1]!.key, 'name', 'Old barn')
    await vm.list.save('a change')
    await flushPromises()
    expect(area(editor).element.value).toBe(made)
    expect(area(await reopen(editor, wiki)).element.value).toBe(made)
  })

  test('keeps its row in sight whatever is searched', async () => {
    const { editor } = await open()
    await write(editor)
    await editor.find('.ml-bar__search input').setValue('Barn')
    await flushPromises()
    expect(rows(editor)).toHaveLength(2)
    expect(area(editor).exists()).toBe(true)
  })

  test('keeps its row in sight when it came back from the last opening', async () => {
    const { editor, wiki } = await open()
    await write(editor)
    const again = await reopen(editor, wiki)
    await again.find('.ml-bar__search input').setValue('nothing of the sort')
    await flushPromises()
    expect(rows(again)).toHaveLength(1)
    expect(area(again).exists()).toBe(true)
  })
})

describe('a browser that cannot keep it', () => {
  test('does not stop the editor where it holds what cannot be read', async () => {
    const { editor, wiki } = await open()
    await write(editor)
    const key = localStorage.key(0)!
    const record = JSON.parse(localStorage.getItem(key)!)
    shut(editor)
    localStorage.setItem(key, JSON.stringify({ ...record, drafts: [{ text: 5 }] }))
    const again = (await open(wiki)).editor
    expect(rows(again)).toHaveLength(2)
    expect(again.find<HTMLTextAreaElement>('.ml-unapplied textarea').element.value).toContain('{"text":5}')
    expect(again.text()).not.toContain('can’t keep')
    await write(again, 'anew')
    expect(area(again).element.value).toContain('anew')
  })

  test('goes on where it refuses to write, and says so', async () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('full')
    })
    const { editor } = await open()
    const made = await write(editor)
    expect(area(editor).element.value).toBe(made)
    expect(editor.text()).toContain('can’t keep')
  })
})
