import { flushPromises } from '@vue/test-utils'
import { nextTick } from 'vue'
import { afterEach, describe, expect, test, vi } from 'vitest'

import {
  button,
  fieldOf,
  fill,
  form,
  inputOf,
  labels,
  leave,
  openForm,
  openList
} from './inputs/testing.ts'
import {
  cell,
  changes,
  closeEditors,
  focused,
  listOf,
  openEditor,
  press,
  row,
  rows,
  shut,
  type
} from './testing.ts'

afterEach(closeEditors)

const three = [
  row('01-001', 'Mill', { extra: 'x', town: '[[Sometown]]' }),
  row('01-002', 'Church'),
  row('01-003', 'School')
]

const heading = (editor: Awaited<ReturnType<typeof openList>>['editor']) =>
  form(editor).find('h3')

describe('the form of a row', () => {
  test('is opened from the number, with every field in order and those it does not know', async () => {
    const { editor } = await openList(three)
    expect(form(editor).exists()).toBe(false)
    await openForm(editor)
    expect(heading(editor).text()).toBe('Row 1 of 3')
    expect(document.activeElement).toBe(heading(editor).element)
    expect(labels(editor)).toEqual([
      'ID',
      'Name',
      'Town',
      'Photo',
      'Latitude',
      'Longitude',
      'Source',
      'Delisted',
      'extra'
    ])
    expect(inputOf(editor, 'Name').value).toBe('Mill')
    expect(inputOf(editor, 'extra').value).toBe('x')
    // The table stays beside it.
    expect(editor.find('[role="grid"]').exists()).toBe(true)
    expect(changes(editor)).toBe('')
  })

  test('shows a field that is not shown in the table only when the row has it', async () => {
    const { editor } = await openList([row('01-001', 'Mill', { points: '5' })])
    await openForm(editor)
    expect(labels(editor)).toContain('Points')
  })

  test('takes a value when the field is left, not at each key', async () => {
    const { editor } = await openList(three)
    await openForm(editor)
    inputOf(editor, 'Name').focus()
    await type('Barn')
    expect(changes(editor)).toBe('')
    await leave()
    expect(changes(editor)).toBe('1 change')
    expect(cell(editor, 0, 'Name').text()).toContain('Barn')
  })

  test('takes a value by Enter; Escape leaves it, and then closes the form', async () => {
    const { editor } = await openList(three)
    await openForm(editor, 1)
    inputOf(editor, 'Name').focus()
    await type('Barn')
    await press(editor, 'Enter')
    expect(changes(editor)).toBe('1 change')
    await type('Stable')
    await press(editor, 'Escape')
    expect(focused().value).toBe('Barn')
    expect(form(editor).exists()).toBe(true)
    await press(editor, 'Escape')
    expect(form(editor).exists()).toBe(false)
    expect(cell(editor, 1, 'Name').text()).toContain('Barn')
    // The focus goes back to the row.
    expect(document.activeElement).toBe(rows(editor)[1]!.find('[role="rowheader"]').element)
  })

  test('goes to the previous and the next row, and is closed by its button', async () => {
    const { editor } = await openList(three)
    await openForm(editor)
    expect(button(editor, 'Previous row').attributes('disabled')).toBeDefined()
    await button(editor, 'Next row').trigger('click')
    expect(heading(editor).text()).toBe('Row 2 of 3')
    expect(inputOf(editor, 'Name').value).toBe('Church')
    await button(editor, 'Next row').trigger('click')
    expect(button(editor, 'Next row').attributes('disabled')).toBeDefined()
    await button(editor, 'Previous row').trigger('click')
    expect(heading(editor).text()).toBe('Row 2 of 3')
    await button(editor, 'Close the row').trigger('click')
    await flushPromises()
    expect(form(editor).exists()).toBe(false)
    expect(document.activeElement).toBe(rows(editor)[1]!.find('[role="rowheader"]').element)
  })

  test('keeps what was typed when another row is gone to', async () => {
    const { editor } = await openList(three)
    await openForm(editor)
    inputOf(editor, 'Name').focus()
    await type('Barn')
    await button(editor, 'Next row').trigger('click')
    await flushPromises()
    expect(cell(editor, 0, 'Name').text()).toContain('Barn')
    expect(cell(editor, 1, 'Name').text()).toBe('Church')
  })

  test('says beside each field what is wrong with it', async () => {
    const { editor } = await openList([row('01-001', 'Mill'), row('01-001', 'Church')])
    await openForm(editor)
    expect(fieldOf(editor, 'ID').text()).toContain('Same id as row 2')
    expect(fieldOf(editor, 'Name').text()).not.toContain('Same id')
    await fieldOf(editor, 'ID').find('.ml-goto').trigger('click')
    expect(heading(editor).text()).toBe('Row 2 of 2')
  })

  test('follows a value that an undo brings back', async () => {
    const { editor } = await openList(three)
    await openForm(editor)
    await fill(editor, 'Name', 'Barn')
    await button(editor, 'Undo').trigger('click')
    expect(inputOf(editor, 'Name').value).toBe('Mill')
  })

  test('takes nothing while the values are as they were', async () => {
    const { editor } = await openList([row('01-001', 'Mill', { photo: 'File:A_b.jpg' })])
    await openForm(editor)
    inputOf(editor, 'Photo').focus()
    await leave()
    expect(changes(editor)).toBe('')
    expect(inputOf(editor, 'Photo').value).toBe('File:A_b.jpg')
  })
})

