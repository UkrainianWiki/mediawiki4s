import type {
  FigureData,
  Long,
  Mark,
  ReachedTarget,
  ReportData,
  TargetData,
  UnderOthersData,
  YearData
} from '../api/types'
import { msg } from '../i18n/messages'
import { metricsOf } from './reportTexts'

/** What was reached of a measure, by the whole year or by a programme. */
export interface TargetCell {
  figure: FigureData
  /** `null` for a figure without a target. */
  target: Long | null
  /** The share reached; `null` when it is not known, and for a target of 0. */
  percent: Long | null
  /** The id of the way in which the figure was counted. */
  basis: string
  /** The exact count, for a measure of people. */
  exact: FigureData | null
  underOthers: UnderOthers | null
  /** Whether the target is reached whatever is still counted; told of a report that lacks some. */
  isReached?: boolean
  /** Whether it is only what is counted so far, in such a report. */
  isSoFar?: boolean
}

/** How many count under other programmes. */
export interface UnderOthers extends UnderOthersData {
  /** Whether it is by this programme's coefficient: the year has them by those of the others. */
  isRough: boolean
}

/** An activity of a programme, with figures only. */
export interface TargetActivity {
  id: string
  name: string
  marks: Mark[]
  figures: FigureData[]
}

/** An activity that is still to be counted, and in words how far it is. */
export interface PendingActivity {
  id: string
  name: string
  programme: string
  far: string
}

export interface TargetRow {
  /** The programme's id; empty for the whole year. */
  programme: string
  name: string
  cells: TargetCell[]
  activities: TargetActivity[]
  /** Those still to be counted, in a report of a count that runs. */
  pending?: PendingActivity[]
}

export interface TargetRows {
  /** Not there when no target is of the whole year. */
  whole?: TargetRow
  /** The programmes with a target. */
  programmes: TargetRow[]
}

/** What a report that lacks activities has beside its figures. */
export interface SoFar {
  /** The targets that are reached for certain. */
  certain: ReachedTarget[]
  pending: PendingActivity[]
}

/**
 * The rows of a report, each with a cell for every measure that some target is of. Of one that lacks
 * activities `soFar` tells what is certain and what is to come.
 */
export function targetRowsOf({ whole, activities }: ReportData, soFar?: SoFar): TargetRows {
  if (whole === null) return { programmes: [] }
  const metrics = metricsOf([whole.targets.map(({ reached }) => reached)])
  const cellsOf = (programme: string | null, other: (metric: string) => TargetCell | undefined) =>
    metrics.flatMap((metric) => {
      const of = whole.targets.find((one) => one.programme === programme && one.metric === metric)
      if (!of) return other(metric) ?? []
      const overlap = whole.programmes.find(({ id }) => id === programme)?.overlap
      return {
        ...of,
        figure: of.reached,
        underOthers: underOthersOf(of, metric, overlap),
        ...(soFar && {
          isReached: soFar.certain.some(
            (one) => one.programme === programme && one.metric === metric
          ),
          isSoFar: of.reached.marks.some((mark) => mark === 'incomplete' || mark === 'so-far')
        })
      }
    })
  const has = (programme: string | null) =>
    whole.targets.some((target) => target.programme === programme)
  return {
    whole: has(null)
      ? {
          programme: '',
          name: msg('whole-year'),
          cells: cellsOf(null, (metric) => figureOfYear(whole, metric)),
          activities: [],
          pending: soFar?.pending
        }
      : undefined,
    programmes: whole.programmes
      .filter(({ id }) => has(id))
      .map((programme) => ({
        programme: programme.id,
        name: programme.name,
        cells: cellsOf(programme.id, (metric) => {
          const all = programme.inAll?.find(({ figure }) => figure.metric === metric)
          const figure = all?.figure ?? programme.figures.find((one) => one.metric === metric)
          if (!figure) return undefined
          const cell = untargeted(figure, all?.exact)
          const under = { basis: cell.basis, underOthers: all?.underOthers ?? null }
          return { ...cell, underOthers: underOthersOf(under, metric, programme.overlap) }
        }),
        activities: activities.filter((activity) => activity.programme === programme.id),
        pending: soFar?.pending.filter((activity) => activity.programme === programme.id)
      }))
  }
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

/** The measures of people that a programme's coefficient changes. */
const overlapped = ['participants', 'editors', 'returning_editors']

function underOthersOf(
  { basis, underOthers }: Pick<TargetData, 'basis' | 'underOthers'>,
  metric: string,
  overlap: string | undefined
): UnderOthers | null {
  const isRough = basis === 'method' && overlapped.includes(metric) && Number(overlap) !== 1
  return underOthers && { ...underOthers, isRough }
}

function figureOfYear({ people, content }: YearData, metric: string): TargetCell | undefined {
  const row = people.find((one) => one.metric === metric)
  const figure = row?.method ?? content.find((one) => one.metric === metric)
  return figure && untargeted(figure, row?.exact)
}

/** The measures without an exact count that have the coefficients of the method. */
const estimated = ['organisers', 'partnerships']

function untargeted(figure: FigureData, exact: FigureData | null = null): TargetCell {
  const basis = exact || estimated.includes(figure.metric) ? 'method' : 'count'
  return { figure, target: null, percent: null, basis, exact, underOthers: null }
}
