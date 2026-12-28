import { flushPromises } from '@vue/test-utils'
import { nextTick } from 'vue'
import { afterEach, describe, expect, test } from 'vitest'

import { memoryWiki } from '../testing/memory.ts'
import { WikiError } from '../wiki/api.ts'
import {
  cell,
  changes,
  config,
  headers,
  roomOf,
  closeEditors,
  focused,
  listOf,
  openEditor,
  press,
  row,
  rows,
  title,
  type
} from './testing.ts'

afterEach(closeEditors)

const text =
  listOf(row('01-001', 'Mill', { type: 'A' }), row('01-002', 'Church'), row('01-003', 'School')) +
  `== South ==\n{{Head}}\n${row('02-001', 'Bridge')}`

const count = (editor: { text(): string }, what: string) =>
  expect(editor.text()).toContain(what)

describe('the table', () => {
  test('shows the page, its tables under their headings, the columns in the order', async () => {
    const { editor } = await openEditor(text)
    expect(editor.find('h2').text()).toBe(title)
    expect(editor.findAll('[role="columnheader"]').map(h => h.text())).toEqual([
      '№',
      'ID',
      'Name',
      'Type',
      'Delisted'
    ])
    // A heading's line holds its button too.
    const lines = editor
      .findAll('[role="rowgroup"] [role="row"]')
      .map(line => (line.find('[role="gridcell"] > span[lang]').exists() ? line.find('span[lang]') : line).text())
    expect(lines[1]).toBe('North')
    expect(lines[5]).toBe('South')
    expect(rows(editor)).toHaveLength(4)
    expect(cell(editor, 0, 'Name').text()).toBe('Mill')
    expect(cell(editor, 0, 'Type').text()).toContain('architecture')
    const grid = editor.find('[role="grid"]')
    // The header, two headings and four rows.
    expect(grid.attributes('aria-rowcount')).toBe('7')
    expect(rows(editor)[3]!.attributes('aria-rowindex')).toBe('7')
    expect(cell(editor, 0, 'Name').attributes('aria-colindex')).toBe('3')
  })

  test('is in the language it is given', async () => {
    const { editor } = await openEditor(text, { language: 'uk' })
    expect(editor.findAll('[role="columnheader"]').map(h => h.text())).toContain('Назва')
    count(editor, 'Лише з проблемами')
    await editor.setProps({ language: 'en' })
    count(editor, 'Only with problems')
  })

  test('tells a warning in words at its cell', async () => {
    const { editor } = await openEditor(listOf(row('01-001', 'Mill'), row('01-001', 'Church')))
    expect(cell(editor, 0, 'ID').text()).toContain('Same id as row 2')
    expect(cell(editor, 1, 'ID').text()).toContain('Same id as row 1')
    expect(cell(editor, 0, 'Name').text()).toBe('Mill')
  })

  test('tells at the row number which field without a column has a warning or a change', async () => {
    const { editor, wiki } = await openEditor(listOf(row('01-001', 'Mill', { note: 'old' })))
    expect(rows(editor)[0]!.find('[role="rowheader"]').text()).toBe('1')
    // A change that another editing of this page left in the browser.
    localStorage.setItem(
      `monument-lists:en.wikipedia.org:${title}`,
      JSON.stringify({
        version: 1,
        revision: 1,
        held: [],
        changes: [
          { kind: 'set', row: 0, field: 'note', from: 'old', to: '[[new', source: { kind: 'person' } }
        ]
      })
    )
    const again = await openEditor('', { wiki })
    const header = rows(again.editor)[0]!.find('[role="rowheader"]').text()
    expect(header).toContain('Note changed')
    expect(header).toContain('Note: ')
    expect(header).toContain('Brackets')
  })

  test('shows where a broken row is broken, and all of it when asked, without inputs', async () => {
    const broken =
      '{{Row\n| ID = 01-002\n| name = Barn\n| type = A\n| note = x.jpg|thumb\n| gone = \n| secret = 1\n}}'
    const { editor } = await openEditor(listOf(row('01-001', 'Mill'), `${broken}\n`))
    const shown = rows(editor)[1]!
    expect(shown.text()).toContain('After the field “note” there is text without a field name: “thumb”.')
    expect(shown.text()).toContain('ID: 01-002')
    expect(shown.text()).toContain('Name: Barn')
    expect(shown.find('pre').text()).not.toContain('| name = Barn')
    expect(shown.find('mark').text()).toContain('|thumb')
    const all = () => shown.findAll('button').find(button => /Show/.test(button.text()))!
    expect(all().attributes('aria-expanded')).toBe('false')
    await all().trigger('click')
    expect(shown.find('pre').text()).toContain('| name = Barn')
    expect(shown.find('input:not([type="checkbox"]), textarea').exists()).toBe(false)
  })
})

