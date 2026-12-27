import { describe, expect, test } from 'vitest'

import { listConfig, type ListConfig } from '../../config/lists.ts'
import { get, post, scripted, type Expected, type ScriptedWiki } from '../testing/wiki.ts'
import type { Params } from './api.ts'
import {
  account,
  compare,
  idTaken,
  idsOnLists,
  lookUpFiles,
  nextId,
  orders,
  photosFor,
  places,
  wikidataValues,
  type Apis
} from './lookups.ts'

const config: ListConfig = {
  ...listConfig({ country: 'xx', lang: 'en', project: 'wikipedia', rowTemplate: 'Row' }),
  idFields: ['ID'],
  namespaces: [0, 4],
  templates: { row: ['Row', 'Other row'], header: [] },
  idPrefixLength: 6,
  idSeparator: '-',
  idSeries: [
    { from: 1, to: 4999, label: { en: 'ordinary' } },
    { from: 9001, to: 9999, label: { en: 'added' } }
  ],
  commonsTrackerCategory: 'Example ids',
  wikidataPrefix: 'XX-'
}
const [ordinary, added] = config.idSeries!

interface Scripted extends Apis {
  list: ScriptedWiki
  commons: ScriptedWiki
  wikidata: ScriptedWiki
  done(): void
}

function apis(given: { list?: Expected[]; commons?: Expected[]; wikidata?: Expected[] }): Scripted {
  const list = scripted(...(given.list ?? []))
  const commons = scripted(...(given.commons ?? []))
  const wikidata = scripted(...(given.wikidata ?? []))
  return {
    list,
    commons,
    wikidata,
    done() {
      for (const api of [list, commons, wikidata]) api.done()
    }
  }
}

const search = (srsearch: string, srnamespace: string, srlimit: number): Params => ({
  action: 'query',
  list: 'search',
  srsearch,
  srnamespace,
  srlimit,
  srinfo: 'totalhits',
  srprop: ''
})
const found = (totalhits: number, ...titles: string[]) => ({
  query: { searchinfo: { totalhits }, search: titles.map(title => ({ title })) }
})

interface Use {
  /** Pages with the id, those without a row template too; the lists unless given. */
  pages?: number
  lists?: string[]
  photos?: number
  items?: string[]
}

/** The four searches for a use of an id: two of the list's wiki, one of Commons and of Wikidata. */
function looked(id: string, { lists = [], pages = lists.length, photos = 0, items = [] }: Use = {}) {
  return {
    pages: get(search(`insource:"${id}"`, '0|4', 1), found(pages)),
    list: get(
      search(`insource:"${id}" hastemplate:"Row|Other row"`, '0|4', 50),
      found(lists.length, ...lists)
    ),
    commons: get(search(`insource:"${id}"`, '6|14', 1), found(photos)),
    wikidata: get(search(`haswbstatement:P2186=XX-${id}`, '0', 50), found(items.length, ...items))
  }
}

const topAsked = (from: string, to: string): Params => ({
  action: 'query',
  list: 'categorymembers',
  cmtitle: 'Category:Example ids',
  cmtype: 'file',
  cmprop: 'sortkeyprefix',
  cmsort: 'sortkey',
  cmdir: 'desc',
  cmstartsortkeyprefix: ` 99-999-${to} `,
  cmendsortkeyprefix: ` 99-999-${from}`,
  cmlimit: 10
})

const members = (...keys: string[]) => ({
  query: { categorymembers: keys.map(sortkeyprefix => ({ sortkeyprefix })) }
})

const highest = (from: string, to: string, ...keys: string[]) =>
  get(topAsked(from, to), members(...keys))

/** What nextId asks: the highest on Commons, then each candidate in turn. */
function asking(commonsHighest: Expected, ...candidates: ReturnType<typeof looked>[]) {
  return apis({
    list: candidates.flatMap(c => [c.pages, c.list]),
    commons: [commonsHighest, ...candidates.map(c => c.commons)],
    wikidata: candidates.map(c => c.wikidata)
  })
}

const next = (wiki: Apis, onPage: string[], series = ordinary) =>
  nextId(wiki, config, '99-999', onPage, series)

