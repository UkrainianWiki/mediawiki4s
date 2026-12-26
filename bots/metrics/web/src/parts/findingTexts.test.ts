import { afterEach, describe, expect, it } from 'vitest'

import {
  findingKinds,
  notReadReasons,
  readReasons,
  remarkKinds,
  type PublishedFindingView,
  type PublishedView
} from '../api/types'
import published from '../api/samples/published.json'
import { setLanguage, type Language } from '../i18n/messages'
import { figure, finding, remark, total } from '../testing/published'
import { cardsOf } from './findingCards'
import {
  headingOf,
  notReadText,
  placeLink,
  reasonText,
  remarksOf,
  sentencesOf,
  wordsFor
} from './findingTexts'

const view = published as unknown as PublishedView

afterEach(() => setLanguage('en'))

function told(findings: PublishedFindingView[], language: Language = 'en'): string {
  setLanguage(language)
  const [card] = cardsOf(findings, [])
  return sentencesOf(card!, wordsFor(view)).join(' ')
}

const left = (names: Record<string, number>, of: Partial<PublishedFindingView> = {}) =>
  total('rows-left-out', 'files', 100, 300, names, of)
const taken = (names: Record<string, number>, of: Partial<PublishedFindingView> = {}) =>
  total('rows-taken-away', 'files', 100, 300, names, of)
const named = (...names: [string, number][]) => names.map(([name, figure]) => ({ name, figure }))
const parts = { namesAre: 'metrics', metric: 'editors' } as const

