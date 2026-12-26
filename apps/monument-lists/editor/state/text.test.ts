import { describe, expect, test } from 'vitest'

import { configFor, layoutOf } from '../../config/lists.ts'
import { applyChanges, ChangeError, type Change } from '../wikitext/change.ts'
import { mendedText, type Mend } from '../wikitext/mend.ts'
import { readPage, valueOf } from '../wikitext/page.ts'
import { textToSave } from './text.ts'

const config = configFor('uk.wikipedia.org', ['ВЛП-рядок'])!
const read = (text: string) => readPage(text, config.templates)
const row = (id: string, more = ''): string =>
  `{{ВЛП-рядок\n|ID = 99-999-${id}\n|назва = town\n|фото = a.jpg${more}\n}}`
const text = `{{WLM-шапка}}\n${row('0001')}}}\n${row('0002')}\n|}`

const mend: Mend = { at: text.indexOf('}}}}') + 2, from: '}}', to: '' }
const set = (at: number, to: string, page = read(mendedText(text, [mend])!)): Change => ({
  kind: 'set',
  row: at,
  field: 'назва',
  from: valueOf(page.rows[at]!, 'назва'),
  to,
  source: { kind: 'person' }
})

describe('the text to save', () => {
  const written = (changes: Change[], apply = applyChanges) =>
    textToSave(read(text), read(mendedText(text, [mend])!), [mend], changes, layoutOf(config), apply)

  test('holds the mends and the changes', () => {
    expect(written([set(1, 'other')])).toEqual({
      text: text.replace('}}}}', '}}').replace(/town(?![\s\S]*town)/, 'other')
    })
  })

  test.each<[string, (made: string) => string]>([
    ['a row beside it', made => made.replace('town', 'tow')],
    ['text between rows', made => made.replace('|}', '|} ')],
    ['the mend undone', made => made.replace('|фото = a.jpg\n}}\n', '|фото = a.jpg\n}}}}\n')]
  ])('is refused when what made it spoiled %s', (_, spoil) => {
    const made = written([set(1, 'other')], (...args) => spoil(applyChanges(...args)))
    expect(made).toHaveProperty('refused')
    expect((made as { refused: unknown[] }).refused.length).toBeGreaterThan(0)
  })

  test('is refused when the page is not the one mended', () => {
    expect(
      textToSave(read(text), read(text), [mend], [], layoutOf(config))
    ).toEqual({ refused: [{ what: 'place' }] })
  })

  // What the guard need not catch, since the changes never write it.
  test.each(['x<ref>', '== h ==', 'x</ref>', '<nowiki>', row('0003')])(
    'applyChanges refuses the value %j',
    value => {
      const page = read(mendedText(text, [mend])!)
      expect(() => applyChanges(page, [set(1, value, page)], layoutOf(config))).toThrow(ChangeError)
    }
  )
})

describe('a mend that does more than its own row', () => {
  const layout = layoutOf(config)
  const hiding: Mend = { at: text.indexOf(row('0001')), from: '{{', to: '<!--{{' }

  test('is refused, though the text holds the mend as it was written', () => {
    const made = textToSave(read(text), read(mendedText(text, [hiding])!), [hiding], [], layout)
    expect(made).toEqual({ refused: [expect.objectContaining({ what: 'row' })] })
  })
})
