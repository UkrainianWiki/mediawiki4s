import { flushPromises } from '@vue/test-utils'
import { effectScope, shallowRef } from 'vue'
import { describe, expect, test } from 'vitest'

import type { ListConfig } from '../../config/lists.ts'
import type { ListFinding, RowView } from '../state/useList.ts'
import { WikiError, type Params, type WikiApi } from '../wiki/api.ts'
import { useIdChecks } from './idChecks.ts'
import { config } from './testing.ts'

const asking: ListConfig = {
  ...config,
  idPrefixLength: 2,
  idSeparator: '-',
  idSeries: [{ from: 1, to: 999, label: { en: 'all' } }],
  commonsTrackerCategory: 'Known ids',
  wikidataPrefix: 'XX-'
}

/** A row whose id the person typed, or a new one. */
const view = (key: number, id: string, added = false): RowView => ({
  key,
  values: new Map([['ID', id]]),
  table: 0,
  added,
  moved: false,
  changed: new Set(added ? [] : ['ID'])
})

interface Wiki {
  /** The ids that stand on another list, have files, or items. */
  lists?: string[]
  photos?: string[]
  items?: string[]
  /** What the searches of the lists' wiki fail with. */
  fail?: () => Error | undefined
}

function wikiOf(wiki: Wiki) {
  const asked: string[] = []
  const has = (ids: string[] = [], query: string) => ids.some(id => query.includes(id))
  const hits = (titles: string[]) => ({
    query: { searchinfo: { totalhits: titles.length }, search: titles.map(title => ({ title })) }
  })
  const api: WikiApi = {
    async get(params: Params) {
      await Promise.resolve()
      if (params.list === 'categorymembers') return { query: { categorymembers: [] } }
      if (params.generator === 'search') {
        asked.push('lists')
        return { query: { searchinfo: { totalhits: 0 }, pages: [] } }
      }
      const query = String(params.srsearch)
      asked.push(query)
      const failure = wiki.fail?.()
      if (failure) throw failure
      if (query.startsWith('haswbstatement')) return hits(has(wiki.items, query) ? ['Q5'] : [])
      if (params.srnamespace === '6|14') return hits(has(wiki.photos, query) ? ['File:A.jpg'] : [])
      return hits(has(wiki.lists, query) ? ['Other list'] : [])
    },
    post: async () => ({}),
    edit: async () => ({})
  }
  return { api, asked }
}

function checking(
  wiki: Wiki,
  given: RowView[],
  found: () => ListFinding[] = () => [],
  read: (row: RowView) => string[] = () => []
) {
  const { api, asked } = wikiOf(wiki)
  const rows = shallowRef(given)
  const scope = effectScope()
  const checks = scope.run(() =>
    useIdChecks(
      { list: api, commons: api, wikidata: api },
      asking,
      'This list',
      found,
      () => rows.value,
      read
    )
  )!
  return { ...checks, rows, asked, scope }
}

const settle = async () => {
  for (let i = 0; i < 40; i++) await flushPromises()
}
const missing = (row: number): ListFinding => ({
  row,
  field: 'ID',
  kind: 'id-missing',
  stops: false,
  proposal: '01-002'
})

describe('an id that the person typed', () => {
  test('is not offered to a new row once it was found in use', async () => {
    const found = shallowRef<ListFinding[]>([])
    const { findings, rows } = checking(
      { photos: ['01-004'] },
      [view(1, '01-001'), view(2, '01-004')],
      () => found.value
    )
    await settle()
    // The row that had it gets another, so it stands on the page no more.
    rows.value = [view(1, '01-001'), view(2, '01-002'), view(3, '', true)]
    found.value = [missing(3)]
    await settle()
    expect(findings.value.find(one => one.kind === 'id-missing')!.proposal).toBe('01-005')
  })

  test('with files and an item alone is told calmly, not as a warning', async () => {
    const { findings } = checking({ photos: ['01-004'], items: ['01-004'] }, [view(1, '01-004')])
    await settle()
    const [told] = findings.value
    expect(told).toMatchObject({ kind: 'id-used', calm: true })
  })

  test('on another list is a warning still', async () => {
    const { findings } = checking({ lists: ['01-004'], photos: ['01-004'] }, [view(1, '01-004')])
    await settle()
    expect(findings.value[0]).toMatchObject({ kind: 'id-used' })
    expect(findings.value[0]!.calm).toBeUndefined()
  })
})

