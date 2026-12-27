// Changes kept in the browser and another's edits beside them, so that the editor opens with a
// clash of every kind. The page's revision in the wiki in memory is its place among the pages.
import type { Change } from '../editor/wikitext/change.ts'
import { pages } from './pages.ts'

const person = { kind: 'person' } as const

const set = (row: number, field: string, from: string, to: string): Change => ({
  kind: 'set',
  row,
  field,
  from,
  to,
  source: person
})

const changes: Change[] = [
  // Two of one value, over one value of the page: they can be answered together.
  set(0, 'тип', 'І-місц', 'А-нац'),
  set(1, 'тип', 'А-місц', 'А-нац'),
  // A value changed by both.
  set(2, 'адреса', 'вул. Зразкова, 23', 'вул. Млинова, 1'),
  // A row that the other made two of.
  set(3, 'назва', 'Школа', 'Народна школа'),
  // A removed row that the other changed.
  { kind: 'delete', row: 4, source: person },
  // A row that the other broke.
  set(5, 'назва', 'Вокзал', 'Залізничний вокзал'),
  // A new row whose id the other has given meanwhile.
  {
    kind: 'add',
    after: null,
    table: 1,
    values: [
      ['ID', '99-999-0099'],
      ['назва', 'Комора']
    ],
    source: person
  }
]

function theirs(text: string): string {
  const rows = text.split('{{ВЛП-рядок')
  const edit = (at: number, from: string, to: string) => {
    rows[at + 1] = rows[at + 1]!.replace(from, to)
  }
  edit(0, 'тип = І-місц', 'тип = М-місц')
  edit(1, 'тип = А-місц', 'тип = М-місц')
  edit(2, 'вул. Зразкова, 23', 'вул. Гребельна, 2')
  const school = rows[4]!
  rows[4] = school.replace('назва = Школа', 'назва = Школа (корпус 1)')
  rows.splice(5, 0, school.replace('назва = Школа', 'назва = Школа (корпус 2)'))
  rows[6] = rows[6]!.replace('назва = Лікарня', 'назва = Лікарня (стара)')
  rows[7] = rows[7]!.replace('|назва = Вокзал', '|назва = Вокзал\n|назва = Станція')
  rows[8] = rows[8]!.replace(/\|ID = [^\n]*/, '|ID = 99-999-0099')
  return rows.join('{{ВЛП-рядок')
}

const lostChanges: Change[] = [
  // A rewritten row among many like it.
  set(3, 'тип', 'А-місц', 'А-нац'),
  // A new row for a section that the other took apart.
  {
    kind: 'add',
    after: null,
    table: 1,
    values: [
      ['ID', '99-999-0098'],
      ['назва', 'Стодола']
    ],
    source: person
  }
]

/** Every row renumbered and rewritten alike, and the second section removed. */
function rewritten(text: string): string {
  const [first] = text.split('== Зразкове ==') as [string]
  const rows = first
    .split('{{ВЛП-рядок')
    .map(row =>
      row
        .replace(/99-999-00(\d\d)/g, '99-998-00$1')
        .replace(/(\d\d)-Зр/, '$1-Пр')
        .replace(/(фото|широта|довгота) = [^\n]*/g, '$1 = ')
    )
    .join('{{ВЛП-рядок')
  return rows
}

const besideChanges: Change[] = [set(0, 'адреса', 'вул. Млинова, 1', 'вул. Гребельна, 2')]

/** The row is given a field twice, and two copies of it as it was stand beside it. */
function split(text: string): string {
  const [head, mill, ...rest] = text.split('{{ВЛП-рядок') as [string, string, ...string[]]
  const broken = mill
    .replace('|назва = Млин\n', '|назва = Млин\n|назва = Вітряк\n')
    .replace('вул. Млинова, 1', 'вул. Зруйнована')
  return [head, broken, mill, mill, ...rest].join('{{ВЛП-рядок')
}

/** Puts the changes into the browser and the other's edits into the wiki, before the editor reads. */
export function clash(
  wiki: { change(title: string, make: (text: string) => string): void },
  page: 'clashes' | 'lost' | 'beside'
): void {
  const { title } = pages[page]!
  const revision = Object.keys(pages).indexOf(page) + 1
  const [mine, others] = {
    clashes: [changes, theirs] as const,
    lost: [lostChanges, rewritten] as const,
    beside: [besideChanges, split] as const
  }[page]
  localStorage.setItem(
    `monument-lists:uk.wikipedia.org:${title}`,
    JSON.stringify({ version: 1, revision, held: [], changes: mine })
  )
  wiki.change(title, others)
}