/** Each kind of finding, with its sentences in English and Ukrainian. */
const sentences: [string, PublishedFindingView, string, string][] = [
  [
    'one row left out',
    left({ 'Example walks': 200 }),
    'The total leaves out the row “Example walks”. The report says 100; with all rows added it would be 300.',
    'Підсумок не враховує рядка «Example walks». У звіті 100; якщо додати всі рядки, вийде 300.'
  ],
  [
    'two rows left out',
    left({ A: 150, B: 50 }),
    'The total leaves out the rows “A” and “B”. The report says 100; with all rows added it would be 300.',
    'Підсумок не враховує рядків «A» і «B». У звіті 100; якщо додати всі рядки, вийде 300.'
  ],
  [
    'a direction left out of the year',
    left({ 'direction 2': 200 }, { level: 'year', name: null }),
    'The total of the year leaves out the direction “unnamed direction 2”. The report says 100; with all rows added it would be 300.',
    'Підсумок року не враховує напряму «напрям без назви № 2». У звіті 100; якщо додати всі рядки, вийде 300.'
  ],
  [
    'one row taken away',
    taken({ A: 100 }),
    'The total takes away the row “A”. The report says 100; with all rows added it would be 300.',
    'Підсумок віднімає рядок «A». У звіті 100; якщо додати всі рядки, вийде 300.'
  ],
  [
    'two directions taken away from the year',
    taken({ A: 60, B: 40 }, { level: 'year', name: null }),
    'The total of the year takes away the directions “A” and “B”. The report says 100; with all rows added it would be 300.',
    'Підсумок року віднімає напрями «A» і «B». У звіті 100; якщо додати всі рядки, вийде 300.'
  ],
  [
    'a total of targets that does both',
    total('target-sum', 'files', 52, 67, { A: 10, B: 5 }, {
      remarks: [remark('takes-away', { names: ['B'] })]
    }),
    'The total leaves out the row “A”. The total takes away the row “B”. The report says 52; with all rows added it would be 67.',
    'Підсумок не враховує рядка «A». Підсумок віднімає рядок «B». У звіті 52; якщо додати всі рядки, вийде 67.'
  ],
  [
    'a sum that no row explains',
    finding({ kind: 'sum-differs', level: 'rows', name: 'direction 1' }),
    'The report says 100; with all rows added it would be 140.',
    'У звіті 100; якщо додати всі рядки, вийде 140.'
  ],
  [
    'a coefficient',
    finding({ kind: 'coefficient', counted: 90 }),
    'The report says 100; by the coefficient in your file of directions it would be 90.',
    'У звіті 100; за коефіцієнтом із вашого файлу напрямів вийшло б 90.'
  ],
  [
    'the page and the sheet',
    finding({ kind: 'page-and-sheet', published: 1234, counted: 1200 }),
    'The page says 1,234, the spreadsheet says 1,200.',
    'На сторінці 1\u00a0234, у таблиці 1\u00a0200.'
  ],
  [
    'people whose parts make less',
    finding({
      ...parts,
      kind: 'people-parts',
      counted: 35,
      names: named(['new_editors', 30], ['returning_editors', 5])
    }),
    'The report says 100, but its parts make 35: New editors: 30 and Returning editors: 5.',
    'У звіті 100, а його частини разом дають 35: Нові серед тих, хто редагував: 30 і Не нові серед тих, хто редагував: 5.'
  ],
  [
    'people of whom a part is larger',
    finding({ ...parts, kind: 'people-parts', counted: 120, names: named(['new_editors', 120]) }),
    'The report says 100, but a part of it is larger: New editors: 120.',
    'У звіті 100, а одна з його частин більша: Нові серед тих, хто редагував: 120.'
  ],
  [
    'another count',
    finding(),
    'The report says 100, the bot counted 140.',
    'У звіті 100, бот підрахував 140.'
  ],
  [
    'figures that were not compared',
    finding({
      metric: null,
      published: null,
      counted: null,
      remarks: [remark('not-compared', { n: 2 })]
    }),
    '',
    ''
  ],
  [
    'a figure of the report alone',
    finding({ kind: 'only-published', counted: null }),
    'The report says 100, the bot counted nothing for this.',
    'У звіті 100, бот для цього нічого не підрахував.'
  ],
  [
    'a programme of the report alone',
    finding({
      kind: 'only-published',
      metric: null,
      published: null,
      counted: null,
      namesAre: 'metrics',
      names: named(['files', 5])
    }),
    'Only the report has this programme: Files: 5.',
    'Ця програма є лише у звіті: Файли: 5.'
  ],
  [
    'a figure of the count alone',
    finding({ kind: 'only-counted', published: null, counted: 12 }),
    'The bot counted 12, the report has no number here.',
    'Бот підрахував 12, у звіті тут числа немає.'
  ],
  [
    'a programme of the count alone, without figures',
    finding({ kind: 'only-counted', metric: null, published: null, counted: null }),
    'Only the bot’s count has this programme.',
    'Ця програма є лише в підрахунку бота.'
  ],
  [
    'another target',
    finding({ kind: 'target-differs', part: 'target', counted: 90 }),
    'The target in the report is 100, in the file of targets 90.',
    'Ціль у звіті — 100, у файлі цілей — 90.'
  ],
  [
    'a target that the file lacks',
    finding({ kind: 'target-differs', part: 'target', counted: null }),
    '',
    ''
  ]
]

describe('The sentence of a finding', () => {
  it.each(sentences)('tells of %s', (_, one, en, uk) => {
    // Browsers put a no-break space in Ukrainian numbers.
    expect(told([one])).toBe(en)
    expect(told([one], 'uk')).toBe(uk)
  })

  it('is there for every kind', () => {
    expect(new Set(sentences.map(([, { kind }]) => kind))).toEqual(new Set(findingKinds))
  })

  it('leaves the figures to the table when there are several measures', () => {
    const editors = { ...left({ A: 1 }), metric: 'editors', key: 'other' }
    expect(told([left({ A: 200 }), editors])).toBe('The total leaves out the row “A”.')
  })

  it('names the measures when the same people are in two', () => {
    const editors = finding({ metric: 'editors', published: 117, counted: 234 })
    const participants = finding({ metric: 'participants', published: 147, counted: 264 })
    expect(told([editors, participants])).toBe(
      'Editors: 117 in the report, 234 counted by the bot. Participants: 147 in the report, 264 counted by the bot.'
    )
  })

  it('is there for a kind that the page does not know', () => {
    expect(told([finding({ kind: 'new-kind' as never })])).toBe('The report says 100, against 140.')
  })
})

