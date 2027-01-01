import { expect, test, vi } from 'vitest'

import { messagesIn } from '../i18n/messages.ts'
import { fullSummary, summaryOf, type Edited } from './summary.ts'

const set = (id: string, ...fields: string[]): Edited => ({ id, fields, marks: [] })
const marked = (id: string, mark: Edited['marks'][number]): Edited => ({
  id,
  fields: [],
  marks: [mark]
})

const labels: Record<string, string> = { photo: 'Фото', address: 'Адреса', id: 'ID' }
const uk = (rows: Edited[]): string =>
  summaryOf(rows, messagesIn(() => 'uk'), name => labels[name] ?? name, 'uk')

test('counts the rows of each changed field, and names the new ones', () =>
  expect(
    uk([
      set('1', 'photo'),
      set('2', 'photo'),
      set('3', 'photo', 'address'),
      marked('99-999-0010', 'add')
    ])
  ).toBe('Фото: 3, адреса: 1; новий рядок 99-999-0010'))

test('tells the rows removed and moved, and the markup mended', () =>
  expect(
    uk([marked('2', 'delete'), marked('3', 'delete'), marked('4', 'move'), marked('5', 'mend')])
  ).toBe('вилучено 2, 3; переміщено 4; виправлено розмітку'))

test('names three rows at most, and counts the rest', () =>
  expect(uk(['1', '2', '3', '4', '5'].map(id => marked(id, 'add')))).toBe(
    'нові рядки 1, 2, 3 (+2)'
  ))

test('tells a new row that has no id', () =>
  expect(uk([marked('', 'add')])).toBe('новий рядок'))

test('leaves an abbreviation as it is written', () =>
  expect(uk([set('1', 'photo', 'id')])).toBe('Фото: 1, ID: 1'))

test('of a mend that touches no row is that of the markup', () =>
  expect(uk([])).toBe('виправлено розмітку'))

test('the tag and the link are added at the save', () =>
  expect(fullSummary('Фото: 1', '#tag', '[[Page]]')).toBe('Фото: 1 #tag [[Page]]'))

test('never twice, wherever the person has them', () => {
  expect(fullSummary('#tag photos [[Page]]', '#tag', '[[Page]]')).toBe('photos #tag [[Page]]')
  expect(fullSummary('#tags of #Tag', '#tag')).toBe('#tags of #tag')
})

test('an empty summary is the tag alone', () => expect(fullSummary('  ', '#tag')).toBe('#tag'))

test('the typed part is cut to the wiki’s 500 characters, never the tag or the link', () => {
  const long = fullSummary('ї'.repeat(600), '#tag', '[[Page]]')
  expect([...long]).toHaveLength(500)
  expect(long.endsWith('… #tag [[Page]]')).toBe(true)
  // Counted as the wiki does, by characters and not by UTF-16 units.
  expect([...fullSummary('𐐀'.repeat(600))]).toHaveLength(500)
  expect(fullSummary('𐐀'.repeat(500))).toBe('𐐀'.repeat(500))
})

test('a tag glued to a word or to itself is not added a second time', () => {
  expect(fullSummary('photos#tag', '#tag')).toBe('photos #tag')
  expect(fullSummary('#tag#tag photos', '#tag')).toBe('photos #tag')
  expect(fullSummary('photos #tags', '#tag')).toBe('photos #tags #tag')
})

test('a link that holds the tag is taken away whole', () => {
  const link = 'https://example.org/#tag'
  expect(fullSummary(`see ${link} ok`, '#tag', link)).toBe(`see ok #tag ${link}`)
})

test('the cut never falls inside a character as it is read', () => {
  const family = '👨\u200d👩\u200d👧'
  const long = fullSummary(family.repeat(200), '#tag')
  expect([...long].length).toBeLessThanOrEqual(500)
  expect(long.endsWith(`${family}… #tag`)).toBe(true)
})

// Firefox has no Intl.Segmenter before 125.
test('where the browser cannot tell the characters, the cut still parts none in two halves', async () => {
  vi.stubGlobal('Intl', {})
  vi.resetModules()
  try {
    const { fullSummary } = await import('./summary.ts')
    const long = fullSummary(`${'ї'.repeat(494)}👨\u200d👩\u200d👧`, '#tag')
    expect(long).toBe(`${'ї'.repeat(494)}… #tag`)
    expect(fullSummary('𐐀'.repeat(600))).toBe(`${'𐐀'.repeat(499)}…`)
    // A letter goes with the accents set on it.
    expect(fullSummary('e\u0301\u0323'.repeat(200))).toBe(`${'e\u0301\u0323'.repeat(166)}…`)
    expect(fullSummary('ab'.repeat(249) + 'e\u0301\u0323xyz')).toBe(`${'ab'.repeat(249)}…`)
  } finally {
    vi.unstubAllGlobals()
  }
})