describe('the next id', () => {
  test('is one above the highest on the page and on Commons', async () => {
    const wiki = asking(highest('0001', '4999', ' 99-999-0015'), looked('99-999-0016'))
    expect(await next(wiki, ['99-999-0007', '', 'S/N'])).toBe('99-999-0016')
    wiki.done()
  })

  test('counts the ids of the page above those of Commons, comments aside', async () => {
    const wiki = asking(highest('0001', '4999', ' 99-999-0015'), looked('99-999-0021'))
    expect(await next(wiki, [' 99-999-0020<!-- note -->', '99-998-0040'])).toBe('99-999-0021')
    wiki.done()
  })

  test('is in the first series unless one is given', async () => {
    const wiki = asking(highest('0001', '4999'), looked('99-999-0001'))
    expect(await nextId(wiki, config, '99-999', [])).toBe('99-999-0001')
    wiki.done()
  })

  test('keeps the series apart', async () => {
    const onPage = ['99-999-0007', '99-999-9001']
    const first = asking(highest('0001', '4999'), looked('99-999-0008'))
    expect(await next(first, onPage)).toBe('99-999-0008')
    const second = asking(highest('9001', '9999'), looked('99-999-9002'))
    expect(await next(second, onPage, added)).toBe('99-999-9002')
    first.done()
    second.done()
  })

  test('passes over keys that have not the form of an id', async () => {
    const keys = [' 99-999-0030a', '', ' 99-999-31', ' 99-998-0040', ' 99-999-0015']
    const wiki = asking(highest('0001', '4999', ...keys), looked('99-999-0016'))
    expect(await next(wiki, [])).toBe('99-999-0016')
    wiki.done()
  })

  const more = (cmcontinue: string) => ({ cmcontinue, continue: '-||' })
  const odd = (part: number) =>
    get(
      { ...topAsked('0001', '4999'), ...(part > 1 && more(`${part - 1}`)) },
      { ...members(...Array.from({ length: 10 }, () => ' 99-999-9x')), continue: more(`${part}`) }
    )

  test('asks further while no key of Commons is of an id', async () => {
    const step = looked('99-999-0016')
    const wiki = apis({
      list: [step.pages, step.list],
      commons: [
        odd(1),
        get({ ...topAsked('0001', '4999'), ...more('1') }, members(' 99-999-0015')),
        step.commons
      ],
      wikidata: [step.wikidata]
    })
    expect(await next(wiki, ['99-999-0007'])).toBe('99-999-0016')
    wiki.done()
  })

  test('takes Commons to have none once a key sorts below the range', async () => {
    // With cmcontinue the wiki ignores the lower end, and goes on into lower ids.
    const below = { ...members('', ' 99-998-4999'), continue: more('2') }
    const step = looked('99-999-0008')
    const wiki = apis({
      list: [step.pages, step.list],
      commons: [odd(1), get({ ...topAsked('0001', '4999'), ...more('1') }, below), step.commons],
      wikidata: [step.wikidata]
    })
    expect(await next(wiki, ['99-999-0007'])).toBe('99-999-0008')
    wiki.done()
  })

  test('is not given when five parts hold no key of an id and there are more', async () => {
    const wiki = apis({ commons: [1, 2, 3, 4, 5].map(odd) })
    await expect(next(wiki, ['99-999-0007'])).rejects.toThrow('no key of an id')
    wiki.done()
  })

  test.each<[string, Use]>([
    ['a list', { lists: ['List'] }],
    ['a page without a row template, an archived list for one,', { pages: 1 }],
    ['a photo', { photos: 1 }],
    ['an item', { items: ['Q1'] }]
  ])('passes over a number that %s has', async (_, use) => {
    const wiki = asking(
      highest('0001', '4999', ' 99-999-0015'),
      looked('99-999-0016', use),
      looked('99-999-0017')
    )
    expect(await next(wiki, ['99-999-0007'])).toBe('99-999-0017')
    wiki.done()
  })

  const number = (n: number) => `99-999-${String(n).padStart(4, '0')}`

  test('is given up after three numbers in use, each told', async () => {
    const used = [1, 2, 3].map(n => looked(number(n), { photos: 1 }))
    const wiki = asking(highest('0001', '4999'), ...used)
    const taken: string[] = []
    await expect(
      nextId(wiki, config, '99-999', [], ordinary, id => taken.push(id))
    ).rejects.toThrow('3 numbers in use')
    expect(taken).toEqual([1, 2, 3].map(number))
    wiki.done()
  })

  test('tells the highest of Commons, though the search then fails', async () => {
    const wiki = asking(highest('0001', '4999', ' 99-999-0015'))
    const taken: string[] = []
    await expect(
      nextId(wiki, config, '99-999', [], ordinary, id => taken.push(id))
    ).rejects.toThrow()
    expect(taken).toEqual(['99-999-0015'])
  })

  test('is not given when the series is full', async () => {
    const full = asking(highest('0001', '4999', ' 99-999-4999'))
    await expect(next(full, [])).rejects.toThrow('full')
    full.done()
    const last = asking(highest('0001', '4999', ' 99-999-4998'), looked('99-999-4999', { photos: 1 }))
    await expect(next(last, [])).rejects.toThrow('full')
    last.done()
  })

  test.each(['commons category', 'page search', 'list search', 'commons search', 'wikidata search'])(
    'is not given when the %s fails',
    async failed => {
      const error = new Error('no answer')
      const fail = (step: Expected): Expected => ({ ...step, answer: undefined, error })
      const top = highest('0001', '4999')
      const step = looked('99-999-0001')
      const wiki = apis({
        list: [
          failed === 'page search' ? fail(step.pages) : step.pages,
          failed === 'list search' ? fail(step.list) : step.list
        ],
        commons:
          failed === 'commons category'
            ? [fail(top)]
            : [top, failed === 'commons search' ? fail(step.commons) : step.commons],
        wikidata: [failed === 'wikidata search' ? fail(step.wikidata) : step.wikidata]
      })
      await expect(next(wiki, [])).rejects.toBe(error)
    }
  )

  test('cannot be proposed without the length of a prefix, series or a category', async () => {
    for (const lacking of ['idPrefixLength', 'idSeries', 'commonsTrackerCategory'] as const) {
      const wiki = apis({})
      await expect(
        nextId(wiki, { ...config, [lacking]: undefined }, '99-999', [])
      ).rejects.toThrow("xx_en can't propose an id")
      wiki.done()
    }
  })

  test('is not proposed for a prefix of another length', async () => {
    await expect(nextId(apis({}), config, '99', [])).rejects.toThrow('99')
  })
})

