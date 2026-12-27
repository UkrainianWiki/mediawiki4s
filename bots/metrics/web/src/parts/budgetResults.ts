import type { FigureData, PaysForView, ReportView } from '../api/types'
import { msg } from '../i18n/messages'
import { figureWords, metricText } from './reportTexts'
import { treeRowsOf } from './targetRows'

/*
 * What came of the money: the results of a year's report beside a line of the budget.
 */

export interface ResultsOf {
  key: string
  name: string
  figures: { metric: string; text: string }[]
}

/** The results in `view` of what a line pays for. Those without a known figure are left out. */
export function resultsOf(
  { report, estimated }: ReportView,
  pays: PaysForView | null,
  activity: string | null
): ResultsOf[] {
  if (!report) return []
  const { directions, programmes } = treeRowsOf(report, undefined, estimated)
  const own = programmes.filter(({ programme }) => pays?.programmes.includes(programme))
  return [
    ...directions
      .filter(({ id }) => id === pays?.direction)
      .map(({ id, name, cells }) => ({
        key: `direction ${id}`,
        name,
        figures: textsOf(cells.map(({ figure }) => figure))
      })),
    ...own.map(({ programme, name, cells }) => ({
      key: `programme ${programme}`,
      name,
      figures: textsOf(cells.map(({ figure }) => figure))
    })),
    ...report.activities
      .filter(({ id }) => id === activity)
      .map(({ id, name, figures }) => ({
        key: `activity ${id}`,
        name: msg('budget-activity', name),
        figures: textsOf(figures)
      }))
  ].filter(({ figures }) => figures.length)
}

function textsOf(figures: FigureData[]): ResultsOf['figures'] {
  return figures
    .filter(({ value }) => value !== null)
    .map((figure) => ({ metric: figure.metric, text: `${metricText(figure.metric)}: ${figureWords(figure)}` }))
}
