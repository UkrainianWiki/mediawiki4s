// The panel that holds a row against its Wikidata item. Nothing is sent to Wikidata, and a value is
// copied only by the person's own press.
import { flushPromises } from '@vue/test-utils'
import { afterEach, expect, test } from 'vitest'

import { listConfig } from '../../config/lists.ts'
import type { useList } from '../state/useList.ts'
import { memoryWiki, type Holdings } from '../testing/memory.ts'
import { WikiError } from '../wiki/api.ts'
import { settle } from './review.testing.ts'
import { closeEditors, listOf, openEditor, roomOf, row, title } from './testing.ts'

afterEach(closeEditors)

const settings = listConfig(
  {
    country: 'xx',
    lang: 'uk',
    project: 'wikipedia',
    rowTemplate: 'Row',
    headerTemplate: 'Head',
    primkey: 'id',
    fields: [
      { source: 'ID', dest: 'id' },
      { source: 'name' },
      { source: 'адреса' },
      { source: 'широта', dest: 'lat' },
      { source: 'довгота', dest: 'lon' },
      { source: 'галерея', dest: 'commonscat' },
      { source: 'wikidata', dest: 'wd_item' }
    ]
  },
  {
    wikidataPrefix: 'UA-',
    addressField: 'адреса',
    fields: { name: { label: { en: 'Name' } }, wikidata: { label: { en: 'Wikidata' } } }
  }
)

const mill = row('99-999-0001', 'Mill', {
  wikidata: 'Q1',
  'адреса': 'Main street, 1',
  'широта': '50.0',
  'довгота': '30.0'
})

const claim = (value: unknown, more: object = {}) => ({
  rank: 'normal',
  mainsnak: { datavalue: { value } },
  ...more
})
const entity = {
  claims: {
    P2186: [claim('UA-99-999-0001')],
    P373: [claim('Old mill')],
    P625: [claim({ latitude: 50.001, longitude: 30 })],
    P6375: [claim({ text: 'Головна, 1', language: 'uk' })]
  }
}

async function opened(entities: Holdings['entities'], wikitext = listOf(mill)) {
  const wiki = memoryWiki({ [title]: wikitext }, { entities })
  const { editor } = await openEditor(wikitext, { wiki, settings })
  const { list } = editor.vm as unknown as { list: ReturnType<typeof useList> }
  return { editor, wiki, list }
}

const panel = (): HTMLElement | null => document.querySelector('.ml-wikidata')
const said = (): string => panel()?.textContent?.replace(/\s+/g, ' ') ?? ''
const uses = (): HTMLButtonElement[] => [...(panel()?.querySelectorAll<HTMLButtonElement>('.ml-wikidata__use') ?? [])]

async function open(editor: Awaited<ReturnType<typeof opened>>['editor']) {
  await editor.find('[role="row"][data-key] [data-col="0"]').trigger('keydown', { key: 'Enter' })
  await flushPromises()
  editor.find<HTMLButtonElement>('.ml-form__wikidata').element.click()
  await settle()
}

test('asks for one item when opened, and shows what differs side by side', async () => {
  const { editor, wiki } = await opened({ Q1: entity })
  expect(wiki.asked.filter(one => one.action === 'wbgetentities')).toHaveLength(0)
  await open(editor)
  expect(wiki.asked.filter(one => one.action === 'wbgetentities')).toMatchObject([{ ids: 'Q1' }])
  const differing = panel()!.querySelector('.ml-wikidata__differs')!.textContent!
  expect(differing).toContain('Old mill')
  expect(differing).toContain('Головна, 1')
  expect(differing).toContain('Main street, 1')
  expect(differing).toContain('111 m')
  expect(differing).not.toContain('UA-99-999-0001')
  expect(panel()!.querySelector('.ml-wikidata__same')!.textContent).toContain('UA-99-999-0001')
  expect(panel()!.querySelector('a')!.getAttribute('href')).toContain('wikidata.org/wiki/Q1')
  // Spaces of the template would show, as the values keep their own.
  const shown = [...panel()!.querySelectorAll('.ml-wikidata__line dl > div:first-child dd')]
  expect(shown.map(dd => dd.textContent)).toEqual(shown.map(dd => dd.textContent!.trim()))
})

