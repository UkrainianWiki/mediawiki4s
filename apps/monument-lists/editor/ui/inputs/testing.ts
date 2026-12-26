// A made-up list with a field of every kind, and what a person does in its form.
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { nextTick } from 'vue'

import { listConfig } from '../../../config/lists.ts'
import { memoryWiki, type Holdings } from '../../testing/memory.ts'
import { focused, listOf, openEditor, title, type } from '../testing.ts'

export const config = listConfig(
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
      { source: 'town' },
      { source: 'photo', dest: 'image' },
      { source: 'lat', dest: 'lat' },
      { source: 'lon', dest: 'lon' },
      { source: 'ref' },
      { source: 'gone' },
      { source: 'points' }
    ]
  },
  {
    filePrefixes: ['Datei'],
    bounds: [44, 22, 53, 41],
    references: [{ template: 'ord', titlesFrom: 'Template:Orders' }],
    fields: {
      ID: { label: { en: 'ID' } },
      name: { label: { en: 'Name' } },
      town: { label: { en: 'Town' }, kind: 'place' },
      photo: { label: { en: 'Photo' } },
      lat: { label: { en: 'Latitude' } },
      lon: { label: { en: 'Longitude' } },
      ref: { label: { en: 'Source' }, kind: 'reference' },
      gone: { label: { en: 'Delisted' }, kind: 'flag' },
      points: { label: { en: 'Points' }, kind: 'hidden' }
    },
    order: ['ID', 'name', 'town', 'photo', 'lat', 'lon', 'ref']
  }
)

export const orders =
  '{{#switch: {{{1}}}\n| 100-2019 = On mills\n| 99-2020 = On [[church|churches]]\n}}'

export const picture = (name: string): string => `https://example.org/thumb/${name}`

export const holdings: Holdings = {
  files: {
    'Mill.jpg': { thumb: picture('Mill.jpg'), text: 'A mill, 01-001' },
    'Mill in winter.jpg': { thumb: picture('Winter.jpg'), text: '01-001' }
  },
  articles: ['Sometown (village)', 'Somewhere']
}

export async function openList(rows: string[], more: Record<string, unknown> = {}) {
  const wiki = memoryWiki(
    { [title]: listOf(...rows), 'Template:Orders': orders },
    holdings
  )
  return openEditor('', { wiki, settings: config, ...more })
}

export const form = (editor: VueWrapper) => editor.find('.ml-form')

/** Opens the form from the number of a row. */
export async function openForm(editor: VueWrapper, at = 0): Promise<void> {
  await editor.findAll('[role="rowheader"]')[at]!.trigger('click')
  await flushPromises()
}

export const labels = (editor: VueWrapper): string[] =>
  editor.findAll('.ml-form .ml-field__label').map(label => label.text())

export function fieldOf(editor: VueWrapper, label: string) {
  const found = editor
    .findAll('.ml-form .ml-field')
    .find(field => field.find('.ml-field__label').text() === label)
  if (!found) throw new Error(`no field ${label}: ${labels(editor).join(', ')}`)
  return found
}

export function inputOf(editor: VueWrapper, label: string): HTMLInputElement {
  return fieldOf(editor, label).find('input, textarea').element as HTMLInputElement
}

export async function leave(): Promise<void> {
  focused().blur()
  await flushPromises()
  await nextTick()
}

/** Types into a field of the form and leaves it. */
export async function fill(editor: VueWrapper, label: string, text: string): Promise<void> {
  inputOf(editor, label).focus()
  await type(text)
  await leave()
}

/** A paste as a browser makes it: the input gets the text unless somebody takes it. */
export async function paste(input: HTMLInputElement, text: string): Promise<void> {
  input.focus()
  input.select()
  const event = new Event('paste', { bubbles: true, cancelable: true })
  Object.defineProperty(event, 'clipboardData', { value: { getData: () => text } })
  if (input.dispatchEvent(event)) await type(text)
  await flushPromises()
  await nextTick()
}

/** The button of this text, else of this name: an icon alone may be named as a button with words. */
export function button(editor: VueWrapper, label: string) {
  const all = editor.findAll('button')
  const found =
    all.find(one => one.text() === label) ??
    all.find(one => one.attributes('aria-label') === label)
  if (!found) throw new Error(`no button ${label}`)
  return found
}
