import type { Fix, Sign } from '../editor/ui/standin.ts'
import type { Span } from '../editor/wikitext/page.ts'

// Made-up lists in the shape of the Ukrainian ones: ids of the prefix 99-999, which no region has.
type Values = Record<string, string>

const id = (n: number): string => `99-999-${String(n).padStart(4, '0')}`

function row(n: number, more: Values = {}): string {
  const values: Values = {
    ID: id(n),
    назва: `Будинок ${n}`,
    нас_пункт: '[[Приклад (село)|Приклад]]',
    'тип-нп': 'с',
    адреса: `вул. Зразкова, ${n}`,
    широта: (49 + (n % 100) / 1000).toFixed(4),
    довгота: (31 + (n % 97) / 1000).toFixed(4),
    'охоронний номер': `${n}-Зр`,
    тип: n % 3 === 0 ? 'І-місц' : 'А-місц',
    фото: n % 4 === 0 ? `Приклад будинку ${n}.jpg` : '',
    ...more
  }
  const written = Object.entries(values).map(([name, value]) => `|${name} = ${value}`)
  return `{{ВЛП-рядок\n${written.join('\n')}\n}}\n`
}

const table = (heading: string, rows: string[]): string =>
  `== ${heading} ==\n{{WLM-шапка}}\n${rows.join('')}|}\n\n`

const long =
  'Житловий будинок купця з прибутковими крамницями на першому поверсі, флігелем і брамою, ' +
  'де за переказом зупинялися мандрівники'

const small =
  table('Приклад', [
    row(1, { назва: '[[Дім із крамницями]]', адреса: 'Соборна площа, 3', фото: 'Приклад.jpg' }),
    row(2, { назва: long, 'охоронний номер': '1-Зр' }),
    row(3, { назва: 'Зимова церква', ID: id(1) }),
    row(4, { назва: 'Поштова станція', широта: '10.5', довгота: '' }),
    row(5, { назва: 'Водяний млин', тип: 'А-місц, Х', wikidata: 'Q99999999', ID: '' }),
    row(6, {
      назва: 'Школа<ref>Примітка про школу,\nу два рядки.</ref>\nз флігелем',
      виключений: '1'
    })
  ]) + table('Зразкове', [row(7), row(8), row(9)])

const names = ['Садиба', 'Церква', 'Млин', 'Школа', 'Лікарня', 'Вокзал', long, 'Народний дім']
const big = Array.from({ length: 8 }, (_, t) =>
  table(
    `Зразкова громада ${t + 1}`,
    Array.from({ length: 74 }, (_, i) => {
      const n = t * 74 + i + 1
      const name = `${names[n % names.length]} ${n}`
      if (n === 299) return row(n, { назва: name, ID: id(298) })
      if (n === 301) return row(n, { назва: name, фото: 'Приклад.jpg|thumb' })
      return row(n, { назва: name })
    })
  )
).join('')

const broken = table('Зламана розмітка', [
  row(1),
  row(2, { назва: 'Фото з параметрами', фото: 'Example.jpg|thumb' }),
  row(3),
  row(4, { назва: 'Незакритий шаблон {{lang|en|Mill' }),
  row(5),
  `{{ВЛП-рядок|ID = ${id(6)}|назва = Двічі|назва = записано}}\n`,
  row(7),
  row(8, { назва: 'Садиба\n|назва-уточн Залишки садиби' })
])

export const pages: Record<string, { title: string; text: string }> = {
  small: { title: 'Вікіпедія:Пам\u2019ятки/Приклад', text: small },
  big: { title: 'Вікіпедія:Пам\u2019ятки/Великий приклад', text: big },
  broken: { title: 'Вікіпедія:Пам\u2019ятки/Зламаний приклад', text: broken },
  changed: { title: 'Вікіпедія:Пам\u2019ятки/Приклад, який редагують', text: small }
}

/**
 * Signs for the broken page, with their exact places, standing in for what editor/signs.ts will
 * tell. Offsets are those of the page's text.
 */
export function brokenSigns(row: number): Sign[] | undefined {
  const text = pages.broken!.text
  const at = (piece: string): Span => {
    const start = text.indexOf(piece)
    return { start, end: start + piece.length }
  }
  const remove = (piece: string): Fix => ({
    kind: 'remove',
    edits: [{ at: at(piece), to: '' }],
    safe: true,
    values: [piece]
  })
  if (row === 1) {
    const fixes = [remove('|thumb')]
    return [{ kind: 'photo-form', row, field: 'фото', text: '|thumb', at: [at('|thumb')], fixes }]
  }
  if (row === 3) {
    const place = at('{{lang')
    const open = { start: place.start, end: place.start + 2 }
    const end = at('Mill').end
    const fixes: Fix[] = [
      { kind: 'close', edits: [{ at: { start: end, end }, to: '}}' }], safe: true, values: ['}}'] }
    ]
    return [{ kind: 'unclosed', row, field: 'назва', text: '{{', at: [open], fixes }]
  }
  if (row === 5) {
    const [first, second] = [at('|назва = Двічі'), at('|назва = записано')]
    const keep = (value: string, loses: string, gone: Span): Fix => ({
      kind: 'keep',
      edits: [{ at: gone, to: '' }],
      safe: false,
      loses,
      values: [value]
    })
    const fixes = [keep('Двічі', 'записано', second), keep('записано', 'Двічі', first)]
    const values = ['Двічі', 'записано']
    const sign = { kind: 'duplicate-param', row, field: 'назва', text: '' }
    return [{ ...sign, values, at: [first, second], fixes }]
  }
  if (row === 7) {
    const piece = '|назва-уточн Залишки садиби'
    const place = at(piece)
    const after = place.start + '|назва-уточн'.length
    const fixes: Fix[] = [
      {
        kind: 'add-equals',
        edits: [{ at: { start: after, end: after }, to: ' =' }],
        safe: false,
        values: ['назва-уточн']
      },
      {
        kind: 'remove-text',
        edits: [{ at: place, to: '' }],
        safe: false,
        loses: 'назва-уточн Залишки садиби'
      },
      {
        kind: 'close',
        edits: [{ at: { start: place.start, end: place.start + 1 }, to: '{{!}}' }],
        safe: false,
        values: ['{{!}}']
      }
    ]
    return [{ kind: 'positional', row, field: 'назва', text: piece, at: [place], fixes }]
  }
  return undefined
}
