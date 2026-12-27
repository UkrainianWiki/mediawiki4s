import type {
  ActivityData,
  FigureData,
  Long,
  NotCountedData,
  ProgrammeData,
  ProgrammePlace,
  ReachedTarget,
  ReportData,
  ReportView,
  TargetData,
  UnderOthersData,
  YearData
} from '../api/types'
import { msg } from '../i18n/messages'
import { keyOf } from './groups'
import { isBound, kindOf, type MeasureKind, metricsOf } from './reportTexts'

/** A figure of the whole year, a direction or a programme, with the target it is compared with. */
export interface TargetCell {
  figure: FigureData
  /** `null` for a figure without a target. */
  target: Long | null
  /** The share reached; `null` when it is not known, and for a target of 0. */
  percent: Long | null
  /** The id of the way in which the figure was counted. */
  basis: string
  /** Whether that is an estimate, and not the exact count or a plain sum. */
  isEstimate: boolean
  /** The exact count, for a measure of people. */
  exact: FigureData | null
  underOthers: UnderOthers | null
  /** The other figure that a programme has of the measure, where the two differ. */
  beside?: OtherFigure
  /** Whether the target is reached whatever is still counted; told of a report that lacks some. */
  isReached?: boolean
  /** Whether it is only what is counted so far, in such a report. */
  isSoFar?: boolean
  /** There where the published report stands beside the count. */
  published?: PublishedInCell
}

/** What the published report has for a cell. */
export interface PublishedInCell {
  /** One figure, several where the report has it by several names or in two places, or none. */
  figures: { figure: Long; note?: string }[]
  /** Whether the year was not counted, so that the cell has nothing else. */
  isAlone: boolean
  /** Whether the bot found that the report has one figure and the count, or the report too, another. */
  isOther: boolean
}

/** A programme's figure of all that it has, or only of what counts under it in the year's totals. */
export interface OtherFigure {
  figure: FigureData
  isInAll: boolean
}

/** How many count under other programmes. */
export interface UnderOthers extends UnderOthersData {
  /** Whether it is by this programme's coefficient: the year has them by those of the others. */
  isRough: boolean
}

/** An activity in the tree: one that was counted, that waits, or that was not counted. */
export interface TreeActivity {
  id: string
  name: string
  /** There when it was counted. */
  data?: ActivityData
  /** How far one is that is still to be counted, in words. */
  far?: string
  /** Why one was not counted and is no more to come. */
  lost?: NotCountedData
}

/** An activity that is still to be counted, and in words how far it is. */
export interface PendingActivity {
  id: string
  name: string
  programme: string | null
  far: string
}

export interface TargetRow {
  /** The programme's id; empty for the whole year. */
  programme: string
  name: string
  /** Without a figure that nothing was asked to give. */
  cells: TargetCell[]
  activities: TreeActivity[]
}

export interface DirectionRow {
  id: string
  name: string
  cells: TargetCell[]
}

/** Activities that are under no programme. */
export interface LooseActivities {
  key: string
  /** Why they are; not there in a report without programmes. */
  name?: string
  activities: TreeActivity[]
}

/** What the tree of the results shows, in its order but for the places of the programmes. */
export interface TreeRows {
  whole?: TargetRow
  directions: DirectionRow[]
  programmes: TargetRow[]
  loose: LooseActivities[]
}

/** Columns with one heading over them. */
export interface ColumnGroup {
  kind: MeasureKind
  metrics: string[]
}

/** What a report that lacks activities has beside its figures. */
export interface SoFar {
  /** The targets that are reached for certain. */
  certain: ReachedTarget[]
  pending: PendingActivity[]
  /** The ids of the activities as they stand in the register, or none when no count runs. */
  order: string[]
}

/**
 * The rows of a report. Of one that lacks activities `soFar` tells what is certain and what is to
 * come, and `estimated` which figures of the programmes are estimates.
 */