describe('The heading of a card', () => {
  const words = () => wordsFor(view)
  const heading = (findings: PublishedFindingView[]) =>
    headingOf(cardsOf(findings, [])[0]!, words())

  it('has whose figure it is and its measure', () => {
    expect(heading([finding()])).toBe('Example photos: Files')
    expect(heading([finding({ level: 'year', name: null })])).toBe('Whole year: Files')
    expect(heading([finding({ part: 'target' })])).toBe('Example photos: Files (target)')
    expect(heading([finding({ metric: null })])).toBe('Example photos')
  })

  it('of several programmes tells how many they are', () => {
    const one = { level: 'programme', name: null, kind: 'target-differs', part: 'target' } as const
    expect(heading([finding({ ...one, names: named(['A', 1], ['B', 2]) })])).toBe(
      '2 programmes together: Files (target)'
    )
    expect(heading([finding({ ...one, names: named(['A', 1]) })])).toBe('A: Files (target)')
  })

  it('has no measure when there are several', () => {
    expect(heading([left({ A: 1 }), { ...left({ A: 1 }), metric: 'editors' }])).toBe(
      'unnamed direction 1'
    )
  })

  it('has the name of our direction for one that the report does not name, once it is paired', () => {
    const paired = structuredClone(view)
    paired.figures.push(figure({ level: 'direction', name: 'direction 1', ours: ['contests'] }))
    expect(headingOf(cardsOf([left({ A: 1 })], [])[0]!, wordsFor(paired))).toBe(
      'Example contests: Files'
    )
    setLanguage('uk')
    expect(heading([left({ A: 1 })])).toBe('напрям без назви № 1: Файли')
  })
})

/** Each remark, with its words in English and Ukrainian. */
const remarks: [ReturnType<typeof remark>, string, string][] = [
  [remark('several'), 'More than one row would explain this, so none is named.', 'Це міг би пояснити не один рядок, тому жодного не названо.'],
  [remark('takes-away', { names: ['A'] }), '', ''],
  [
    remark('taken-for', { names: ['returning_editors'] }),
    'Totals of the same line that do add this row: Returning editors.',
    'Підсумки в тому самому рядку, які цей рядок враховують: Не нові серед тих, хто редагував.'
  ],
  [
    remark('nowhere-else'),
    'In the bot’s count nothing of it is under another programme too.',
    'У підрахунку бота нічого з цього немає ще й в іншій програмі.'
  ],
  [
    remark('coefficients', { published: 1, ours: 0.9 }),
    'The report multiplies by 1, your file of directions says 0.9.',
    'У звіті помножено на 1, а у вашому файлі напрямів указано 0,9.'
  ],
  [
    remark('rounding', { published: 1, ours: 10 }),
    'The report rounds to 1, the bot to 10.',
    'У звіті заокруглено до 1, у бота — до 10.'
  ],
  [
    remark('under-others', { n: 40, names: ['B'] }),
    '40 of them count in the year’s totals under the programme B.',
    'Із них 40 у річних підсумках враховано в програмі B.'
  ],
  [
    remark('once-in-year', { n: 7 }),
    'In the year each page counts once, and 7 of the difference is of pages that several programmes have.',
    'За рік кожну сторінку враховано один раз, а 7 із цієї різниці — це сторінки, які є в кількох програмах.'
  ],
  [remark('bounded', { mark: 'at-least' }), 'There may be more than the bot counted.', 'Насправді може бути більше, ніж підрахував бот.'],
  [
    remark('see-notes'),
    'Read the notes on the totals in the tab “How it is counted”: one of them is about this number of the bot.',
    'Прочитайте примітки до підсумків на вкладці «Як підраховано»: одна з них стосується цього числа бота.'
  ],
  [
    remark('in-other-years', { names: ['Example fair', 'Example walk'] }),
    'These took place partly in this year, and the bot counts them in another: Example fair and Example walk. The difference may be theirs.',
    'Ці заходи частково відбулися цього року, але бот зараховує їх до іншого: Example fair і Example walk. Різниця може бути через них.'
  ],
  [
    remark('target-alone', { metric: 'pages_created:wikisource', n: 4820 }),
    'The file of targets has only this: Pages created, Wikisource — 4,820.',
    'У файлі цілей є лише це: Створені сторінки, Вікіджерела — 4\u00a0820.'
  ],
  [
    remark('not-compared', { n: 1 }),
    '1 figure of the report was not compared, since the bot’s number is not complete.',
    '1 показник звіту не порівняно, бо число бота ще неповне.'
  ]
]

