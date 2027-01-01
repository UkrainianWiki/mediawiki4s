// The search of a monument's photos from the table: its cell, and the button on an empty one.
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, test, vi } from 'vitest'

import type { Params } from '../wiki/api.ts'
import {
  cell,
  changes,
  closeEditors,
  focused,
  press,
  row,
  type
} from './testing.ts'
import { button, fill, openForm, openList } from './inputs/testing.ts'

afterEach(() => {
  closeEditors()
  vi.restoreAllMocks()
  document.body.innerHTML = ''
})

const mill = (more: Record<string, string> = {}) => row('01-001', 'Mill', { photo: '', ...more })

type Wiki = Awaited<ReturnType<typeof openList>>['wiki']

/** The searches of Commons that were asked for. */
const searches = (wiki: Wiki) => wiki.asked.filter(params => params.generator === 'search')

const found = (editor: VueWrapper) => editor.findAll('.ml-grid .ml-found button')
const names = (editor: VueWrapper) => found(editor).map(one => one.text())
const searchButton = (editor: VueWrapper) =>
  editor.find<HTMLButtonElement>('.ml-grid .ml-cell__input .ml-photo__search')
const quiet = (editor: VueWrapper, at = 0) => cell(editor, at, 'Photo').find('button.ml-cell__find')
const edited = (editor: VueWrapper) => editor.find<HTMLInputElement>('.ml-cell__input input')
const undo = (editor: VueWrapper) => button(editor, 'Undo').trigger('click')

async function editPhoto(editor: VueWrapper, at = 0): Promise<void> {
  await cell(editor, at, 'Photo').trigger('click')
  await flushPromises()
}

/** Whether a key was taken from the browser, which would else move the focus or press a button. */
function taken(element: Element, key: string, shiftKey = false): boolean {
  const event = new KeyboardEvent('keydown', { key, shiftKey, bubbles: true, cancelable: true })
  element.dispatchEvent(event)
  return event.defaultPrevented
}

/** Enter on a button of the library, which clicks as the key comes up. */
async function enter(element: Element): Promise<void> {
  for (const type of ['keydown', 'keyup']) {
    element.dispatchEvent(new KeyboardEvent(type, { key: 'Enter', bubbles: true, cancelable: true }))
  }
  await flushPromises()
}