describe('the wikitext of a broken row', () => {
  test('is shown whole and entered with Enter, so that the keys scroll it, and left with Escape', async () => {
    const { editor } = await openEditor(listOf('{{Row\n| ID = 01-002\n| stray\n}}\n'))
    const line = rows(editor)[0]!
    ;(line.find('[data-col="1"]').element as HTMLElement).focus()
    await press(editor, 'Enter')
    expect(focused()).toBe(line.find('pre').element)
    await press(editor, 'ArrowDown')
    expect(focused()).toBe(line.find('pre').element)
    await press(editor, 'Escape')
    expect(focused()).toBe(line.find('[data-col="1"]').element)
  })
})

describe('a cell', () => {
  test('shows its input on a click; Enter takes what was typed', async () => {
    const { editor } = await openEditor(text)
    await cell(editor, 0, 'Name').trigger('click')
    expect(focused().value).toBe('Mill')
    await type('Water mill')
    expect(cell(editor, 0, 'Name').attributes('class')).not.toContain('changed')
    expect(changes(editor)).toBe('')
    await press(editor, 'Enter')
    expect(cell(editor, 0, 'Name').find('input').exists()).toBe(false)
    expect(cell(editor, 0, 'Name').text()).toContain('Water mill')
    expect(cell(editor, 0, 'Name').text()).toContain('changed')
    count(editor, '1 change')
    expect(focused()).toBe(cell(editor, 0, 'Name').element)
  })

  test('is left as it was by Escape', async () => {
    const { editor } = await openEditor(text)
    await cell(editor, 0, 'Name').trigger('click')
    await type('Water mill')
    await press(editor, 'Escape')
    expect(cell(editor, 0, 'Name').text()).toBe('Mill')
    expect(changes(editor)).toBe('')
    expect(focused()).toBe(cell(editor, 0, 'Name').element)
  })

  test('takes what was typed when it is left', async () => {
    const { editor } = await openEditor(text)
    await cell(editor, 0, 'Name').trigger('click')
    await type('Water mill')
    ;(cell(editor, 1, 'Name').element as HTMLElement).focus()
    await nextTick()
    expect(cell(editor, 0, 'Name').text()).toContain('Water mill')
    expect(cell(editor, 0, 'Name').find('input').exists()).toBe(false)
  })

  test('goes on with Tab and back with Shift+Tab, over headings', async () => {
    const { editor } = await openEditor(text)
    await cell(editor, 2, 'Delisted').trigger('click')
    await press(editor, 'Tab')
    expect(focused().value).toBe('02-001')
    expect(cell(editor, 3, 'ID').element.contains(focused())).toBe(true)
    await press(editor, 'Tab', { shiftKey: true })
    expect(cell(editor, 2, 'Delisted').element.contains(focused())).toBe(true)
  })

  test('is moved to by the arrow keys, and one cell of the grid takes Tab', async () => {
    const { editor } = await openEditor(text)
    const tabbable = () => editor.findAll('[role="grid"] [tabindex="0"]')
    expect(tabbable()).toHaveLength(1)
    ;(cell(editor, 0, 'ID').element as HTMLElement).focus()
    await press(editor, 'ArrowRight')
    await press(editor, 'ArrowDown')
    expect(focused()).toBe(cell(editor, 1, 'Name').element)
    await press(editor, 'ArrowDown')
    await press(editor, 'ArrowDown')
    expect(focused()).toBe(cell(editor, 3, 'Name').element)
    await press(editor, 'Home')
    expect(focused().getAttribute('data-col')).toBe('0')
    await press(editor, 'End', { ctrlKey: true })
    expect(focused()).toBe(cell(editor, 3, 'Delisted').element)
    expect(tabbable()).toHaveLength(1)
    await press(editor, 'ArrowLeft')
    await press(editor, 'ArrowLeft')
    await press(editor, 'Enter')
    expect(focused().value).toBe('Bridge')
  })

  test('keeps a value with line breaks as it is until the person changes it', async () => {
    const long = 'first\nsecond'
    const { editor } = await openEditor(listOf(row('01-001', long)))
    await cell(editor, 0, 'Name').trigger('click')
    expect(focused().tagName).toBe('TEXTAREA')
    await press(editor, 'Enter')
    expect(changes(editor)).toBe('')
    await cell(editor, 0, 'Name').trigger('click')
    await type(`${long}\nthird`)
    await press(editor, 'Enter', { shiftKey: true })
    expect(focused().tagName).toBe('TEXTAREA')
    await press(editor, 'Enter')
    count(editor, '1 change')
  })

  test('shows a long value whole while it is edited', async () => {
    const { editor } = await openEditor(listOf(row('01-001', 'A very long name '.repeat(4).trim())))
    await cell(editor, 0, 'Name').trigger('click')
    expect(focused().tagName).toBe('TEXTAREA')
  })

  test('of a choice keeps a value that the list does not know', async () => {
    const { editor } = await openEditor(listOf(row('01-001', 'Mill', { type: 'X ,Y' })))
    expect(cell(editor, 0, 'Type').text()).toContain('X ,Y')
    await cell(editor, 0, 'Type').trigger('click')
    expect(focused().value).toBe('X ,Y')
    await press(editor, 'Enter')
    expect(changes(editor)).toBe('')
    await cell(editor, 0, 'Type').trigger('click')
    const history = () => editor.findAll('[role="option"]').find(o => o.text().includes('history'))!
    await history().trigger('click')
    expect(focused().value).toBe('X ,Y, H')
    await history().trigger('click')
    expect(focused().value).toBe('X ,Y')
  })

  test('of a choice takes the one marked in the menu with Enter', async () => {
    const { editor } = await openEditor(listOf(row('01-001', 'Mill')))
    await cell(editor, 0, 'Type').trigger('click')
    await press(editor, 'ArrowDown')
    await press(editor, 'Enter')
    expect(cell(editor, 0, 'Type').text()).toContain('A')
    expect(cell(editor, 0, 'Type').find('input').exists()).toBe(false)
    count(editor, '1 change')
  })

  test('of a flag writes 1, and keeps another way of saying yes', async () => {
    const { editor } = await openEditor(
      listOf(row('01-001', 'Mill'), row('01-002', 'Church', { gone: 'yes' }))
    )
    await cell(editor, 0, 'Delisted').trigger('click')
    expect(focused().type).toBe('checkbox')
    focused().click()
    await nextTick()
    await press(editor, 'Enter')
    expect(cell(editor, 0, 'Delisted').text()).toContain('Yes')
    count(editor, '1 change')
    await cell(editor, 1, 'Delisted').trigger('click')
    expect(focused().checked).toBe(true)
    focused().click()
    focused().click()
    await press(editor, 'Enter')
    count(editor, '1 change')
  })
})