describe('the uses of an id', () => {
  test('are lists, the files and categories of Commons, and items', async () => {
    const use = { pages: 5, lists: ['List one', 'List two'], photos: 70, items: ['Q1'] }
    const step = looked('99-999-0016', use)
    const wiki = apis({ list: [step.pages, step.list], commons: [step.commons], wikidata: [step.wikidata] })
    expect(await idTaken(wiki, config, '99-999-0016')).toEqual(use)
    wiki.done()
  })

  test('are not looked for on Wikidata without a prefix there', async () => {
    const step = looked('99-999-0016')
    const wiki = apis({ list: [step.pages, step.list], commons: [step.commons] })
    const without = { ...config, wikidataPrefix: undefined }
    expect(await idTaken(wiki, without, '99-999-0016')).toEqual({ pages: 0, lists: [], photos: 0, items: [] })
    wiki.done()
  })

  test('are none of an empty id', async () => {
    const wiki = apis({})
    expect(await idTaken(wiki, config, ' ')).toEqual({ pages: 0, lists: [], photos: 0, items: [] })
    wiki.done()
  })
})

describe('the photos of an id', () => {
  const asked: Params = {
    action: 'query',
    generator: 'search',
    gsrsearch: 'insource:"99-999-0016"',
    gsrnamespace: 6,
    gsrlimit: 50,
    prop: 'imageinfo',
    iiprop: 'url',
    iiurlwidth: 250
  }
  const file = (index: number, name: string) => ({
    index,
    title: `File:${name}`,
    imageinfo: [{ thumburl: `https://example.org/thumb/${name}` }]
  })

  test('are the files of Commons that have it, one without a thumbnail too', async () => {
    const pages = [file(2, 'B.jpg'), file(1, 'A: one.jpg'), { index: 3, title: 'File:C.ogg' }]
    const wiki = apis({ commons: [get(asked, { query: { pages } })] })
    expect(await photosFor(wiki, '99-999-0016')).toEqual([
      { file: 'A: one.jpg', thumb: 'https://example.org/thumb/A: one.jpg' },
      { file: 'B.jpg', thumb: 'https://example.org/thumb/B.jpg' },
      { file: 'C.ogg' }
    ])
    wiki.done()
  })

  test('are none when nothing is found', async () => {
    const wiki = apis({ commons: [get(asked, { batchcomplete: true })] })
    expect(await photosFor(wiki, ' "99-999-0016" ')).toEqual([])
    expect(await photosFor(wiki, ' "" ')).toEqual([])
    wiki.done()
  })
})

