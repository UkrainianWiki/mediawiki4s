// The form and the phone's screens do what the table does: locked rows, fixes, the hand.
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'
import { nextTick } from 'vue'

import { closeEditors, listOf, openEditor, title } from './testing.ts'
import { button, fieldOf, form, inputOf, openForm } from './inputs/testing.ts'

import { listConfig } from '../../config/lists.ts'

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
    idSeries: [{ from: 1, to: 999, label: { en: 'ordinary' } }],
    fields: {
      ID: { label: { en: 'ID' } },
      name: { label: { en: 'Name' } },
      picture: { label: { en: 'Picture' } }
    }
  }
)

const row = (id: string, name: string, more = ''): string =>
  `{{Row\n| ID = ${id}\n| name = ${name}\n${more}}}\n`
const doubled = (id: string): string => row(id, 'Mill', '| name = Mill\n')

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

const phone = () => vi.stubGlobal('innerWidth', 360)

type Found = ReturnType<typeof form>

async function choose(at: Found, entry: string): Promise<void> {
  await at.find('.ml-quickfix button').trigger('click')
  await flushPromises()
  const items = at.findAll('.cdx-menu-item')
  const item = items.find(one => one.text().startsWith(entry))
  expect(item, items.map(one => one.text()).join()).toBeDefined()
  await item!.trigger('click')
  await flushPromises()
}

const held = listOf(
  row('99-999-001', 'Mill<ref name="x">'),
  row('99-999-002', 'Barn'),
  row('99-999-003', 'Hall<ref>a</ref>')
)
const hidden = listOf(row('99-999-001', 'Mill <!-- {{Row|ID = 99-999-009}} -->'))

describe('the form of a row that holds other rows', () => {
  test('has no input, and tells which rows are inside with the way out', async () => {
    const { editor } = await open(held)
    await openForm(editor)
    expect(form(editor).findAll('input, textarea')).toHaveLength(0)
    expect(form(editor).text()).toContain('2 rows are hidden inside this one (99-999-002, 99-999-003)')
    expect(fieldOf(editor, 'Name').text()).toContain('Mill<ref name="x">')
    await idle()
    await choose(form(editor), 'Add “/>”')
    expect(inputOf(editor, 'Name').value).toContain('Mill')
  })

  test('keeps the other fields open where only one field holds rows', async () => {
    const { editor } = await open(hidden)
    await openForm(editor)
    expect(fieldOf(editor, 'Name').find('input, textarea').exists()).toBe(false)
    expect(fieldOf(editor, 'Name').text()).toContain('hidden in “Name”')
    expect(inputOf(editor, 'ID').value).toBe('99-999-001')
  })

  test('is told the same in the short list of a phone', async () => {
    phone()
    const { editor } = await open(held)
    await idle()
    const entry = editor.find('.ml-short__entry')
    expect(entry.text()).toContain('2 rows are hidden inside this one (99-999-002, 99-999-003)')
  })
})

describe('the fixes in the form', () => {
  test('mend a field from its warning', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill', '| picture = [[File:x.jpg|thumb]]\n')))
    await openForm(editor)
    await idle()
    await choose(fieldOf(editor, 'Picture') as unknown as Found, '')
    expect(inputOf(editor, 'Picture').value).toBe('x.jpg')
  })

  test('take a free id for one that stands twice', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill'), row('99-999-001', 'Barn')))
    await openForm(editor, 1)
    await idle()
    await choose(fieldOf(editor, 'ID') as unknown as Found, 'Take')
    expect(inputOf(editor, 'ID').value).toBe('99-999-002')
  })

  test('mend a broken row, on a phone as well', async () => {
    phone()
    const { editor } = await open(listOf(doubled('99-999-001')))
    await editor.find('button.ml-short__open').trigger('click')
    await idle()
    await form(editor).find('.ml-sign .ml-quickfix button').trigger('click')
    await flushPromises()
    expect(inputOf(editor, 'Name').value).toBe('Mill')
  })

  test('turn to the hand, which writes in the one box of the form', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill', '| stray\n')))
    await openForm(editor)
    await idle()
    await choose(form(editor).find('.ml-sign') as unknown as Found, 'Fix by hand')
    const boxes = form(editor).findAll('textarea')
    expect(boxes).toHaveLength(1)
    expect(document.activeElement).toBe(boxes[0]!.element)
    const box = boxes[0]!.element as HTMLTextAreaElement
    expect(box.value.slice(box.selectionStart, box.selectionEnd)).toContain('stray')
    expect(editor.emitted('mend')).toHaveLength(1)
  })

  test('refuses what the table would, and keeps what was written', async () => {
    const { editor } = await open(listOf(doubled('99-999-001'), row('99-999-002', 'Barn')))
    await openForm(editor)
    const written = '{{Row\n| ID = 99-999-001\n| name = Mill<!--\n}}'
    await form(editor).find('textarea').setValue(written)
    await button(editor, 'Apply').trigger('click')
    await flushPromises()
    expect(editor.text()).toContain('Nothing was changed')
    expect((form(editor).find('textarea').element as HTMLTextAreaElement).value).toBe(written)
  })

  test('asks before a removal, and closes on agreement', async () => {
    const { editor } = await open(listOf(doubled('99-999-001'), row('99-999-002', 'Barn')))
    await openForm(editor)
    await form(editor).find('textarea').setValue('')
    await button(editor, 'Apply').trigger('click')
    await flushPromises()
    expect(document.body.textContent).toContain('The row will be removed')
    const agree = [...document.querySelectorAll<HTMLButtonElement>('.cdx-dialog button')].find(
      one => one.textContent!.trim() === 'Apply'
    )!
    agree.click()
    await flushPromises()
    expect(form(editor).exists()).toBe(false)
    expect(editor.findAll('[role="row"][data-key]')).toHaveLength(1)
  })

  test('has fixes at the warnings of a short entry', async () => {
    phone()
    const { editor } = await open(listOf(row('99-999-001', 'Mill', '| picture = [[File:x.jpg|thumb]]\n')))
    await idle()
    const entry = () => editor.find('.ml-short__entry')
    await choose(entry() as unknown as Found, '')
    expect(entry().exists()).toBe(true)
    expect(form(editor).exists()).toBe(false)
    expect(entry().find('.ml-short__wrong').exists()).toBe(false)
  })
})

