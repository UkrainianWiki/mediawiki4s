// A second country with one line a row, read and edited by the same code as Ukraine's, which has
// a field a line: what the editor needs to know of it is all in its two files.
import { describe, expect, test } from 'vitest'

import { memory } from '../editor/state/testing.ts'
import { useList } from '../editor/state/useList.ts'
import { memoryWiki } from '../editor/testing/memory.ts'
import { configFor } from './lists.ts'

const nl = configFor('nl.wikipedia.org', ['Tabelrij rijksmonument'])!
const title = 'Lijst van rijksmonumenten in Voorbeelddorp'

const row = (id: string, name: string, lat: string): string =>
  `{{Tabelrij rijksmonument|objrijksnr=${id}|woonplaats=Voorbeelddorp|adres=Dorpsweg 1|` +
  `objectnaam=${name}|lat=${lat}|lon=5.100}}\n`
const mill = row('990001', 'Molen', '52.100')
const church = row('990002', 'Kerk', '52.200')
const school = row('990003', 'School', '52.300')
const listOf = (...rows: string[]): string =>
  `== Voorbeelddorp ==\n{{Tabelkop rijksmonumenten}}\n${rows.join('')}|}\n`

async function opened() {
  const wiki = memoryWiki({ [title]: listOf(mill, church, school) })
  const apis = { list: wiki, commons: wiki, wikidata: wiki }
  const list = useList(apis, nl, title, memory())
  await list.ready
  return { list, keys: list.rows.value.map(r => r.key) }
}

describe('a Dutch list', () => {
  test('is read, its rows by the fields of its source', async () => {
    const { list } = await opened()
    expect(list.status.value).toBe('ready')
    const read = list.rows.value.map(r => [r.values.get('objrijksnr'), r.values.get('objectnaam')])
    expect(read).toEqual([
      ['990001', 'Molen'],
      ['990002', 'Kerk'],
      ['990003', 'School']
    ])
    expect(list.tables.value).toEqual([{ heading: 'Voorbeelddorp' }])
    expect(list.diff()).toBe(listOf(mill, church, school))
  })

  test('has a value changed with nothing else touched', async () => {
    const { list, keys } = await opened()
    list.set(keys[1]!, 'objectnaam', 'Toren')
    expect(list.diff()).toBe(listOf(mill, church.replace('Kerk', 'Toren'), school))
  })

  test('has a row added on one line, as its neighbours are', async () => {
    const { list } = await opened()
    const added = list.addAtEnd(0)!
    list.setValues(added, [
      ['objrijksnr', '990004'],
      ['objectnaam', 'Gemaal'],
      ['lat', '52.400']
    ])
    const written = '{{Tabelrij rijksmonument|objrijksnr=990004|objectnaam=Gemaal|lat=52.400}}\n'
    expect(list.diff()).toBe(listOf(mill, church, school, written))
  })

  test('has a latitude reported that no place has', async () => {
    const { list, keys } = await opened()
    const coordinates = () => list.findings.value.filter(f => f.kind.startsWith('coord'))
    expect(coordinates()).toEqual([])
    list.set(keys[2]!, 'lat', '152.300')
    expect(coordinates()).toMatchObject([{ kind: 'coord-outside', row: keys[2], field: 'lat' }])
  })
})
