import type {
  FindingKind,
  Long,
  ProgrammePlace,
  PublishedFigureView,
  PublishedFindingView,
  PublishedView
} from '../api/types'
import { listText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { lineKey, nameKey } from '../state/publishedName'
import { placeText, type PublishedWords } from './findingTexts'
import { keyOf } from './groups'
import {
  programmeKey,
  type DirectionRow,
  type PublishedInCell,
  type TargetCell,
  type TargetRow,
  type TreeRows
} from './targetRows'

/** The rows of the results' tree with the places of their programmes. */
export interface PlacedRows {
  rows: TreeRows
  places: ProgrammePlace[]
}

/** A published figure in a row, `others` being those that it is of too. */
interface InRow {
  of: PublishedFigureView
  others: string[]
}

/** What tells that a published figure is not the only number that there is for it. */
const ofTwoNumbers: readonly FindingKind[] = [
  'counted',
  'only-published',
  'only-counted',
  'page-and-sheet'
]

/**
 * The results of the published report in the rows of the count, `counted`, or in rows of their own
 * without one. What the report has under a name that is none of the project's has a row of its own
 * in its direction. Targets are not here: the findings tell of those.
 */
export function publishedRowsOf(
  view: Pick<PublishedView, 'figures' | 'names' | 'findings' | 'explained'>,
  words: PublishedWords,
  counted?: PlacedRows
): PlacedRows {
  const { ours } = view.names
  const figures = view.figures.filter(({ part, level }) => part === 'result' && level !== 'rows')
  const directionOf = directionsOf(view.figures)
  const inRows = new Map<string, InRow[]>()
  const put = (row: string, one: InRow): void => {
    inRows.set(row, [...(inRows.get(row) ?? []), one])
  }

  const directions: Omit<DirectionRow, 'cells'>[] = [...(counted?.rows.directions ?? [])]
  const programmes: Pick<TargetRow, 'programme' | 'name'>[] = [...(counted?.rows.programmes ?? [])]
  const places = [...(counted?.places ?? [])]

  const direction = (id: string, name: string): { id: string; name: string } => {
    const known = directions.find((one) => one.id === id)
    if (known) return known
    const own = ours.directions.find((one) => one.id === id)
    const made = { id, name: own?.name ?? words.direction(name) }
    directions.push(made)
    return made
  }

  for (const of of figures) {
    if (of.level === 'year') put('', { of, others: [] })
    else if (of.level === 'direction') {
      put(keyOf(direction(directionOf(of.name), of.name).id), { of, others: [] })
    } else {
      const ids = programmesOf(of)
      const nameOf = (id: string) => ours.programmes.find((one) => one.id === id)?.name ?? of.name
      for (const id of ids) {
        put(programmeKey(id), { of, others: ids.filter((other) => other !== id).map(nameOf) })
        if (programmes.some(({ programme }) => programme === id)) continue
        programmes.push({ programme: id, name: nameOf(id) })
        const known = ours.programmes.find((one) => one.id === id)
        if (!known && of.direction === null) continue
        const { id: at, name: directionName } = known
          ? direction(known.direction, known.direction)
          : direction(directionOf(of.direction!), of.direction!)
        places.push({ id, name: nameOf(id), direction: at, directionName, section: null })
      }
    }
  }

  const isAlone = counted === undefined
  // Whether two numbers agree is the bot's to say: a direction has no pages, and a bound allows many.
  const found = new Set(
    [...view.findings, ...view.explained.map(({ finding }) => finding)]
      .filter(({ kind }) => ofTwoNumbers.includes(kind))
      .flatMap(({ figures }) => figures)
  )
  const cells = (key: string, own: TargetCell[] = []) =>
    cellsOf(own, inRows.get(key), isAlone, found)
  const cellsThere = (of: object): TargetCell[] | undefined => (of as Partial<TargetRow>).cells
  const whole = counted?.rows.whole
  return {
    places,
    rows: {
      whole:
        whole || inRows.has('')
          ? {
              programme: '',
              name: msg('whole-year'),
              cells: cells('', whole?.cells),
              activities: []
            }
          : undefined,
      directions: directions.map((one) => ({
        id: one.id,
        name: one.name,
        cells: cells(keyOf(one.id), cellsThere(one))
      })),
      programmes: programmes.map((one) => ({
        programme: one.programme,
        name: one.name,
        cells: cells(programmeKey(one.programme), cellsThere(one)),
        activities: []
      })),
      loose: []
    }
  }
}

/** The key of the row that a finding is of, and that of the direction to open for it. */
export function rowKeysOf(
  finding: PublishedFindingView,
  view: Pick<PublishedView, 'figures' | 'names'>,
  { rows, places }: PlacedRows
): { row: string; direction?: string } | undefined {
  const { level, name } = finding
  if (level === 'year' || name === null) return undefined
  if (level !== 'programme') {
    const id = directionsOf(view.figures)(name)
    return rows.directions.some((one) => one.id === id) ? { row: keyOf(id) } : undefined
  }
  const found = programmeOf(finding, view)
  if (!rows.programmes.some(({ programme }) => programme === found)) return undefined
  const place = places.find(({ id }) => id === found)
  return { row: programmeKey(found!), ...(place && { direction: keyOf(place.direction) }) }
}

/** The programme of a finding: by its figure, else by its name where that tells of one alone. */
function programmeOf(
  { name, direction, metric, figures: ids }: PublishedFindingView,
  { figures, names }: Pick<PublishedView, 'figures' | 'names'>
): string | undefined {
  const own = figures.find(({ id }) => id === ids[0])
  if (own) return programmesOf(own)[0]
  const isNamed = (one: { name: string }): boolean => lineKey(one.name) === lineKey(name ?? '')
  if (metric !== null) {
    // The report has the programme, but no figure of this metric for it.
    const isWithin = (one: PublishedFigureView): boolean =>
      direction === null || nameKey(one.direction ?? '') === nameKey(direction)
    const row = figures.filter((one) => one.level === 'programme' && isNamed(one) && isWithin(one))
    const all = new Set(row.flatMap(programmesOf))
    return all.size === 1 ? [...all][0] : undefined
  }
  // The report has nothing of the programme, so it is none that a figure is of.
  const published = new Set(
    figures
      .filter(({ part, level }) => part === 'result' && level === 'programme')
      .flatMap(programmesOf)
  )
  const all = names.ours.programmes.filter((one) => isNamed(one) && !published.has(one.id))
  return all.length === 1 ? all[0]!.id : undefined
}

/** The project's programmes that a figure is of, else one that stands for its published name. */
function programmesOf({ ours, name, direction }: PublishedFigureView): string[] {
  return ours?.length ? ours : [keyOf('published', nameKey(direction ?? ''), lineKey(name))]
}

/** The id of a direction by its published name: of ours when it is paired. */
function directionsOf(figures: PublishedFigureView[]): (name: string) => string {
  const paired = new Map(
    figures
      .filter(({ level, ours }) => (level === 'direction' || level === 'rows') && ours?.length)
      .map(({ name, ours }) => [nameKey(name), ours![0]!])
  )
  return (name) => paired.get(nameKey(name)) ?? keyOf('published', nameKey(name))
}

/** The cells of a row: those counted and those published, of which the bot `found` some to differ. */
function cellsOf(
  counted: TargetCell[],
  published: InRow[] = [],
  isAlone: boolean,
  found: Set<string>
): TargetCell[] {
  const metrics = new Set([
    ...counted.map(({ figure }) => figure.metric),
    ...published.map(({ of }) => of.metric)
  ])
  return [...metrics].map((metric) => {
    const cell = counted.find(({ figure }) => figure.metric === metric) ?? nothingOf(metric)
    const there = published.filter(({ of }) => of.metric === metric)
    const inCell: PublishedInCell = {
      figures: noted(there),
      isAlone,
      isOther: !isAlone && there.some(({ of }) => found.has(of.id))
    }
    return {
      ...cell,
      target: null,
      percent: null,
      isReached: undefined,
      isSoFar: undefined,
      ...(published.length && { published: inCell })
    }
  })
}

/** Each figure once, with its name or its place where these tell them apart. */
function noted(found: InRow[]): { figure: Long; note?: string }[] {
  const names = new Set(found.map(({ of }) => of.name))
  const figures = new Set(found.map(({ of }) => `${of.figure}`))
  const all = found.map(({ of, others }) => {
    const { figure, name, place } = of
    const own = names.size > 1 ? name : figures.size > 1 ? placeText(place) : undefined
    const more = others.length ? msg('cell-with', listText(others)) : undefined
    const note = [own, more].filter((one) => one !== undefined).join(', ')
    return note ? { figure, note } : { figure }
  })
  return all.filter(
    (one, at) => all.findIndex((other) => JSON.stringify(other) === JSON.stringify(one)) === at
  )
}

function nothingOf(metric: string): TargetCell {
  return {
    figure: { metric, value: null, marks: [] },
    target: null,
    percent: null,
    basis: '',
    isEstimate: false,
    exact: null,
    underOthers: null
  }
}
