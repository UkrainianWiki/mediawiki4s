import { afterEach, describe, expect, test, vi } from 'vitest'

import { cell, changes, closeEditors, focused, listOf, openEditor, press, row, rows, title, type } from './testing.ts'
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
import { config as withPhoto } from './inputs/testing.ts'
import { memoryWiki } from '../testing/memory.ts'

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

/** Turns on the choice of the whole text as one value. */
async function intoOneCell(): Promise<void> {
  const label = [...dialog()!.querySelectorAll('label')].find(
    one => one.textContent!.trim() === 'Put it all into this one cell'
  )!
  const box = label.closest('.cdx-checkbox')!.querySelector('input')!
  box.click()
  await settle()
}

const names = (editor: Parameters<typeof rows>[0]): string[] =>
  rows(editor).map(one => one.find('[data-col="2"]').text().replace(/, changed$/, ''))

const ids = (): string[][] =>
  [...dialog()!.querySelectorAll('tbody tr')].map(tr => [
    tr.querySelector('td')!.textContent!.trim(),
    tr.querySelectorAll('td')[4]!.textContent!.replace('replaces', '').trim()
  ])

describe('a paste into a list that the filter cuts', () => {
  test('keeps its rows when a late answer brings another into sight', async () => {
    const wiki = memoryWiki({
      [title]: listOf(
        row('01-001', 'Mill'),
        row('01-002', 'Barn', { photo: 'Gone.jpg' }),
        row('01-001', 'Kiln'),
        row('01-001', 'Well')
      )
    })
    let answer = () => {}
    const late = new Promise<void>(resolve => (answer = resolve))
    const get = wiki.get.bind(wiki)
    wiki.get = async params => {
      if (params.prop === 'imageinfo') await late
      return get(params)
    }
    const { editor } = await openEditor('', { wiki, settings: withPhoto })
    // Until the files of the rows on the screen have been asked about.
    await new Promise(resolve => setTimeout(resolve, 200))
    await pressButton(editor, 'Only with problems')
    expect(rows(editor)).toHaveLength(3)
    ;(cell(editor, 0, 'Name').element as HTMLElement).focus()
    await pasteAt(focused(), 'One\nTwo\nThree')
    const before = ids()
    expect(before.map(pair => pair[0])).toEqual(['1', '3', '4'])
    answer()
    await settle()
    expect(rows(editor)).toHaveLength(4)
    expect(ids()).toEqual(before)
    await agree()
    expect(names(editor)).toEqual(['One', 'Barn', 'Two', 'Three'])
  })

  test('tells that it is shown anew where its pairs change', async () => {
    const { editor } = await openEditor(page, { settings })
    ;(cell(editor, 1, 'Name').element as HTMLElement).focus()
    await pasteAt(focused(), 'One\nTwo')
    await paged(editor, 'Un\nDeux')
    expect(told()).not.toContain('rows have changed')
    const { list } = editor.vm as unknown as {
      list: { rows: { value: { key: number }[] }; set: (...a: unknown[]) => void }
    }
    list.set(list.rows.value[2]!.key, 'name', 'Oven')
    await settle()
    expect(told()).toContain('rows have changed')
  })
})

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
    await intoOneCell()
    await agree()
    expect(dialog()).toBeNull()
    expect(rows(editor)[1]!.find('[data-col="3"]').text()).toContain('</gallery>')
    expect(changes(editor)).toBe('1 change')
  })

  test('show what the one cell has and would have, before it is written', async () => {
    const { editor } = await openEditor(page, { settings })
    ;(cell(editor, 1, 'Name').element as HTMLElement).focus()
    await pasteAt(focused(), 'Heading\tx\nSecond\ty')
    expect(told()).toContain('not an id')
    expect(confirm().disabled).toBe(true)
    await intoOneCell()
    expect(told()).not.toContain('not an id')
    const pair = [...dialog()!.querySelectorAll('tbody td')].map(td => td.textContent!.trim())
    expect(pair[3]).toBe('Barn')
    expect(pair[4]).toContain('Heading\tx\nSecond\ty')
    expect(pair[4]).toContain('replaces')
    expect(changes(editor)).toBe('')
    await agree()
    expect(changes(editor)).toBe('1 change')
  })

  test('for one cell do not become a column when another field is chosen', async () => {
    const { editor } = await openEditor(page, { settings })
    ;(cell(editor, 1, 'Name').element as HTMLElement).focus()
    await pasteAt(focused(), 'One\nTwo')
    await intoOneCell()
    await choose(editor, 'note')
    expect(confirm().disabled).toBe(true)
    expect(dialog()!.querySelector('tbody')).toBeNull()
    expect(changes(editor)).toBe('')
  })

  test.each([
    ['for one cell', true],
    ['as a column', false]
  ])('%s write nothing once a row they were for is gone', async (_, one) => {
    const { editor } = await openEditor(page, { settings })
    ;(cell(editor, 1, 'Name').element as HTMLElement).focus()
    await pasteAt(focused(), 'One\nTwo')
    if (one) await intoOneCell()
    const { list } = editor.vm as unknown as {
      list: { rows: { value: { key: number }[] }; remove: (key: number) => void }
    }
    list.remove(list.rows.value[1]!.key)
    await settle()
    expect(confirm().disabled).toBe(true)
    expect(told()).toContain('Paste again')
  })

  test('say why the one cell cannot take them', async () => {
    const { editor } = await openEditor(page, { settings })
    ;(cell(editor, 1, 'Name').element as HTMLElement).focus()
    await pasteAt(focused(), 'a|b\tc\td\ne')
    await intoOneCell()
    expect(dialog()!.querySelector('.ml-bulk__problem')!.textContent).toContain('Name')
    expect(confirm().disabled).toBe(true)
    expect(changes(editor)).toBe('')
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