describe('files looked up', () => {
  const titles = (names: string[]): Params => ({
    action: 'query',
    titles: names.map(name => `File:${name}`).join('|'),
    prop: 'imageinfo',
    iiprop: 'url',
    iiurlwidth: 120
  })
  const missingFiles = async (wiki: Apis, files: string[]): Promise<Set<string>> =>
    (await lookUpFiles(wiki, files)).missing

  test('are those the wiki neither has nor knows, named as given', async () => {
    const answer = {
      query: {
        normalized: [
          { from: 'File:here.jpg', to: 'Datei:Here.jpg' },
          { from: 'File:On_commons.jpg', to: 'Datei:On commons.jpg' },
          { from: 'File:gone_one.jpg', to: 'Datei:Gone one.jpg' }
        ],
        pages: [
          { title: 'Datei:Here.jpg' },
          { title: 'Datei:On commons.jpg', missing: true, known: true },
          { title: 'Datei:Gone one.jpg', missing: true },
          { title: 'File:a[b.jpg', invalid: true }
        ]
      }
    }
    const asked = ['here.jpg', 'On_commons.jpg', 'gone_one.jpg', 'a[b.jpg']
    const wiki = apis({ list: [get(titles(asked), answer)] })
    const names = [...asked, 'File:here.jpg', 'gone_one.jpg<!-- old -->', 'a|b.jpg', ' ']
    expect(await missingFiles(wiki, names)).toEqual(
      new Set(['gone_one.jpg', 'a[b.jpg', 'gone_one.jpg<!-- old -->', 'a|b.jpg'])
    )
    wiki.done()
  })

  test('come with a small picture where the wiki has one, also a file of Commons', async () => {
    const answer = {
      query: {
        pages: [
          { title: 'File:Here.jpg', imageinfo: [{ thumburl: 'https://example.org/120.jpg' }] },
          {
            title: 'File:There.jpg',
            missing: true,
            known: true,
            imageinfo: [{ thumburl: 'https://example.org/there.jpg' }]
          },
          { title: 'File:Sound.ogg', imageinfo: [{}] }
        ]
      }
    }
    const asked = ['Here.jpg', 'There.jpg', 'Sound.ogg']
    const wiki = apis({ list: [get(titles(asked), answer)] })
    const { thumbs, missing } = await lookUpFiles(wiki, asked)
    expect(missing).toEqual(new Set())
    expect([...thumbs]).toEqual([
      ['Here.jpg', 'https://example.org/120.jpg'],
      ['There.jpg', 'https://example.org/there.jpg']
    ])
    wiki.done()
  })

  test('are asked in the composed form and named as given', async () => {
    const given = 'Їжак й.jpg'.normalize('NFD')
    const answer = { query: { pages: [{ title: 'File:Їжак й.jpg' }] } }
    const wiki = apis({ list: [get(titles(['Їжак й.jpg']), answer)] })
    expect(await missingFiles(wiki, [given])).toEqual(new Set())
    wiki.done()
    const gone = { query: { pages: [{ title: 'File:Їжак й.jpg', missing: true }] } }
    const without = apis({ list: [get(titles(['Їжак й.jpg']), gone)] })
    expect(await missingFiles(without, [given])).toEqual(new Set([given]))
  })

  test('are asked in groups of 50', async () => {
    const names = Array.from({ length: 120 }, (_, i) => `${i}.jpg`)
    const groups = [names.slice(0, 50), names.slice(50, 100), names.slice(100)]
    const gone = (group: string[]) => ({
      query: { pages: group.map(name => ({ title: `File:${name}`, missing: true })) }
    })
    const wiki = apis({ list: groups.map(group => get(titles(group), gone(group))) })
    expect((await missingFiles(wiki, [...names, ...names])).size).toBe(120)
    wiki.done()
  })

  test('are none of no names, without a request', async () => {
    const wiki = apis({})
    expect(await missingFiles(wiki, ['', ''])).toEqual(new Set())
    wiki.done()
  })
})

