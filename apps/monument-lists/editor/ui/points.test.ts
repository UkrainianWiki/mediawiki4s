// What the reviews of the joined screens asked for: where the focus goes, and what is told.
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'
import { nextTick } from 'vue'

import { listConfig } from '../../config/lists.ts'
import {
  cell,
  changes,
  closeEditors,
  focused,
  listOf,
  openEditor,
  press,
  roomOf,
  type
} from './testing.ts'
import { button, form, openForm } from './inputs/testing.ts'

const settings = listConfig(
  {
    country: 'xx',
    lang: 'en',
    project: 'wikipedia',
    rowTemplate: 'Row',
    headerTemplate: 'Head',
    primkey: 'id',
    fields: [{ source: 'ID', dest: 'id' }, { source: 'name' }]
  },
  {
    idPrefixLength: 6,
    idSeparator: '-',
    idSeries: [{ from: 1, to: 999, label: { en: 'ordinary' } }],
    fields: { ID: { label: { en: 'ID' } }, name: { label: { en: 'Name' } } }
  }
)

const row = (id: string, name: string, more = ''): string =>
  `{{Row\n| ID = ${id}\n| name = ${name}\n${more}}}\n`
const doubled = (id: string): string => row(id, 'Mill', '| name = Mill\n')
const two = listOf(row('99-999-001', 'Mill'), row('99-999-002', 'Barn'))
const broken = listOf(doubled('99-999-001'), row('99-999-002', 'Barn'))
const mine = '{{Row\n| ID = 99-999-001\n| name = Water mill\n}}'

const open = (text: string) => openEditor(text, { settings })

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  closeEditors()
  document.body.innerHTML = ''
})

async function idle(): Promise<void> {
  for (let i = 0; i < 10; i += 1) await new Promise(resolve => setTimeout(resolve, 2))
  await flushPromises()
  await nextTick()
}

const area = (editor: VueWrapper, within: string) =>
  editor.find<HTMLTextAreaElement>(`${within} textarea`)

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

describe('a table that turns into the short list', () => {
  test('keeps what a cell holds, and gives the focus to the row’s entry', async () => {
    const resize = room(1000)
    const { editor } = await open(two)
    await cell(editor, 1, 'Name').trigger('click')
    await type('Kiln')
    await resize(400)
    expect(editor.find('.ml-short').exists()).toBe(true)
    expect(changes(editor)).toBe('1 change')
    const entries = editor.findAll('.ml-short__open')
    expect(document.activeElement).toBe(entries[1]!.element)
  })

  test('takes no focus that the table did not have', async () => {
    const resize = room(1000)
    const { editor } = await open(two)
    await resize(400)
    expect(document.activeElement).toBe(document.body)
    expect(editor.find('.ml-short').exists()).toBe(true)
  })
})

describe('the form of a broken row', () => {
  test('shows the excerpt and the whole wikitext, with no button to show more of it', async () => {
    const { editor } = await open(broken)
    await openForm(editor)
    expect(form(editor).find('.ml-broken__inner pre').exists()).toBe(true)
    expect(form(editor).text()).not.toContain('Show all')
    expect(editor.find('.ml-grid .ml-broken__all-button').exists()).toBe(true)
  })

  test('keeps the focus in the text when what was written is given up', async () => {
    const { editor } = await open(broken)
    await openForm(editor)
    await area(editor, '.ml-form').setValue(mine)
    const cancel = button(editor.find('.ml-form') as unknown as VueWrapper, 'Cancel')
    ;(cancel.element as HTMLElement).focus()
    await cancel.trigger('click')
    await idle()
    expect(document.activeElement).toBe(area(editor, '.ml-form').element)
  })
})