describe('a photo cell being edited', () => {
  // The table's style asks for the marks on the input's own element, which lies over the rows.
  test('is marked for the room that its search takes, and for the files found', async () => {
    const { editor } = await openList([mill()])
    await editPhoto(editor)
    const classes = () => editor.find('.ml-grid .ml-cell__input').classes()
    expect(classes()).toContain('ml-cell__input--search')
    expect(classes()).not.toContain('ml-cell__input--found')
    await searchButton(editor).trigger('click')
    await flushPromises()
    expect(classes()).toContain('ml-cell__input--found')
    await press(editor, 'Escape')
    await editPhoto(editor)
    expect(classes()).not.toContain('ml-cell__input--found')
  })

  test('searches only when asked, and takes the chosen file as one step', async () => {
    const { editor, wiki } = await openList([mill()])
    await editPhoto(editor)
    expect(searchButton(editor).text()).toBe('Find photos with this id')
    expect(searches(wiki)).toEqual([])
    await searchButton(editor).trigger('click')
    await flushPromises()
    expect(names(editor)).toEqual(['Mill.jpg', 'Mill in winter.jpg'])
    await found(editor)[1]!.trigger('click')
    await flushPromises()
    expect(edited(editor).exists()).toBe(false)
    expect(cell(editor, 0, 'Photo').text()).toContain('Mill in winter.jpg')
    expect(document.activeElement).toBe(cell(editor, 0, 'Photo').element)
    expect(changes(editor)).toBe('1 change')
    await undo(editor)
    expect(changes(editor)).toBe('')
  })

  // A browser draws the closed cell between the listeners of one click, which would then take it
  // for a click on the cell and open it anew.
  test('lets no click within its input reach the cell', async () => {
    const { editor } = await openList([mill()])
    await editPhoto(editor)
    await searchButton(editor).trigger('click')
    await flushPromises()
    const heard = vi.fn()
    cell(editor, 0, 'Photo').element.addEventListener('click', heard)
    await found(editor)[0]!.trigger('click')
    expect(heard).not.toHaveBeenCalled()
  })

  test('brings the found photos of a low row into the window', async () => {
    const tells: (() => void)[] = []
    vi.stubGlobal(
      'ResizeObserver',
      class {
        constructor(tell: () => void) {
          tells.push(tell)
        }
        observe(): void {}
        unobserve(): void {}
        disconnect(): void {}
      }
    )
    const scrolled: [string, unknown][] = []
    Element.prototype.scrollIntoView = function (how) {
      scrolled.push([this.className, how])
    }
    try {
      const { editor } = await openList([mill()])
      await editPhoto(editor)
      await searchButton(editor).trigger('click')
      await flushPromises()
      scrolled.length = 0
      tells.at(-1)!()
      await flushPromises()
      expect(scrolled).toEqual([
        [expect.stringContaining('ml-cell__input'), { block: 'nearest', inline: 'nearest' }]
      ])
      // Told again of results no higher, as at each key typed, the page is left where it is.
      scrolled.length = 0
      tells.at(-1)!()
      await flushPromises()
      expect(scrolled).toEqual([])
      vi.spyOn(Element.prototype, 'getBoundingClientRect').mockReturnValue({ height: 90 } as DOMRect)
      tells.at(-1)!()
      await flushPromises()
      expect(scrolled).toHaveLength(1)
    } finally {
      delete (Element.prototype as { scrollIntoView?: unknown }).scrollIntoView
      vi.unstubAllGlobals()
    }
  })

  test('takes the chosen file over what was typed', async () => {
    const { editor } = await openList([mill({ photo: 'Old.jpg' })])
    await editPhoto(editor)
    await type('half a na')
    await searchButton(editor).trigger('click')
    await flushPromises()
    await found(editor)[0]!.trigger('click')
    expect(cell(editor, 0, 'Photo').text()).toContain('Mill.jpg')
    await undo(editor)
    expect(cell(editor, 0, 'Photo').text()).toContain('Old.jpg')
  })

  test('keeps Tab and Enter for its button and results', async () => {
    const { editor } = await openList([mill()])
    await editPhoto(editor)
    // From the input to the button the browser moves the focus.
    expect(taken(focused(), 'Tab')).toBe(false)
    searchButton(editor).element.focus()
    expect(taken(focused(), 'Tab', true)).toBe(false)
    await enter(focused())
    expect(taken(focused(), 'Tab')).toBe(false)
    const [first, last] = found(editor).map(one => one.element as HTMLButtonElement)
    first!.focus()
    expect(taken(first!, 'Tab')).toBe(false)
    expect(taken(first!, 'Enter')).toBe(false)
    expect(edited(editor).exists()).toBe(true)
    // Past the last of them is the next cell.
    last!.focus()
    await press(editor, 'Tab')
    expect(found(editor)).toEqual([])
    expect(focused().closest('.ml-cell')!.getAttribute('data-col')).toBe('5')
    expect(changes(editor)).toBe('')
  })

  test('is left by Escape from a result, with nothing taken', async () => {
    const { editor } = await openList([mill()])
    await editPhoto(editor)
    await searchButton(editor).trigger('click')
    await flushPromises()
    ;(found(editor)[0]!.element as HTMLButtonElement).focus()
    await press(editor, 'Escape')
    expect(edited(editor).exists()).toBe(false)
    expect(document.activeElement).toBe(cell(editor, 0, 'Photo').element)
    expect(changes(editor)).toBe('')
  })

  test('takes nothing from a search that answers after the cell is closed', async () => {
    const { editor, wiki } = await openList([mill()])
    let answer = (): void => {}
    const get = wiki.get
    wiki.get = async (params: Params) => {
      if (params.generator === 'search') await new Promise<void>(resolve => (answer = resolve))
      return get(params)
    }
    await editPhoto(editor)
    await searchButton(editor).trigger('click')
    await press(editor, 'Escape')
    answer()
    await flushPromises()
    expect(editor.find('.ml-found').exists()).toBe(false)
    await editPhoto(editor)
    expect(editor.find('.ml-found').exists()).toBe(false)
    expect(changes(editor)).toBe('')
  })

  test('says what is missing where the row has no id', async () => {
    const { editor, wiki } = await openList([row('', 'Mill', { photo: '' })])
    await editPhoto(editor)
    expect(searchButton(editor).element.disabled).toBe(true)
    expect(searchButton(editor).text()).toBe('No id in this row to find photos by')
    expect(searches(wiki)).toEqual([])
  })
})

