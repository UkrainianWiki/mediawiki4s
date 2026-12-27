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

export const holdings: Holdings = {
  entities,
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