describe('What is said beside', () => {
  const said = (findings: PublishedFindingView[]) =>
    remarksOf(cardsOf(findings, [])[0]!, wordsFor(view))

  it.each(remarks)('has words for $kind', (one, en, uk) => {
    const of = one.kind === 'taken-for' ? left({ A: 1 }) : finding()
    expect(said([{ ...of, remarks: [one] }])).toEqual(en ? [en] : [])
    setLanguage('uk')
    expect(said([{ ...of, remarks: [one] }])).toEqual(uk ? [uk] : [])
  })

  describe('of a total that leaves one row out and takes another away', () => {
    const files = [
      left({ A: 184 }, { remarks: [remark('taken-for', { names: ['editors'] })] }),
      taken({ B: 8 }, { remarks: [remark('nowhere-else')] })
    ]
    const editors = files.map((one) => ({ ...one, metric: 'organisers', remarks: [] }))
    const twice =
      'A row marked “2 ×” is subtracted in the report, so adding it changes the total by twice its number.'

    it('names the rows that it is about', () => {
      expect(said(files)).toEqual([
        '“A” — Totals of the same line that do add this row: Editors.',
        '“B” — In the bot’s count nothing of it is under another programme too.',
        twice
      ])
    })

    it('names the measure too when it is not of all', () => {
      expect(said([...files, ...editors])[0]).toBe(
        'Files — “A” — Totals of the same line that do add this row: Editors.'
      )
    })
  })

  it('tells of a line of a table that its rows do not make', () => {
    const lines = [left({ A: 200 }), { ...left({ A: 150 }), metric: 'editors' }]
    expect(said(lines)).toEqual([
      'Editors — These rows alone do not make up the difference: the report may also multiply or round the total.'
    ])
  })

  it('has words for every kind', () => {
    expect(new Set(remarks.map(([{ kind }]) => kind))).toEqual(new Set(remarkKinds))
  })

  it.each([
    [2, '2 figures of the report were', '2 показники звіту'],
    [5, '5 figures of the report were', '5 показників звіту'],
    [1000, '1,000 figures of the report were', '1\u00a0000 показників звіту']
  ])('has the plural of %i', (n, en, uk) => {
    const one = finding({ remarks: [remark('not-compared', { n })] })
    expect(said([one])[0]).toContain(en)
    setLanguage('uk')
    expect(said([one])[0]).toContain(uk)
  })

  it('has the plural of the rows', () => {
    const one = left({ A: 1, B: 2 }, { remarks: [remark('taken-for', { names: ['editors'] })] })
    expect(said([one])).toEqual(['Totals of the same line that do add these rows: Editors.'])
  })

  it('tells that the count may be fewer', () => {
    const one = finding({ remarks: [remark('bounded', { mark: 'at-most' })] })
    expect(said([one])).toEqual(['There may be fewer than the bot counted.'])
  })

  it('is told once for all measures, and with their names where it is not of all', () => {
    const own = remark('nowhere-else')
    const taken = remark('taken-for', { names: ['returning_editors'] })
    const files = left({ A: 200 }, { remarks: [taken, own] })
    const editors = left({ A: 200 }, { metric: 'editors', remarks: [taken] })
    expect(said([files, editors])).toEqual([
      'Totals of the same line that do add this row: Returning editors.',
      'Files — In the bot’s count nothing of it is under another programme too.'
    ])
  })

  it('names the programmes that have it, unless another remark does', () => {
    const names = named(['A', 40], ['B', 1000])
    expect(said([finding({ namesAre: 'ours', names })])).toEqual([
      'The bot has it under: A: 40 and B: 1,000.'
    ])
    const remarks = [remark('under-others', { n: 40, names: ['A'] })]
    expect(said([finding({ namesAre: 'ours', names, remarks })])).toHaveLength(1)
  })

  it('leaves out what the page does not know', () => {
    expect(said([finding({ remarks: [remark('new' as never)] })])).toEqual([])
  })
})

