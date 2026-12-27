import { afterEach, describe, expect, test, vi } from 'vitest'

import type { MultiPolygon } from '../geometry.ts'
import { get, scripted } from '../testing/wiki.ts'
import { borderOf, groupOf, markHidden, usesOf, type Sight, type Use } from './uses.ts'

const from = '01-001-0001'
const to = '01-001-0002'
const config = { photoTemplates: ['Monument'], templates: { row: [], header: [], prefixes: [] } }

const asked = {
  action: 'query',
  generator: 'search',
  gsrsearch: `insource:"${from}"`,
  gsrnamespace: '6|14',
  gsrlimit: 50,
  gsrprop: '',
  gsrinfo: '',
  prop: 'revisions|imageinfo|categories|coordinates',
  rvprop: 'ids|content',
  rvslots: 'main',
  iiprop: 'url',
  iiurlwidth: 120,
  cllimit: 'max',
  colimit: 'max',
  coprimary: 'all'
}
const page = (pageid: number, title: string, text: string, more = {}) => ({
  pageid,
  ns: title.startsWith('Category:') ? 14 : 6,
  title,
  revisions: [{ revid: pageid * 10, slots: { main: { content: text } } }],
  ...more
})

const server = 'https://maps.example.org/geoshape'

describe('the pages that carry an id', () => {
  test('are those whose own text has it in the template, in all the answers', async () => {
    const commons = scripted(
      get(asked, {
        query: {
          pages: [
            page(1, 'File:A.jpg', `{{Monument|${from}}}{{Monument|9}}`, {
              imageinfo: [{ thumburl: 'https://example.org/a.jpg' }],
              categories: [{ title: 'Category:Mill' }]
            }),
            page(2, 'File:B.jpg', `about ${from}`)
          ]
        },
        continue: { clcontinue: '1|X', continue: '||' }
      }),
      get(
        { ...asked, clcontinue: '1|X', continue: '||' },
        {
          query: {
            pages: [
              { pageid: 1, ns: 6, title: 'File:A.jpg', categories: [{ title: 'Category:X' }], coordinates: [{ lat: 50, lon: 30 }] },
              { pageid: 2, ns: 6, title: 'File:B.jpg' }
            ]
          },
          continue: { gsroffset: 50, continue: 'gsroffset||' }
        }
      ),
      get(
        { ...asked, gsroffset: 50, continue: 'gsroffset||' },
        { query: { pages: [page(3, 'Category:Mill', `{{monument|1=${from}}}`)] } }
      )
    )
    // A file of Commons is found on the list's wiki too, without a page there.
    const list = scripted(
      get(asked, { query: { pages: [{ ns: 6, title: 'File:A.jpg', missing: true, known: true }] } })
    )
    const text = `{{Monument|${from}}}{{Monument|9}}`
    expect(await usesOf({ list, commons, wikidata: scripted() }, config, from)).toEqual([
      {
        wiki: 'commons', page: 1, title: 'File:A.jpg', text, ids: [from, '9'],
        categories: ['Category:Mill', 'Category:X'], thumb: 'https://example.org/a.jpg', point: [50, 30]
      },
      { wiki: 'commons', page: 3, title: 'Category:Mill', category: true, text: `{{monument|1=${from}}}`, ids: [from], categories: [] }
    ])
    commons.done()
    list.done()
  })

  test('are told by the names that the template has on the wiki of the page', async () => {
    const own = { ...config, templates: { ...config.templates, prefixes: ['Шаблон'] } }
    const answer = (title: string) => ({
      query: { pages: [page(1, title, `{{Шаблон:Monument|${from}}}`), page(2, title, `{{Template:Monument|${from}}}`)] }
    })
    const [commons, list] = [scripted(get(asked, answer('File:A.jpg'))), scripted(get(asked, answer('Файл:Б.jpg')))]
    const found = await usesOf({ list, commons, wikidata: scripted() }, own, from)
    expect(found.map(one => [one.wiki, one.page])).toEqual([['commons', 2], ['list', 1], ['list', 2]])
  })

  test('are none where the search finds none or the config names no template', async () => {
    const wiki = () => scripted(get(asked, {}))
    expect(await usesOf({ list: wiki(), commons: wiki(), wikidata: wiki() }, config, from)).toEqual([])
    const none = scripted()
    expect(await usesOf({ list: none, commons: none, wikidata: none }, { templates: config.templates }, from)).toEqual([])
  })
})

