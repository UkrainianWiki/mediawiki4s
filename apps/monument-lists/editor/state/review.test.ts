import { describe, expect, test } from 'vitest'

import { listConfig } from '../../config/lists.ts'
import { memoryWiki } from '../testing/memory.ts'
import { reviewOf, type ReviewItem } from './review.ts'
import { memory } from './testing.ts'
import { useList } from './useList.ts'

const config = listConfig({
  country: 'xx',
  lang: 'en',
  project: 'wikipedia',
  rowTemplate: 'Row',
  headerTemplate: 'Head',
  primkey: 'id',
  fields: [
    { source: 'ID', dest: 'id' },
    { source: 'name' },
    { source: 'year' },
    { source: 'picture', dest: 'image' }
  ]
})

const title = 'List'
const row = (id: string, name: string, year = '1900'): string =>
  `{{Row\n| ID = ${id}\n| name = ${name}\n| year = ${year}\n}}\n`
const section = (heading: string, ...rows: string[]): string =>
  `== ${heading} ==\n{{Head}}\n${rows.join('')}|}\n`
const page =
  section('North', row('99-001', 'Mill'), row('99-002', '[[Church]]'), row('99-003', 'School')) +
  section('South', row('99-004', 'Well'))

async function open(text = page) {
  const wiki = memoryWiki({ [title]: text })
  const list = useList({ list: wiki, commons: wiki, wikidata: wiki }, config, title, memory())
  await list.ready
  const key = (name: string): number =>
    list.rows.value.find(one => one.values.get('name') === name)!.key
  const review = (): ReviewItem[] => reviewOf(list, config)
  return { list, key, review }
}

const named = (id: string, name: string) => ({ id, name, key: expect.any(Number) })

describe('what a save changes', () => {
  test('is nothing before a change', async () => {
    const { review } = await open()
    expect(review()).toEqual([])
  })

  test('tells the row by id and name, the field, the old and the new value', async () => {
    const { list, key, review } = await open()
    list.set(key('[[Church]]'), 'year', '1901')
    expect(review()).toEqual([
      {
        kind: 'row',
        how: 'changed',
        row: named('99-002', 'Church'),
        fields: [{ field: 'year', from: '1900', to: '1901' }]
      }
    ])
  })

  test('leaves the footnotes of a name out of it', async () => {
    const { list, key, review } = await open()
    list.set(key('Mill'), 'name', 'Mill<ref>A note</ref><ref name="x"/>')
    expect(review()[0]).toMatchObject({ row: { name: 'Mill' } })
  })

  test('follows the order of the page, not that of the changes', async () => {
    const { list, key, review } = await open()
    list.set(key('Well'), 'year', '1901')
    list.set(key('Mill'), 'name', 'Water mill')
    expect(review().map(item => item.kind === 'row' && item.row.id)).toEqual(['99-001', '99-004'])
  })

  test('tells a new row by what it holds, and a removed one as removed', async () => {
    const { list, key, review } = await open()
    const added = list.add(key('Mill'), 0)!
    list.set(added, 'ID', '99-010')
    list.set(added, 'name', 'Barn')
    list.remove(key('School'))
    expect(review()).toEqual([
      {
        kind: 'row',
        how: 'new',
        row: named('99-010', 'Barn'),
        fields: [
          { field: 'ID', from: '', to: '99-010' },
          { field: 'name', from: '', to: 'Barn' }
        ]
      },
      { kind: 'row', how: 'removed', row: named('99-003', 'School'), fields: [] }
    ])
  })

  test('tells where a moved row goes from and to, with what was changed in it', async () => {
    const { list, key, review } = await open()
    list.set(key('Mill'), 'year', '1850')
    list.moveToEnd(key('Mill'), 1)
    expect(review()).toEqual([
      {
        kind: 'row',
        how: 'moved',
        row: named('99-001', 'Mill'),
        fields: [{ field: 'year', from: '1900', to: '1850' }],
        from: 'North',
        to: 'South',
        after: named('99-004', 'Well')
      }
    ])
  })

  test('keeps five rows given one value together', async () => {
    const rows = ['1', '2', '3', '4', '5', '6'].map(n => row(`99-00${n}`, `R${n}`, `190${n}`))
    const { list, key, review } = await open(section('North', ...rows))
    for (const n of ['2', '3', '4', '5', '6']) list.set(key(`R${n}`), 'year', '1850')
    list.set(key('R2'), 'name', 'Other')
    expect(review()).toEqual([
      {
        kind: 'group',
        field: 'year',
        to: '1850',
        rows: ['2', '3', '4', '5', '6'].map(n => ({
          ...named(`99-00${n}`, n === '2' ? 'Other' : `R${n}`),
          from: `190${n}`
        }))
      },
      expect.objectContaining({ kind: 'row', row: named('99-002', 'Other') })
    ])
  })

  test('shows fewer than five each by itself', async () => {
    const { list, key, review } = await open()
    for (const name of ['Mill', '[[Church]]', 'School', 'Well']) list.set(key(name), 'year', '1')
    expect(review().map(item => item.kind)).toEqual(['row', 'row', 'row', 'row'])
  })
})

describe('a mend', () => {
  const doubled = '{{Row\n| ID = 99-002\n| name = Barn\n| name = Barn\n| year = 1900\n}}\n'
  const broken = section('North', row('99-001', 'Mill'), doubled, row('99-003', 'School'))

  test('is shown as the lines it takes away and writes', async () => {
    const { list, review } = await open(broken)
    const at = list.rows.value[1]!.key
    const [finding] = list.findings.value.filter(one => one.row === at && one.sign)
    list.apply(list.offers(finding!).slice(0, 1))
    const [item, ...rest] = review()
    expect(rest).toEqual([])
    expect(item).toMatchObject({ kind: 'mend', rows: [named('99-002', 'Barn')] })
    const { from, to } = item as Extract<ReviewItem, { kind: 'mend' }>
    expect(from.match(/name = Barn/g)).toHaveLength(2)
    expect(to.match(/name = Barn/g)).toHaveLength(1)
  })

  test('made twice at one place is one, from the page as read', async () => {
    const { list, review } = await open(broken)
    const key = list.rows.value[1]!.key
    list.rewrite(key, row('99-002', 'Byre').trimEnd() + '\n')
    list.rewrite(key, row('99-002', 'Shed').trimEnd() + '\n')
    const items = review()
    expect(items).toHaveLength(1)
    const { from, to } = items[0] as Extract<ReviewItem, { kind: 'mend' }>
    expect(from).toContain('name = Barn')
    expect(to).toContain('name = Shed')
    expect(to).not.toContain('Byre')
  })
})