describe('the form of a broken row', () => {
  const broken = [row('01-001', 'Mill'), '{{Row\n| ID = 01-002\n| name = a\n| name = b\n}}\n']

  test('shows where it is broken and no inputs', async () => {
    const { editor } = await openList(broken)
    await openForm(editor, 1)
    expect(form(editor).find('pre').text()).toContain('name = a')
    expect(form(editor).findAll('input')).toHaveLength(0)
    // Its wikitext alone, to be mended by hand.
    expect(form(editor).findAll('textarea')).toHaveLength(1)
    expect(labels(editor)).toEqual([])
  })

  test('is mended as wikitext', async () => {
    const { editor } = await openList(broken)
    await openForm(editor, 1)
    const area = form(editor).find('textarea')
    expect((area.element as HTMLTextAreaElement).value).toBe(
      '{{Row\n| ID = 01-002\n| name = a\n| name = b\n}}'
    )
    expect(button(editor, 'Apply').attributes('disabled')).toBeDefined()
    await area.setValue('{{Row\n| ID = 01-002\n| name = a\n}}')
    await button(editor, 'Apply').trigger('click')
    await flushPromises()
    // The row is read again, and takes its inputs.
    expect(inputOf(editor, 'Name').value).toBe('a')
  })
})

describe('on a phone', () => {
  const phone = () => vi.stubGlobal('innerWidth', 360)

  test('the rows are short entries, and the form takes their place', async () => {
    phone()
    const { editor } = await openList([
      row('01-001', 'Mill', { town: '[[Sometown (village)|Sometown]]', photo: 'Mill.jpg' }),
      row('01-001', 'Church')
    ])
    expect(editor.find('[role="grid"]').exists()).toBe(false)
    const entries = editor.findAll('.ml-short__entry')
    expect(entries).toHaveLength(2)
    expect(entries[0]!.text()).toContain('1')
    expect(entries[0]!.text()).toContain('01-001')
    expect(entries[0]!.text()).toContain('Mill')
    expect(entries[0]!.text()).toContain('Sometown')
    expect(entries[0]!.text()).not.toContain('[[')
    expect(entries[0]!.text()).toContain('Same id as row 2')
    await entries[1]!.find('button.ml-short__open').trigger('click')
    await flushPromises()
    expect(editor.find('.ml-short').exists()).toBe(false)
    expect(heading(editor).text()).toBe('Row 2 of 2')
    await button(editor, 'Close the row').trigger('click')
    await flushPromises()
    await nextTick()
    expect(document.activeElement).toBe(editor.findAll('button.ml-short__open')[1]!.element)
  })

  test('a broken row says so in its entry', async () => {
    phone()
    const { editor } = await openList(['{{Row\n| ID = 01-002\n| name = a\n| name = b\n}}\n'])
    expect(editor.find('.ml-short__entry').text()).toContain('written twice')
  })
})

