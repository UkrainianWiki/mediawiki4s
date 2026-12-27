// What the reviews of the table asked for, beside ticking and pasting.
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'
import { nextTick } from 'vue'

import { listConfig } from '../../config/lists.ts'
import { messagesIn, messagesKey } from '../i18n/messages.ts'
import BulkPairs from './BulkPairs.vue'
import { cell, closeEditors, config, focused, listOf, openEditor, row, rows, title } from './testing.ts'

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
  test('are told of, and the unfinished texts beside them stay', async () => {
    const draft = { text: 'half', sign: 0, from: row('01-001', 'Mill').trimEnd(), alone: true }
    const change = { kind: 'delete', row: 0, source: { kind: 'person' } }
    localStorage.setItem(
      `monument-lists:en.wikipedia.org:${title}`,
      JSON.stringify({ version: 1, revision: 999, changes: [change], held: [], drafts: [draft] })
    )
    const { editor } = await openEditor(page)
    await idle()
    expect(editor.text()).toContain('Row 1 removed')
    const { list } = editor.vm as unknown as { list: { drafts: { value: unknown } } }
    expect(list.drafts.value).toEqual([draft])
  })
})

describe('a field that holds a number', () => {
  test('is not drawn as the row’s own number is', async () => {
    const numbered = listConfig(
      {
        country: 'xx',
        lang: 'en',
        project: 'wikipedia',
        rowTemplate: 'Row',
        headerTemplate: 'Head',
        primkey: 'id',
        fields: [{ source: 'ID', dest: 'id' }, { source: 'name' }, { source: 'order' }]
      },
      { fields: { order: { label: { en: 'Order no.' }, kind: 'number' } } }
    )
    const wiki = listOf(row('01-001', 'Mill', { order: '5' }))
    const { editor } = await openEditor(wiki, { settings: numbered })
    expect(cell(editor, 0, 'Order no.').classes()).not.toContain('ml-cell--number')
  })
})

describe('the name in the pairs of a change', () => {
  test('is whole in its title, where two lines cannot show it', () => {
    const name = 'A very long name of a building '.repeat(5).trim()
    const pairs = mount(BulkPairs, {
      props: {
        pairs: [{ key: 1, number: 1, id: '01', name, field: 'name', from: '', to: 'x' }],
        config,
        language: 'en'
      },
      global: { provide: { [messagesKey as symbol]: messagesIn(() => 'en') } }
    })
    expect(pairs.find('.ml-pairs__name').attributes('title')).toBe(name)
  })
})

describe('the bar of ticked rows', () => {
  test('tells its height, by which the focused field stays clear of it', async () => {
    vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockImplementation(function (
      this: HTMLElement
    ) {
      return this.classList.contains('ml-ticked') ? 130 : 0
    })
    const { editor } = await openEditor(page)
    const style = () => (editor.find('.ml-editor').element as HTMLElement).style
    expect(style().getPropertyValue('--ml-ticked')).toBe('')
    await editor.find('.ml-row .ml-tick input').trigger('click')
    await idle()
    expect(style().getPropertyValue('--ml-ticked')).toBe('130px')
  })
})
