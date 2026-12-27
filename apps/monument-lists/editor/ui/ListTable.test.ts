// A page of many rows: what is mounted of it, and what a key pressed in it draws again.
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'
import type { ComponentPublicInstance } from 'vue'

import {
  cell,
  changes,
  closeEditors,
  focused,
  listOf,
  openEditor,
  press,
  row,
  rows,
  type
} from './testing.ts'

afterEach(closeEditors)

const many = 592
const text = listOf(
  ...Array.from({ length: many }, (_, i) => row(`01-${String(i + 1).padStart(3, '0')}`, `Thing ${i + 1}`))
)

/** How often a row has been drawn again, by every row there is. */
function renders() {
  const drawn: unknown[] = []
  const mixin = {
    updated(this: ComponentPublicInstance) {
      if ((this.$options as { __name?: string }).__name === 'ListRow') drawn.push(this.$el)
    }
  }
  return { drawn, global: { mixins: [mixin] } }
}

const numbers = (editor: VueWrapper) =>
  rows(editor).map(line => Number(line.find('[role="rowheader"]').text()))

/** As if the page were scrolled so that the rows begin `by` pixels above the window. */
async function scrollBy(editor: VueWrapper, by: number): Promise<void> {
  const body = editor.find('[data-body]').element
  vi.spyOn(body, 'getBoundingClientRect').mockReturnValue({ top: -by } as DOMRect)
  document.dispatchEvent(new Event('scroll'))
  await flushPromises()
}

const heightOf = (element: Element): number =>
  parseFloat((element as HTMLElement).style.height)

const long = 'A name that goes on and on, far past the end of one line of its column, and then on'

describe('the height of a row', () => {
  test('is that of its lines: one, two, or what a warning needs', async () => {
    const page = listOf(row('01-001', 'Mill'), row('01-002', long), row('1', 'Barn'))
    const { editor } = await openEditor(page)
    const [one, two, warned] = rows(editor).map(line => heightOf(line.element))
    expect(one).toBe(36)
    expect(two).toBeGreaterThan(50)
    expect(two).toBeLessThan(56)
    expect(warned).toBeGreaterThan(36)
  })

  test('places the rows in view exactly, however they differ', async () => {
    const tall = (i: number) => i % 3 === 0
    const page = listOf(
      ...Array.from({ length: 300 }, (_, i) =>
        row(`01-${String(i + 1).padStart(3, '0')}`, tall(i) ? long : `Thing ${i}`)
      )
    )
    const { editor } = await openEditor(page)
    const short = 36
    const two = heightOf(rows(editor)[0]!.element)
    await scrollBy(editor, 150 * 42)
    /** Where a row begins: the heading, and the rows before it. */
    const top = (number: number) =>
      40 + Array.from({ length: number - 1 }, (_, i) => (tall(i) ? two : short))
        .reduce((sum, height) => sum + height, 0)
    const body = editor.find('[data-body] > div').element
    let at = 0
    let checked = 0
    for (const child of body.children) {
      if (child.hasAttribute('data-key')) {
        const number = Number(child.querySelector('[role="rowheader"]')!.textContent)
        expect(at, `row ${number}`).toBe(top(number))
        checked++
      }
      at += heightOf(child)
    }
    expect(at).toBe(top(301))
    expect(checked).toBeGreaterThan(20)
  })
})

describe('a page of many rows', () => {
  test('mounts those in view only, and tells how many there are', async () => {
    const { editor } = await openEditor(text)
    expect(rows(editor).length).toBeLessThan(60)
    expect(editor.find('[role="grid"]').attributes('aria-rowcount')).toBe(String(many + 2))
    expect(numbers(editor)[0]).toBe(1)
    await scrollBy(editor, 300 * 36)
    const shown = numbers(editor)
    expect(shown).toContain(300)
    expect(shown.length).toBeLessThan(60)
    const at = shown.indexOf(300)
    expect(rows(editor)[at]!.attributes('aria-rowindex')).toBe('302')
  })

  test('keeps the row being edited, and what was typed, when it is scrolled away', async () => {
    const { editor } = await openEditor(text)
    await cell(editor, 0, 'Name').trigger('click')
    await type('Changed')
    await scrollBy(editor, 300 * 36)
    expect(focused().value).toBe('Changed')
    await press(editor, 'Enter')
    expect(changes(editor)).toBe('1 change')
  })

  test('mounts the row that the keys move to', async () => {
    const { editor } = await openEditor(text)
    ;(cell(editor, 0, 'ID').element as HTMLElement).focus()
    await press(editor, 'End', { ctrlKey: true })
    expect(numbers(editor)).toContain(many)
    expect(focused().closest('[role="row"]')!.getAttribute('aria-rowindex')).toBe(String(many + 2))
  })

  test('draws no other row again for a key pressed in a cell', async () => {
    const { drawn, global } = renders()
    const { editor } = await openEditor(text, { global })
    await cell(editor, 3, 'Name').trigger('click')
    const edited = rows(editor)[3]!.element
    drawn.length = 0
    focused().dispatchEvent(new KeyboardEvent('keydown', { key: 'a', bubbles: true }))
    await type('Thing 4a')
    await flushPromises()
    expect(drawn.filter(one => one !== edited)).toEqual([])
    await press(editor, 'Enter')
    expect(drawn.length).toBeGreaterThan(0)
    expect(drawn.filter(one => one !== edited)).toEqual([])
  })
})
