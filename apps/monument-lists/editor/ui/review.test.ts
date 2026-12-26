// What the review of the table asked for: focus, announcements, languages, links and room.
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'

import {
  cell,
  closeEditors,
  config,
  focused,
  listOf,
  openEditor,
  press,
  roomOf,
  row,
  rows,
  type
} from './testing.ts'

afterEach(closeEditors)
afterEach(() => vi.restoreAllMocks())

const two = listOf(row('01-001', 'Mill'), row('01-002', 'Barn'))
const said = (editor: Awaited<ReturnType<typeof openEditor>>['editor']) =>
  editor.findAll('[role="status"]').map(one => one.text())

test('the last undo leaves the focus on the cell, and tells that no change is left', async () => {
  const { editor } = await openEditor(two)
  await cell(editor, 1, 'Name').trigger('click')
  await type('Shed')
  await press(editor, 'Enter')
  const undo = editor.findAll('button').find(button => button.text() === 'Undo')!
  ;(undo.element as HTMLElement).focus()
  await undo.trigger('click')
  await flushPromises()
  expect(focused()).toBe(cell(editor, 1, 'Name').element)
  expect(said(editor)).toContain('0 changes')
})

test('the header is no stop of Tab', async () => {
  const { editor } = await openEditor(two)
  expect(editor.find('.ml-head').attributes('tabindex')).toBe('-1')
})

test('a search tells how many rows it found, or that it found none', async () => {
  const { editor } = await openEditor(two)
  const search = editor.find('input[type="search"]')
  await search.setValue('Mill')
  expect(said(editor)).toContain('1 row found')
  await search.setValue('nothing at all')
  expect(said(editor)).toContain('No rows match.')
})

test('the wiki’s own text is in the wiki’s language, whatever the interface’s', async () => {
  const broken = '{{Row\n| ID = 01-003\n| x.jpg|thumb\n}}\n'
  const { editor } = await openEditor(`${two}${broken}`, { language: 'uk' })
  expect(editor.find('h2').attributes('lang')).toBe(config.lang)
  expect(cell(editor, 0, 'Назва').find('.ml-cell__value').attributes('lang')).toBe(config.lang)
  const pre = rows(editor)[2]!.find('pre')
  expect(pre.attributes('lang')).toBe(config.lang)
  expect(pre.attributes('role')).toBe('group')
  expect(pre.find('.ml-hidden').attributes('lang')).toBe('uk')
})

describe('a wikilink in a value', () => {
  const linked = listOf(row('01-001', '[[Old mill (village)|the Mill]] by [[River]]'))

  test('is shown as its text, its target in the title', async () => {
    const { editor } = await openEditor(linked)
    const value = cell(editor, 0, 'Name').find('.ml-cell__value')
    expect(value.text()).toBe('the Mill by River')
    const links = value.findAll('.ml-link')
    expect(links.map(link => link.attributes('title'))).toEqual(['Old mill (village)', 'River'])
    expect(value.find('a').exists()).toBe(false)
  })

  test('is written as it is when edited, and found by its target and by its text', async () => {
    const { editor } = await openEditor(linked)
    const search = editor.find('input[type="search"]')
    for (const sought of ['village', 'the mill']) {
      await search.setValue(sought)
      expect(rows(editor), sought).toHaveLength(1)
    }
    await cell(editor, 0, 'Name').trigger('click')
    expect(focused().value).toBe('[[Old mill (village)|the Mill]] by [[River]]')
  })
})

test('the buttons of a row that Tab does not reach are no stops of it', async () => {
  roomOf(340)
  const { editor } = await openEditor(listOf(row('01-001', 'Mill'), row('01-001', 'Barn')))
  const links = rows(editor).map(line => line.find('[data-below] button'))
  expect(links.map(link => link.attributes('tabindex'))).toEqual(['0', '-1'])
})

test('room is made for a value that grows past the last row', async () => {
  const { editor } = await openEditor(two)
  const body = editor.find('[data-body]').element as HTMLElement
  const at = (bottom: number) => ({ bottom, top: 0 }) as DOMRect
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
    this: HTMLElement
  ) {
    return at(this === body ? 100 : this.classList.contains('ml-cell__content') ? 160 : 0)
  })
  const last = cell(editor, 1, 'Name')
  ;(last.element as HTMLElement).focus()
  await flushPromises()
  expect(body.style.paddingBottom).toBe('60px')
  ;(last.element as HTMLElement).blur()
  await flushPromises()
  expect(body.style.paddingBottom).toBe('')
})