describe('the columns', () => {
  const first = { ...config, columns: ['name', 'ID'] }
  const toggle = (editor: Awaited<ReturnType<typeof openEditor>>['editor']) =>
    editor.findAll('button').find(b => b.text() === 'All fields')

  test('shown at first are those of the config, and the others behind a toggle', async () => {
    const { editor } = await openEditor(text, { settings: first })
    expect(headers(editor)).toEqual(['№', 'ID', 'Name'])
    await toggle(editor)!.trigger('click')
    expect(headers(editor)).toEqual(['№', 'ID', 'Name', 'Type', 'Delisted', 'Note'])
    await toggle(editor)!.trigger('click')
    expect(headers(editor)).toEqual(['№', 'ID', 'Name'])
  })

  test('not shown have their warnings told at the row number', async () => {
    const settings = { ...first, columns: ['name'] }
    const { editor } = await openEditor(listOf(row('1', 'Mill')), { settings })
    expect(rows(editor)[0]!.find('[role="rowheader"]').text()).toContain('ID: ')
  })

  test('have no toggle where the config names none', async () => {
    const { editor } = await openEditor(text)
    expect(toggle(editor)).toBeUndefined()
  })
})

describe('a narrow screen', () => {
  test('tells the warnings below the values of the row, over its whole width', async () => {
    roomOf(340)
    const { editor } = await openEditor(listOf(row('01-001', 'Mill'), row('01-001', 'Church')))
    const below = rows(editor)[0]!.find('[data-below]')
    expect(below.text()).toContain('Same id as row 2')
    expect(rows(editor)[0]!.find('[data-col="1"] .ml-note').exists()).toBe(false)
    expect(cell(editor, 0, 'ID').text()).toContain('Same id as row 2')
    expect(editor.find('[role="grid"]').classes()).toContain('ml-grid--narrow')
  })
})

