import type { Long, PublishedFigureView, PublishedFindingView, PublishedSumView } from '../api/types'
import { nameKey } from '../state/publishedName'
import { differenceOf, rowsOf, sumOf, tabOf, type FindingCard } from './findingCards'

/*
 * Which difference of the count follows from the rows that a total lacks. An equal number does not
 * show that: the figures have to show that the one total is made of the other.
 */

/**
 * The card among `causes` from which `finding` follows: its figure is made of the total of that card
 * and of no other total that lacks rows, and differs from the count by what those rows make of it.
 */
export function sourceOf(
  finding: PublishedFindingView,
  causes: FindingCard[],
  figures: PublishedFigureView[]
): FindingCard | undefined {
  const { kind, level, part, metric } = finding
  const difference = differenceOf(finding)
  if (difference === undefined || !['counted', 'target-differs'].includes(kind)) return undefined
  if (level !== 'direction' && level !== 'year') return undefined
  const own = figuresIn(finding, figures)
  const found = causes.flatMap((card) =>
    card.findings
      .filter((of) => of.part === part && of.metric === metric)
      .flatMap((of) => own.map((total) => ({ card, changes: changesOf(total, of, figures) })))
      .filter(({ changes }) => changes.length)
  )
  if (new Set(found.map(({ card }) => card)).size !== 1) return undefined
  return found.find(({ changes }) => changes.includes(difference))?.card
}

function figuresIn(
  { figures: ids }: PublishedFindingView,
  figures: PublishedFigureView[]
): PublishedFigureView[] {
  return figures.filter(({ id }) => ids.includes(id))
}

/**
 * By how much `total` changes with the rows of `of` added: with these alone, or with all that the
 * total of `of` lacks. None where the figures do not show that it is made of that one.
 */
function changesOf(
  total: PublishedFigureView,
  of: PublishedFindingView,
  figures: PublishedFigureView[]
): number[] {
  const { left, taken } = rowsOf(of)
  return figuresIn(of, figures).flatMap((lacking) => {
    // A total that takes a row away may lack twice as much as the row has, and one with a
    // coefficient less than its rows have.
    const isPlain = !taken.length && !isScaled(lacking.sum)
    const lacks = [differenceOf(of), isPlain ? sumOf(left) : undefined]
    const names = left.map(({ name }) => nameKey(name))
    return lacks.flatMap((n) => {
      const change = n === undefined ? undefined : changeOf(total, { lacking, names, n }, figures)
      return change === undefined ? [] : [change]
    })
  })
}

/** A total that lacks `n`, the rows of these `names` among it. */
interface Lack {
  lacking: PublishedFigureView
  names: string[]
  n: number
}

function changeOf(
  total: PublishedFigureView,
  lack: Lack,
  figures: PublishedFigureView[]
): number | undefined {
  const { lacking, n } = lack
  if (total.id === lacking.id) return n
  if (total.level === lacking.level) return isCopy(total, lacking) ? n : undefined
  if (total.level === 'direction') return changeOfDirection(total, lack)
  return total.level === 'year' ? changeOfYear(total, lack, figures) : undefined
}

/** Whether `total` is `other` written once more, as the page has the number of a sheet. */
function isCopy(total: PublishedFigureView, other: PublishedFigureView): boolean {
  return (
    total.sum === null &&
    nameKey(total.name) === nameKey(other.name) &&
    Number(total.figure) === Number(other.figure)
  )
}

/** The same of a direction, which is made of the sum of its rows. */
function changeOfDirection(
  { name, figure, sum, place }: PublishedFigureView,
  { lacking, names, n }: Lack
): number | undefined {
  const rows = Number(lacking.figure)
  if (nameKey(name) !== nameKey(lacking.name) || tabOf(place) !== tabOf(lacking.place)) {
    return undefined
  }
  if (sum?.rows.some((row) => names.includes(nameKey(row)))) return undefined
  if (!isMade(figure, rows, sum)) return undefined
  return scaled(rows + n, sum) - scaled(rows, sum)
}

/** The same of the year, which is made of its directions. */
function changeOfYear(
  year: PublishedFigureView,
  lack: Lack,
  figures: PublishedFigureView[]
): number | undefined {
  const { lacking } = lack
  const isAlike = ({ part, metric }: PublishedFigureView): boolean =>
    part === year.part && metric === year.metric
  const directions = figures.filter(
    (one) => one.level === 'direction' && isAlike(one) && tabOf(one.place) === tabOf(lacking.place)
  )
  const own = directions.filter(({ name }) => nameKey(name) === nameKey(lacking.name))
  const change = own.length === 1 ? changeOf(own[0]!, lack, figures) : undefined
  if (change === undefined) return undefined
  // The page has the number alone, whose formula is in the sheet.
  const isOfYear = (one: PublishedFigureView): boolean => one.level === 'year' && isAlike(one)
  const sum = year.sum ?? figures.find((one) => isOfYear(one) && isCopy(year, one) && one.sum)?.sum
  const timesOf = ({ name }: PublishedFigureView): number =>
    sum ? timesIn(sum.rows, name) - timesIn(sum.without, name) : 1
  const made = directions.reduce((all, one) => all + timesOf(one) * Number(one.figure), 0)
  if (timesOf(own[0]!) !== 1 || !isMade(year.figure, made, sum ?? null)) return undefined
  return scaled(made + change, sum ?? null) - scaled(made, sum ?? null)
}

function timesIn(names: string[], name: string): number {
  return names.filter((one) => nameKey(one) === nameKey(name)).length
}

function isScaled(sum: PublishedSumView | null): boolean {
  return sum !== null && (sum.times !== null || sum.roundedTo !== null)
}

/** As the engine has it (`SumFindings.isMade`): what is not rounded is shown in whole numbers. */
function isMade(figure: Long, n: number, sum: PublishedSumView | null): boolean {
  if (sum?.roundedTo != null) return scaled(n, sum) === Number(figure)
  return Math.abs(n * (sum?.times ?? 1) - Number(figure)) < 1
}

/** As the engine has it (`Year.times`): multiplied, and rounded half up. */
function scaled(n: number, sum: PublishedSumView | null): number {
  const to = sum?.roundedTo ?? 1
  // What a product of decimals lacks to its half must not round it down.
  const tiny = 1e-9
  return Math.round((n * (sum?.times ?? 1)) / to + tiny) * to
}
