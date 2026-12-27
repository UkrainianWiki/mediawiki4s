// What a person does with ticked rows and with a column that they paste.
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { CdxSelect, CdxTextArea } from '@wikimedia/codex'
import { nextTick } from 'vue'

import { listConfig } from '../../config/lists.ts'
import { rows } from './testing.ts'
import { button } from './inputs/testing.ts'

/** A list with a second field of plain text, which has a column. */
export const settings = listConfig(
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
    fields: {
      ID: { label: { en: 'ID' } },
      name: { label: { en: 'Name' } },
      note: { label: { en: 'Note' } }
    }
  }
)

// jsdom scrolls nothing, and the library's dialog asks it to.
Element.prototype.scrollIntoView ??= () => {}

export const settle = async (): Promise<void> => {
  // Long enough for a frame, after which the lines near the window are mounted anew.
  await new Promise(resolve => setTimeout(resolve, 30))
  await flushPromises()
  await nextTick()
}

export const box = (editor: VueWrapper, at: number) =>
  rows(editor)[at]!.find<HTMLInputElement>('.ml-tick input')

export async function tick(editor: VueWrapper, at: number, shift = false): Promise<void> {
  box(editor, at).element.dispatchEvent(
    new MouseEvent('click', { bubbles: true, cancelable: true, shiftKey: shift })
  )
  await settle()
}

export const named = (editor: VueWrapper, name: string) =>
  editor.find<HTMLInputElement>(`input[aria-label="${name}"]`)

export const ticked = (editor: VueWrapper): boolean[] =>
  rows(editor).map((_, at) => box(editor, at).element.checked)

export const count = (editor: VueWrapper): string =>
  editor.find('.ml-ticked__count').exists() ? editor.find('.ml-ticked__count').text() : ''

export async function press(editor: VueWrapper, label: string): Promise<void> {
  await button(editor, label).trigger('click')
  await settle()
}

export const dialog = (): HTMLElement | null => document.querySelector('.cdx-dialog')
export const told = (): string => dialog()?.textContent?.replace(/\s+/g, ' ') ?? ''
export const confirm = (): HTMLButtonElement =>
  document.querySelector<HTMLButtonElement>('.cdx-dialog__footer__primary-action')!

export async function agree(): Promise<void> {
  confirm().click()
  await settle()
}

export async function choose(editor: VueWrapper, field: string): Promise<void> {
  editor.findComponent(CdxSelect).vm.$emit('update:selected', field)
  await settle()
}

export async function write(text: string): Promise<void> {
  const input = dialog()!.querySelector<HTMLInputElement>(
    '.ml-bulk__value input, .ml-bulk__value textarea'
  )!
  input.value = text
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await settle()
}

export async function paged(editor: VueWrapper, text: string): Promise<void> {
  editor.findAllComponents(CdxTextArea).at(-1)!.vm.$emit('update:modelValue', text)
  await settle()
}

/** A paste as a browser makes it, at whatever has the focus or at an element. */
export async function pasteAt(at: Element, text: string): Promise<boolean> {
  const event = new Event('paste', { bubbles: true, cancelable: true })
  Object.defineProperty(event, 'clipboardData', { value: { getData: () => text } })
  const ordinary = at.dispatchEvent(event)
  await settle()
  return ordinary
}