describe('a warning', () => {
  test('names the value and leads to the other row', async () => {
    const page = listOf(row('01-001', 'Mill'), row('01-002', 'Barn'), row('01-001', 'Church'))
    const { editor } = await openEditor(page)
    const warned = cell(editor, 0, 'ID')
    expect(warned.text()).toContain('Same id as row 3.')
    const link = warned.findAll('button').find(button => button.text() === 'row 3')!
    await link.trigger('click')
    await flushPromises()
    expect(document.activeElement).toBe(cell(editor, 2, 'ID').element)
    expect(editor.find('[role="grid"] input:not([type="checkbox"])').exists()).toBe(false)
  })

  test('shows the other row also when the search had left it out', async () => {
    const page = listOf(row('01-001', 'Mill'), row('01-001', 'Church'))
    const { editor } = await openEditor(page)
    await editor.find('input[type="search"]').setValue('Mill')
    expect(rows(editor)).toHaveLength(1)
    await cell(editor, 0, 'ID').find('.ml-goto').trigger('click')
    await flushPromises()
    expect(rows(editor)).toHaveLength(2)
    expect(document.activeElement).toBe(cell(editor, 1, 'ID').element)
  })
})

describe('the toolbar', () => {
  const names = (editor: Awaited<ReturnType<typeof openEditor>>['editor']) =>
    rows(editor).map((_, at) => cell(editor, at, 'Name').text())

  test('finds rows by the whole name of their template, or by its beginning after brackets', async () => {
    const mixed = `${listOf(row('01-001', 'Row of oaks'), row('01-002', 'Church'))}{{Old row\n| ID = 01-003\n}}\n`
    const templates = { ...config.templates, row: ['Row', 'Old row'] }
    const { editor } = await openEditor(mixed, { settings: { ...config, templates } })
    const search = editor.find('input[type="search"]')
    const found = async (sought: string) => {
      await search.setValue(sought)
      return rows(editor).length
    }
    expect(await found('old row')).toBe(1)
    expect(await found('{{Old')).toBe(1)
    expect(await found('{{Row')).toBe(2)
    // A part of the name finds by the values alone.
    expect(await found('row of')).toBe(1)
    expect(await found('old')).toBe(0)
  })

  test('searches the values of the rows', async () => {
    const { editor } = await openEditor(text)
    await editor.find('input[type="search"]').setValue('CHUR')
    expect(names(editor)).toEqual(['Church'])
    expect(editor.text()).not.toContain('South')
    await editor.find('input[type="search"]').setValue('nothing such')
    expect(rows(editor)).toHaveLength(0)
    count(editor, 'No rows match')
  })

  test('shows only the rows with problems, and keeps one that was just mended', async () => {
    const { editor } = await openEditor(listOf(row('1', 'Mill'), row('01-002', 'Church')))
    const only = () => editor.findAll('button').find(b => b.text() === 'Only with problems')!
    await only().trigger('click')
    expect(only().attributes('aria-pressed')).toBe('true')
    expect(names(editor)).toEqual(['Mill'])
    await cell(editor, 0, 'ID').trigger('click')
    await type('01-001')
    await press(editor, 'Enter')
    expect(names(editor)).toEqual(['Mill'])
    await only().trigger('click')
    await only().trigger('click')
    expect(names(editor)).toEqual([])
  })

  test('undoes, and the review is offered while there is a change', async () => {
    const { editor } = await openEditor(text)
    expect(editor.find('button[aria-label="Undo"]').attributes('disabled')).toBeDefined()
    await cell(editor, 0, 'Name').trigger('click')
    await type('x')
    await press(editor, 'Enter')
    const button = (label: string) => editor.findAll('button').find(b => b.text() === label)!
    expect(button('Review').attributes('disabled')).toBeUndefined()
    expect(changes(editor)).toBe('1 change')
    await button('Undo').trigger('click')
    expect(changes(editor)).toBe('')
    expect(button('Review').attributes('disabled')).toBeDefined()
    expect(button('Undo').attributes('disabled')).toBeDefined()
    expect(cell(editor, 0, 'Name').text()).toBe('Mill')
  })

  test('closes', async () => {
    const { editor } = await openEditor(text)
    await editor.find('button[aria-label="Close"]').trigger('click')
    expect(editor.emitted('close')).toHaveLength(1)
  })
})