test('use this value changes the list alone, as a change from Wikidata, undone like any', async () => {
  const { editor, wiki, list } = await opened({ Q1: entity })
  await open(editor)
  const before = wiki.asked.length
  panel()!.querySelector<HTMLButtonElement>('[data-use="address"]')!.click()
  await settle()
  expect(list.changes.value).toEqual([
    expect.objectContaining({
      field: 'адреса',
      to: 'Головна, 1',
      source: { kind: 'data', name: 'Wikidata' }
    })
  ])
  expect(wiki.asked.slice(before).filter(one => one.action !== 'query')).toEqual([])
  expect(panel()!.querySelector('.ml-wikidata__differs')!.textContent).not.toContain('Головна')
  // The button is gone with the difference: the focus stays in the panel.
  expect(panel()!.contains(document.activeElement)).toBe(true)
  list.undo()
  await flushPromises()
  expect(list.changes.value).toEqual([])
})

test('an item of another monument is told plainly, and nothing is offered', async () => {
  const other = { claims: { ...entity.claims, P2186: [claim('UA-99-999-0002')] } }
  const { editor } = await opened({ Q1: other })
  await open(editor)
  expect(said()).toContain('UA-99-999-0002')
  expect(said()).toContain('wrong item')
  expect(uses()).toHaveLength(0)
})

test('several values are all shown, and none is chosen', async () => {
  const two = {
    claims: {
      P373: [claim('Old mill'), claim('New mill', { qualifiers: { P582: [] } })]
    }
  }
  const { editor, list } = await opened({ Q1: two })
  await open(editor)
  expect(uses()).toHaveLength(2)
  expect(said()).toContain('qualifiers')
  expect(list.changes.value).toEqual([])
})

test.each([
  ['a row without an item', row('99-999-0001', 'Mill'), {}, 'no Wikidata item'],
  ['what is no item’s id', row('99-999-0001', 'Mill', { wikidata: 'mill' }), {}, 'not the id'],
  ['an item that is not there', mill, {}, 'no item Q1'],
  ['a redirect', mill, { Q1: { ...entity, redirect: 'Q2' } }, 'redirects to Q2']
])('%s has its own words', async (_, wikitext, entities, words) => {
  const { editor } = await opened(entities, listOf(wikitext))
  await open(editor)
  expect(said()).toContain(words)
})

test('a wiki that does not answer is told, and can be asked again', async () => {
  const { editor, wiki } = await opened({ Q1: entity })
  const get = wiki.get.bind(wiki)
  wiki.get = async params => {
    if (params.action === 'wbgetentities') throw new WikiError('http', 'down')
    return get(params)
  }
  await open(editor)
  expect(said()).toContain('did not answer')
  wiki.get = get
  panel()!.querySelector<HTMLButtonElement>('.ml-wikidata__again')!.click()
  await settle()
  expect(said()).toContain('Old mill')
})

test('the menu of a row opens it too, and closing changes nothing', async () => {
  const { editor, list } = await opened({ Q1: entity })
  await editor.find('.ml-rowmenu button').trigger('click')
  await flushPromises()
  const item = editor
    .findAll('.ml-rowmenu .cdx-menu-item')
    .find(one => one.text().startsWith('Compare with Wikidata'))!
  await item.trigger('click')
  await settle()
  await settle()
  expect(said()).toContain('Old mill')
  panel()!.querySelector<HTMLButtonElement>('.cdx-dialog__header__close-button')!.click()
  await settle()
  expect(panel()).toBeNull()
  expect(list.changes.value).toEqual([])
})

test('closed, the row that an address has named meanwhile has the focus, not the one compared', async () => {
  roomOf(1200)
  const { editor } = await opened({ Q1: entity }, listOf(mill, row('99-999-0002', 'Church')))
  await editor.find('[data-key] .ml-rowmenu button').trigger('click')
  await settle()
  const items = editor.find('[data-key]').findAll('.ml-rowmenu .cdx-menu-item')
  await items.find(one => one.text().startsWith('Compare'))!.trigger('click')
  await settle()
  await settle()
  expect(panel()).not.toBeNull()
  void (editor.vm as unknown as { goToId: (id: string) => Promise<void> }).goToId('99-999-0002')
  await settle()
  document.querySelector<HTMLButtonElement>('.cdx-dialog__header__close-button')!.click()
  await settle()
  await new Promise(resolve => setTimeout(resolve, 400))
  expect(document.activeElement!.closest('[data-key]')?.textContent).toContain('Church')
})
