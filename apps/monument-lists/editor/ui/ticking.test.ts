import { afterEach, describe, expect, test, vi } from 'vitest'

import {
  cell,
  closeEditors,
  focused,
  listOf,
  openEditor,
  press,
  roomOf,
  row,
  rows,
  title
} from './testing.ts'
import { count, named, press as pressButton, settle, tick, ticked } from './bulk.testing.ts'
import { button } from './inputs/testing.ts'

afterEach(() => {
  vi.restoreAllMocks()
  closeEditors()
  document.body.innerHTML = ''
})

const page =
  listOf(row('01-001', 'Mill'), row('01-002', 'Barn'), row('01-003', 'Kiln')) +
  '== South ==\n{{Head}}\n' +
  row('02-001', 'Well') +
  row('02-002', 'Mill house')

describe('ticking rows', () => {
  test('brings a bar that tells their number, and no bar stands without it', async () => {
    const { editor } = await openEditor(page)
    expect(editor.find('.ml-ticked').exists()).toBe(false)
    await tick(editor, 0)
    expect(count(editor)).toBe('1 ticked')
    expect(editor.text()).toContain('1 ticked')
    expect(rows(editor)[0]!.attributes('aria-selected')).toBe('true')
    // A click on the box opens no form.
    expect(editor.find('.ml-form').exists()).toBe(false)
    await tick(editor, 0)
    expect(editor.find('.ml-ticked').exists()).toBe(false)
    expect(editor.findAll('[role="status"]').map(one => one.text())).toContain('No row is ticked')
  })

  test('gives a range the tick of the row it starts from, with Shift', async () => {
    const { editor } = await openEditor(page)
    await tick(editor, 1)
    await tick(editor, 3, true)
    expect(ticked(editor)).toEqual([false, true, true, true, false])
    // Unticked last, the third row gives the range to the last its lack of a tick.
    await tick(editor, 2)
    await tick(editor, 4, true)
    expect(ticked(editor)).toEqual([false, true, false, false, false])
  })

  test('forgets where a range starts once all are unticked', async () => {
    const { editor } = await openEditor(page)
    await tick(editor, 1)
    await pressButton(editor, 'Untick all')
    await tick(editor, 3, true)
    expect(ticked(editor)).toEqual([false, false, false, true, false])
  })

  test('tells in its hint what Shift gives', async () => {
    const { editor } = await openEditor(page)
    expect(editor.text()).toContain('the tick of the row it starts from')
  })

  test('takes all of a section, and all that the search shows', async () => {
    const { editor } = await openEditor(page)
    await named(editor, 'Tick all rows of “South”').trigger('click')
    await settle()
    expect(ticked(editor)).toEqual([false, false, false, true, true])
    await editor.find('.ml-bar__search input').setValue('Mill')
    await settle()
    expect(count(editor)).toBe('2 ticked, 1 not seen')
    await named(editor, 'Tick all rows shown').trigger('click')
    await settle()
    expect(count(editor)).toBe('3 ticked, 1 not seen')
    await editor.find('.ml-bar__search input').setValue('')
    await settle()
    expect(ticked(editor)).toEqual([true, false, false, true, true])
    await pressButton(editor, 'Untick all')
    expect(count(editor)).toBe('')
  })

  test('is by Space on the focused row, Shift for a range, Ctrl for the section', async () => {
    const { editor } = await openEditor(page)
    ;(cell(editor, 0, 'Name').element as HTMLElement).focus()
    await press(editor, ' ')
    expect(ticked(editor)).toEqual([true, false, false, false, false])
    await press(editor, 'ArrowDown')
    await press(editor, 'ArrowDown')
    await press(editor, ' ', { shiftKey: true })
    expect(ticked(editor)).toEqual([true, true, true, false, false])
    await press(editor, 'ArrowDown')
    await press(editor, ' ', { ctrlKey: true })
    expect(ticked(editor)).toEqual([true, true, true, true, true])
    // The boxes of the rows are no Tab stops of their own.
    expect(editor.findAll('.ml-row .ml-tick input[tabindex="-1"]')).toHaveLength(5)
    expect(named(editor, 'Tick all rows of “South”').attributes('tabindex')).toBe('-1')
  })

  test('gives the focus back to the row’s cell after its box is clicked', async () => {
    const { editor } = await openEditor(page)
    await tick(editor, 2)
    expect(focused().closest('[data-key]')).toBe(rows(editor)[2]!.element)
    expect(focused().dataset.col).toBe('0')
  })

  test('stays by the row’s id over a new reading, where one row has it before and after', async () => {
    const { editor, wiki } = await openEditor(page)
    for (const at of [1, 2, 3]) await tick(editor, at)
    // Barn keeps its id; Kiln's is given to a second row; Well's is changed.
    wiki.change(title, text =>
      text.replace('02-002', '01-003').replace('02-001', '02-009')
    )
    await (editor.vm as unknown as { list: { reload(): Promise<void> } }).list.reload()
    await settle()
    expect(ticked(editor)).toEqual([false, true, false, false, false])
    expect(count(editor)).toBe('1 ticked')
  })

  test('is allowed where the page takes no change, which the bar does not offer', async () => {
    const { editor, wiki } = await openEditor(page)
    wiki.get = () => new Promise(() => {})
    void (editor.vm as unknown as { list: { reload(): Promise<void> } }).list.reload()
    await settle()
    await tick(editor, 1)
    expect(count(editor)).toBe('1 ticked')
    expect(button(editor, 'Set a field…').attributes('disabled')).toBeDefined()
    expect(button(editor, 'Paste a column…').attributes('disabled')).toBeDefined()
  })

  test('has no box for all that are shown where a narrow screen shows none', async () => {
    vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(360)
    roomOf(360)
    const { editor } = await openEditor(page)
    expect(editor.find('.ml-short__all').exists()).toBe(true)
    await editor.find('input[type="search"]').setValue('no such row')
    await settle()
    expect(editor.find('.ml-short__all').exists()).toBe(false)
  })

  test.each([
    ['all shown', '.ml-head .ml-tick input', '.ml-short__all input'],
    [
      'a section',
      '.ml-main__table [data-table="1"] .ml-tick input',
      '.ml-short [data-table="1"] .ml-tick input'
    ]
  ])('keeps the focus on the box of %s when the layout turns', async (_, wide, narrow) => {
    let width = 1000
    vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockImplementation(() => width)
    vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockImplementation(() => width)
    const resize = async (next: number) => {
      width = next
      window.dispatchEvent(new Event('resize'))
      await settle()
    }
    const { editor } = await openEditor(page)
    const box = (selector: string) => editor.find(selector).element as HTMLElement
    box(wide).focus()
    await resize(360)
    expect(document.activeElement).toBe(box(narrow))
    await resize(1000)
    expect(document.activeElement).toBe(box(wide))
  })

  test('is in the entries of a narrow screen too', async () => {
    vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(360)
    roomOf(360)
    const { editor } = await openEditor(page)
    expect(editor.find('.ml-short').exists()).toBe(true)
    await named(editor, 'Tick row 2').trigger('click')
    await settle()
    expect(count(editor)).toBe('1 ticked')
    expect(editor.find('.ml-form').exists()).toBe(false)
    await named(editor, 'Tick all rows of “South”').trigger('click')
    await settle()
    expect(count(editor)).toBe('3 ticked')
    await named(editor, 'Tick all rows shown').trigger('click')
    await settle()
    expect(count(editor)).toBe('5 ticked')
  })
})