describe('A reason', () => {
  it('has words in both languages for every id, with its values', () => {
    for (const reason of [...notReadReasons, ...readReasons]) {
      const one = { reason, values: ['V1', 'V2'], text: 'other words' }
      const en = reasonText(one)
      setLanguage('uk')
      const uk = reasonText(one)
      setLanguage('en')
      expect(en, reason).not.toContain('other words')
      expect(uk, reason).toMatch(/[а-яіїє]/)
      expect(uk, reason).not.toMatch(/not-read|\$/)
      expect(en, reason).not.toMatch(/not-read|\$/)
      expect([en.includes('V1'), en.includes('V2')], reason).toEqual([
        uk.includes('V1'),
        uk.includes('V2')
      ])
    }
  })

  it('is in the bot’s own words when the page does not know it', () => {
    expect(reasonText({ reason: 'new' as never, values: [], text: 'its own words' })).toBe(
      'its own words'
    )
    expect(reasonText({ reason: 'constructor' as never, values: [], text: 'own' })).toBe('own')
  })

  it('names the directions without a name as the page does', () => {
    const one = { reason: 'by-order', values: ['direction 1, direction 2'], text: '' } as const
    expect(reasonText({ ...one, values: [...one.values] })).toContain(
      'unnamed direction 1, unnamed direction 2'
    )
  })

  it.each([
    ['Spreadsheet', 'Таблиця'],
    ['The workbook', 'Файл із таблицею'],
    ['Headings', 'Заголовки'],
    ['2025 Results: headings', '2025 Results, заголовки'],
    ['2025 Results!B2', '2025 Results, клітинка B2'],
    ['Content, Wikidata', 'Content, Wikidata']
  ])('of the place %s begins with it', (place, uk) => {
    setLanguage('uk')
    expect(notReadText({ place, reason: 'merged', values: [], text: '' })).toBe(
      `${uk}: клітинку об’єднано з іншими`
    )
  })
})

describe('The link of a place', () => {
  const { sources } = view.reading!
  it('leads to the cell of a sheet, and to the page for anything else', () => {
    expect(placeLink('2025 Results!B2', sources)).toEqual({
      name: '2025 Results, cell B2',
      address:
        'https://docs.google.com/spreadsheets/d/Example_Sheet-1/edit?gid=11#gid=11&range=B2'
    })
    expect(placeLink('Content: files', sources)).toEqual({
      name: 'Content: files',
      address: 'https://meta.wikimedia.org/wiki/Example_affiliate/Report_2025'
    })
  })

  it('has no address where there is none to trust', () => {
    const cell = '2025 Results!B2'
    const [page, tab] = sources
    expect(placeLink(cell, [page!, { ...tab!, address: null }])).toEqual({
      name: '2025 Results, cell B2'
    })
    expect(placeLink(cell, [{ ...tab!, address: 'javascript:alert(1)' }]).address).toBeUndefined()
    expect(placeLink('Other!B2', sources).address).toBeUndefined()
    expect(placeLink('Content', []).address).toBeUndefined()
  })

  it('takes a name of a sheet with an exclamation mark', () => {
    const own = { ...sources[1]!, name: 'Yes! 2025' }
    expect(placeLink('Yes! 2025!C3', [own]).name).toBe('Yes! 2025, cell C3')
  })
})
