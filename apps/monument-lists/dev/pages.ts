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
    row(1, {
      назва: '[[Дім із крамницями]]',
      адреса: 'Соборна площа, 3',
      фото: 'Приклад.jpg',
      wikidata: 'Q99999901'
    }),
    row(2, { назва: long, 'охоронний номер': '1-Зр', wikidata: 'Q99999902' }),
    row(3, { назва: 'Зимова церква', ID: id(1), wikidata: 'Q99999903' }),
    row(4, { назва: 'Поштова станція', широта: '10.5', довгота: '', wikidata: 'Q99999904' }),
    row(5, { назва: 'Водяний млин', тип: 'А-місц, Х', wikidata: 'Q99999999', ID: '' }),
    row(6, {
      назва: 'Школа<ref>Примітка про школу,\nу два рядки.</ref>\nз флігелем',
      виключений: '1'
    })
  ]) + table('Зразкове', [row(7, { wikidata: 'Q99999909' }), row(8), row(9)])

/** Rows that clash with another's edits in every way that they can, see clashes.ts. */
export const clashing =
  table('Приклад', [
    row(21, { назва: 'Садиба' }),
    row(22, { назва: 'Церква' }),
    row(23, { назва: 'Млин', фото: 'Приклад.jpg' }),
    row(24, { назва: 'Школа' }),
    row(25, { назва: 'Лікарня' }),
    row(26, { назва: 'Вокзал' })
  ]) + table('Зразкове', [row(27, { назва: 'Народний дім' })])

/** A row that another rewrote among many like it, and a section that they took apart. */
const lostRows =
  table(
    'Приклад',
    Array.from({ length: 17 }, (_, i) => row(31 + i, { назва: 'Хата', адреса: 'вул. Зразкова, 1' }))
  ) + table('Зразкове', [row(51, { назва: 'Народний дім' })])

/** A row left broken, and beside it two that are as the one changed was. */
const mill = row(61, { назва: 'Млин', адреса: 'вул. Млинова, 1' })
const beside = table('Приклад', [mill, row(62, { назва: 'Церква' })])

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
  row(8, { назва: 'Садиба\n|назва-уточн Залишки садиби' }),
  row(9, { назва: 'Млин\n адреса = вул. Нова, 1' }),
  `${row(10).trimEnd()}}}\n`,
  row(11, { ID: id(1) })
])

export const pages: Record<string, { title: string; text: string }> = {
  small: { title: 'Вікіпедія:Пам\u2019ятки/Приклад', text: small },
  big: { title: 'Вікіпедія:Пам\u2019ятки/Великий приклад', text: big },
  broken: { title: 'Вікіпедія:Пам\u2019ятки/Зламаний приклад', text: broken },
  changed: { title: 'Вікіпедія:Пам\u2019ятки/Приклад, який редагують', text: small },
  clashes: { title: 'Вікіпедія:Пам\u2019ятки/Приклад із конфліктами', text: clashing },
  lost: { title: 'Вікіпедія:Пам\u2019ятки/Приклад із загубленими рядками', text: lostRows },
  beside: { title: 'Вікіпедія:Пам\u2019ятки/Приклад зі зламаним рядком', text: beside }
}

