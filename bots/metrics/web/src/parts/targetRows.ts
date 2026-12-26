import type { FigureData, Long, Mark, ReportData, UnderOthersData, YearData } from '../api/types'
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
  underOthers: UnderOthersData | null
}

/** An activity of a programme, with figures only. */
export interface TargetActivity {
  id: string
  name: string
  marks: Mark[]
  figures: FigureData[]
}

export interface TargetRow {
  /** The programme's id; empty for the whole year. */
  programme: string
  name: string
  cells: TargetCell[]
  activities: TargetActivity[]
}

export interface TargetRows {
  /** Not there when no target is of the whole year. */
  whole?: TargetRow
  /** The programmes with a target. */
  programmes: TargetRow[]
}

/** The rows of a report, each with a cell for every measure that some target is of. */
export function targetRowsOf({ whole, activities }: ReportData): TargetRows {
  if (whole === null) return { programmes: [] }
  const metrics = metricsOf([whole.targets.map(({ reached }) => reached)])
  const cellsOf = (programme: string | null, other: (metric: string) => TargetCell | undefined) =>
    metrics.flatMap((metric) => {
      const of = whole.targets.find((one) => one.programme === programme && one.metric === metric)
      return of ? { ...of, figure: of.reached } : (other(metric) ?? [])
    })
  const has = (programme: string | null) =>
    whole.targets.some((target) => target.programme === programme)
  return {
    whole: has(null)
      ? {
          programme: '',
          name: msg('whole-year'),
          cells: cellsOf(null, (metric) => figureOfYear(whole, metric)),
          activities: []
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
          return figure && untargeted(figure, all?.exact, all?.underOthers)
        }),
        activities: activities.filter((activity) => activity.programme === programme.id)
      }))
  }
}

/** Whether less was reached than the target, or it is not known how much. */
export function isBehind({ figure, target }: TargetCell): boolean {
  if (target === null) return false
  return figure.value === null || BigInt(figure.value) < BigInt(target)
}

function figureOfYear({ people, content }: YearData, metric: string): TargetCell | undefined {
  const row = people.find((one) => one.metric === metric)
  const figure = row?.method ?? content.find((one) => one.metric === metric)
  return figure && untargeted(figure, row?.exact)
}

/** The measures without an exact count that have the coefficients of the method. */
const estimated = ['organisers', 'partnerships']

function untargeted(
  figure: FigureData,
  exact: FigureData | null = null,
  underOthers: UnderOthersData | null = null
): TargetCell {
  const basis = exact || estimated.includes(figure.metric) ? 'method' : 'count'
  return { figure, target: null, percent: null, basis, exact, underOthers }
}
