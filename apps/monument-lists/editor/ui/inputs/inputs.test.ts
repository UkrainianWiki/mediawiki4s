import { flushPromises } from '@vue/test-utils'
import { nextTick } from 'vue'
import { afterEach, describe, expect, test, vi } from 'vitest'

import { memoryWiki } from '../../testing/memory.ts'
import { WikiError } from '../../wiki/api.ts'
import {
  cell,
  changes,
  closeEditors,
  focused,
  listOf,
  openEditor,
  press,
  row,
  title,
  type
} from '../testing.ts'
import {
  button,
  config,
  fieldOf,
  fill,
  form,
  holdings,
  inputOf,
  leave,
  openForm,
  openList,
  orders,
  paste,
  picture
} from './testing.ts'

afterEach(closeEditors)

const mill = (more: Record<string, string> = {}) => row('01-001', 'Mill', more)
const undo = (editor: Parameters<typeof button>[0]) => button(editor, 'Undo').trigger('click')

test('a photo’s name is cleaned as soon as the focus goes on to the search for files', async () => {
  const { editor } = await openList([row('01-001', 'Mill')])
  await openForm(editor)
  const input = inputOf(editor, 'Photo')
  input.focus()
  await type('File:A_b.jpg|thumb')
  const search = button(editor, 'Find photos with this id').element as HTMLButtonElement
  search.focus()
  await flushPromises()
  expect(input.value).toBe('A b.jpg')
})

describe('a photo', () => {
  test('pasted as a link is taken as its name, and said what was taken off', async () => {
    const { editor } = await openList([mill()])
    await openForm(editor)
    await paste(inputOf(editor, 'Photo'), '[[Datei:Mill.jpg|thumb]]')
    expect(inputOf(editor, 'Photo').value).toBe('Mill.jpg')
    expect(fieldOf(editor, 'Photo').text()).toContain(
      'Taken off: “[[”, “Datei:”, “|thumb”, “]]”'
    )
    expect(changes(editor)).toBe('')
    await leave()
    expect(changes(editor)).toBe('1 change')
  })

  test('pasted as an address is taken as the name in it, whatever stood there', async () => {
    const { editor } = await openList([mill({ photo: 'Old.jpg' })])
    await openForm(editor)
    const input = inputOf(editor, 'Photo')
    input.focus()
    input.setSelectionRange(99, 99)
    const event = new Event('paste', { bubbles: true, cancelable: true })
    Object.defineProperty(event, 'clipboardData', {
      value: { getData: () => 'https://commons.wikimedia.org/wiki/File:Mill.jpg' }
    })
    input.dispatchEvent(event)
    await nextTick()
    expect(input.value).toBe('Mill.jpg')
    expect(fieldOf(editor, 'Photo').text()).toContain('The name was taken from the address')
  })

  test('typed with what a name has not is cleaned when the field is left', async () => {
    const { editor } = await openList([mill()])
    await openForm(editor)
    await fill(editor, 'Photo', 'Datei:Mill_in_winter.jpg')
    expect(inputOf(editor, 'Photo').value).toBe('Mill in winter.jpg')
    expect(fieldOf(editor, 'Photo').text()).toContain('Taken off: “Datei:”')
    expect(fieldOf(editor, 'Photo').text()).toContain('“_” written as a space')
  })

  test('is cleaned in a cell too, which says so above the table', async () => {
    const { editor } = await openList([mill()])
    await cell(editor, 0, 'Photo').trigger('click')
    await type('Mill.jpg|thumb')
    await press(editor, 'Enter')
    expect(cell(editor, 0, 'Photo').text()).toContain('Mill.jpg')
    expect(cell(editor, 0, 'Photo').text()).not.toContain('thumb')
    expect(editor.find('.ml-told').text()).toBe('Taken off: “|thumb”')
  })

  test('is shown small beside its name, the name alone when it cannot be loaded', async () => {
    const { editor } = await openList([mill({ photo: 'Mill.jpg' })])
    await vi.waitFor(() => expect(cell(editor, 0, 'Photo').find('img').exists()).toBe(true))
    const image = cell(editor, 0, 'Photo').find('img')
    expect(image.attributes('src')).toBe(picture('Mill.jpg'))
    expect(image.attributes('loading')).toBe('lazy')
    await image.trigger('error')
    expect(cell(editor, 0, 'Photo').find('img').exists()).toBe(false)
    // The room for it stays, so that nothing moves.
    expect(cell(editor, 0, 'Photo').find('.ml-thumb').exists()).toBe(true)
    expect(cell(editor, 0, 'Photo').text()).toContain('Mill.jpg')
  })

  test('that is not on Commons is told in the cell and beside the field', async () => {
    const { editor } = await openList([mill({ photo: 'Gone.jpg' })])
    await vi.waitFor(() =>
      expect(cell(editor, 0, 'Photo').text()).toContain('“Gone.jpg” is not on Commons')
    )
    await openForm(editor)
    expect(fieldOf(editor, 'Photo').text()).toContain('“Gone.jpg” is not on Commons')
  })

  test('is asked of the wiki only for the rows near the window', async () => {
    const many = Array.from({ length: 300 }, (_, i) =>
      row(`01-${String(i).padStart(3, '0')}`, `Mill ${i}`, { photo: `Mill ${i}.jpg` })
    )
    const { editor, wiki } = await openList(many)
    await vi.waitFor(() =>
      expect(cell(editor, 0, 'Photo').text()).toContain('is not on Commons')
    )
    const asked = wiki.asked.filter(params => params.prop === 'imageinfo')
    const names = asked.flatMap(params => String(params.titles).split('|'))
    expect(names.length).toBeLessThan(100)
    expect(new Set(names).size).toBe(names.length)
  })

  test('has nothing wrong said of it when the wiki does not answer', async () => {
    const wiki = memoryWiki({ [title]: listOf(mill({ photo: 'Gone.jpg' })) })
    const get = wiki.get
    let failed = false
    wiki.get = async params => {
      if (params.prop !== 'imageinfo') return get(params)
      failed = true
      throw new WikiError('down', 'down')
    }
    const { editor } = await openEditor('', { wiki, settings: config })
    await vi.waitFor(() => expect(failed).toBe(true))
    await flushPromises()
    expect(cell(editor, 0, 'Photo').text()).toBe('Gone.jpg')
  })

  test('is picked among the files of Commons that have the id', async () => {
    const { editor } = await openList([mill()])
    await openForm(editor)
    await button(editor, 'Find photos with this id').trigger('click')
    await flushPromises()
    const found = form(editor).findAll('.ml-found button')
    expect(found.map(one => one.text())).toEqual(['Mill.jpg', 'Mill in winter.jpg'])
    expect(found[1]!.find('img').attributes('src')).toBe(picture('Winter.jpg'))
    await found[1]!.trigger('click')
    expect(changes(editor)).toBe('1 change')
    expect(inputOf(editor, 'Photo').value).toBe('Mill in winter.jpg')
    expect(form(editor).find('.ml-found').exists()).toBe(false)
  })

  test('says so when no file has the id', async () => {
    const { editor } = await openList([row('01-099', 'Barn')])
    await openForm(editor)
    await button(editor, 'Find photos with this id').trigger('click')
    await flushPromises()
    expect(fieldOf(editor, 'Photo').text()).toContain('No file on Commons has the id 01-099')
  })
})

