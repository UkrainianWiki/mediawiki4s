// Mending from the table: by a warning's menu, a broken row's button, and all the safe ones at once.
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'

import { listConfig } from '../../config/lists.ts'
import { cell, changes, closeEditors, listOf, openEditor, rows, title } from './testing.ts'

const settings = listConfig(
  {
    country: 'xx',
    lang: 'en',
    project: 'wikipedia',
    rowTemplate: 'Row',
    headerTemplate: 'Head',
    primkey: 'id',
    fields: [{ source: 'ID', dest: 'id' }, { source: 'name' }, { source: 'picture', dest: 'image' }]
  },
  {
    idPrefixLength: 6,
    idSeparator: '-',
    idSeries: [{ from: 1, to: 999, label: { en: 'ordinary' } }]
  }
)

const row = (id: string, name: string, more = ''): string =>
  `{{Row\n| ID = ${id}\n| name = ${name}\n${more}}}\n`
const doubled = (id: string): string => row(id, 'Mill', '| name = Mill\n')

const open = (text: string) => openEditor(text, { settings })

afterEach(() => {
  vi.restoreAllMocks()
  closeEditors()
  document.body.innerHTML = ''
})

/** Until what waits for an idle moment is done. */
async function idle(): Promise<void> {
  for (let i = 0; i < 10; i += 1) await new Promise(resolve => setTimeout(resolve, 2))
  await flushPromises()
}

type Editor = Awaited<ReturnType<typeof open>>['editor']

const button = (editor: Editor, text: string) =>
  editor.findAll('button').find(one => one.text() === text)

async function choose(at: ReturnType<typeof cell>, entry: string): Promise<void> {
  await at.find('.ml-quickfix button').trigger('click')
  await flushPromises()
  const item = at.findAll('.cdx-menu-item').find(one => one.text().startsWith(entry))
  expect(item, at.findAll('.cdx-menu-item').map(one => one.text()).join()).toBeDefined()
  await item!.trigger('click')
  await flushPromises()
}

describe('a warning in a cell', () => {
  test('mends a photo with options, and is undone in one step', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill', '| picture = x.jpg|thumb\n')))
    // A bar makes a row of this shape broken: the fix is at the row.
    await idle()
    await button(editor, 'Remove “|thumb”')!.trigger('click')
    await flushPromises()
    expect(changes(editor)).toBe('1 change')
    expect(cell(editor, 0, 'picture').text()).toContain('x.jpg')
    await button(editor, 'Undo')!.trigger('click')
    expect(changes(editor)).toBe('')
  })

  test('mends a field name written inside a value', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill\n name = Barn')))
    const at = cell(editor, 0, 'name')
    expect(at.text()).toContain('Field “name” has got inside')
    await at.find('.ml-quickfix button').trigger('click')
    await flushPromises()
    expect(at.findAll('.cdx-menu-item').at(-1)!.text()).toBe('Fix by hand')
  })

  test('takes the next free id for one that stands twice', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill'), row('99-999-001', 'Barn')))
    await choose(cell(editor, 1, 'ID'), 'Take “99-999-002”')
    expect(cell(editor, 1, 'ID').text()).toBe('99-999-002, changed')
    expect(changes(editor)).toBe('1 change')
  })

  test('goes to the other row of an id that stands twice', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill'), row('99-999-001', 'Barn')))
    await choose(cell(editor, 1, 'ID'), 'Go to row 1')
    expect(document.activeElement).toBe(cell(editor, 0, 'ID').element)
  })
})

describe('on a narrow screen', () => {
  test('the warning below a row offers what the one in the cell would', async () => {
    vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockReturnValue(360)
    const { editor } = await open(listOf(row('99-999-001', 'Mill'), row('99-999-001', 'Barn')))
    const below = () => rows(editor)[1]!.find('[data-below]')
    await choose(below() as ReturnType<typeof cell>, 'Take “99-999-002”')
    expect(changes(editor)).toBe('1 change')
  })
})