describe('an id that a row had', () => {
  const before = (row: RowView): string[] => (row.key < 9 ? ['01-001'] : [])
  const known = { photos: ['01-001'] }
  const former = (all: ListFinding[]) => all.filter(one => one.kind === 'id-changed')

  test('is told with its uses once it is changed, and no more once it is back', async () => {
    const { findings, rows } = checking(known, [view(1, '01-004')], undefined, before)
    await settle()
    expect(former(findings.value)).toEqual([
      expect.objectContaining({ row: 1, field: 'ID', id: '01-001', use: expect.objectContaining({ photos: 1 }) })
    ])
    rows.value = [{ ...view(1, '01-001'), changed: new Set() }]
    await settle()
    expect(findings.value).toEqual([])
  })

  test('is told of a removed row, by the id alone', async () => {
    const removed = { ...view(1, '01-001'), changed: new Set<string>(), removed: true as const }
    const { findings } = checking(known, [removed], undefined, before)
    await settle()
    expect(former(findings.value)).toMatchObject([{ id: '01-001', gone: '01-001' }])
    expect(findings.value[0]!.row).toBeUndefined()
  })

  test('that could not be checked is told so, of a changed and of a removed row, and can be tried again', async () => {
    let fails = true
    const wiki = { ...known, fail: () => (fails ? new WikiError('internal_api_error_X', 'x') : undefined) }
    const removed = { ...view(2, '01-002'), changed: new Set<string>(), removed: true as const }
    const { findings } = checking(wiki, [view(1, '01-004'), removed], undefined, row => [`01-00${row.key}`])
    await settle()
    const failed = findings.value.filter(one => one.kind === 'id-unchecked')
    expect(failed).toMatchObject([
      { row: 1, id: '01-004' }, { row: 1, field: 'ID', id: '01-001' }, { id: '01-002', gone: '01-002' }
    ])
    fails = false
    for (const { retry } of failed) retry!()
    await settle()
    expect(findings.value).toMatchObject([{ kind: 'id-changed', id: '01-001' }])
  })

  test('is not told while another row has it, or where nothing else does', async () => {
    const other = checking(known, [view(1, '01-004'), view(10, '01-001')], undefined, before)
    const unused = checking({}, [view(1, '01-004')], undefined, before)
    await settle()
    expect([...former(other.findings.value), ...former(unused.findings.value)]).toEqual([])
  })

  test('is asked about once, however many rows had it', async () => {
    const { asked } = checking(known, [view(1, '01-004'), view(2, '01-005')], undefined, before)
    await settle()
    expect(asked.filter(query => query === 'insource:"01-001"')).toHaveLength(2)
  })
})

describe('with many rows to check', () => {
  const many = Array.from({ length: 20 }, (_, i) => view(i + 1, `01-${String(i + 1).padStart(3, '0')}`))

  test('the search for a free id goes before the checks', async () => {
    const { asked } = checking({}, [...many, view(99, '', true)], () => [missing(99)])
    await settle()
    expect(asked[0]).toBe('lists')
  })

  test('a wiki that is too busy is asked no more, until asked to try again', async () => {
    let busy = true
    const wiki = { fail: () => (busy ? new WikiError('cirrussearch-too-busy-error', 'x') : undefined) }
    const { findings, unchecked, again, asked } = checking(wiki, many)
    await settle()
    // The four questions of the first id and nothing of the others.
    expect(asked).toHaveLength(4)
    expect(unchecked.value).toBe(20)
    expect(findings.value.filter(one => one.kind === 'id-unchecked')).toHaveLength(20)
    expect(findings.value.some(one => one.retry)).toBe(false)
    busy = false
    again()
    await settle()
    expect(unchecked.value).toBe(0)
    expect(findings.value).toEqual([])
    expect(asked.length).toBe(4 + 20 * 4)
  })

  test('a single new row whose search was too busy can be tried again', async () => {
    let busy = true
    const wiki = { fail: () => (busy ? new WikiError('cirrussearch-too-busy-error', 'x') : undefined) }
    const { unchecked, again, findings } = checking(wiki, [view(99, '', true)], () => [missing(99)])
    await settle()
    expect(unchecked.value).toBe(1)
    busy = false
    again()
    await settle()
    expect(unchecked.value).toBe(0)
    expect(findings.value[0]).toMatchObject({ search: 'found' })
  })
})