describe('coordinates', () => {
  test('pasted into either field fill both, as one step', async () => {
    const { editor } = await openList([mill()])
    await openForm(editor)
    await paste(inputOf(editor, 'Latitude'), '50,4501 30,5234')
    expect(inputOf(editor, 'Latitude').value).toBe('50.4501')
    expect(inputOf(editor, 'Longitude').value).toBe('30.5234')
    expect(changes(editor)).toBe('2 changes')
    await undo(editor)
    expect(changes(editor)).toBe('')
    expect(inputOf(editor, 'Longitude').value).toBe('')
  })

  test('typed as a pair are parted when the field is left', async () => {
    const { editor } = await openList([mill()])
    await openForm(editor)
    await fill(editor, 'Longitude', '50.4501, 30.5234')
    expect(inputOf(editor, 'Latitude').value).toBe('50.4501')
    expect(inputOf(editor, 'Longitude').value).toBe('30.5234')
  })

  test('typed one at a time are taken as written', async () => {
    const { editor } = await openList([mill()])
    await openForm(editor)
    await fill(editor, 'Latitude', '50,45')
    expect(inputOf(editor, 'Latitude').value).toBe('50,45')
  })

  test('lead to the map of the wiki when both are there', async () => {
    const { editor } = await openList([mill({ lat: '50.45', lon: '30.52' }), row('01-002', 'B')])
    await openForm(editor)
    const link = form(editor).find('a.ml-map')
    expect(link.attributes('href')).toBe(
      '/made-up/Special:Map/16/50.45/30.52'
    )
    expect(link.attributes('target')).toBe('_blank')
    expect(link.attributes('rel')).toContain('noopener')
    await button(editor, 'Next row').trigger('click')
    expect(form(editor).find('a.ml-map').exists()).toBe(false)
  })

  test('that are each other’s are offered to be swapped', async () => {
    const { editor } = await openList([mill({ lat: '30.52', lon: '50.45' })])
    await openForm(editor)
    await button(editor, 'Swap latitude and longitude').trigger('click')
    expect(inputOf(editor, 'Latitude').value).toBe('50.45')
    expect(inputOf(editor, 'Longitude').value).toBe('30.52')
    expect(() => button(editor, 'Swap latitude and longitude')).toThrow()
  })

  test('outside the country either way are not offered to be swapped', async () => {
    const { editor } = await openList([mill({ lat: '10', lon: '20' })])
    await openForm(editor)
    expect(() => button(editor, 'Swap latitude and longitude')).toThrow()
  })
})