describe('a warning at the row’s number', () => {
  test('mends text after the row', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill').replace('}}\n', '}}}}\n')))
    const below = () => rows(editor)[0]!.find('[data-below]')
    await choose(below() as ReturnType<typeof cell>, 'Remove “}}”')
    expect(changes(editor)).toBe('1 change')
    expect(below().exists()).toBe(false)
  })
})

describe('a broken row', () => {
  test('tells its signs once, over its wikitext', async () => {
    const { editor } = await open(listOf(doubled('99-999-001')))
    const text = 'written twice'
    expect(editor.text().split(text)).toHaveLength(2)
  })

  test('is mended by its one safe button and becomes a row like the others', async () => {
    const { editor } = await open(listOf(doubled('99-999-001')))
    await idle()
    await button(editor, 'Remove the second “name”')!.trigger('click')
    await flushPromises()
    expect(cell(editor, 0, 'name').text()).toContain('Mill')
    expect(changes(editor)).toBe('1 change')
    expect(editor.find('.ml-broken').exists()).toBe(false)
  })

  test('takes the person’s own wikitext', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill', '| stray\n')))
    await idle()
    const broken = () => editor.find('.ml-broken')
    await choose(broken() as ReturnType<typeof cell>, 'Fix by hand')
    expect(editor.emitted('mend')).toHaveLength(1)
    const area = broken().find('textarea')
    await area.setValue((area.element as HTMLTextAreaElement).value.replace('| stray\n', ''))
    await button(editor, 'Apply')!.trigger('click')
    await flushPromises()
    expect(editor.find('.ml-broken').exists()).toBe(false)
    expect(changes(editor)).toBe('1 change')
  })
})

describe('fix the safe ones', () => {
  const page = listOf(
    doubled('99-999-001'),
    row('99-999-002', 'Barn'),
    doubled('99-999-003'),
    row('99-999-004', 'Church', '| stray words\n')
  )

  test('counts them, shows what will be done, and does it as one step', async () => {
    const { editor } = await open(page)
    await idle()
    await editor.find('[aria-label="Fix safe ones (2)"]').trigger('click')
    await flushPromises()
    const listed = [...document.querySelectorAll('.cdx-dialog li')].map(one => one.textContent)
    expect(listed).toEqual([
      'Row 1, name: Remove the second “name”',
      'Row 3, name: Remove the second “name”'
    ])
    const fix = [...document.querySelectorAll<HTMLButtonElement>('.cdx-dialog button')].find(
      one => one.textContent!.trim() === 'Fix'
    )!
    fix.click()
    await flushPromises()
    await idle()
    expect(changes(editor)).toBe('2 changes')
    expect(editor.findAll('.ml-broken')).toHaveLength(1)
    expect(editor.find('[aria-label="Fix safe ones (2)"]').exists()).toBe(false)
    await button(editor, 'Undo')!.trigger('click')
    expect(editor.findAll('.ml-broken')).toHaveLength(3)
  })

  test('is not offered where there is nothing safe', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill')))
    await idle()
    expect(editor.find('.ml-safe').exists()).toBe(false)
  })
})

describe('a menu', () => {
  const same = listOf(row('99-999-001', 'Mill'), row('99-999-001', 'Barn'), row('99-999-001', 'Church'))
  const second = (editor: Editor) => cell(editor, 1, 'ID')
  const entries = (editor: Editor) =>
    second(editor)
      .findAll('.cdx-menu-item')
      .map(one => one.text())
      .join()
  async function opened(editor: Editor): Promise<string> {
    await second(editor).find('.ml-quickfix button').trigger('click')
    await flushPromises()
    const told = entries(editor)
    await second(editor).find('.ml-quickfix button').trigger('click')
    await flushPromises()
    return told
  }

  test('asks at each opening, so that no id is offered that was taken meanwhile', async () => {
    const { editor } = await open(same)
    expect(await opened(editor)).toContain('99-999-002')
    await choose(cell(editor, 2, 'ID'), 'Take “99-999-002”')
    expect(await opened(editor)).toContain('99-999-003')
    expect(entries(editor)).not.toContain('99-999-002')
  })

  test('starts a cell’s editing by hand, which its own going does not end', async () => {
    const { editor } = await open(same)
    await choose(second(editor), 'Fix by hand')
    // The removed entry of the menu tells that the focus left the cell.
    await second(editor).trigger('focusout')
    expect(second(editor).find('input').exists()).toBe(true)
  })
})

