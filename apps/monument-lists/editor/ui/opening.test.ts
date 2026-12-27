// What the shell around the editor gives it and hears of it: the row to open at, and a save.
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'

import type { useList } from '../state/useList.ts'
import { inputOf, openForm } from './inputs/testing.ts'
import { opened, press } from './review.testing.ts'
import {
  cell,
  changes,
  closeEditors,
  focused,
  listOf,
  openEditor,
  roomOf,
  row,
  rows,
  type
} from './testing.ts'

afterEach(closeEditors)

const settle = async (): Promise<void> => {
  await new Promise(resolve => setTimeout(resolve, 20))
  await flushPromises()
}
const wikitext = listOf(row('99-001', 'One'), row('99-002', 'Two'), row('99-002', 'Two again'), row('S/N', 'No id'))
const lineOfFocus = () => focused().closest<HTMLElement>('[data-key]')?.textContent

describe('opened at an id', () => {
  test('the editor goes to the first row with it', async () => {
    roomOf(1200)
    const { editor } = await openEditor(wikitext, { given: { openAt: '99-002' } })
    await settle()
    expect(lineOfFocus()).toContain('Two')
    expect(lineOfFocus()).not.toContain('again')
    expect(editor.find('.ml-told').exists()).toBe(false)
  })

  test('that has not the form of one the row is found too', async () => {
    roomOf(1200)
    await openEditor(wikitext, { given: { openAt: 'S/N' } })
    await settle()
    expect(lineOfFocus()).toContain('No id')
  })

  test('that no row has, it says so, and markup in it is text', async () => {
    const id = '<img src=x onerror=alert(1)>'
    const { editor } = await openEditor(wikitext, { given: { openAt: id } })
    await settle()
    expect(editor.find('.ml-told').text()).toBe(`No row has the id ${id}.`)
    expect(editor.find('img[src="x"]').exists()).toBe(false)
    expect(rows(editor)).toHaveLength(4)
  })

  test('nothing is told when the page could not be read', async () => {
    const { editor } = await openEditor(wikitext, { given: { openAt: '99-002', title: 'Missing' } })
    await settle()
    expect(editor.find('.ml-told').exists()).toBe(false)
  })
})

const go = (editor: VueWrapper, id: string): Promise<void> =>
  (editor.vm as unknown as { goToId: (id: string) => Promise<void> }).goToId(id)

describe('sent to another id while it is open', () => {
  test('it waits for the window that is open, and what is typed is kept', async () => {
    roomOf(1200)
    const { editor } = await openEditor(wikitext)
    await editor.find('[data-key] .ml-tick input').setValue(true)
    const set = editor.findAll('.ml-ticked button').find(one => one.text().startsWith('Set'))!
    await set.trigger('click')
    await settle()
    const window = () => document.querySelector('.ml-bulk')
    expect(window()).not.toBeNull()
    void go(editor, 'S/N')
    await settle()
    expect(window()).not.toBeNull()
    ;[...window()!.querySelectorAll('button')].find(one => one.textContent!.trim() === 'Cancel')!.click()
    await settle()
    await vi.waitFor(() => expect(lineOfFocus()).toContain('No id'))
  })

  test('the last of several is where it goes, and a value being typed is taken', async () => {
    roomOf(1200)
    const { editor } = await openEditor(wikitext)
    await cell(editor, 0, 'Name').trigger('click')
    await type('Une')
    void go(editor, '99-002')
    void go(editor, 'S/N')
    await settle()
    await vi.waitFor(() => expect(lineOfFocus()).toContain('No id'))
    expect(changes(editor)).toBe('1 change')
  })
})

describe('sent to the id of a row that the person has removed', () => {
  const removed = async (editor: VueWrapper): Promise<void> => {
    const { list } = editor.vm as unknown as { list: ReturnType<typeof useList> }
    list.remove(list.rows.value[3]!.key)
    await settle()
  }

  test('it goes to the row, which stands in the list as removed', async () => {
    roomOf(1200)
    const { editor } = await openEditor(wikitext)
    await removed(editor)
    void go(editor, 'S/N')
    await vi.waitFor(() => expect(lineOfFocus()).toContain('No id'))
    expect(editor.find('.ml-told').exists()).toBe(false)
  })

  test('the form of another row is left for it, as a removed row has none', async () => {
    roomOf(1200)
    const { editor } = await openEditor(wikitext)
    await removed(editor)
    await openForm(editor)
    void go(editor, 'S/N')
    await vi.waitFor(() => expect(lineOfFocus()).toContain('No id'))
    expect(editor.find('.ml-form').exists()).toBe(false)
  })

  test('a row that stays goes before a removed one of the same id', async () => {
    roomOf(1200)
    const { editor } = await openEditor(wikitext)
    const { list } = editor.vm as unknown as { list: ReturnType<typeof useList> }
    list.remove(list.rows.value[1]!.key)
    await settle()
    void go(editor, '99-002')
    await vi.waitFor(() => expect(lineOfFocus()).toContain('Two again'))
  })
})

test('a value typed in the form is taken as another row is gone to', async () => {
  const { editor } = await openEditor(wikitext)
  await openForm(editor)
  const input = inputOf(editor, 'Name')
  input.focus()
  await type('Une')
  void go(editor, 'S/N')
  await settle()
  await vi.waitFor(() => expect(inputOf(editor, 'ID').value).toBe('S/N'))
  expect(changes(editor)).toBe('1 change')
})

test('a save whose answer was lost may have changed the page, which the shell is told', async () => {
  const { editor, wiki, change, review } = await opened()
  await change()
  await review()
  wiki.edit = () => Promise.reject(new Error('timeout'))
  await press('Save')
  expect(editor.emitted('saved')).toEqual([[]])
})

test('a save is told to the shell, and nothing before it', async () => {
  const { editor, change, review } = await opened()
  await change()
  await review()
  expect(editor.emitted('saved')).toBeUndefined()
  await press('Save')
  expect(editor.emitted('saved')).toEqual([[]])
})
