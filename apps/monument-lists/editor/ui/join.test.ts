// The form and the phone's screens do what the table does: locked rows, fixes, the hand.
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'
import { nextTick } from 'vue'

import { memoryWiki } from '../testing/memory.ts'
import { changes, closeEditors, listOf, openEditor, press, title } from './testing.ts'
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
    await choose(entry() as unknown as Found, 'Remove “|thumb]]”')
    expect(entry().exists()).toBe(true)
    expect(form(editor).exists()).toBe(false)
    expect(entry().find('.ml-short__wrong').exists()).toBe(false)
  })
})

describe('the menu of a warning, open as the wiki answers about photos', () => {
  /** A wiki that tells of photos only when it is let. */
  function waiting(text: string) {
    const wiki = memoryWiki({ [title]: text })
    let answered = (): void => {}
    const told = new Promise<void>(resolve => (answered = resolve))
    const { get } = wiki
    wiki.get = async params => {
      if (params.prop === 'imageinfo') await told
      return get(params)
    }
    const answer = async () => {
      // What is wanted is asked once it has stood a moment.
      await vi.waitFor(() => expect(wiki.asked.length).toBeGreaterThan(0))
      await new Promise(resolve => setTimeout(resolve, 200))
      answered()
      await idle()
    }
    return { wiki, answer }
  }

  const menu = (entry: Found) => entry.findAll('.cdx-menu-item')
  const texts = (entry: Found) => menu(entry).map(item => item.text())

  test('keeps its entries on a phone, and does the one that is chosen', async () => {
    phone()
    const twice = row('99-999-001', 'Mill', '| picture = Gone.jpg\n')
    const text = listOf(twice, row('99-999-002', 'Barn'), row('99-999-001', 'Hall'))
    const { wiki, answer } = waiting(text)
    const { editor } = await openEditor(text, { settings, wiki })
    const entry = () => editor.find('.ml-short__entry') as unknown as Found
    await entry().find('.ml-quickfix button').trigger('click')
    await flushPromises()
    const before = texts(entry())
    expect(before[0]).toBe('Go to row 3')
    await answer()
    expect(entry().text()).toContain('Gone.jpg')
    expect(texts(entry())).toEqual(before)
    await menu(entry())[1]!.trigger('click')
    await flushPromises()
    expect(form(editor).exists()).toBe(false)
    expect(changes(editor)).toBe('1 change')
  })

  test('stays open as a warning comes in before its own', async () => {
    phone()
    const text = listOf(row('99-999-001', 'Mill', '| picture = Gone.jpg\n| nmae = x\n'))
    const { wiki, answer } = waiting(text)
    const { editor } = await openEditor(text, { settings, wiki })
    await idle()
    const entry = () => editor.find('.ml-short__entry') as unknown as Found
    await entry().find('.ml-quickfix button').trigger('click')
    await flushPromises()
    const before = texts(entry())
    const first = menu(entry())[0]!.element
    await answer()
    expect(entry().find('.ml-short__wrong').text()).toContain('Gone.jpg')
    expect(menu(entry())[0]!.element).toBe(first)
    expect(texts(entry())).toEqual(before)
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

  describe('where no row has the text any more', () => {
    const id = '99-999-001'
    const whole = row(id, 'Whole')
    const spoilt = row(id, 'Spoilt', '| stray\n')
    const other = row('99-999-002', 'Barn')
    const reload = async (editor: Awaited<ReturnType<typeof open>>['editor']) => {
      await (editor.vm as unknown as { list: { reload(): Promise<void> } }).list.reload()
      await idle()
    }
    const lost = (editor: Awaited<ReturnType<typeof open>>['editor']) =>
      editor.findAll<HTMLTextAreaElement>('.ml-lost textarea').map(one => one.element.value)
    async function written(page: string, at: number, change: (text: string) => string) {
      const { editor, wiki } = await open(page)
      await openForm(editor, at)
      await box(editor, '.ml-form').setValue(mine)
      wiki.change(title, change)
      await reload(editor)
      return editor
    }

    test('gives the text to no row of an id that stands twice', async () => {
      const editor = await written(listOf(whole, spoilt, other), 1, text =>
        text.replace('Spoilt', 'Changed')
      )
      expect(lost(editor)).toEqual([mine])
      expect(box(editor, '.ml-grid').exists()).toBe(false)
    })

    test('nor to the one row left of an id that stood twice', async () => {
      const editor = await written(listOf(whole, spoilt, other), 1, () => listOf(whole, other))
      expect(lost(editor)).toEqual([mine])
      expect(box(editor, '.ml-grid').exists()).toBe(false)
    })

    test('nor where the id came to stand twice before the row changed', async () => {
      const { editor, wiki } = await open(listOf(spoilt, other))
      await openForm(editor)
      await box(editor, '.ml-form').setValue(mine)
      wiki.change(title, () => listOf(spoilt, other, whole))
      await reload(editor)
      wiki.change(title, () => listOf(other, whole))
      await reload(editor)
      expect(lost(editor)).toEqual([mine])
      expect(box(editor, '.ml-grid').exists()).toBe(false)
    })

    test('finds the changed row by an id that stands once', async () => {
      const editor = await written(listOf(spoilt, other), 0, text =>
        text.replace('Spoilt', 'Changed')
      )
      expect(lost(editor)).toEqual([])
      expect(box(editor, '.ml-grid').element.value).toBe(mine)
    })
  })

  describe('on a mended row whose text is still open', () => {
    async function mended() {
      const { editor } = await open(listOf(doubled('99-999-001'), row('99-999-002', 'Barn')))
      await openForm(editor)
      await box(editor, '.ml-form').setValue(mine)
      await button(editor, 'Close the row').trigger('click')
      await idle()
      await editor.find('.ml-safe').trigger('click')
      await flushPromises()
      const fix = [...document.querySelectorAll<HTMLButtonElement>('.cdx-dialog button')].find(
        one => one.textContent!.trim() === 'Fix'
      )!
      fix.click()
      await flushPromises()
      await idle()
      const at = (key: number, col: number) =>
        editor.find(`.ml-grid [data-key="${key}"] [data-col="${col}"]`).element as HTMLElement
      // Read from the page: a mended row has a new key.
      const keys = editor
        .findAll('.ml-grid [data-key]')
        .map(one => Number(one.attributes('data-key')))
      at(keys[1]!, 1).focus()
      await press(editor, 'ArrowUp')
      expect(document.activeElement).toBe(at(keys[0]!, 1))
      await press(editor, 'Enter')
      expect(document.activeElement).toBe(box(editor, '.ml-grid').element)
      return { editor, at, keys }
    }

    test('Escape in the text and the arrows after it still work', async () => {
      const { editor, at, keys } = await mended()
      await press(editor, 'Escape')
      expect(document.activeElement).toBe(at(keys[0]!, 1))
      await press(editor, 'ArrowDown')
      expect(document.activeElement).toBe(at(keys[1]!, 1))
      // What was written is still there, and Enter goes back to it.
      await press(editor, 'ArrowUp')
      await press(editor, 'Enter')
      expect(document.activeElement).toBe(box(editor, '.ml-grid').element)
      expect(box(editor, '.ml-grid').element.value).toBe(mine)
    })

    test('giving the text up opens no cell by itself', async () => {
      const { editor, at, keys } = await mended()
      const [, giveUp] = editor.find('.ml-grid .ml-mend__buttons').findAll('button')
      await giveUp!.trigger('click')
      await flushPromises()
      expect(editor.find('.ml-grid input:not([type="checkbox"])').exists()).toBe(false)
      expect(document.activeElement).toBe(at(keys[0]!, 1))
      await press(editor, 'ArrowDown')
      expect(document.activeElement).toBe(at(keys[1]!, 1))
    })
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

describe('a removal of a row that holds others', () => {
  test('is refused at once, with how many it holds', async () => {
    const { editor } = await open(held)
    const { list } = editor.vm as unknown as { list: { remove(key: number): unknown } }
    expect(list.remove(0)).toEqual({ kind: 'held', count: 2 })
    await flushPromises()
    expect(editor.text()).not.toContain('could not be removed')
  })
})