export function treeRowsOf(
  report: ReportData,
  soFar?: SoFar,
  estimated: ReportView['estimated'] = {}
): TreeRows {
  const { whole } = report
  const all = activitiesOf(report, soFar)
  if (whole === null) {
    return { directions: [], programmes: [], loose: looseOf([{ key: 'all', of: all }]) }
  }
  const known = new Set(whole.programmes.map(({ id }) => id))
  const under = (programme: string) => all.filter((one) => one.programme === programme)
  const others = all.filter(({ programme }) => programme !== null && !known.has(programme))
  const untold = all.filter(({ programme }) => programme === null)
  return {
    whole: {
      programme: '',
      name: msg('whole-year'),
      cells: yearCells(report, whole, soFar),
      activities: []
    },
    directions: whole.directions.map(({ id, name, programmes, figures }) => {
      const own = whole.programmes.filter((one) =>
        one.direction === null ? programmes.includes(one.name) : one.direction === id
      )
      const shown = figures.filter((figure) => isAsked(report, figure, own.map((one) => one.id)))
      return { id, name, cells: shown.map((figure) => untargeted(figure, null)) }
    }),
    programmes: whole.programmes.map((programme) => ({
      programme: programme.id,
      name: programme.name,
      cells: programmeCells(report, whole, programme, estimated[programme.id] ?? [], soFar),
      activities: under(programme.id)
    })),
    loose: looseOf([
      { key: 'others', name: msg('no-programme'), of: others },
      { key: 'untold', name: msg('programme-not-told'), of: untold }
    ])
  }
}

/** The columns for what some of `rows` have, by their kinds. */
export function columnsOf({ whole, directions, programmes, loose }: TreeRows): ColumnGroup[] {
  const rows = [...(whole ? [whole] : []), ...directions, ...programmes]
  const activities = [...programmes, ...loose].flatMap((one) => one.activities)
  const metrics = metricsOf([
    ...rows.map(({ cells }) => cells.map(({ figure }) => figure)),
    ...activities.map(({ data }) => data?.figures ?? [])
  ])
  return (['people', 'pages', 'other'] as const)
    .map((kind) => ({ kind, metrics: metrics.filter((metric) => kindOf(metric) === kind) }))
    .filter((group) => group.metrics.length)
}

/** Whether a programme has nothing to show: no activity, no target, no published figure, and none but 0. */
export function hasNothing({ cells, activities }: TargetRow): boolean {
  return (
    !activities.length &&
    cells.every(
      ({ figure, target, published }) =>
        target === null &&
        !Number(figure.value) &&
        !figure.marks.length &&
        !published?.figures.length
    )
  )
}

/** The keys by which the tree keeps what is open; that of a direction is its group's. */
export const programmeKey = (programme: string): string => keyOf('programme', programme)

/** What to open in the tree for every activity that was not counted to be seen. */
export function keysOfLost(
  { programmes, loose }: TreeRows,
  places: ProgrammePlace[]
): { directions: string[]; others: string[] } {
  const hasLost = (one: { activities: TreeActivity[] }) => one.activities.some(({ lost }) => lost)
  const ids = new Set(programmes.filter(hasLost).map(({ programme }) => programme))
  const own = places.filter(({ id }) => ids.has(id))
  return {
    directions: [...new Set(own.map(({ direction }) => keyOf(direction)))],
    others: [...[...ids].map(programmeKey), ...loose.filter(hasLost).map(({ key }) => key)]
  }
}

type Placed = TreeActivity & { programme: string | null }

/** In the order of the register while a count runs, so that no row moves when one is counted. */
function activitiesOf(report: ReportData, soFar?: SoFar): Placed[] {
  const { activities, notCounted } = report
  const all: Placed[] = [
    ...activities.map((data) => ({
      id: data.id,
      name: data.name,
      programme: data.programme,
      data
    })),
    ...(soFar?.pending ?? []),
    ...notCounted
      .filter(({ failure }) => failure !== 'waiting')
      .map((lost) => ({
        id: lost.id,
        name: lost.name,
        programme: lost.programme ?? null,
        lost
      }))
  ]
  const places = new Map(soFar?.order.map((id, at) => [id, at]))
  const placeOf = ({ id }: Placed) => places.get(id) ?? places.size
  return all.sort((one, other) => placeOf(one) - placeOf(other))
}

function looseOf(groups: { key: string; name?: string; of: TreeActivity[] }[]): LooseActivities[] {
  return groups
    .filter(({ of }) => of.length)
    .map(({ key, name, of }) => ({ key: keyOf('loose', key), name, activities: of }))
}

function yearCells(report: ReportData, whole: YearData, soFar?: SoFar): TargetCell[] {
  const all = whole.programmes.map(({ id }) => id)
  const { people, content, targets } = whole
  const own = targets.filter(({ programme }) => programme === null)
  const ids = metricsOf([
    own.map(({ reached }) => reached),
    people.map(({ method }) => method),
    content
  ])
  return ids.flatMap((metric) => {
    const target = own.find((one) => one.metric === metric)
    if (target) return targeted(target, soFar)
    const row = people.find((one) => one.metric === metric)
    const figure = row?.method ?? content.find((one) => one.metric === metric)
    const isKnown = [row?.sum, row?.exact].some((one) => one && one.value !== null)
    return figure && (isKnown || isAsked(report, figure, all)) ? untargeted(figure, row?.exact) : []
  })
}