describe('a tick box', () => {
  test('is named by its field', async () => {
    const { editor } = await openList([row('01-001', 'Mill', { gone: '1' })])
    await openForm(editor)
    const box = inputOf(editor, 'Delisted')
    expect(box.labels![0]!.textContent).toContain('Delisted')
    expect(box.labels![0]!.textContent).toContain('Yes')
  })
})

describe('the start of the form', () => {
  test('is brought into view on opening and on another row', async () => {
    const seen = vi.fn()
    HTMLElement.prototype.scrollIntoView = function () {
      if (this.classList.contains('ml-form')) seen()
    }
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
      this: HTMLElement
    ) {
      return { top: this.classList.contains('ml-form') ? -500 : 0, bottom: 0 } as DOMRect
    })
    const { editor } = await openList(three)
    await openForm(editor)
    expect(seen).toHaveBeenCalledTimes(1)
    await button(editor, 'Next row').trigger('click')
    await flushPromises()
    expect(seen).toHaveBeenCalledTimes(2)
    delete (HTMLElement.prototype as Partial<HTMLElement>).scrollIntoView
  })
})

describe('leaving the page', () => {
  test('takes what is still typed, in the form', async () => {
    const { editor } = await openList(three)
    await openForm(editor)
    inputOf(editor, 'Name').focus()
    await type('Barn')
    window.dispatchEvent(new Event('pagehide'))
    await flushPromises()
    expect(changes(editor)).toBe('1 change')
  })

  test('takes what is still typed, in a cell', async () => {
    const { editor } = await openList(three)
    await cell(editor, 0, 'Name').trigger('click')
    await type('Barn')
    window.dispatchEvent(new Event('pagehide'))
    await flushPromises()
    expect(changes(editor)).toBe('1 change')
  })
})

describe('an editor that its host removes', () => {
  /** Types in a cell, goes on as told, removes the editor and opens the page again. */
  async function after(text: string, then = async (_: unknown) => {}) {
    const { editor, wiki } = await openEditor(listOf(...three))
    await cell(editor, 0, 'Name').trigger('click')
    await type(text)
    await then(editor)
    shut(editor)
    return (await openEditor(listOf(...three), { wiki })).editor
  }

  test('takes what is still typed in a cell, once', async () => {
    const editor = await after('Barn')
    expect(changes(editor)).toBe('1 change')
    expect(cell(editor, 0, 'Name').text()).toContain('Barn')
  })

  test('takes nothing after Escape', async () => {
    const editor = await after('Barn', async opened => void (await press(opened as never, 'Escape')))
    expect(changes(editor)).toBe('')
  })

  test('takes nothing from a cell that is as it was', async () => {
    expect(changes(await after('Mill'))).toBe('')
  })
})

describe('the size of the text', () => {
  afterEach(() => (document.documentElement.style.fontSize = ''))

  test('at twice the size, a window of 1024 is as narrow as a phone', async () => {
    document.documentElement.style.fontSize = '32px'
    const { editor } = await openList(three)
    expect(editor.find('[role="grid"]').exists()).toBe(false)
    expect(editor.find('.ml-short').exists()).toBe(true)
  })
})

test('on a phone an entry is one button, and takes the focus back after the last undo', async () => {
  vi.stubGlobal('innerWidth', 360)
  const { editor } = await openList(three)
  const entry = editor.find('.ml-short__entry')
  // One Tab stop opens it; the row's menu beside it is none.
  expect(entry.findAll('button').filter(one => one.element.tabIndex >= 0)).toHaveLength(1)
  expect(entry.text()).not.toContain('Open')
  await entry.find('.ml-short__open').trigger('click')
  await flushPromises()
  await fill(editor, 'Name', 'Barn')
  ;(button(editor, 'Undo').element as HTMLButtonElement).focus()
  await button(editor, 'Undo').trigger('click')
  await flushPromises()
  expect(document.activeElement).toBe(form(editor).find('h3').element)
})
