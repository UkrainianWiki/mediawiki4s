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

test('the room takes no account of the scrollbar that a wide table has under it', async () => {
  const { editor } = await openEditor(two)
  const body = editor.find('[data-body]').element as HTMLElement
  // 100 of rows seen, and 15 of the scrollbar under them.
  Object.defineProperty(body, 'clientHeight', { value: 100 })
  Object.defineProperty(body, 'offsetHeight', { value: 115 })
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
    this: HTMLElement
  ) {
    const bottom = this === body ? 115 : this.classList.contains('ml-cell__input') ? 160 : 0
    return { bottom, top: 0 } as DOMRect
  })
  await cell(editor, 1, 'Name').trigger('click')
  await flushPromises()
  expect(body.style.paddingBottom).toBe('60px')
})

test('a file put into a value shows as written, with a bar or without', async () => {
  const settings = { ...config, filePrefixes: ['Файл'] }
  const files = ['[[Файл:x.jpg|thumb]]', '[[File:x.jpg|left]]', '[[image: x.jpg]]']
  const page = listOf(...files.map((file, i) => row(`01-00${i + 1}`, file)))
  const { editor } = await openEditor(page, { settings })
  for (const [at, file] of files.entries()) {
    expect(cell(editor, at, 'Name').find('.ml-cell__value').text()).toBe(file)
  }
})

test('a link to a file’s page is a link', async () => {
  const { editor } = await openEditor(listOf(row('01-001', '[[:File:x.jpg|the plan]]')))
  expect(cell(editor, 0, 'Name').find('.ml-cell__value').text()).toBe('the plan')
})

test('no room is made for a menu, which the library places by itself', async () => {
  const { editor } = await openEditor(two)
  const body = editor.find('[data-body]').element as HTMLElement
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
    this: HTMLElement
  ) {
    const bottom = this === body ? 100 : this.classList.contains('cdx-menu') ? 3000 : 0
    return { bottom, top: 0 } as DOMRect
  })
  await cell(editor, 1, 'Type').trigger('click')
  await press(editor, 'ArrowDown')
  await type('A')
  await flushPromises()
  expect(editor.find('.cdx-menu').exists()).toBe(true)
  expect(body.style.paddingBottom).toBe('')
})

test('the room follows a value that grows after it is opened, as a text area does', async () => {
  const resized: (() => void)[] = []
  vi.stubGlobal(
    'ResizeObserver',
    class {
      constructor(callback: () => void) {
        resized.push(callback)
      }
      observe() {}
      unobserve() {}
      disconnect() {}
    }
  )
  const { editor } = await openEditor(two)
  const body = editor.find('[data-body]').element as HTMLElement
  let grown = 160
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
    this: HTMLElement
  ) {
    const bottom = this === body ? 100 : this.classList.contains('ml-cell__input') ? grown : 0
    return { bottom, top: 0 } as DOMRect
  })
  await cell(editor, 1, 'Name').trigger('click')
  await flushPromises()
  // What stands under the rows is of their height, as a browser would measure it.
  const room = () => body.style.paddingBottom
  expect(room()).toBe('60px')
  grown = 166
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
    this: HTMLElement
  ) {
    const bottom = this === body ? 160 : this.classList.contains('ml-cell__input') ? grown : 0
    return { bottom, top: 0 } as DOMRect
  })
  resized.forEach(callback => callback())
  await flushPromises()
  expect(room()).toBe('66px')
  vi.unstubAllGlobals()
})

test('a box that scrolled itself to the caret before the room was made is scrolled back', async () => {
  const { editor } = await openEditor(two)
  const body = editor.find('[data-body]').element as HTMLElement
  Object.defineProperty(body, 'scrollTop', { value: 30, writable: true })
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
    this: HTMLElement
  ) {
    // Scrolled by 30, the value is seen that much higher than it stands.
    const bottom = this === body ? 100 : this.classList.contains('ml-cell__input') ? 130 : 0
    return { bottom, top: 0 } as DOMRect
  })
  await cell(editor, 1, 'Name').trigger('click')
  await flushPromises()
  expect(body.style.paddingBottom).toBe('60px')
  expect(body.scrollTop).toBe(0)
})
