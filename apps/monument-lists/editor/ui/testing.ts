// What the tests of the screens share: a made-up country's list and an editor mounted over it.
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { vi } from 'vitest'
import { nextTick } from 'vue'

import { listConfig, type ListConfig } from '../../config/lists.ts'
import { memoryWiki, type MemoryWiki } from '../testing/memory.ts'
import ListEditor from './ListEditor.vue'

export const config: ListConfig = listConfig(
  {
    country: 'xx',
    lang: 'en',
    project: 'wikipedia',
    rowTemplate: 'Row',
    headerTemplate: 'Head',
    primkey: 'id',
    fields: [
      { source: 'ID', dest: 'id' },
      { source: 'name' },
      { source: 'type' },
      { source: 'gone' },
      { source: 'note' },
      { source: 'secret' }
    ]
  },
  {
    idPattern: '^\\d\\d-\\d\\d\\d$',
    fields: {
      ID: { label: { en: 'ID' } },
      name: { label: { en: 'Name', uk: 'Назва' } },
      type: {
        label: { en: 'Type' },
        kind: 'choice',
        choices: [
          { value: 'A', label: { en: 'architecture' } },
          { value: 'H', label: { en: 'history' } }
        ],
        several: ', '
      },
      gone: { label: { en: 'Delisted' }, kind: 'flag' },
      note: { label: { en: 'Note' } },
      secret: { label: { en: 'Points' }, kind: 'hidden' }
    },
    // The note has no column.
    order: ['ID', 'name', 'type', 'gone', 'secret']
  }
)

export const title = 'List of things'

export function row(id: string, name: string, more: Record<string, string> = {}): string {
  const params = Object.entries({ ID: id, name, ...more })
  return `{{Row\n${params.map(([key, value]) => `| ${key} = ${value}\n`).join('')}}}\n`
}

export const listOf = (...rows: string[]): string => `== North ==\n{{Head}}\n${rows.join('')}`

/** The addresses of a made-up wiki. */
export function address(page: string, params: Record<string, string> = {}): string {
  const asked = new URLSearchParams(params).toString()
  return `/made-up/${page}${asked && `?${asked}`}`
}

export interface Opened {
  editor: VueWrapper
  wiki: MemoryWiki
}

const open: VueWrapper[] = []

export async function openEditor(
  wikitext: string,
  {
    language = 'en',
    wiki = memoryWiki({ [title]: wikitext }),
    global = {},
    settings = config,
    /** Further props of the editor. */
    given = {} as Record<string, unknown>
  } = {}
): Promise<Opened> {
  const apis = { list: wiki, commons: wiki, wikidata: wiki }
  const editor = mount(ListEditor, {
    props: { apis, config: settings, title, language, address, ...given },
    global,
    attachTo: document.body
  })
  open.push(editor)
  await flushPromises()
  return { editor, wiki }
}

/** Closes one editor, as the person does, leaving what the browser keeps. */
export function shut(editor: VueWrapper): void {
  open.splice(open.indexOf(editor), 1)
  editor.unmount()
}

export function closeEditors(): void {
  for (const editor of open.splice(0)) editor.unmount()
  localStorage.clear()
}

/** The rows of monuments that are mounted. */
export const rows = (editor: VueWrapper) => editor.findAll('[role="row"][data-key]')

/** The cell of a column, by its label, in the row at a place among those mounted. */
export function cell(editor: VueWrapper, at: number, column: string) {
  const labels = editor.findAll('[role="columnheader"]').map(header => header.text())
  const index = labels.indexOf(column)
  if (index < 0) throw new Error(`no column ${column}: ${labels.join(', ')}`)
  return rows(editor)[at]!.find(`[data-col="${index}"]`)
}

export async function press(editor: VueWrapper, key: string, options: object = {}) {
  const focused = document.activeElement as HTMLElement
  focused.dispatchEvent(
    new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...options })
  )
  // A cell that takes a choice from a menu is done with in a task of its own.
  await new Promise(resolve => setTimeout(resolve))
  await flushPromises()
  await nextTick()
  return editor
}

export async function type(text: string): Promise<void> {
  const input = document.activeElement as HTMLInputElement
  input.value = text
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await nextTick()
}

export const focused = (): HTMLInputElement => document.activeElement as HTMLInputElement

/** The number of changes the toolbar tells; '' for none. */
export const changes = (editor: VueWrapper): string => editor.find('.ml-bar__changes').text()

export const headers = (editor: VueWrapper): string[] =>
  editor.findAll('[role="columnheader"]').map(header => header.text())

/** As if the table had this much room, for the editor that is mounted next. */
export function roomOf(width: number): void {
  vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockReturnValue(width)
}