describe('a settlement', () => {
  const offered = () =>
    [...document.querySelectorAll('.ml-form .cdx-menu-item')].map(item => item.textContent)

  test('is proposed from the other rows of the page first, then from the wiki', async () => {
    const { editor } = await openList([
      mill(),
      row('01-002', 'B', { town: '[[Sometown]]' }),
      row('01-003', 'C', { town: '[[Faraway]]' })
    ])
    await openForm(editor)
    inputOf(editor, 'Town').focus()
    await type('Some')
    await vi.waitFor(() => expect(offered().join()).toContain('Somewhere'))
    expect(offered()).toHaveLength(3)
    expect(offered()[0]).toContain('Sometown')
    expect(offered().join()).not.toContain('Faraway')
    const items = document.querySelectorAll<HTMLElement>('.ml-form .cdx-menu-item')
    items[1]!.click()
    await nextTick()
    expect(inputOf(editor, 'Town').value).toBe('[[Sometown (village)|Sometown]]')
    await leave()
    expect(changes(editor)).toBe('1 change')
  })

  test('stays where it is shown while the text is the same, new ones coming below', async () => {
    const { editor, wiki } = await openList([mill()])
    const get = wiki.get
    let answer: (titles: string[]) => void = () => {}
    wiki.get = params =>
      params.list === 'prefixsearch'
        ? new Promise(resolve => {
            answer = titles =>
              resolve({ query: { prefixsearch: titles.map(title => ({ title })) } })
          })
        : get(params)
    const typed = async (text: string, ...titles: string[]) => {
      answer = () => {}
      const none = answer
      await type(text)
      const before = offered()
      await vi.waitFor(() => expect(answer).not.toBe(none))
      answer(titles)
      await flushPromises()
      return before
    }
    await openForm(editor)
    inputOf(editor, 'Town').focus()
    await typed('Oldf', 'Oldfield', 'Oldford', 'Oldfort')
    expect(offered()).toEqual(['Oldfield', 'Oldford', 'Oldfort'])
    // Those that begin so stay, and the answer changes none of their places.
    expect(await typed('Oldfo', 'Oldfoot', 'Oldfort', 'Oldford')).toEqual(['Oldford', 'Oldfort'])
    expect(offered()).toEqual(['Oldford', 'Oldfort', 'Oldfoot'])
  })

  test('can always be typed as wikitext, also in a cell', async () => {
    const { editor } = await openList([mill()])
    await cell(editor, 0, 'Town').trigger('click')
    await type('[[Elsewhere|there]]')
    await press(editor, 'Enter')
    expect(cell(editor, 0, 'Town').text()).toContain('there')
    expect(changes(editor)).toBe('1 change')
  })
})

