// What a person does with a row from its menu, and where they are left.
import type { VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'

import { listConfig } from '../../config/lists.ts'
import type { useList } from '../state/useList.ts'
import { memoryWiki } from '../testing/memory.ts'
import { agree, choose, dialog, settle, tick, count } from './bulk.testing.ts'
import {
  changes,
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

afterEach(() => {
  vi.restoreAllMocks()
  closeEditors()
  document.body.innerHTML = ''
})

const settings = listConfig(
  {
    country: 'xx',
    lang: 'en',
    project: 'wikipedia',
    rowTemplate: 'Row',
    headerTemplate: 'Head',
    primkey: 'id',
    fields: [{ source: 'ID', dest: 'id' }, { source: 'name' }, { source: 'note' }]
  },
  {
    idPattern: '^\\d\\d-\\d\\d\\d$',
    idPrefixLength: 2,
    idSeparator: '-',
    idSeries: [{ from: 1, to: 999, label: { en: 'all' } }],
    fields: {
      ID: { label: { en: 'ID' } },
      name: { label: { en: 'Name' } },
      note: { label: { en: 'Note' } }
    }
  }
)

const south = (...names: string[]): string =>
  `== South ==\n{{Head}}\n${names.map((name, at) => row(`02-00${at + 1}`, name)).join('')}|}\n`
const page = `${listOf(row('01-001', 'Mill'), row('01-002', 'Barn'))}|}\n${south('Kiln')}`

type List = ReturnType<typeof useList>

const open = (text = page) => openEditor(text, { settings })

const entries = '.ml-grid [role="row"][data-key]'
const names = (editor: VueWrapper): string[] =>
  rows(editor).map(one => one.find('[data-col="2"]').text())

/** The menu of the row at a place among those mounted, opened; its entries by their words. */
async function menu(editor: VueWrapper, at: number, of = entries) {
  const line = editor.findAll(of)[at]!
  await line.find('.ml-rowmenu button').trigger('click')
  await settle()
  return line.findAll('.ml-rowmenu .cdx-menu-item')
}

async function choice(editor: VueWrapper, at: number, label: string, of = entries) {
  const found = (await menu(editor, at, of)).find(one => one.text().startsWith(label))
  if (!found) throw new Error(`no entry ${label}`)
  await found.trigger('click')
  await settle()
}

const rowOfFocus = (): string | null | undefined =>
  focused().closest('[data-key]')?.querySelector('[data-col="2"]')?.textContent

describe('the menu of a row', () => {
  test('adds a row below, and goes to its first empty field', async () => {
    const { editor } = await open()
    await choice(editor, 0, 'Add a row below')
    expect(names(editor)).toEqual(['Mill', '', 'Barn', 'Kiln'])
    expect(focused().closest('[data-key]')).toBe(rows(editor)[1]!.element)
    expect(focused().getAttribute('data-col')).toBe('1')
    // Nothing to save until something is written in it.
    expect(changes(editor)).toBe('')
  })

  test('adds a row at the end of the section', async () => {
    const { editor } = await open()
    await choice(editor, 0, 'Add a row at the section’s end')
    expect(names(editor)).toEqual(['Mill', 'Barn', '', 'Kiln'])
  })

  test('proposes the next id to a new row, and writes it only when taken', async () => {
    const { editor } = await open()
    await choice(editor, 0, 'Add a row below')
    expect(editor.text()).toContain('Free on this page: 01-003 (others not checked)')
    const value = () => rows(editor)[1]!.find('[data-col="1"] > .ml-cell__content .ml-cell__value')
    expect(value().text()).toBe('')
    const fix = rows(editor)[1]!.find('.ml-quickfix')
    await fix.find('button').trigger('click')
    await settle()
    await fix.findAll('.cdx-menu-item').find(one => one.text().includes('Take'))!.trigger('click')
    await settle()
    expect(value().text()).toBe('01-003')
  })

  test('duplicates a row, without what is one monument’s alone', async () => {
    const { editor } = await open()
    await choice(editor, 0, 'Duplicate')
    expect(names(editor)).toEqual(['Mill', 'Mill', 'Barn', 'Kiln'])
    expect(rows(editor)[1]!.find('[data-col="1"]').text()).not.toContain('01-001')
  })

  test('moves a row up and down, and stays with it', async () => {
    const { editor } = await open()
    await choice(editor, 0, 'Move down')
    expect(names(editor)).toEqual(['Barn', 'Mill', 'Kiln'])
    expect(rowOfFocus()).toBe('Mill')
    await choice(editor, 1, 'Move up')
    expect(names(editor)).toEqual(['Mill', 'Barn', 'Kiln'])
    expect(changes(editor)).toBe('')
  })

  test('moves a row to the end of another section', async () => {
    const { editor } = await open()
    await choice(editor, 0, 'Move to a section')
    expect(dialog()).not.toBeNull()
    await choose(editor, '1')
    await agree()
    expect(names(editor)).toEqual(['Barn', 'Kiln', 'Mill'])
    expect(rowOfFocus()).toBe('Mill')
  })

  test('says why the first cannot go up', async () => {
    const { editor } = await open()
    const up = (await menu(editor, 0)).find(one => one.text().startsWith('Move up'))!
    expect(up.attributes('aria-disabled')).toBe('true')
    expect(up.text()).toContain('first in its section')
  })

  test('is opened from a cell by the menu key, with no Tab stop of its own', async () => {
    const { editor } = await open()
    const button = () => rows(editor)[1]!.find<HTMLButtonElement>('.ml-rowmenu button')
    expect(button().element.tabIndex).toBe(-1)
    ;(rows(editor)[1]!.find('[data-col="2"]').element as HTMLElement).focus()
    await press(editor, 'F10', { shiftKey: true })
    await settle()
    expect(button().attributes('aria-expanded')).toBe('true')
  })

  test('closes back to the cell it was opened from', async () => {
    const { editor } = await open()
    const from = rows(editor)[1]!.find('[data-col="2"]').element as HTMLElement
    from.focus()
    await press(editor, 'ContextMenu')
    await settle()
    await press(editor, 'Escape')
    await settle()
    expect(document.activeElement).toBe(from)
  })

  test('can only add beside a row that holds others, and says why', async () => {
    const inner = '{{Row|ID=01-002|name=In}}'
    const { editor } = await open(listOf(row('01-001', 'Holder', { note: `see ${inner}` })))
    const found = await menu(editor, 0)
    const entry = (label: string) => found.find(one => one.text().startsWith(label))!
    expect(entry('Remove').attributes('aria-disabled')).toBe('true')
    expect(entry('Remove').text()).toContain('hidden inside this one')
    expect(entry('Duplicate').attributes('aria-disabled')).toBe('true')
    expect(entry('Add a row below').attributes('aria-disabled')).not.toBe('true')
  })
})

describe('where the wiki can be asked for a free id', () => {
  const asking = { ...settings, commonsTrackerCategory: 'Known ids' }

  /** What the wiki beyond the page holds, and which of its searches fail. */
  interface Elsewhere {
    /** The ids of another list. */
    lists?: string[]
    /** Ids of files on Commons, and of no list. */
    photos?: string[]
    down?: 'lists' | 'search'
    /** The lists are never answered. */
    silent?: true
  }

  async function openAsking(elsewhere: Elsewhere = {}, text = page, given = asking) {
    const wiki = memoryWiki({ [title]: text })
    const get = wiki.get.bind(wiki)
    const searched: string[] = []
    wiki.get = (async params => {
      const { lists = [], photos = [], down } = elsewhere
      await new Promise(resolve => setTimeout(resolve, 1))
      if (params.list === 'categorymembers') return { query: { categorymembers: [] } }
      if (params.generator === 'search') {
        searched.push(String(params.gsrsearch))
        if (elsewhere.silent) await new Promise(() => {})
        if (down === 'lists') throw new Error('too busy')
        const content = lists.map(id => row(id, 'Other')).join('')
        const pages = lists.length
          ? [{ title: 'Other list', revisions: [{ slots: { main: { content } } }] }]
          : []
        return { query: { searchinfo: { totalhits: pages.length }, pages } }
      }
      if (params.list === 'search') {
        const asked = String(params.srsearch)
        searched.push(asked)
        if (down === 'search') throw new Error('too busy')
        const listed = lists.some(id => asked.includes(id))
        const photo = params.srnamespace === '6|14' && photos.some(id => asked.includes(id))
        const found = listed || photo ? ['Other list'] : []
        return {
          query: {
            searchinfo: { totalhits: found.length },
            search: found.map(title => ({ title }))
          }
        }
      }
      return get(params)
    }) as typeof wiki.get
    const opened = await openEditor('', { wiki, settings: given })
    return { ...opened, searched }
  }

  const added = async (editor: VueWrapper) => {
    await choice(editor, 0, 'Add a row below')
    await settle()
  }

  const offered = async (editor: VueWrapper): Promise<string[]> => {
    const fix = rows(editor)[1]!.find('.ml-quickfix')
    if (!fix.exists()) return []
    await fix.find('button').trigger('click')
    await settle()
    const items = fix.findAll('.cdx-menu-item').map(one => one.text())
    return items.length ? items : [fix.text() || fix.find('button').attributes('aria-label')!]
  }

  test('says that it searches, and offers nothing meanwhile', async () => {
    const { editor } = await openAsking({ silent: true })
    await choice(editor, 0, 'Add a row below')
    expect(editor.text()).toContain('No id. Looking for a free one')
    expect(rows(editor)[1]!.find('.ml-quickfix').exists()).toBe(false)
  })

  test('proposes the one above those of other lists, and passes over one in use', async () => {
    const { editor, searched } = await openAsking({ lists: ['01-007'], photos: ['01-008'] })
    await added(editor)
    expect(editor.text()).toContain('Free: 01-009 (searched in lists, on Commons and Wikidata)')
    expect(searched[0]).toBe('insource:"01" hastemplate:"Row"')
    expect((await offered(editor)).join()).toContain('01-009')
  })

  test('after a failure offers no number found in use, says so, and can try again', async () => {
    const elsewhere: Elsewhere = { lists: ['01-007'], down: 'search' }
    const { editor } = await openAsking(elsewhere)
    await added(editor)
    expect(editor.text()).toContain('01-008 is free in lists; Commons, Wikidata not checked')
    elsewhere.down = undefined
    const fix = rows(editor)[1]!.find('.ml-quickfix')
    await fix.find('button').trigger('click')
    await settle()
    await fix.findAll('.cdx-menu-item').find(one => one.text() === 'Search again')!.trigger('click')
    await settle()
    expect(editor.text()).toContain('Free: 01-008 (searched')
  })

  test('says that other lists were not searched, where that is what failed', async () => {
    const { editor } = await openAsking({ down: 'lists' })
    await added(editor)
    expect(editor.text()).toContain('01-003 is free here; lists, Commons, Wikidata not checked')
  })

  // Where the page writes its numbers shorter than the series, the search writes another id than
  // the page would: it is not to be asked again and again.
  test('searches once, though the page writes its numbers otherwise', async () => {
    const series = [{ from: 1, to: 9999, label: { en: 'all' } }]
    const { editor, searched } = await openAsking({}, page, { ...asking, idSeries: series })
    await added(editor)
    await settle()
    expect(searched.filter(one => one.startsWith('insource:"01" '))).toEqual([
      'insource:"01" hastemplate:"Row"'
    ])
    expect(searched.length).toBeLessThanOrEqual(5)
  })

  test('tells of a typed id that is used elsewhere, asking once', async () => {
    const { editor, searched } = await openAsking({ lists: ['01-050'] })
    expect(searched).toEqual([])
    const { list } = editor.vm as unknown as { list: List }
    list.set(list.rows.value[0]!.key, 'ID', '01-050')
    await settle()
    expect(rows(editor)[0]!.text()).toContain('ID 01-050 is also used elsewhere: lists Other list')
    const asked = searched.length
    list.set(list.rows.value[0]!.key, 'name', 'Mill house')
    await settle()
    expect(searched).toHaveLength(asked)
  })

  test('tells where a typed id could not be checked', async () => {
    const { editor } = await openAsking({ down: 'search' })
    const { list } = editor.vm as unknown as { list: List }
    list.set(list.rows.value[0]!.key, 'ID', '01-050')
    await settle()
    expect(rows(editor)[0]!.text()).toContain('Could not check whether 01-050 is used elsewhere')
  })

  test('tells it of the id of a removed row too, with a way to try again', async () => {
    const { editor, searched } = await openAsking({ down: 'search' })
    const { list } = editor.vm as unknown as { list: List }
    list.remove(list.rows.value[0]!.key)
    await settle()
    const told = editor.findAll('.cdx-message').find(one => one.text().includes('Could not check whether 01-001'))!
    const asked = searched.length
    await told.find('button').trigger('click')
    await settle()
    expect(searched.length).toBeGreaterThan(asked)
  })

  test('asks nothing of the ids that nobody touched', async () => {
    const { searched } = await openAsking({ lists: ['01-001'] })
    await settle()
    expect(searched).toEqual([])
  })
})

describe('a removed row', () => {
  test('stays struck through with no tick, and the next row has the focus', async () => {
    const { editor } = await open()
    await tick(editor, 0)
    await choice(editor, 0, 'Remove')
    expect(names(editor)).toEqual(['Mill', 'Barn', 'Kiln'])
    expect(rows(editor)[0]!.classes()).toContain('ml-row--removed')
    expect(rows(editor)[0]!.text()).toContain('removed')
    expect(rows(editor)[0]!.find('.ml-tick').exists()).toBe(false)
    expect(count(editor)).toBe('')
    expect(rowOfFocus()).toBe('Barn')
    // The numbers are those of the page as it will be saved.
    expect(rows(editor)[1]!.find('[data-col="0"]').text()).toContain('1')
    expect(changes(editor)).toBe('1 change')
  })

  test('takes no typing', async () => {
    const { editor } = await open()
    await choice(editor, 0, 'Remove')
    await rows(editor)[0]!.find('[data-col="2"]').trigger('click')
    await settle()
    expect(editor.find('.ml-cell__input').exists()).toBe(false)
  })

  test('is restored from the row itself, by the button or the menu key', async () => {
    const { editor } = await open()
    await choice(editor, 0, 'Remove')
    await rows(editor)[0]!.find('.ml-rowmenu button').trigger('click')
    await settle()
    expect(rows(editor)[0]!.classes()).not.toContain('ml-row--removed')
    expect(changes(editor)).toBe('')
    await choice(editor, 0, 'Remove')
    ;(rows(editor)[0]!.find('[data-col="2"]').element as HTMLElement).focus()
    await press(editor, 'ContextMenu')
    await settle()
    expect(changes(editor)).toBe('')
  })
})

describe('a removed row with a text not applied', () => {
  test('keeps it by the row, told there, until the row is restored', async () => {
    const broken = listOf(row('01-001', 'Mill').replace('}}\n', '| stray\n}}\n'))
    const { editor, wiki } = await open(broken)
    await choice(editor, 0, 'Add a row below')
    await editor.find('.ml-broken .ml-quickfix button').trigger('click')
    await settle()
    const byHand = editor.findAll('.cdx-menu-item').find(one => one.text().startsWith('Fix by hand'))!
    await byHand.trigger('click')
    await settle()
    const area = () => editor.find<HTMLTextAreaElement>('.ml-broken textarea')
    const mine = `${area().element.value}half a thought`
    await area().setValue(mine)
    // Mended by another person meanwhile: the row is sound, and can be removed.
    wiki.change(title, text => text.replace('| stray\n', ''))
    await (editor.vm as unknown as { list: { reload(): Promise<void> } }).list.reload()
    await settle()
    await choice(editor, 0, 'Remove')
    expect(rows(editor)[0]!.text()).toContain('unfinished')
    expect(editor.find('.ml-lost').exists()).toBe(false)
    await rows(editor)[0]!.find('.ml-rowmenu button').trigger('click')
    await settle()
    expect(area().element.value).toBe(mine)
  })
})

describe('where the focus goes when a row is removed under a search', () => {
  const search = async (editor: VueWrapper, words: string) => {
    await editor.find('.ml-bar__search input').setValue(words)
    await settle()
  }

  test('to the next row that is in sight', async () => {
    const { editor } = await open()
    // Mill and Kiln are found, and Barn between them is not.
    await search(editor, 'l')
    await choice(editor, 0, 'Remove')
    expect(rowOfFocus()).toContain('Kiln')
  })

  test('to the removed row, where no other is in sight', async () => {
    const { editor } = await open()
    await search(editor, 'Mill')
    await choice(editor, 0, 'Remove')
    expect(focused().closest('[data-key]')).toBe(rows(editor)[0]!.element)
  })

  test('to its button that restores it, on a phone, though it is the only row', async () => {
    vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockImplementation(() => 360)
    roomOf(360)
    const { editor } = await open(`${listOf(row('01-001', 'Mill'))}|}\n`)
    await choice(editor, 0, 'Remove', '.ml-short__entry')
    expect(focused().getAttribute('aria-label')).toBe('Restore the row')
  })
})

describe('rows and the search', () => {
  test('shows a new row though it matches nothing', async () => {
    const { editor } = await open()
    await editor.find('.ml-bar__search input').setValue('Mill')
    await settle()
    await choice(editor, 0, 'Add a row below')
    expect(names(editor)).toEqual(['Mill', ''])
  })
})

describe('a section', () => {
  test('without rows has a way to add the first, though the page shows none', async () => {
    const { editor } = await open('== East ==\n{{Head}}\n|}\n')
    await editor.find('.ml-grid .ml-heading .ml-add button, .ml-grid .ml-heading button.ml-add').trigger('click')
    await settle()
    expect(rows(editor)).toHaveLength(1)
    expect(focused().closest('[data-key]')).toBe(rows(editor)[0]!.element)
  })
})

describe('the other places of the menu', () => {
  test('are the entries of a phone, where a new row opens as a form', async () => {
    vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockImplementation(() => 360)
    vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockImplementation(() => 360)
    const { editor } = await open()
    await choice(editor, 0, 'Add a row below', '.ml-short__entry')
    expect(editor.find('.ml-form').exists()).toBe(true)
    expect(focused().tagName).toBe('INPUT')
    expect(focused().value).toBe('')
  })

  test('are reached on a phone by the menu key, the menu being no Tab stop', async () => {
    vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockImplementation(() => 360)
    vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockImplementation(() => 360)
    const { editor } = await open()
    const entry = editor.findAll('.ml-short__entry')[0]!
    const button = entry.find<HTMLButtonElement>('.ml-rowmenu button')
    expect(button.element.tabIndex).toBe(-1)
    ;(entry.find('.ml-short__open').element as HTMLElement).focus()
    await press(editor, 'F10', { shiftKey: true })
    await settle()
    expect(button.attributes('aria-expanded')).toBe('true')
  })

  test('are the row’s form, which goes on with the row after a removed one', async () => {
    const { editor } = await open()
    await rows(editor)[0]!.find('[data-col="0"]').trigger('click')
    await settle()
    await editor.find('.ml-form__head .ml-rowmenu button').trigger('click')
    await settle()
    const remove = editor.findAll('.ml-form__head .cdx-menu-item').find(one => one.text() === 'Remove')!
    await remove.trigger('click')
    await settle()
    const inputs = editor.findAll<HTMLInputElement>('.ml-form input').map(one => one.element.value)
    expect(inputs).toContain('Barn')
  })
})