describe('a file of Commons whose name the lists’ wiki has too', () => {
  const file = (title: string, wiki: Use['wiki'] = 'commons'): Use => ({
    wiki, page: 1, title, text: '', ids: [from], categories: []
  })
  const row: Sight = { id: to, photos: ['a b.jpg', 'C.jpg', 'D.jpg'], categories: [] }

  test('is marked as hidden, and only the names in the rows are asked about', async () => {
    const list = scripted(
      get(
        { action: 'query', titles: 'File:A b.jpg|File:C.jpg|File:D.jpg', prop: 'imageinfo', iiprop: '' },
        {
          query: {
            pages: [
              { ns: 6, title: 'Файл:A b.jpg', pageid: 5, imagerepository: 'local' },
              // A page about a file of Commons.
              { ns: 6, title: 'Файл:C.jpg', pageid: 6, imagerepository: 'shared' },
              { ns: 6, title: 'Файл:D.jpg', missing: true, known: true, imagerepository: 'shared' }
            ]
          }
        }
      )
    )
    const uses = ['A b', 'C', 'D', 'E'].map(name => file(`File:${name}.jpg`))
    const all = await markHidden(list, [...uses, file('Файл:A b.jpg', 'list')], [row])
    expect(all.map(one => one.hidden)).toEqual([true, undefined, undefined, undefined, undefined])
    list.done()
  })

  test('is not asked about where no row names it', async () => {
    const uses = [file('File:E.jpg'), { ...file('Category:C.jpg'), category: true as const }]
    expect(await markHidden(scripted(), uses, [row])).toEqual(uses)
  })
})

describe('the border of an item', () => {
  afterEach(() => void vi.unstubAllGlobals())
  const answers = (answer: () => unknown): ReturnType<typeof vi.fn> => {
    const fetched = vi.fn(async () => answer())
    vi.stubGlobal('fetch', fetched)
    return fetched
  }
  const area = [[[0, 0], [1, 0], [1, 1], [0, 0]]]
  const whole = { features: [{ geometry: { type: 'Polygon', coordinates: area } }] }

  test('is asked of the map server, without the session', async () => {
    const fetched = answers(() => ({ ok: true, json: async () => whole }))
    expect(await borderOf('Q42', server)).toEqual([area])
    const [address, options] = fetched.mock.calls[0]!
    expect(address).toBe('https://maps.example.org/geoshape?getgeojson=1&ids=Q42')
    expect(options).toMatchObject({ credentials: 'omit' })
  })

  test('is not known after a refusal, a failure, or an answer without an area', async () => {
    answers(() => ({ ok: false, json: async () => whole }))
    expect(await borderOf('Q42', server)).toBeNull()
    answers(() => ({ ok: true, json: async () => ({ features: [] }) }))
    expect(await borderOf('Q42', server)).toBeNull()
    answers(() => {
      throw new TypeError('refused')
    })
    expect(await borderOf('Q42', server)).toBeNull()
  })

  test('is not asked for what is no item', async () => {
    const fetched = answers(() => ({ ok: true, json: async () => whole }))
    for (const item of ['', 'Q', 'q42', 'Q42|Q43', 'Q42&x=1']) expect(await borderOf(item, server)).toBeNull()
    expect(fetched).not.toHaveBeenCalled()
  })
})