describe('one editor of a row at a time', () => {
  const broken = listOf(doubled('99-999-001'), row('99-999-002', 'Barn'))
  const box = (editor: Awaited<ReturnType<typeof open>>['editor'], inside: string) =>
    editor.find<HTMLTextAreaElement>(`${inside} textarea`)
  const mine = '{{Row\n| ID = 99-999-001\n| name = Water mill\n}}'

  async function byHand(editor: Awaited<ReturnType<typeof open>>['editor']): Promise<void> {
    await idle()
    const row = () => editor.find('[role="row"][data-key="0"]')
    await row().find('.ml-sign .ml-quickfix button').trigger('click')
    await flushPromises()
    const hand = row()
      .findAll('.cdx-menu-item')
      .find(one => one.text() === 'Fix by hand')
    if (hand) await hand.trigger('click')
    await flushPromises()
  }

  const stray = listOf(row('99-999-001', 'Mill', '| stray\n'), row('99-999-002', 'Barn'))

  test('the form and the table write in one text of a broken row', async () => {
    const { editor } = await open(stray)
    await byHand(editor)
    await box(editor, '.ml-grid').setValue(mine)
    await openForm(editor)
    expect(box(editor, '.ml-form').element.value).toBe(mine)
    await box(editor, '.ml-form').setValue(`${mine}\n`)
    expect(box(editor, '.ml-grid').element.value).toBe(`${mine}\n`)
  })

  test('gives up the text on request, in both', async () => {
    const { editor } = await open(broken)
    await openForm(editor)
    await box(editor, '.ml-form').setValue(mine)
    expect(box(editor, '.ml-grid').element.value).toBe(mine)
    await form(editor).findAll('button').find(one => one.text() === 'Cancel')!.trigger('click')
    expect(box(editor, '.ml-grid').exists()).toBe(false)
  })

  test('tells that the row has changed since the text was opened', async () => {
    const { editor, wiki } = await open(broken)
    await openForm(editor)
    await box(editor, '.ml-form').setValue(mine)
    expect(editor.text()).not.toContain('has changed since')
    wiki.change(title, text => text.replace('| name = Mill\n| name = Mill', '| name = Kiln\n| name = Kiln'))
    await (editor.vm as unknown as { list: { reload(): Promise<void> } }).list.reload()
    await idle()
    expect(box(editor, '.ml-grid').element.value).toBe(mine)
    expect(editor.find('.ml-grid').text()).toContain('has changed since')
    await openForm(editor)
    expect(box(editor, '.ml-form').element.value).toBe(mine)
    expect(form(editor).text()).toContain('has changed since')
  })

  test('keeps the text to be copied where its row is gone', async () => {
    const { editor, wiki } = await open(broken)
    await openForm(editor)
    await box(editor, '.ml-form').setValue(mine)
    wiki.change(title, () => listOf(row('99-999-002', 'Barn')))
    await (editor.vm as unknown as { list: { reload(): Promise<void> } }).list.reload()
    await idle()
    expect(editor.find<HTMLTextAreaElement>('.ml-lost textarea').element.value).toBe(mine)
    await button(editor, 'Dismiss').trigger('click')
    expect(editor.find('.ml-lost').exists()).toBe(false)
  })

  test('shows a row that is being written as text, though it is broken no more', async () => {
    const { editor, wiki } = await open(broken)
    await openForm(editor)
    await box(editor, '.ml-form').setValue(mine)
    wiki.change(title, text => text.replace('| name = Mill\n| name = Mill', '| name = Mill'))
    await (editor.vm as unknown as { list: { reload(): Promise<void> } }).list.reload()
    await idle()
    expect(box(editor, '.ml-grid').element.value).toBe(mine)
    expect(editor.find('.ml-grid [data-key="' + editor.find('.ml-grid [role="row"][data-key]').attributes('data-key') + '"] [data-col="2"]').exists()).toBe(false)
    await openForm(editor)
    expect(form(editor).findAll('input')).toHaveLength(0)
    await button(editor, 'Apply').trigger('click')
    await flushPromises()
    expect(inputOf(editor, 'Name').value).toBe('Water mill')
  })

  test('takes what a field of the form has before a cell of the row opens', async () => {
    const { editor } = await open(listOf(row('99-999-001', 'Mill')))
    await openForm(editor)
    const input = inputOf(editor, 'Name')
    input.focus()
    await fieldOf(editor, 'Name').find('input').setValue('Kiln')
    const cellOfName = editor.find('.ml-grid [role="row"][data-key] [data-col="2"]')
    ;(cellOfName.element as HTMLElement).focus()
    await cellOfName.trigger('click')
    await flushPromises()
    expect(editor.find<HTMLInputElement>('.ml-cell__input input').element.value).toBe('Kiln')
  })
})

describe('a removal that is refused', () => {
  test('is told above the table, naming the row', async () => {
    const { editor } = await open(held)
    ;(editor.vm as unknown as { list: { remove(key: number): void } }).list.remove(0)
    await flushPromises()
    expect(editor.text()).toContain('Row 99-999-001 could not be removed')
    expect(editor.text()).toContain('rows hidden inside')
  })
})