describe('a reference', () => {
  async function choose(editor: Parameters<typeof button>[0], sought: string): Promise<void> {
    await button(editor, 'Choose an order').trigger('click')
    await flushPromises()
    const input = fieldOf(editor, 'Source').find('.ml-orders input')
    ;(input.element as HTMLInputElement).focus()
    await input.setValue(sought)
    await flushPromises()
    fieldOf(editor, 'Source').find<HTMLElement>('.ml-orders .cdx-menu-item').element.click()
    await flushPromises()
  }

  test('gets the order chosen after what it holds, and never twice', async () => {
    const { editor } = await openList([mill({ ref: 'A book' })])
    await openForm(editor)
    await choose(editor, 'church')
    expect(inputOf(editor, 'Source').value).toBe('A book{{ord|99-2020}}')
    expect(changes(editor)).toBe('1 change')
    await choose(editor, '99-')
    expect(inputOf(editor, 'Source').value).toBe('A book{{ord|99-2020}}')
    expect(fieldOf(editor, 'Source').text()).toContain('The field has this order already')
  })

  test('says when the orders cannot be read, and keeps the field as it is', async () => {
    const wiki = memoryWiki({ [title]: listOf(mill()) }, holdings)
    const { editor } = await openEditor('', { wiki, settings: config })
    await openForm(editor)
    await button(editor, 'Choose an order').trigger('click')
    await flushPromises()
    expect(fieldOf(editor, 'Source').text()).toContain('The list of orders could not be read')
  })

  test('to an order the list lacks is warned of', async () => {
    const wiki = memoryWiki({
      [title]: listOf(mill({ ref: '{{ord|1-1900}}' })),
      'Template:Orders': orders
    })
    const { editor } = await openEditor('', { wiki, settings: config })
    await vi.waitFor(() => expect(cell(editor, 0, 'Source').text()).toContain('1-1900'))
  })

  test('is left as it was by Escape', async () => {
    const { editor } = await openList([mill({ ref: 'A book' })])
    await openForm(editor)
    inputOf(editor, 'Source').focus()
    await type('Another')
    await press(editor, 'Escape')
    expect(focused().value).toBe('A book')
    expect(changes(editor)).toBe('')
  })
})

describe('what was told of a pasted value', () => {
  test('goes when Escape takes the value back, in the form', async () => {
    const { editor } = await openList([mill()])
    await openForm(editor)
    await paste(inputOf(editor, 'Photo'), 'Datei:Mill.jpg')
    expect(fieldOf(editor, 'Photo').text()).toContain('Taken off')
    await press(editor, 'Escape')
    expect(fieldOf(editor, 'Photo').text()).not.toContain('Taken off')
    expect(form(editor).exists()).toBe(true)
  })

  test('and in a cell', async () => {
    const { editor } = await openList([mill()])
    await cell(editor, 0, 'Photo').trigger('click')
    await paste(focused(), 'Datei:Mill.jpg')
    expect(editor.find('.ml-told').exists()).toBe(true)
    await press(editor, 'Escape')
    expect(editor.find('.ml-told').exists()).toBe(false)
  })
})

test('a file is asked of the wiki once its name is taken, not as it is typed', async () => {
  const { editor, wiki } = await openList([mill()])
  await openForm(editor)
  const asked = () => wiki.asked.filter(params => params.prop === 'imageinfo')
  inputOf(editor, 'Photo').focus()
  await type('Mill.j')
  await new Promise(done => setTimeout(done, 300))
  expect(asked()).toHaveLength(0)
  await type('Mill.jpg')
  await press(editor, 'Enter')
  await vi.waitFor(() => expect(form(editor).find('img.ml-photo__picture').exists()).toBe(true))
  expect(asked()).toHaveLength(1)
})

test('the middle of a map is taken for a point, and said to be that', async () => {
  const { editor } = await openList([mill()])
  await openForm(editor)
  await paste(inputOf(editor, 'Latitude'), 'https://www.google.com/maps/@50.4501,30.5234,17z')
  expect(inputOf(editor, 'Longitude').value).toBe('30.5234')
  expect(form(editor).text()).toContain('This is the middle of the map, not a marked point')
  await button(editor, 'Undo').trigger('click')
  expect(form(editor).text()).not.toContain('middle of the map')
})

describe('the button that chooses an order', () => {
  test('is named with its field', async () => {
    const { editor } = await openList([mill()])
    await openForm(editor)
    const choose = button(editor, 'Choose an order')
    expect(choose.attributes('aria-label')).toBe('Choose an order: Source')
  })

  test('opens a search that Escape closes, and then the form', async () => {
    const { editor } = await openList([mill()])
    await openForm(editor)
    await button(editor, 'Choose an order').trigger('click')
    await flushPromises()
    expect(document.activeElement).toBe(form(editor).find('.ml-orders input').element)
    await press(editor, 'Escape')
    expect(form(editor).find('.ml-orders').exists()).toBe(false)
    expect(document.activeElement).toBe(button(editor, 'Choose an order').element)
    await press(editor, 'Escape')
    expect(form(editor).exists()).toBe(false)
  })
})