describe('a photo of a changed id is', () => {
  const use = (more: Partial<Use> = {}): Use => ({
    wiki: 'commons', page: 1, title: 'File:A_b.jpg', text: '', ids: [from], categories: [], ...more
  })
  const sight = (id: string, more: Partial<Sight> = {}): Sight => ({ id, photos: [], categories: [], ...more })
  const row = sight(to, { photos: ['a b.jpg'], categories: ['Mill'], point: [50, 30], hectares: 314.159 })
  const church = sight('01-001-0009', { photos: ['c.jpg'], categories: ['Church', 'Mill'], point: [50.001, 30.001] })
  const far = sight('01-001-0010', { point: [55, 30] })
  const block = (west: number, south: number, size: number): MultiPolygon => [
    [[[west, south], [west + size, south], [west + size, south + size], [west, south + size], [west, south]]]
  ]
  const border = block(29.99, 49.99, 0.02)
  const group = (one: Use, others: Sight[] = [church, far], at: MultiPolygon | null = null) =>
    groupOf(one, row, [row, ...others], at)

  test('likely as the row’s own photo or in its category', () => {
    expect(group(use())).toBe('likely')
    expect(group(use({ title: 'File:X.jpg', categories: ['Category:Mill'] }), [far])).toBe('likely')
    expect(group(use({ title: 'Category:Mill', category: true }), [far])).toBe('likely')
  })

  test('neither, by its name, where the list shows another file of that name', () => {
    const hidden = { hidden: true as const }
    expect(group(use(hidden))).toBe('unknown')
    expect(group(use({ ...hidden, title: 'File:C.jpg' }))).toBe('unknown')
    expect(group(use({ ...hidden, categories: ['Category:Mill'] }), [far])).toBe('likely')
    expect(group(use({ wiki: 'list', title: 'Файл:A b.jpg' }))).toBe('likely')
  })

  test('unknown by a category or a photo that another row names too', () => {
    expect(group(use({ title: 'File:X.jpg', categories: ['Category:Mill'] }))).toBe('unknown')
    expect(group(use({ title: 'Category:Mill', category: true }))).toBe('unknown')
    const twin = sight('01-001-0011', { photos: ['A b.jpg'] })
    expect(group(use(), [twin])).toBe('unknown')
    // Another sign tells still.
    expect(group(use({ categories: ['Category:Mill'] }))).toBe('likely')
    expect(group(use({ categories: ['Category:Mill'] }), [twin])).toBe('likely')
    expect(group(use({ title: 'File:X.jpg', categories: ['Category:Mill'], point: [50.005, 30.005] }), [
      { ...church, point: undefined }
    ], border)).toBe('likely')
    expect(group(use({ categories: ['Category:Mill'], point: [51, 30] }))).toBe('against')
  })

  test('likely inside its border, where no other row has its point there', () => {
    const near = use({ title: 'File:X.jpg', point: [50.005, 30.005] })
    expect(group(near, [far], border)).toBe('likely')
    expect(group(near, [church], border)).toBe('unknown')
    expect(group(near, [far])).toBe('unknown')
  })

  test('unknown with nothing to tell', () => {
    expect(group(use({ title: 'File:X.jpg' }))).toBe('unknown')
    // The categories of the list's own wiki are not those that a row names.
    expect(group(use({ wiki: 'list', title: 'Файл:X.jpg', categories: ['Категорія:Church'] }))).toBe('unknown')
    expect(group(use({ wiki: 'list', title: 'Файл:A b.jpg' }))).toBe('likely')
  })

  test('against in another’s category or as its photo, though it is the row’s own too', () => {
    expect(group(use({ categories: ['Category:Church'] }))).toBe('against')
    expect(group(use({ title: 'File:C.jpg', categories: ['Category:Mill'] }))).toBe('against')
  })

  test('against when taken too far away', () => {
    // The area's circle has a radius of 1 km, and there is 1 km more.
    expect(group(use({ point: [50.0179, 30] }))).toBe('likely')
    expect(group(use({ point: [50.0181, 30] }))).toBe('against')
    // Over 200 m from the border counts, however near the point is.
    expect(group(use({ point: [50.0117, 30] }), [far], border)).toBe('likely')
    expect(group(use({ point: [50.0119, 30] }), [far], border)).toBe('against')
  })

  test('has the new id already, whatever else speaks for or against', () => {
    expect(group(use({ ids: [from, to], categories: ['Category:Church'] }))).toBe('has-new')
  })
})
