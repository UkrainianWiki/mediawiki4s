import type {
  ExplainedView,
  FindingKind,
  PublishedFigureView,
  PublishedFindingView,
  PublishedSumView
} from '../api/types'

/** What a card is about: the report alone, the report beside the count, or a target to be added. */
export type FindingGroup = 'report' | 'count' | 'targets'

/** What a person looks at and explains as one: the findings that have one cause. */
export interface FindingCard {
  /** Tells one card from another, also when the figures change. */
  key: string
  group: FindingGroup
  /** What the card tells: one finding, one for each measure of the same rows, or of the same people. */
  findings: PublishedFindingView[]
  /** Findings of the count that follow from those of the card, as their figures show. */
  also: PublishedFindingView[]
  small: boolean
}

export interface ExplainedCard {
  reason: string
  card: FindingCard
}

const ofCount: readonly FindingKind[] = ['counted', 'only-published', 'only-counted']
const ofRows: readonly FindingKind[] = ['rows-left-out', 'rows-taken-away', 'target-sum']
const ofPeople = ['editors', 'participants']

/**
 * `findings` as cards, in their order. Those of the rows that a total lacks are one card for all
 * measures of the same rows; what the count finds for the direction or the year goes with them when
 * it differs by the same number, and so do the editors with the participants of a programme. Nothing
 * else is joined, since then no figure shows that the cause is one.
 */
export function cardsOf(
  findings: PublishedFindingView[],
  figures: PublishedFigureView[]
): FindingCard[] {
  const cards = new Map<string, FindingCard>()
  const others: PublishedFindingView[] = []
  for (const finding of findings) {
    const cause = causeOf(finding)
    if (cause === undefined) others.push(finding)
    else put(cards, `cause ${cause}`, finding)
  }
  const causes = [...cards.values()].filter(({ findings: [first] }) => isOfRows(first!))
  for (const finding of others) {
    const from = sourceOf(finding, causes, figures)
    if (from) from.also.push(finding)
    else put(cards, freeKey(cards, `one ${finding.key}`), finding)
  }
  const placeOf = ({ findings: [first] }: FindingCard): number => findings.indexOf(first!)
  return [...cards.values()].sort((one, other) => placeOf(one) - placeOf(other))
}

/** The same of explained findings: only those with one reason are a card. */
export function explainedCardsOf(
  explained: ExplainedView[],
  figures: PublishedFigureView[]
): ExplainedCard[] {
  return [...new Set(explained.map(({ reason }) => reason))].flatMap((reason) => {
    const own = explained.filter((one) => one.reason === reason).map(({ finding }) => finding)
    return cardsOf(own, figures).map((card) => ({ reason, card }))
  })
}

/** The tab of the spreadsheet that a cell such as `2025 Results!B2` is in; none for a page. */
export function tabOf(place: string | null): string | null {
  return place === null ? null : (/^(.*)![A-Z]+\d+$/s.exec(place)?.[1] ?? null)
}

/** `key`, or another after it when that is taken: two findings may have one. */
function freeKey(cards: Map<string, FindingCard>, key: string): string {
  return cards.has(key) ? freeKey(cards, `${key} +`) : key
}

function put(
  cards: Map<string, FindingCard>,
  key: string,
  finding: PublishedFindingView
): void {
  const card = cards.get(key)
  if (!card) {
    cards.set(key, {
      key,
      group: groupOf(finding),
      findings: [finding],
      also: [],
      small: finding.small
    })
    return
  }
  card.findings.push(finding)
  card.small &&= finding.small
}

function groupOf({ kind, counted }: PublishedFindingView): FindingGroup {
  if (kind === 'target-differs') return counted === null ? 'targets' : 'count'
  return ofCount.includes(kind) ? 'count' : 'report'
}

function isOfRows({ kind, names }: PublishedFindingView): boolean {
  return ofRows.includes(kind) && names.length > 0
}

/** What is the same in all findings of one cause; nothing for one that shares its cause with none. */
function causeOf(finding: PublishedFindingView): string | undefined {
  const { kind, part, level, name, direction, metric, names, place, remarks } = finding
  const at = [kind, part, level, name, direction, tabOf(place)]
  if (isOfRows(finding)) {
    const taken = remarks.filter((one) => one.kind === 'takes-away').flatMap((one) => one.names)
    return JSON.stringify([...at, names.map((one) => one.name).sort(), [...taken].sort()])
  }
  const isPeople = kind === 'counted' && level === 'programme' && ofPeople.includes(metric ?? '')
  const difference = differenceOf(finding)
  return isPeople && difference !== undefined ? JSON.stringify([...at, difference]) : undefined
}

/** How much more the other figure has. */
function differenceOf({ published, counted }: PublishedFindingView): number | undefined {
  return published === null || counted === null ? undefined : Number(counted) - Number(published)
}

/** The card of the rows from which `finding` follows: first by these rows alone, then by all. */
function sourceOf(
  finding: PublishedFindingView,
  causes: FindingCard[],
  figures: PublishedFigureView[]
): FindingCard | undefined {
  const { kind, level, name, part, metric } = finding
  const difference = differenceOf(finding)
  if (difference === undefined || !['counted', 'target-differs'].includes(kind)) return undefined
  if (level !== 'direction' && level !== 'year') return undefined
  const rows = causes.flatMap((card) =>
    card.findings
      .filter((one) => one.part === part && one.metric === metric)
      .filter((one) => level === 'year' || one.name === name)
      .map((of) => ({ card, of }))
  )
  // A total that takes a row away lacks twice as much as the row has.
  const named = ({ kind, names, remarks }: PublishedFindingView) =>
    kind === 'rows-taken-away' || remarks.some((one) => one.kind === 'takes-away')
      ? undefined
      : names.reduce((sum, { figure }) => sum + Number(figure), 0)
  return [named, differenceOf]
    .flatMap((lacks) => rows.filter(({ of }) => shows(of, lacks(of), difference, figures)))
    .at(0)?.card
}

/** Whether a total that `lacks` so many makes `difference`, as it is or as its direction has it. */
function shows(
  of: PublishedFindingView,
  lacks: number | undefined,
  difference: number,
  figures: PublishedFigureView[]
): boolean {
  if (lacks === undefined) return false
  if (lacks === difference) return true
  const sum = figures.find(
    ({ part, level, name, metric, sum }) =>
      sum !== null &&
      part === of.part &&
      level === 'direction' &&
      name === of.name &&
      metric === of.metric
  )?.sum
  if (!sum) return false
  const published = Number(of.published)
  return scaled(published + lacks, sum) - scaled(published, sum) === difference
}

/** As the engine has it (`Year.times`): multiplied, and rounded half up. */
function scaled(n: number, { times, roundedTo }: PublishedSumView): number {
  const to = roundedTo ?? 1
  // What a product of decimals lacks to its half must not round it down.
  const tiny = 1e-9
  return Math.round((n * (times ?? 1)) / to + tiny) * to
}