describe('the person’s own wikitext', () => {
  const page = listOf(
    row('99-999-001', 'Mill', '| stray\n'),
    row('99-999-002', 'Barn'),
    row('99-999-003', 'Church')
  )
  async function written(editor: Editor, make: (text: string) => string) {
    await idle()
    const broken = editor.find('.ml-broken')
    await choose(broken as ReturnType<typeof cell>, 'Fix by hand')
    const area = broken.find('textarea')
    await area.setValue(make((area.element as HTMLTextAreaElement).value))
    await button(editor, 'Apply')!.trigger('click')
    await flushPromises()
  }

  test('that would hide other rows is refused with their numbers, and stays', async () => {
    const { editor } = await open(page)
    await written(editor, text => `${text}<!--`)
    expect(editor.text()).toContain('2 other rows: 2, 3')
    expect(changes(editor)).toBe('')
    expect((editor.find('textarea').element as HTMLTextAreaElement).value).toContain('<!--')
  })

  test('that removes the row is asked about first', async () => {
    const { editor } = await open(page)
    await written(editor, () => '')
    expect(changes(editor)).toBe('')
    const dialog = document.querySelector('.cdx-dialog')!
    expect(dialog.textContent).toContain('The row will be removed')
    const confirm = dialog.querySelector<HTMLButtonElement>('.cdx-dialog__footer__primary-action')!
    confirm.click()
    await flushPromises()
    expect(changes(editor)).toBe('1 change')
    expect(rows(editor)).toHaveLength(2)
  })

  test('that lost its place is shown to be copied until it is dismissed', async () => {
    const { editor, wiki } = await open(page)
    await written(editor, text => text.replace('| stray\n', '').replace('Mill', 'Water mill'))
    wiki.change(title, text => text.replace('| name = Mill', '| name = Windmill'))
    await (editor.vm as unknown as { list: { reload(): Promise<void> } }).list.reload()
    await flushPromises()
    const kept = () => editor.find<HTMLTextAreaElement>('.ml-lost textarea')
    expect(kept().element.value).toContain('Water mill')
    await button(editor, 'Dismiss')!.trigger('click')
    expect(kept().exists()).toBe(false)
  })
})

describe('a row that holds other rows', () => {
  const held = listOf(
    row('99-999-001', 'Mill<ref name="x">'),
    row('99-999-002', 'Barn'),
    row('99-999-003', 'Hall<ref>a</ref>')
  )

  test('says which rows are inside, and opens no input', async () => {
    const { editor } = await open(held)
    const told = rows(editor)[0]!.find('[data-below]').text()
    expect(told).toContain('2 rows are hidden inside this one (99-999-002, 99-999-003)')
    await cell(editor, 0, 'name').trigger('click')
    await cell(editor, 0, 'ID').trigger('click')
    expect(editor.find('.ml-cell__input').exists()).toBe(false)
  })

  test('is edited as ever once its tag is closed', async () => {
    const { editor } = await open(held)
    await idle()
    const below = () => rows(editor)[0]!.find('[data-below]')
    await choose(below() as ReturnType<typeof cell>, 'Add “/>”')
    await cell(editor, 0, 'name').trigger('click')
    expect(editor.find('.ml-cell__input').exists()).toBe(true)
  })

})
