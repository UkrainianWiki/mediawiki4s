import {
  notReadReasons,
  readReasons,
  type Long,
  type NamedFigure,
  type NotReadReason,
  type NotReadView,
  type PublishedFigureView,
  type PublishedFindingView,
  type PublishedSourceView,
  type PublishedView,
  type ReadProblemView,
  type ReadReason,
  type RemarkView
} from '../api/types'
import { decimalText, listText, numberText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import { groupedBy, linesOf, rowsOf, tabOf, type FindingCard } from './findingCards'
import { isAddress } from './links'
import { metricText } from './reportTexts'

/*
 * The words for what the published report was found to have. No sentence says who is right: the page
 * cannot know it.
 */

/** What a published name is called on the page. */
export interface PublishedWords {
  direction(name: string): string
}

/** The words for the names of `view`: a direction without one in the report has that of ours. */
export function wordsFor({
  figures,
  names
}: Pick<PublishedView, 'figures' | 'names'>): PublishedWords {
  const ours = new Map(names.ours.directions.map(({ id, name }) => [id, name]))
  const paired = new Map(
    figures
      .filter(({ level, ours }) => (level === 'direction' || level === 'rows') && ours?.length)
      .map((of) => [of.name, ours.get(of.ours![0]!)])
  )
  return {
    direction: (name) => (isByOrder(name) && paired.get(name)) || publishedDirection(name)
  }
}

/** A direction without a name in the report, as the bot calls it. */
const byOrder = /^direction (\d+)$/

/** Whether the report has no name for the direction, which the bot then calls by its order. */
export function isByOrder(direction: string): boolean {
  return byOrder.test(direction)
}

/** The name of a direction as the report has it, also of one that is matched with one of ours. */
export function publishedDirection(name: string): string {
  const inOrder = byOrder.exec(name)?.[1]
  return inOrder === undefined ? name : msg('direction-by-order', inOrder)
}

/** Whose a published figure is. */
export function whoseText(
  { level, name }: { level: PublishedFigureView['level']; name: string | null },
  words: PublishedWords
): string {
  if (level === 'year' || !name) return msg('whole-year')
  return level === 'programme' ? name : words.direction(name)
}

export function headingOf({ findings }: FindingCard, words: PublishedWords): string {
  const [first] = findings
  const whose = ownerText(first!, words)
  const isOfOne = findings.every(({ metric }) => metric === first!.metric)
  if (!isOfOne || first!.metric === null) return whose
  const measure = metricText(first!.metric)
  return msg(
    'finding-of',
    whose,
    first!.part === 'target' ? msg('figure-is-target', measure) : measure
  )
}

/** Whose the figure of a finding is; one of several programmes has no name of its own. */
export function ownerText(finding: PublishedFindingView, words: PublishedWords): string {
  const { level, name, names } = finding
  if (level !== 'programme' || name !== null || !names.length) return whoseText(finding, words)
  return names.length === 1
    ? names[0]!.name
    : msg('finding-programmes', names.length, numberText(names.length))
}

/** Whether the figures of a card stand in a table: one line for each total that lacks its rows. */
export function hasTable({ findings: [first, ...others] }: FindingCard): boolean {
  return others.length > 0 && first!.kind !== 'counted'
}

/** What a card says, one sentence or a few; nothing when its remarks or its line say all. */
export function sentencesOf(card: FindingCard, words: PublishedWords): string[] {
  const [first, ...others] = card.findings
  if (hasTable(card)) return rowsSentences(card.findings, words)
  if (!others.length) return sentencesOfOne(first!, words)
  return card.findings.map(({ metric, published, counted }) =>
    msg('finding-counted-of', metricText(metric ?? ''), numberOf(published), numberOf(counted))
  )
}

function sentencesOfOne(finding: PublishedFindingView, words: PublishedWords): string[] {
  const { kind, metric, published, counted, names } = finding
  const one = numberOf(published)
  const other = numberOf(counted)
  const ofMeasures = names.map(({ name, figure }) => measured(metricText(name), figure))
  const isWhole = metric === null
  switch (kind) {
    case 'rows-left-out':
    case 'rows-taken-away':
    case 'target-sum':
    case 'sum-differs':
      return [...rowsSentences([finding], words), msg('finding-sum', one, other)]
    case 'coefficient':
      return [msg('finding-coefficient', one, other)]
    case 'page-and-sheet':
      return [msg('finding-page-and-sheet', one, other)]
    case 'people-parts':
      return names.length === 1 && Number(counted) > Number(published)
        ? [msg('finding-part-larger', one, listText(ofMeasures))]
        : [msg('finding-parts', one, other, listText(ofMeasures))]
    case 'counted':
      return isWhole ? [] : [msg('finding-counted', one, other)]
    case 'only-published':
      if (!isWhole) return [msg('finding-only-published', one)]
      return [
        names.length
          ? msg('finding-programme-published', listText(ofMeasures))
          : msg('finding-programme-published-bare')
      ]
    case 'only-counted':
      if (!isWhole) return [msg('finding-only-counted', other)]
      return [
        names.length
          ? msg('finding-programme-counted', listText(ofMeasures))
          : msg('finding-programme-counted-bare')
      ]
    case 'target-differs':
      return counted === null ? [] : [msg('finding-target', one, other)]
    default:
      return [msg('finding-differs', one, other)]
  }
}

/** Which rows the totals of `findings`, the same of each, leave out and which they take away. */
function rowsSentences(findings: PublishedFindingView[], words: PublishedWords): string[] {
  const isYear = findings[0]!.level === 'year'
  const say = (key: MessageKey, of: NamedFigure[]): string[] => {
    const names = [...new Set(of.map(({ name }) => name))]
    return names.length ? [msg(key, quotedText(names, isYear, words), names.length)] : []
  }
  const rows = findings.map(rowsOf)
  return [
    ...say(
      isYear ? 'finding-left-out-year' : 'finding-left-out',
      rows.flatMap(({ left }) => left)
    ),
    ...say(
      isYear ? 'finding-taken-away-year' : 'finding-taken-away',
      rows.flatMap(({ taken }) => taken)
    )
  ]
}

function quotedText(names: string[], isYear: boolean, words: PublishedWords): string {
  return listText(names.map((name) => msg('quoted', isYear ? words.direction(name) : name)))
}

/**
 * What is to be known beside the sentence and the table; of some of the measures of a card with
 * their names, and of some of its rows with theirs.
 */
export function remarksOf(card: FindingCard, words: PublishedWords): string[] {
  const { findings } = card
  const metrics = new Set(findings.map(({ metric }) => metric))
  const only = (own: Set<string | null>, text: string): string =>
    own.size === metrics.size
      ? text
      : msg('remark-of', listText([...own].map((metric) => metricText(metric ?? ''))), text)

  const rowsText = ({ level, names }: PublishedFindingView): string =>
    quotedText(names.map(({ name }) => name).sort(), level === 'year', words)
  const isOfRows = hasTable(card) && new Set(findings.map(rowsText)).size > 1
  const said = findings.flatMap((one) =>
    [...one.remarks.flatMap((of) => remarkText(of, one)), ...owners(one)].map((text) => ({
      metric: one.metric,
      text: isOfRows ? msg('remark-of', rowsText(one), text) : text
    }))
  )
  const lines = hasTable(card) ? linesOf(card) : []
  const lacking = lines.filter(({ addsUp }) => !addsUp)
  return [
    ...[...groupedBy(said, ({ text }) => text)].map(([text, of]) =>
      only(new Set(of.map(({ metric }) => metric)), text)
    ),
    ...(lines.some(({ rows }) => rows.some(({ times }) => times > 1)) ? [msg('remark-twice')] : []),
    ...(lacking.length
      ? [only(new Set(lacking.map(({ metric }) => metric)), msg('remark-rows-not-all'))]
      : [])
  ]
}

/** Nothing for one that the sentence has, or that the page does not know. */
function remarkText(remark: RemarkView, { names: rows }: PublishedFindingView): string[] {
  const { kind, names, n, published, ours, metric, mark } = remark
  const number = numberOf(n)
  switch (kind) {
    case 'several':
      return [msg('remark-several')]
    case 'taken-for':
      return [msg('remark-taken-for', listText(names.map(metricText)), rows.length)]
    case 'nowhere-else':
      return [msg('remark-nowhere-else')]
    case 'coefficients':
      return [msg('remark-coefficients', decimalText(`${published}`), decimalText(`${ours}`))]
    case 'rounding':
      return [msg('remark-rounding', numberText(published ?? 1), numberText(ours ?? 1))]
    case 'under-others':
      return [msg('under-others', number, listText(names), names.length)]
    case 'once-in-year':
      return [msg('remark-once-in-year', number)]
    case 'bounded':
      return [msg(mark === 'at-most' ? 'remark-at-most' : 'remark-at-least')]
    case 'see-notes':
      return [msg('remark-see-notes')]
    case 'in-other-years':
      return [msg('remark-in-other-years', listText(names))]
    case 'target-alone':
      return [msg('remark-target-alone', metricText(metric ?? ''), number)]
    case 'not-compared':
      return [msg('remark-not-compared', pluralOf(n), number)]
    default:
      return []
  }
}

/** The programmes that have what a finding is of, where no remark names them. */
function owners({ kind, name, namesAre, names, remarks }: PublishedFindingView): string[] {
  if (kind === 'target-differs' && name === null && names.length > 1) {
    return [msg('finding-target-programmes', programmesText(names))]
  }
  if (kind !== 'counted' || namesAre !== 'ours' || !names.length) return []
  if (remarks.some((one) => one.kind === 'under-others')) return []
  return [msg('remark-programmes', programmesText(names))]
}

/** A target that the project's file lacks, in one line. */
export function targetLine(finding: PublishedFindingView, words: PublishedWords): string {
  const { metric, published } = finding
  const whose = ownerText(finding, words)
  return msg('finding-target-line', metricText(metric ?? ''), whose, numberOf(published))
}

/** Programmes, each with its figure. */
export function programmesText(names: NamedFigure[]): string {
  return listText(names.map(({ name, figure }) => measured(name, figure)))
}

export function commentsOf({ findings }: FindingCard): string[] {
  return [...new Set(findings.flatMap(({ comments }) => comments))]
}

/** Why something was not read, in the bot's own words when the page has none for it. */
export function reasonText({
  reason,
  values,
  text
}: Pick<NotReadView | ReadProblemView, 'reason' | 'values' | 'text'>): string {
  const known: readonly (NotReadReason | ReadReason)[] = [...notReadReasons, ...readReasons]
  if (!known.includes(reason)) return text
  const shown =
    reason === 'by-order'
      ? values.map((names) =>
          names.replace(/\bdirection (\d+)\b/g, (_, n: string) => msg('direction-by-order', n))
        )
      : values
  return msg(`not-read-${reason}`, ...shown)
}

/** Something that was not read, after its place. */
export function notReadText(one: NotReadView): string {
  return msg('not-read-line', placeText(one.place), reasonText(one))
}

const places: Record<string, MessageKey> = {
  Spreadsheet: 'place-spreadsheet',
  'The workbook': 'place-workbook',
  Headings: 'place-headings'
}

/** A place as the page calls it: those that the bot names itself are in English. */
export function placeText(place: string): string {
  if (Object.hasOwn(places, place)) return msg(places[place]!)
  const headings = /^(.*): headings$/s.exec(place)?.[1]
  if (headings !== undefined) return msg('place-headings-of', headings)
  const tab = tabOf(place)
  return tab === null ? place : msg('place-cell', tab, place.slice(tab.length + 1))
}

/** A place with the address where a browser shows it, when one of `sources` has it. */
export function placeLink(
  place: string,
  sources: PublishedSourceView[]
): { name: string; address?: string } {
  const name = placeText(place)
  const tab = tabOf(place)
  const source = sources.find((one) =>
    tab === null ? one.kind === 'page' : one.kind === 'tab' && one.name === tab
  )
  const address = source?.address
  if (!address || !isAddress(address)) return { name }
  if (tab === null) return { name, address }
  const cell = `range=${place.slice(tab.length + 1)}`
  return { name, address: `${address}${address.includes('#') ? '&' : '#'}${cell}` }
}

export function numberOf(value: Long | null): string {
  return value === null ? msg('figure-none') : numberText(value)
}

/** A number by which a text takes its plural; it is written beside by `numberOf`. */
export function pluralOf(value: Long | null): number {
  return Number(value ?? 0)
}

function measured(name: string, figure: Long): string {
  return msg('metric-number', name, numberText(figure))
}