describe('orders', () => {
  const asked: Params = {
    action: 'query',
    titles: 'Template:Orders',
    prop: 'revisions',
    rvprop: 'ids|content',
    rvslots: 'main'
  }
  const page = (content: string) => ({
    query: {
      pages: [{ title: 'Template:Orders', revisions: [{ revid: 1, slots: { main: { content } } }] }]
    }
  })
  const text = [
    '<noinclude>{{about}}</noinclude>{{#switch:{{{1}}}',
    "|630-2020=Order №&nbsp;630 [[s:Order 630|''About things'']]<!-- |9-9=no -->",
    '| 1-2001 | 2-2001 = <span>One</span> [[Both]] [https://example.org here]',
    '|3-2002={{lang|x}} of the day',
    '|#default=',
    '}}<noinclude>',
    '{{Documentation}}',
    '</noinclude>'
  ].join('\n')

  test('are the keys of the switch with their titles as plain text', async () => {
    const wiki = apis({ list: [get(asked, page(text))] })
    expect(await orders(wiki, 'Template:Orders')).toEqual([
      { key: '630-2020', title: 'Order № 630 About things' },
      { key: '1-2001', title: 'One Both here' },
      { key: '2-2001', title: 'One Both here' },
      { key: '3-2002', title: '{{lang|x}} of the day' }
    ])
    wiki.done()
  })

  test('take keys without a text to the next one, a case on the switch’s line too', async () => {
    const cases = [
      '{{ #switch: {{{1|}}} |0-2000=First',
      '|1-2001',
      '| 2-2001 = Two {{x|a=b}}',
      '|3-2001|4-2001=[[a|Both]]',
      '|5-2001}}',
      '|6-2001=Outside'
    ]
    const wiki = apis({ list: [get(asked, page(cases.join('\n')))] })
    expect(await orders(wiki, 'Template:Orders')).toEqual([
      { key: '0-2000', title: 'First' },
      { key: '1-2001', title: 'Two {{x|a=b}}' },
      { key: '2-2001', title: 'Two {{x|a=b}}' },
      { key: '3-2001', title: 'Both' },
      { key: '4-2001', title: 'Both' }
    ])
  })

  test('part nothing at a bar inside a link or nowiki', async () => {
    const cases = [
      '{{#switch:{{{1}}}',
      '|1-2000=[[p|№ [1]]] end',
      '|2-2000=[[File:x.jpg|thumb|[[y|z]] cap]]',
      '|3-2000=<nowiki>a|b=c }} [[</nowiki> d',
      '|4-2000=[[unclosed',
      '|5-2000=B',
      '}}'
    ]
    const wiki = apis({ list: [get(asked, page(cases.join('\n')))] })
    expect(await orders(wiki, 'Template:Orders')).toEqual([
      { key: '1-2000', title: '№ [1] end' },
      { key: '2-2000', title: 'z cap' },
      { key: '3-2000', title: 'a|b=c }} [[ d' },
      { key: '4-2000', title: '[[unclosed' },
      { key: '5-2000', title: 'B' }
    ])
  })

  test('are read once, but again after a failure', async () => {
    const error = new Error('no answer')
    const wiki = apis({
      list: [{ method: 'get', params: asked, error }, get(asked, page('{{#switch:{{{1}}}\n|1-2000=One}}'))]
    })
    await expect(orders(wiki, 'Template:Orders')).rejects.toBe(error)
    const read = [{ key: '1-2000', title: 'One' }]
    expect(await orders(wiki, 'Template:Orders')).toEqual(read)
    expect(await orders(wiki, 'Template:Orders')).toEqual(read)
    wiki.done()
  })
})

