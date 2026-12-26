import type {
  ComparisonData,
  Failure,
  FigureData,
  Input,
  LacksView,
  Mark,
  PeopleCountAs,
  ReportFile
} from '../api/types'
import { numberText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'

/*
 * The words for what a report has as ids. An id without words here, as of a measure that a person
 * named, is shown as it is.
 */

/** What a measure of the bot is called and what it is. */
interface Measure {
  name: MessageKey
  hint: MessageKey
  /** What a grant's report form calls it, which is in English. */
  grant?: string
}

/**
 * The metrics in the order of their columns. No test can tell that a hint is true, so read it again
 * when you change what counts in the engine (`bots/metrics/core`):
 *
 * - everything of people: `Rules` (who is an editor), `Credits` (what an edit has to be), and
 *   `ActivityCount.people` with `People` (how they add up, typed numbers among them);
 * - `new_editors`: `Newcomers`, and `Register.badNewEditors` for a typed number;
 * - `organisers`, `partnerships`: `Metric` (only typed) and `Year.method` (the coefficients);
 * - `pages_created`, `pages_improved`: `Collector` (which of the two an article is) and `Year`'s
 *   `content` (the total); `pages_created` also `EditIndex.proofread`, as `pages_validated`;
 * - `pages`: `TargetMetric` (of targets alone) and `Year.pagesOf`;
 * - `files`: `Rules.result` and `Year`'s `content`;
 * - `objects`, `objects_first`: `ContestPage`, `ContestNumber`, and `Register.badObjects` for typed
 *   ones;
 * - `edits`: `Rules.result`; that it and `pages_validated` are in no total: `Year.isAdded`;
 * - `edits_with_sources`, `sources_added`: `Citations` and `Rules.addedSources`; in no total either.
 */
const metrics = {
  participants: {
    name: 'metric-participants',
    hint: 'hint-participants',
    grant: 'Number of all participants'
  },
  editors: {
    name: 'metric-editors',
    hint: 'hint-editors',
    grant: 'Number of all editors'
  },
  new_editors: {
    name: 'metric-new-editors',
    hint: 'hint-new-editors',
    grant: 'Number of new editors'
  },
  returning_editors: { name: 'metric-returning-editors', hint: 'hint-returning-editors' },
  non_editors: { name: 'metric-non-editors', hint: 'hint-non-editors' },
  organisers: {
    name: 'metric-organisers',
    hint: 'hint-organisers',
    grant: 'Number of all organizers'
  },
  partnerships: {
    name: 'metric-partnerships',
    hint: 'hint-partnerships',
    grant: 'Partnerships'
  },
  pages_created: { name: 'metric-pages-created', hint: 'hint-pages-created' },
  pages_improved: { name: 'metric-pages-improved', hint: 'hint-pages-improved' },
  pages: { name: 'metric-pages-together', hint: 'hint-pages-together' },
  pages_validated: { name: 'metric-pages-validated', hint: 'hint-pages-validated' },
  files: { name: 'metric-files', hint: 'hint-files' },
  objects: { name: 'metric-objects', hint: 'hint-objects' },
  objects_first: { name: 'metric-objects-first', hint: 'hint-objects-first' },
  edits: { name: 'metric-edits', hint: 'hint-edits' },
  edits_with_sources: { name: 'metric-edits-with-sources', hint: 'hint-edits-with-sources' },
  sources_added: { name: 'metric-sources-added', hint: 'hint-sources-added' }
} as const satisfies Record<string, Measure> & Record<PeopleCountAs, Measure>

/** The projects by their ids in metrics, as a wiki's address or the published form has them. */
const projects: Record<string, MessageKey> = {
  wikipedia: 'project-wikipedia',
  wikiquote: 'project-wikiquote',
  wikivoyage: 'project-wikivoyage',
  wikisource: 'project-wikisource',
  commons: 'project-commons',
  wikidata: 'project-wikidata',
  wiktionary: 'project-wiktionary',
  wikibooks: 'project-wikibooks',
  wikinews: 'project-wikinews',
  wikiversity: 'project-wikiversity',
  species: 'project-wikispecies',
  incubator: 'project-incubator',
  wikifunctions: 'project-wikifunctions',
  mediawiki: 'project-mediawiki',
  translatewiki: 'project-translatewiki'
}

const rules: Record<string, MessageKey> = {
  'photo-person': 'rule-photo-person',
  new: 'rule-new',
  improved: 'rule-improved',
  named: 'rule-named',
  tagged: 'rule-tagged',
  year: 'rule-year',
  'small-group': 'rule-small-group'
}

/** The values of rules, by the rule and the value; `:n` stands for a number other than 0. */
const values: Record<string, MessageKey> = {
  'photo-person uploader': 'value-uploader',
  'photo-person author': 'value-author',
  'new wiki:0': 'value-wiki',
  'new wiki:n': 'value-wiki-days',
  'new global:0': 'value-global',
  'new global:n': 'value-global-days',
  'new no-edits-before:0': 'value-no-edits',
  'new no-edits-before:n': 'value-no-edits-days',
  'improved added:n': 'value-added',
  'improved net:n': 'value-net',
  'improved edits:n': 'value-edits',
  'tagged tag': 'value-tag',
  'tagged source': 'value-source',
  'year end': 'value-year-end',
  'year start': 'value-year-start',
  'year days': 'value-year-days',
  'small-group n': 'value-small-group'
}

export const inputTexts: Record<Input, MessageKey> = {
  register: 'input-register',
  accounts: 'input-accounts',
  rules: 'input-rules',
  'not-people': 'input-not-people',
  programmes: 'input-programmes',
  directions: 'input-directions',
  targets: 'input-targets',
  decisions: 'input-decisions',
  zone: 'input-zone',
  language: 'input-language'
}

export const fileTexts: Record<ReportFile, MessageKey> = {
  'report.wiki': 'file-report',
  'totals.tsv': 'file-totals',
  'activity-figures.tsv': 'file-activities',
  'retention.tsv': 'file-retention',
  'notes.txt': 'file-notes'
}

/** What a failure means, with its name in brackets. */
export const failureTexts: Record<Failure, MessageKey> = {
  wiki: 'failed-on-wiki',
  other: 'failed-otherwise',
  skipped: 'reason-skipped',
  waiting: 'activity-waiting'
}

/** How many of its activities a report has, when a person left out something. */
export function partialText({ part: { counted, of } }: LacksView): string {
  return counted === of ? msg('partial-later-only') : msg('partial', counted, of)
}

/** What a partial report lacks, beside how many of its activities it has. */
export function partialMeans({ part: { counted, of }, laterEdits }: LacksView): string {
  return [
    ...(counted < of ? [msg('partial-means')] : []),
    ...(laterEdits ? [msg('partial-later')] : [])
  ].join(' ')
}

/** What a group of columns is called; partnerships are with organisations, not people. */
export function groupText({ kind, metrics }: { kind: MeasureKind; metrics: string[] }): string {
  if (kind === 'people' && metrics.includes('partnerships')) return msg('tab-people-partnerships')
  return msg(kind === 'other' ? 'other-measures' : `tab-${kind}`)
}

/** A mark that is shown as a word, or a word in the place of a number. */
export type MarkWord = Exclude<Mark, 'waiting'> | 'incomplete-yet' | 'not-known'

/** A word that stands for a number or beside it, and what it means. */
export const markTexts = {
  'not-known': { word: 'mark-not-known', means: 'mark-not-known-means' },
  incomplete: { word: 'mark-incomplete', means: 'mark-incomplete-means' },
  'incomplete-yet': { word: 'mark-incomplete', means: 'mark-incomplete-yet-means' },
  'so-far': { word: 'mark-so-far', means: 'mark-so-far-means' },
  'at-least': { word: 'mark-at-least', means: 'mark-at-least-means' },
  'at-most': { word: 'mark-at-most', means: 'mark-at-most-means' },
  'see-notes': { word: 'mark-see-notes', means: 'mark-see-notes-means' }
} as const satisfies Record<MarkWord, { word: MessageKey; means: MessageKey }>

/** The marks that say on which side of a number the true one is. */
export function isBound(mark: Mark): mark is 'at-least' | 'at-most' {
  return mark === 'at-least' || mark === 'at-most'
}

/** The words for `marks`: of what is still to be counted, that it is no failure. */
export function wordsOf(marks: (Mark | 'not-known')[]): MarkWord[] {
  const waits = marks.includes('waiting')
  return marks.flatMap((mark) => {
    if (mark === 'waiting') return []
    return mark === 'incomplete' && waits ? 'incomplete-yet' : mark
  })
}

/** Whether a number is not there only because nothing of it is counted yet. */
export function isToCome({ value, marks }: FigureData): boolean {
  return value === null && marks.includes('waiting')
}

/** A number with the words of its marks, for where these cannot be opened. */
export function figureWords(figure: FigureData): string {
  if (isToCome(figure)) return msg('activity-waiting')
  const { value, marks } = figure
  const words = (of: Mark[]): string[] => wordsOf(of).map((word) => msg(markTexts[word].word))
  const number = value === null ? msg('mark-not-known') : numberText(value)
  const after = words(marks.filter((mark) => !isBound(mark)))
  const beside = after.length ? [`(${after.join(', ')})`] : []
  return [...words(marks.filter(isBound)), number, ...beside].join(' ')
}

/** A metric by its id, such as `files` or `pages_created:wikipedia`. */
export function metricText(id: string): string {
  const measure = measureOf(id)
  if (!measure) return id
  const project = id.split(':')[1]
  if (project === undefined) return msg(measure.name)
  const known = keyOf(projects, project)
  return msg(measure.name, known ? msg(known) : project)
}

/** What a metric is, by its id, and what a grant calls it; nothing for one without words here. */
export function measureHint(id: string): { text: string; grant?: string } | undefined {
  const measure = measureOf(id)
  return measure && { text: msg(measure.hint), grant: measure.grant }
}

/** The measure of an id; pages are always of a project, and nothing else is. */
function measureOf(id: string): Measure | undefined {
  const [metric = '', project] = id.split(':')
  const measure = keyOf<Measure>(metrics, metric)
  const isOfProject = measure?.name.startsWith('metric-pages-') ?? false
  return isOfProject === (project !== undefined) ? measure : undefined
}

/** What a measure is of; `other` for one of the register's own, of which only the affiliate knows. */
export type MeasureKind = 'people' | 'pages' | 'other'

const ofPeople = new Set([
  'participants',
  'editors',
  'new_editors',
  'returning_editors',
  'non_editors',
  'organisers',
  'partnerships'
])

export function kindOf(id: string): MeasureKind {
  if (ofPeople.has(id)) return 'people'
  return measureOf(id) ? 'pages' : 'other'
}

/** The metrics that some of `lists` have, each once, those with words first and in one order. */
export function metricsOf(lists: FigureData[][]): string[] {
  const order = Object.keys(metrics)
  const place = (id: string): number => {
    const at = order.indexOf(id.split(':')[0] ?? '')
    return at < 0 ? order.length : at
  }
  const ids = new Set(lists.flat().map((figure) => figure.metric))
  return [...ids].sort((one, other) => place(one) - place(other))
}

/** Whether another rule would give another number. */
export function isDifferent({ byValue, byCompare }: ComparisonData): boolean {
  return byValue !== byCompare
}

export function ruleText(rule: string): string {
  const key = keyOf(rules, rule)
  return key ? msg(key) : rule
}

/** What `value` of `rule` means, such as `wiki:2` of `new`. */
export function valueText(rule: string, value: string): string {
  const number = /\d+$/.exec(value)?.[0]
  const plain = keyOf(values, `${rule} ${value}`)
  if (plain) return msg(plain)
  const counted = keyOf(values, `${rule} ${value.replace(/\d+$/, 'n')}`)
  return counted && number !== undefined
    ? msg(counted, numberText(number), Number(number))
    : value
}

function keyOf<T = MessageKey>(texts: Record<string, T>, id: string): T | undefined {
  return Object.hasOwn(texts, id) ? texts[id] : undefined
}
