import type { FigureData, Input, Mark, PeopleCountAs, ReportFile } from '../api/types'
import { numberText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'

/*
 * The words for what a report has as ids. An id without words here, as of a measure that a person
 * named, is shown as it is.
 */

/** The metrics in the order of their columns. */
const metrics = {
  participants: 'metric-participants',
  editors: 'metric-editors',
  new_editors: 'metric-new-editors',
  returning_editors: 'metric-returning-editors',
  non_editors: 'metric-non-editors',
  organisers: 'metric-organisers',
  partnerships: 'metric-partnerships',
  pages_created: 'metric-pages-created',
  pages_improved: 'metric-pages-improved',
  pages_validated: 'metric-pages-validated',
  files: 'metric-files',
  objects: 'metric-objects',
  objects_first: 'metric-objects-first',
  edits: 'metric-edits'
} as const satisfies Record<string, MessageKey> & Record<PeopleCountAs, MessageKey>

const projects: Record<string, MessageKey> = {
  wikipedia: 'project-wikipedia',
  wikiquote: 'project-wikiquote',
  wikivoyage: 'project-wikivoyage',
  wikisource: 'project-wikisource'
}

const rules: Record<string, MessageKey> = {
  'photo-person': 'rule-photo-person',
  new: 'rule-new',
  improved: 'rule-improved',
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

/** A word that stands for a number or beside it, and what it means. */
export const markTexts = {
  'not-known': { word: 'mark-not-known', means: 'mark-not-known-means' },
  incomplete: { word: 'mark-incomplete', means: 'mark-incomplete-means' },
  'so-far': { word: 'mark-so-far', means: 'mark-so-far-means' },
  'at-least': { word: 'mark-at-least', means: 'mark-at-least-means' },
  'at-most': { word: 'mark-at-most', means: 'mark-at-most-means' },
  'see-notes': { word: 'mark-see-notes', means: 'mark-see-notes-means' }
} as const satisfies Record<Mark | 'not-known', { word: MessageKey; means: MessageKey }>

/** The marks that say on which side of a number the true one is. */
export function isBound(mark: Mark): boolean {
  return mark === 'at-least' || mark === 'at-most'
}

/** A metric by its id, such as `files` or `pages_created:wikipedia`. */
export function metricText(id: string): string {
  const [metric = '', project] = id.split(':')
  const key = keyOf(metrics, metric)
  if (!key || (project === undefined) === key.startsWith('metric-pages-')) return id
  if (project === undefined) return msg(key)
  const known = keyOf(projects, project)
  return msg(key, known ? msg(known) : project)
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

/** How `SafeError` names a failure, perhaps after the wiki it was on: `HttpError(503)`. */
const failure = /^(on \S+: )?([A-Za-z]\w*)(\(.*\))?$/

/** The failures of reading a wiki, by the names of their classes. */
const ofAWiki = [
  'ApiError',
  'ConnectException',
  'DecodeError',
  'HttpError',
  'NotAWikimediaWiki',
  'NotHttps',
  'ReadException',
  'RetriesExhausted',
  'TimeoutException'
]

/** What says what `why` means, when it is the name of a failure and no sentence. */
export function failureText(why: string): MessageKey | undefined {
  const [, onWiki, name] = failure.exec(why) ?? []
  if (name === undefined) return undefined
  return onWiki || ofAWiki.includes(name) ? 'failed-on-wiki' : 'failed-otherwise'
}

function keyOf(texts: Record<string, MessageKey>, id: string): MessageKey | undefined {
  return Object.hasOwn(texts, id) ? texts[id] : undefined
}