/**
 * A programme with a target has the figures of all that it has, with which its targets are compared,
 * and any other those that the totals of the year are made of; `beside` is the other of the two.
 */
function programmeCells(
  report: ReportData,
  whole: YearData,
  { id, figures, inAll }: ProgrammeData,
  estimated: string[],
  soFar?: SoFar
): TargetCell[] {
  const targets = whole.targets.filter(({ programme }) => programme === id)
  const ids = metricsOf([
    targets.map(({ reached }) => reached),
    figures,
    (inAll ?? []).map(({ figure }) => figure)
  ])
  return ids.flatMap((metric) => {
    const target = targets.find((one) => one.metric === metric)
    const own = figures.find((one) => one.metric === metric)
    const all = inAll?.find(({ figure }) => figure.metric === metric)
    const takesAll = targets.length > 0 || !own
    const figure = target?.reached ?? (takesAll ? all?.figure : undefined) ?? own
    if (!figure || (!target && !isAsked(report, figure, [id]))) return []
    const other = takesAll ? own : all?.figure
    const cell = target
      ? targeted(target, soFar)
      : untargeted(figure, takesAll || isSame(figure, all?.figure) ? all?.exact : null)
    const isEstimate = cell.isEstimate && estimated.includes(metric)
    const underOthers = target ? target.underOthers : (all?.underOthers ?? null)
    return {
      ...cell,
      isEstimate,
      underOthers: underOthers && { ...underOthers, isRough: isEstimate },
      ...(other &&
        !isSame(figure, other) &&
        (other.value !== null || other.marks.length > 0) && {
          beside: { figure: other, isInAll: !takesAll }
        })
    }
  })
}

function targeted(of: TargetData, soFar?: SoFar): TargetCell {
  const { reached, target, percent, basis, exact, programme, metric } = of
  return {
    figure: reached,
    target,
    percent,
    basis,
    isEstimate: basis === 'method',
    exact,
    underOthers: null,
    ...(soFar && {
      isReached: soFar.certain.some(
        (one) => one.programme === programme && one.metric === metric
      ),
      isSoFar: reached.marks.some((mark) => mark === 'incomplete' || mark === 'so-far')
    })
  }
}

export function isSame(one: FigureData, other: FigureData | undefined): boolean {
  return one.value === other?.value && one.marks.join() === other.marks.join()
}

/**
 * Whether something of `programmes` was to give `figure`, so that one without a number is not known
 * and not merely absent. Beside no number `so-far` alone says only that something is not over, which
 * may be an activity of another measure: that is told where every activity is known.
 */
function isAsked(report: ReportData, figure: FigureData, programmes: string[]): boolean {
  const { value, marks, metric } = figure
  if (value !== null || marks.some((mark) => mark !== 'so-far' && !isBound(mark))) return true
  const isOurs = (programme: string | null | undefined) =>
    programme === null || programme === undefined || programmes.includes(programme)
  return (
    (marks.length > 0 && report.notCounted.some(({ programme }) => isOurs(programme))) ||
    report.activities.some(
      (one) => isOurs(one.programme) && one.figures.some((figure) => figure.metric === metric)
    )
  )
}

/** Whether less was reached than the target, or it is not known whether it was reached. */
export function isBehind(cell: TargetCell): boolean {
  const { figure, target } = cell
  if (target === null) return false
  return figure.value === null || BigInt(figure.value) < BigInt(target) || isUnsure(cell)
}

/** Whether the target seems reached by a figure that may be smaller than it is shown. */
export function isUnsure({ figure, target }: TargetCell): boolean {
  if (target === null || figure.value === null || !figure.marks.includes('at-most')) return false
  return BigInt(target) > 0n && BigInt(figure.value) >= BigInt(target)
}

/** Whether the target is met by what is counted so far, though that may still be fewer. */
export function mayStillFall({ figure, target, isSoFar, isReached }: TargetCell): boolean {
  if (target === null || figure.value === null || !isSoFar || isReached) return false
  return BigInt(figure.value) >= BigInt(target)
}

/** Whether it may be that the target is not reached: that is so, or not known. */
export function mayBeBehind(cell: TargetCell): boolean {
  return isBehind(cell) || mayStillFall(cell)
}

function untargeted(figure: FigureData, exact: FigureData | null = null): TargetCell {
  const isEstimate = kindOf(figure.metric) === 'people'
  const basis = isEstimate ? 'method' : 'count'
  return { figure, target: null, percent: null, basis, isEstimate, exact, underOthers: null }
}