describe('the button on an empty photo cell', () => {
  test('opens the cell and searches, and only an empty cell has it', async () => {
    const { editor, wiki } = await openList([mill(), row('01-002', 'Barn', { photo: 'Mill.jpg' })])
    expect(quiet(editor, 1).exists()).toBe(false)
    expect(quiet(editor).attributes('aria-label')).toBe('Find photos with this id')
    expect(searches(wiki)).toEqual([])
    await quiet(editor).trigger('click')
    await flushPromises()
    expect(document.activeElement).toBe(edited(editor).element)
    expect(names(editor)).toEqual(['Mill.jpg', 'Mill in winter.jpg'])
    await press(editor, 'Escape')
    // Opened by itself, the cell does not search again.
    await editPhoto(editor)
    expect(searches(wiki)).toHaveLength(1)
    expect(found(editor)).toEqual([])
  })

  test('is a Tab stop of the focused cell alone', async () => {
    const { editor } = await openList([mill(), row('01-001', 'Barn', { photo: '' })])
    const stops = () => [0, 1].map(at => quiet(editor, at).attributes('tabindex'))
    expect(stops()).toEqual(['-1', '-1'])
    ;(cell(editor, 1, 'Photo').element as HTMLElement).focus()
    await flushPromises()
    expect(stops()).toEqual(['-1', '0'])
    ;(quiet(editor, 1).element as HTMLElement).focus()
    await enter(focused())
    expect(document.activeElement).toBe(edited(editor).element)
    expect(found(editor)).toHaveLength(2)
  })

  test('names what is missing where the row has no id, and searches nothing', async () => {
    const { editor, wiki } = await openList([row('', 'Mill', { photo: '' })])
    expect(quiet(editor).attributes('aria-label')).toBe('No id in this row to find photos by')
    await quiet(editor).trigger('click')
    await flushPromises()
    expect(searchButton(editor).text()).toBe('No id in this row to find photos by')
    expect(searches(wiki)).toEqual([])
  })

  test('is not on a row that holds others', async () => {
    const { editor } = await openList([
      row('01-001', 'Mill<ref name="x">', { photo: '' }),
      row('01-002', 'Barn', { photo: '' }),
      row('01-003', 'Hall<ref>a</ref>', { photo: '' })
    ])
    expect(quiet(editor).exists()).toBe(false)
    await editPhoto(editor)
    expect(editor.find('.ml-photo__search').exists()).toBe(false)
  })

  test('is not on a page that takes no change', async () => {
    const { editor, wiki } = await openList([mill()])
    expect(quiet(editor).exists()).toBe(true)
    wiki.get = () => new Promise(() => {})
    void (editor.vm as unknown as { list: { reload(): Promise<void> } }).list.reload()
    await flushPromises()
    expect(editor.find('[role="grid"]').attributes('aria-readonly')).toBe('true')
    expect(quiet(editor).exists()).toBe(false)
  })
})

describe('the form’s search', () => {
  test('lists nothing of an id the row no longer has', async () => {
    const { editor, wiki } = await openList([mill()])
    await openForm(editor)
    const listed = () => editor.findAll('.ml-form .ml-found button')
    await button(editor, 'Find photos with this id').trigger('click')
    await flushPromises()
    expect(listed()).toHaveLength(2)
    await fill(editor, 'ID', '01-009')
    expect(listed()).toEqual([])
    // Nor does an answer that comes late.
    let answer = (): void => {}
    const get = wiki.get
    wiki.get = async (params: Params) => {
      if (params.generator === 'search') await new Promise<void>(resolve => (answer = resolve))
      return get(params)
    }
    await fill(editor, 'ID', '01-001')
    await button(editor, 'Find photos with this id').trigger('click')
    await fill(editor, 'ID', '01-009')
    answer()
    await flushPromises()
    expect(listed()).toEqual([])
    expect(editor.find('.ml-form .ml-photo__said').text()).toBe('')
  })
})

// A browser gives the focus to the cell itself where something in it that takes none is clicked:
// the words of the search, the gap between its results, the room below an input.
describe('a click within an edited cell that lands on no control', () => {
  async function typed(column: string, text: string) {
    const { editor } = await openList([mill()])
    await cell(editor, 0, column).trigger('click')
    await flushPromises()
    await type(text)
    return { editor, at: cell(editor, 0, column).element as HTMLElement }
  }

  const outside = (): HTMLElement => {
    const elsewhere = document.body.appendChild(document.createElement('button'))
    elsewhere.focus()
    return elsewhere
  }

  test.each([
    ['Photo', 'My photo.jpg'],
    ['Name', 'Water mill']
  ])('leaves a cell of %s to be ended by leaving it', async (column, text) => {
    const { editor, at } = await typed(column, text)
    at.focus()
    await flushPromises()
    expect(edited(editor).element.value).toBe(text)
    outside()
    await flushPromises()
    expect(edited(editor).exists()).toBe(false)
    expect(cell(editor, 0, column).text()).toContain(text)
    expect(changes(editor)).toBe('1 change')
  })

  test('keeps what was typed when another cell is opened', async () => {
    const { editor, at } = await typed('Photo', 'My photo.jpg')
    at.focus()
    await cell(editor, 0, 'Name').trigger('click')
    await flushPromises()
    expect(cell(editor, 0, 'Photo').text()).toContain('My photo.jpg')
    expect(changes(editor)).toBe('1 change')
  })

  // Whatever way the editing is ended from outside, what was typed is not dropped.
  test('keeps what was typed when the cell is closed without having lost the focus', async () => {
    const { editor } = await typed('Photo', 'My photo.jpg')
    await cell(editor, 0, 'Name').trigger('click')
    await flushPromises()
    expect(cell(editor, 0, 'Photo').text()).toContain('My photo.jpg')
    expect(changes(editor)).toBe('1 change')
  })

  test('still drops it on Escape', async () => {
    const { editor, at } = await typed('Photo', 'My photo.jpg')
    at.focus()
    await press(editor, 'Escape')
    expect(edited(editor).exists()).toBe(false)
    expect(changes(editor)).toBe('')
  })
})