describe('places', () => {
  test('are the titles of articles that start as typed', async () => {
    const asked = {
      action: 'query',
      list: 'prefixsearch',
      pssearch: 'Exam',
      psnamespace: 0,
      pslimit: 10
    }
    const answer = { query: { prefixsearch: [{ title: 'Example' }, { title: 'Examples' }] } }
    const wiki = apis({ list: [get(asked, answer)] })
    expect(await places(wiki, ' Exam')).toEqual(['Example', 'Examples'])
    expect(await places(wiki, '  ')).toEqual([])
    wiki.done()
  })
})

describe('Wikidata values', () => {
  const claim = (value: unknown, rank = 'normal', snaktype = 'value') => ({
    rank,
    mainsnak: { snaktype, ...(snaktype === 'value' && { datavalue: { value } }) }
  })
  const asked = (ids: string[]): Params => ({
    action: 'wbgetentities',
    ids: ids.join('|'),
    props: 'claims'
  })

  test('are of the best rank, under the ids asked', async () => {
    const claims = {
      P2186: [claim('XX-99-999-0016')],
      P18: [claim('Old.jpg', 'deprecated'), claim('One.jpg'), claim('Best.jpg', 'preferred')],
      P373: [claim('Gone', 'deprecated'), claim(undefined, 'normal', 'somevalue'), claim('Cat')],
      P625: [claim({ latitude: 50.5, longitude: 30.25 })]
    }
    const entities = {
      // A redirect is answered with its target under the id asked.
      Q1: { id: 'Q2', redirects: { from: 'Q1', to: 'Q2' }, claims },
      Q3: { id: 'Q3', claims: {} },
      Q4: { id: 'Q4', missing: '' }
    }
    const wiki = apis({ wikidata: [get(asked(['Q1', 'Q3', 'Q4']), { entities })] })
    const items = ['Q1', 'Q3', 'Q4', 'Q1', '', 'no item', 'Q999999999999']
    expect(await wikidataValues(wiki, items)).toEqual(
      new Map([
        [
          'Q1',
          {
            id: 'XX-99-999-0016',
            image: 'Best.jpg',
            commonscat: 'Cat',
            lat: '50.5',
            lon: '30.25'
          }
        ],
        ['Q3', {}]
      ])
    )
    wiki.done()
  })

  test('are asked in groups of 50', async () => {
    const items = Array.from({ length: 51 }, (_, i) => `Q${i + 1}`)
    const groups = [items.slice(0, 50), items.slice(50)]
    const wiki = apis({ wikidata: groups.map(group => get(asked(group), { entities: {} })) })
    expect(await wikidataValues(wiki, items)).toEqual(new Map())
    wiki.done()
  })
})

describe('the ids that the lists have', () => {
  const asked: Params = {
    action: 'query',
    generator: 'search',
    gsrsearch: 'insource:"99-999" hastemplate:"Row|Other row"',
    gsrnamespace: '0|4',
    gsrlimit: 50,
    gsrinfo: 'totalhits',
    gsrprop: '',
    prop: 'revisions',
    rvprop: 'content',
    rvslots: 'main'
  }
  const list = (...ids: string[]) => ({
    revisions: [
      { slots: { main: { content: ids.map(id => `{{Row\n| ID = ${id}\n}}\n`).join('') } } }
    ]
  })
  const answer = (total: number, pages: object[], more?: Params) => ({
    query: { searchinfo: { totalhits: total }, pages },
    ...(more && { continue: more })
  })

  test('are read from the pages that one search finds, comments aside', async () => {
    const wiki = apis({
      list: [
        get(asked, answer(2, [list('99-999-0007<!-- a -->', '99-998-0001'), list('99-999-0009', '')]))
      ]
    })
    expect(await idsOnLists(wiki, config, '99-999')).toEqual({
      ids: ['99-999-0007', '99-999-0009'],
      complete: true
    })
    wiki.done()
  })

  test('are read on where the text does not come at once', async () => {
    const more = { rvcontinue: '2', continue: '||' }
    const wiki = apis({
      list: [
        get(asked, answer(2, [list('99-999-0001'), {}], more)),
        get({ ...asked, ...more }, answer(2, [{}, list('99-999-0002')]))
      ]
    })
    expect(await idsOnLists(wiki, config, '99-999')).toEqual({
      ids: ['99-999-0001', '99-999-0002'],
      complete: true
    })
    wiki.done()
  })

  test('are told to be not all where there are more pages than are read', async () => {
    const wiki = apis({
      list: [get(asked, answer(80, [list('99-999-0001')], { gsroffset: 50, continue: 'gsroffset||' }))]
    })
    expect(await idsOnLists(wiki, config, '99-999')).toEqual({
      ids: ['99-999-0001'],
      complete: false
    })
    wiki.done()
  })
})

