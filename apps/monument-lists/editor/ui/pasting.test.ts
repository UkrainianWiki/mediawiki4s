import { afterEach, describe, expect, test, vi } from 'vitest'

import { cell, changes, closeEditors, focused, listOf, openEditor, press, row, rows, type } from './testing.ts'
import {
  agree,
  choose,
  confirm,
  dialog,
  paged,
  pasteAt,
  press as pressButton,
  settings,
  settle,
  tick,
  told
} from './bulk.testing.ts'

afterEach(() => {
  vi.restoreAllMocks()
  closeEditors()
  document.body.innerHTML = ''
})

const page = listOf(
  row('01-001', 'Mill', { note: 'a\nb' }),
  row('01-002', 'Barn'),
  row('01-003', 'Kiln'),
  row('01-004', 'Well')
)

const names = (editor: Parameters<typeof rows>[0]): string[] =>
  rows(editor).map(one => one.find('[data-col="2"]').text().replace(/, changed$/, ''))

describe('several lines pasted', () => {
  test('into a focused cell are shown as pairs from that row down, and then written', async () => {
    const { editor } = await openEditor(page, { settings })
    ;(cell(editor, 1, 'Name').element as HTMLElement).focus()
    expect(await pasteAt(focused(), 'One\r\nTwo\r\n')).toBe(false)
    expect(told()).toContain('Lines: 2. Rows: 2.')
    const pairs = [...dialog()!.querySelectorAll('tbody tr')].map(tr =>
      [...tr.querySelectorAll('td')].map(td => td.textContent!.trim())
    )
    expect(pairs.map(pair => pair.slice(0, 3))).toEqual([
      ['2', '01-002', 'Barn'],
      ['3', '01-003', 'Kiln']
    ])
    expect(pairs[0]![3]).toBe('Barn')
    expect(pairs[0]![4]).toContain('One')
    expect(pairs[0]![4]).toContain('replaces')
    expect(changes(editor)).toBe('')
    await agree()
    expect(names(editor)).toEqual(['Mill', 'One', 'Two', 'Well'])
    await settle()
    expect(focused()).toBe(cell(editor, 1, 'Name').element)
    await pressButton(editor, 'Undo')
    expect(names(editor)).toEqual(['Mill', 'Barn', 'Kiln', 'Well'])
  })

  test('into an edited cell go the same way, and the cell is closed unchanged', async () => {
    const { editor } = await openEditor(page, { settings })
    await cell(editor, 0, 'Name').trigger('click')
    expect(await pasteAt(focused(), 'One\nTwo')).toBe(false)
    expect(editor.find('.ml-cell__input').exists()).toBe(false)
    expect(changes(editor)).toBe('')
    expect(told()).toContain('Lines: 2. Rows: 2.')
  })

  test('on a ticked row go to the ticked rows, whose number must be that of the lines', async () => {
    const { editor } = await openEditor(page, { settings })
    await tick(editor, 0)
    await tick(editor, 2)
    ;(cell(editor, 2, 'Name').element as HTMLElement).focus()
    await pasteAt(focused(), 'One\nTwo\nThree')
    expect(told()).toContain('Lines: 3. Rows: 2.')
    expect(told()).toContain('differ')
    expect(confirm().disabled).toBe(true)
    await paged(editor, 'One\nTwo')
    await agree()
    expect(names(editor)).toEqual(['One', 'Barn', 'Two', 'Well'])
  })

  test('from the bar of ticked rows take a field first, and match ids', async () => {
    const { editor } = await openEditor(page, { settings })
    await tick(editor, 0)
    await pressButton(editor, 'Paste a column…')
    expect(told()).toContain('Choose the field')
    await paged(editor, '01-004\tFour\n01-002\tTwo\n09-009\tNone')
    await choose(editor, 'name')
    expect(told()).toContain('Matched by id')
    expect(told()).toContain('Not on this page: 09-009')
    await agree()
    expect(names(editor)).toEqual(['Mill', 'Two', 'Kiln', 'Four'])
  })

  test('that are one value can be put into the one cell', async () => {
    const { editor } = await openEditor(page, { settings })
    ;(cell(editor, 1, 'Note').element as HTMLElement).focus()
    await pasteAt(focused(), '<gallery>\nA.jpg\n</gallery>')
    const all = [...document.querySelectorAll<HTMLButtonElement>('.cdx-dialog button')]
    all.find(one => one.textContent!.trim() === 'Put it all into this one cell')!.click()
    await settle()
    expect(dialog()).toBeNull()
    expect(rows(editor)[1]!.find('[data-col="3"]').text()).toContain('</gallery>')
    expect(changes(editor)).toBe('1 change')
  })

  test('are left to a box that holds lines already', async () => {
    const { editor } = await openEditor(page, { settings })
    await cell(editor, 0, 'Note').trigger('click')
    expect(focused().value).toBe('a\nb')
    expect(await pasteAt(focused(), 'x\ny')).toBe(true)
    expect(dialog()).toBeNull()
  })

  test('one line, with its line end or not, stays an ordinary paste', async () => {
    const { editor } = await openEditor(page, { settings })
    await cell(editor, 0, 'Name').trigger('click')
    expect(await pasteAt(focused(), 'One\r\n')).toBe(true)
    expect(await pasteAt(focused(), 'One')).toBe(true)
    expect(dialog()).toBeNull()
    await type('x')
    await press(editor, 'Enter')
  })

  test('into an id cell say that ids are not pasted', async () => {
    const { editor } = await openEditor(page, { settings })
    ;(cell(editor, 0, 'ID').element as HTMLElement).focus()
    await pasteAt(focused(), '05-001\n05-002')
    expect(told()).toContain('Ids are not pasted')
    expect(confirm().disabled).toBe(true)
  })
})