describe('what the state tells', () => {
  const key = `monument-lists:en.wikipedia.org:${title}`
  const notices = (editor: { findAll(s: string): { text(): string }[] }) =>
    editor.findAll('.cdx-message').map(message => message.text())

  test('is that the page is being read', async () => {
    const wiki = memoryWiki({ [title]: text })
    wiki.get = () => new Promise(() => {})
    const { editor } = await openEditor('', { wiki })
    expect(editor.find('[role="progressbar"]').exists()).toBe(true)
    expect(editor.find('[role="grid"]').exists()).toBe(false)
  })

  test('is that it could not be read, with a way to try again', async () => {
    const wiki = memoryWiki({ [title]: text })
    const answer = wiki.get
    wiki.get = () => Promise.reject(new WikiError('readapidenied', 'no'))
    const { editor } = await openEditor('', { wiki })
    expect(notices(editor).join()).toContain('readapidenied')
    wiki.get = answer
    await editor.findAll('button').find(b => b.text() === 'Try again')!.trigger('click')
    await flushPromises()
    expect(rows(editor)).toHaveLength(4)
  })

  test('is not that stored changes cannot be read, which are listed beside the rows', async () => {
    const change = { kind: 'set', row: 0, field: 'name', from: 'Mill', to: 'Kept', source: { kind: 'person' } }
    localStorage.setItem(key, JSON.stringify({ version: 1, revision: 77, held: [], changes: [change] }))
    const { editor } = await openEditor(text)
    expect(notices(editor).join()).toContain('unsaved changes')
    expect(editor.text()).toContain('Row 1, field Name: “Mill” → “Kept”')
    expect(rows(editor)).toHaveLength(4)
    await editor.findAll('button').find(b => b.text() === 'Drop these changes')!.trigger('click')
    await flushPromises()
    expect(rows(editor)).toHaveLength(4)
    expect(localStorage.getItem(key)).toBeNull()
  })

  test('is a clash with an edit made meanwhile', async () => {
    const wiki = memoryWiki({ [title]: text })
    const first = await openEditor('', { wiki })
    await cell(first.editor, 0, 'Name').trigger('click')
    await type('Mine')
    await press(first.editor, 'Enter')
    closeEditorOnly(first.editor)
    wiki.change(title, was => was.replace('Mill', 'Theirs'))
    const { editor } = await openEditor('', { wiki })
    expect(notices(editor)).toHaveLength(2)
    expect(notices(editor)[0]).toContain('ExampleOther')
    expect(notices(editor)[0]).not.toContain('carried over')
    expect(notices(editor)[1]).toContain('1 change clashes')
  })
})

/** Unmounts, keeping what the browser stores. */
function closeEditorOnly(editor: { unmount(): void }): void {
  const stored = { ...localStorage }
  editor.unmount()
  for (const [key, value] of Object.entries(stored)) localStorage.setItem(key, value)
}
