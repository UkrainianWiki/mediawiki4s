import { afterEach, describe, expect, test, vi } from 'vitest'

import { changes, closeEditors, listOf, openEditor, row, rows, cell } from './testing.ts'
import {
  agree,
  choose,
  confirm,
  count,
  dialog,
  press,
  settings,
  settle,
  tick,
  told,
  write
} from './bulk.testing.ts'
import { button } from './inputs/testing.ts'

afterEach(() => {
  vi.restoreAllMocks()
  closeEditors()
  document.body.innerHTML = ''
})

const note = (text: string) => ({ note: text })
const page = listOf(
  row('01-001', 'Mill', note('old')),
  row('01-002', 'Barn'),
  row('01-003', 'Kiln', note('new')),
  '{{Row\n| ID = 01-004\n| name = Stray\n| stray\n}}\n'
)

const notes = (editor: Parameters<typeof rows>[0]): string[] =>
  rows(editor)
    .slice(0, 3)
    .map(one => one.find('[data-col="3"]').text().replace(/, changed$/, ''))

async function opened() {
  const made = await openEditor(page, { settings })
  for (const at of [0, 1, 2, 3]) await tick(made.editor, at)
  await press(made.editor, 'Set a field…')
  return made
}

const only = async (on: boolean): Promise<void> => {
  const box = dialog()!.querySelector<HTMLInputElement>('.ml-bulk__only input')!
  if (box.checked !== on) box.click()
  await settle()
}

describe('one value for the ticked rows', () => {
  test('offers no id, and fills only the empty at first', async () => {
    const { editor } = await opened()
    const { CdxSelect } = await import('@wikimedia/codex')
    const items = editor.findComponent(CdxSelect).props('menuItems') as { value: string }[]
    expect(items.map(item => item.value)).not.toContain('ID')
    expect(items.map(item => item.value)).toContain('note')
    await choose(editor, 'note')
    expect(dialog()!.querySelector<HTMLInputElement>('.ml-bulk__only input')!.checked).toBe(true)
  })

  test('shows what it will do, and does it as one change', async () => {
    const { editor } = await opened()
    await choose(editor, 'note')
    await write('new')
    expect(told()).toContain('1 row will change.')
    expect(told()).toContain('Another value is kept in 1 row.')
    expect(told()).toContain('1 row has this value already.')
    expect(told()).toContain('markup is broken: 1 row (4)')
    expect(changes(editor)).toBe('')
    await only(false)
    expect(told()).toContain('2 rows will change.')
    expect(told()).toMatch(/Values that will be replaced.*old.*new/)
    await agree()
    expect(dialog()).toBeNull()
    expect(notes(editor)).toEqual(['new', 'new', 'new'])
    expect(changes(editor)).toBe('2 changes')
    await press(editor, 'Undo')
    expect(notes(editor)).toEqual(['old', '', 'new'])
    expect(count(editor)).toBe('4 ticked')
  })

  test('is not done while nothing would change, nor with a value that cannot be written', async () => {
    const { editor } = await opened()
    expect(confirm().disabled).toBe(true)
    await choose(editor, 'note')
    expect(told()).toContain('Nothing would change.')
    await write('a | b')
    expect(told()).toContain('would split the row')
    expect(confirm().disabled).toBe(true)
  })

  test('is shown anew when the rows change, and only then done', async () => {
    const { editor } = await openEditor(page, { settings })
    await cell(editor, 1, 'Name').trigger('click')
    const input = document.activeElement as HTMLInputElement
    input.value = 'Shed'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.blur()
    await settle()
    await tick(editor, 1)
    await press(editor, 'Set a field…')
    await choose(editor, 'name')
    await write('Mill')
    await only(false)
    expect(told()).toContain('Shed')
    // The value the preview told of is taken back while it is open.
    await button(editor, 'Undo').trigger('click')
    await settle()
    expect(told()).toContain('The rows have changed since this was shown.')
    expect(told()).not.toContain('Shed')
    expect(told()).toContain('Barn')
    await agree()
    expect(rows(editor)[1]!.find('[data-col="2"]').text()).toContain('Mill')
    expect(changes(editor)).toBe('1 change')
  })

  test('is cancelled without a change', async () => {
    const { editor } = await opened()
    await choose(editor, 'note')
    await write('x')
    document.querySelector<HTMLButtonElement>('.cdx-dialog__footer__default-action')!.click()
    await settle()
    expect(dialog()).toBeNull()
    expect(changes(editor)).toBe('')
  })
})
