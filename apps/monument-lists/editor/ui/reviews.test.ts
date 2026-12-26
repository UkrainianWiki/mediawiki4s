// What the reviews of the table asked for, beside ticking and pasting.
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'
import { nextTick } from 'vue'

import { cell, closeEditors, focused, listOf, openEditor, row, rows, title } from './testing.ts'

afterEach(() => {
  vi.restoreAllMocks()
  closeEditors()
  document.body.innerHTML = ''
})

const page = listOf(row('01-001', 'Mill'), row('01-002', 'Barn'))

async function idle(): Promise<void> {
  for (let i = 0; i < 10; i += 1) await new Promise(resolve => setTimeout(resolve, 2))
  await flushPromises()
  await nextTick()
}

/** A room that can be changed, as a window does. */
function room(width: number): (width: number) => Promise<void> {
  let now = width
  vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockImplementation(() => now)
  vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockImplementation(() => now)
  return async next => {
    now = next
    window.dispatchEvent(new Event('resize'))
    await idle()
  }
}

describe('the short list that turns back into the table', () => {
  test('gives the focus to the row’s cell', async () => {
    const resize = room(360)
    const { editor } = await openEditor(page)
    const open = editor.findAll('.ml-short__open')[1]!.element as HTMLElement
    open.focus()
    await resize(1000)
    expect(focused().closest('[data-key]')).toBe(rows(editor)[1]!.element)
    expect(focused().dataset.col).toBe('0')
  })
})

describe('the safe fixes’ words', () => {
  test('go by the room the editor has, not by the window', async () => {
    const resize = room(1500)
    const { editor } = await openEditor(page)
    const roomy = () => editor.find('.ml-editor').classes().includes('ml-editor--roomy')
    await resize(1500)
    expect(roomy()).toBe(true)
    await resize(1300)
    expect(roomy()).toBe(false)
  })
})

describe('a click in an edited cell', () => {
  const down = (on: Element): boolean =>
    on.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }))

  test('on no control leaves the caret where it is', async () => {
    const { editor } = await openEditor(page)
    await cell(editor, 0, 'Name').trigger('click')
    const held = cell(editor, 0, 'Name').element
    expect(down(held)).toBe(false)
    expect(down(held.querySelector('.ml-cell__input')!)).toBe(false)
    expect(down(held.querySelector('input')!)).toBe(true)
  })

  test('is as it was where the cell is not edited', async () => {
    const { editor } = await openEditor(page)
    expect(down(cell(editor, 0, 'Name').element)).toBe(true)
  })
})

describe('stored changes that cannot be read', () => {
  test('are told of with the unfinished texts that are kept', async () => {
    const draft = { text: 'half', sign: 0, from: row('01-001', 'Mill').trimEnd(), alone: true }
    const change = { kind: 'delete', row: 0, source: { kind: 'person' } }
    localStorage.setItem(
      `monument-lists:en.wikipedia.org:${title}`,
      JSON.stringify({ version: 1, revision: 999, changes: [change], held: [], drafts: [draft] })
    )
    const { editor } = await openEditor(page)
    await idle()
    expect(editor.text()).toContain('Unfinished wikitexts are kept (1)')
  })
})