test('a list that the search names and whose text never comes is told as not read', async () => {
  const wiki: any = {
    get: async () => ({
      query: {
        pages: [
          { title: 'One', revisions: [{ slots: { main: { content: '{{Row\n| ID = 99-999-0001\n}}' } } }] },
          { title: 'Two' }
        ]
      }
    })
  }
  const { complete, ids } = await idsOnLists(
    { list: wiki, commons: wiki, wikidata: wiki },
    config,
    '99-999'
  )
  expect(ids).toEqual(['99-999-0001'])
  expect(complete).toBe(false)
})

describe('the account the wiki sees', () => {
  const asked = { action: 'query', meta: 'userinfo' }
  const answering = async (userinfo: object) => {
    const api = scripted(get(asked, { query: { userinfo } }))
    const found = await account({ list: api, commons: api, wikidata: api })
    api.done()
    return found
  }

  test('is told by name', async () => {
    expect(await answering({ id: 7, name: 'ExampleUser' })).toEqual({ name: 'ExampleUser' })
  })

  test('is none for who is not logged in', async () => {
    expect(await answering({ id: 0, name: '192.0.2.1', anon: true })).toEqual({ anonymous: true })
  })
})

describe('the difference a save would make', () => {
  const sent = {
    action: 'compare',
    fromrev: 7,
    toslots: 'main',
    'totext-main': 'new',
    topst: true,
    prop: 'diff',
    uselang: 'uk'
  }
  const differs = async (body: string) => {
    const api = scripted(post(sent, { compare: { body } }))
    const found = await compare({ list: api, commons: api, wikidata: api }, 7, 'new', 'uk')
    api.done()
    return found
  }
  const cell = (kind: string, text: string) => `<td class="diff-${kind}"><div>${text}</div></td>`
  const marker = '<td class="diff-marker"></td>'
  const lineno =
    '<tr><td colspan="2" class="diff-lineno">Рядок 3:</td>' +
    '<td colspan="2" class="diff-lineno">Рядок 3:</td></tr>'

  test('is read from the wiki’s table into lines with their changed parts', async () => {
    const context = cell('context', '| name = Mill')
    const body =
      lineno +
      `<tr>${marker}${context}${marker}${context}</tr>` +
      `<tr>${marker}${cell('deletedline', '| a = <del class="diffchange">old</del> x')}` +
      `${marker}${cell('addedline', '| a = <ins class="diffchange">new</ins> x')}</tr>` +
      `<tr><td colspan="2" class="diff-empty"></td>${marker}${cell('addedline', 'more')}</tr>`
    expect(await differs(body)).toEqual([
      { kind: 'place', text: 'Рядок 3:' },
      { kind: 'context', parts: [{ text: '| name = Mill' }] },
      { kind: 'removed', parts: [{ text: '| a = ' }, { text: 'old', changed: true }, { text: ' x' }] },
      { kind: 'added', parts: [{ text: '| a = ' }, { text: 'new', changed: true }, { text: ' x' }] },
      { kind: 'added', parts: [{ text: 'more' }] }
    ])
  })

  test('keeps markup of the page as text, and nothing of what the answer adds to it', async () => {
    const body = `<tr>${cell('addedline', '&lt;script&gt;x&lt;/script&gt;<img src=x onerror=a><a href="x">y</a>')}</tr>`
    expect(await differs(body)).toEqual([
      { kind: 'added', parts: [{ text: '<script>x</script>' }, { text: 'y' }] }
    ])
  })

  test('is nothing for equal texts', async () => {
    expect(await differs('')).toEqual([])
  })

  test('is not told from an answer that is no table of lines', async () => {
    await expect(differs('<p>something else</p>')).rejects.toThrow()
  })
})