describe('Escape in the wikitext of a row in the table', () => {
  // Two values that differ, so that the fixes are a menu, which also leads to the text.
  async function byHand() {
    const { editor } = await open(
      listOf(row('99-999-001', 'Mill', '| name = Kiln\n'), row('99-999-002', 'Barn'))
    )
    await idle()
    await editor.find('.ml-grid .ml-quickfix button').trigger('click')
    await flushPromises()
    const items = editor.findAll('.ml-grid .cdx-menu-item')
    await items.find(one => one.text() === 'Fix by hand')!.trigger('click')
    await idle()
    const cellOfText = editor.find('.ml-grid .ml-broken').element
    return { editor, cellOfText }
  }

  test('goes back to the grid and keeps what was written', async () => {
    const { editor, cellOfText } = await byHand()
    await area(editor, '.ml-grid').setValue(mine)
    area(editor, '.ml-grid').element.focus()
    await press(editor, 'Escape')
    expect(document.activeElement).toBe(cellOfText)
    expect(area(editor, '.ml-grid').element.value).toBe(mine)
    await press(editor, 'ArrowDown')
    expect(document.activeElement).not.toBe(cellOfText)
    await press(editor, 'ArrowUp')
    await press(editor, 'Enter')
    expect(focused()).toBe(area(editor, '.ml-grid').element)
    const [, cancel] = editor.findAll('.ml-grid .ml-mend__buttons button')
    await cancel!.trigger('click')
    await idle()
    expect(area(editor, '.ml-grid').exists()).toBe(false)
  })

  test('closes a text in which nothing was written', async () => {
    const { editor, cellOfText } = await byHand()
    area(editor, '.ml-grid').element.focus()
    await press(editor, 'Escape')
    await idle()
    expect(area(editor, '.ml-grid').exists()).toBe(false)
    expect(document.activeElement).toBe(cellOfText)
  })
})

describe('the short list', () => {
  test('tells which rows have a wikitext not yet applied', async () => {
    const resize = room(1000)
    const { editor } = await open(broken)
    await openForm(editor)
    await area(editor, '.ml-form').setValue(mine)
    await button(editor, 'Close the row').trigger('click')
    await resize(400)
    const [first, second] = editor.findAll('.ml-short__entry')
    expect(first!.text()).toContain('unfinished text')
    expect(second!.text()).not.toContain('unfinished text')
  })
})

describe('a mended row whose text is still open, in a narrow table', () => {
  test('offers no mending by hand in a cell it does not show', async () => {
    roomOf(500)
    const { editor, wiki } = await open(
      listOf(doubled('99-999-001'), row('99-999-002', 'Barn'))
    )
    await openForm(editor)
    await area(editor, '.ml-form').setValue(mine)
    await button(editor, 'Close the row').trigger('click')
    wiki.change('List of things', text => text.replace('| name = Mill\n| name = Mill', '| name = Mill'))
    await (editor.vm as unknown as { list: { reload(): Promise<void> } }).list.reload()
    await idle()
    // Once mended the row has cells again, and this gives its id a warning with fixes.
    const lines = editor.findAll('.ml-grid [role="row"][data-key]')
    const list = (editor.vm as unknown as { list: { set(...args: unknown[]): void } }).list
    list.set(Number(lines[1]!.attributes('data-key')), 'ID', '99-999-001')
    await idle()
    const text = editor.findAll('.ml-grid [role="row"][data-key]')[0]!
    expect(text.find('textarea').element.value).toBe(mine)
    const below = text.find('.ml-below')
    expect(below.text()).toContain('Same id as row 2')
    await below.find('.ml-quickfix button').trigger('click')
    await flushPromises()
    const offered = below.findAll('.cdx-menu-item').map(one => one.text())
    expect(offered).toContain('Go to row 2')
    expect(offered).not.toContain('Fix by hand')
    // Closed, the row has its cells and their warnings again.
    await text.findAll('.ml-mend__buttons button').at(-1)!.trigger('click')
    await idle()
    const first = editor.findAll('.ml-grid [role="row"][data-key]')[0]!
    expect(first.find('.ml-cell--noted').exists()).toBe(true)
  })
})
