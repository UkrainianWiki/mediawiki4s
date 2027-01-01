// What the wiki in memory has beside the lists: made-up files with drawn pictures, a few articles
// and the orders that references name.
import type { Holdings } from '../editor/testing/memory.ts'

/** A small drawing of a house, told apart by its colour. */
function drawing(hue: number): string {
  const svg =
    `<svg xmlns="http://www.w3.org/2000/svg" width="120" height="90" viewBox="0 0 120 90">` +
    `<rect width="120" height="90" fill="hsl(${hue},45%,80%)"/>` +
    `<path d="M25 45L60 18l35 27v32H25z" fill="hsl(${hue},35%,42%)"/>` +
    `<path d="M52 77V57h16v20z" fill="hsl(${hue},45%,80%)"/></svg>`
  return `data:image/svg+xml,${encodeURIComponent(svg)}`
}

const file = (n: number) => ({
  thumb: drawing((n * 67) % 360),
  text: `99-999-${String(n).padStart(4, '0')}`
})

const claim = (value: unknown, more: object = {}) => ({
  rank: 'normal',
  mainsnak: { datavalue: { value } },
  ...more
})

const entities: Holdings['entities'] = {
  // Differs in most fields, with two addresses of which one has qualifiers.
  Q99999901: {
    claims: {
      P2186: [claim('UA-99-999-0001')],
      P18: [claim('Приклад із двору.jpg')],
      P373: [claim('Приклад, будинок із крамницями')],
      P625: [claim({ latitude: 49.0031, longitude: 31.001 })],
      P6375: [
        claim({ text: 'Соборна площа, 3а', language: 'uk' }),
        claim({ text: 'Базарна площа, 3', language: 'uk' }, { qualifiers: { P582: [] } })
      ]
    }
  },
  // Of another monument.
  Q99999902: {
    claims: { P2186: [claim('UA-99-999-0900')], P373: [claim('Зовсім інший будинок')] }
  },
  // A redirect.
  Q99999903: {
    redirect: 'Q99999905',
    claims: { P6375: [claim({ text: 'Zrazkova St, 3', language: 'en' })] }
  }
}

/** The pages of photos that carry ids of the small list, to see what follows when one is changed. */
const carriers: Record<string, { ids: number[] } & NonNullable<Holdings['about']>[string]> = {
  'File:Приклад.jpg': { ids: [1], categories: ['Приклад, будинок із крамницями'], point: [49.0011, 31.001] },
  'File:Приклад із двору.jpg': { ids: [1], categories: ['Приклад, будинок із крамницями'] },
  'File:Дім із крамницями, вигляд із Соборної площі після відновлення даху, літо.jpg': {
    ids: [1],
    categories: ['Будинки', 'Крамниці', 'Площі', 'Зразкова область', 'Літо', 'Приклад (село)'],
    point: [49.004, 31.002]
  },
  'File:Без координат.jpg': { ids: [1] },
  'File:Далекий млин.jpg': { ids: [1], categories: ['Млини'], point: [49.2, 31.4] },
  'File:З обома ідентифікаторами.jpg': { ids: [1, 777], point: [49.001, 31.001] },
  'Category:Приклад, будинок із крамницями': { ids: [1] },
  'File:Приклад будинку 8.jpg': { ids: [8], point: [49.0081, 31.008] },
  'File:Будинок 8.jpg': { ids: [8], point: [49.008, 31.008] },
  'File:Будинок 8, брама.jpg': { ids: [8], point: [49.009, 31.008] },
  'File:Будинок 8 здалеку.jpg': { ids: [8], point: [49.3, 31.008] }
}
const numbered = (n: number): string => `99-999-${String(n).padStart(4, '0')}`
/** A photo on the list's own wiki. */
export const herePhoto = 'File:Лише тут.jpg'

export const photoPages = Object.fromEntries(
  Object.entries(carriers).map(([title, { ids }]) => [
    title,
    `Вигадане фото.\n${ids.map(n => `{{Monument Ukraine|${numbered(n)}}}`).join('\n')}\n`
  ])
)

export const holdings: Holdings = {
  entities,
  about: Object.fromEntries(
    Object.entries(carriers).map(([title, { ids: _, ...more }], at) => [
      title,
      { ...more, ...(title.startsWith('File:') && { thumb: drawing((at * 83) % 360) }) }
    ])
  ),
  // Of the numbered houses every other one that a list names is there, so that both are seen.
  files: {
    'Приклад.jpg': file(1),
    'Приклад із двору.jpg': file(1),
    'Приклад, брама.jpg': file(1),
    ...Object.fromEntries(
      Array.from({ length: 75 }, (_, i) => 4 + i * 8).map(n => [
        `Приклад будинку ${n}.jpg`,
        file(n)
      ])
    )
  },
  articles: ['Приклад (село)', 'Приклад (місто)', 'Прикладне', 'Приклади, Зразкова область']
}

export const ordersPage = {
  title: 'Шаблон:Нмку',
  text: `{{#switch: {{{1}}}
| 100-2019 = Про занесення млинів до [[Державний реєстр нерухомих пам’яток України|реєстру]]
| 630-2020 = Про занесення об’єктів культурної спадщини до реєстру
| 99-2021 = Про внесення змін до переліку пам’яток місцевого значення
}}`
}
