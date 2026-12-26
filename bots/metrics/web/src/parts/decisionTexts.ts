import type {
  CardView,
  ComparedView,
  DecisionRule,
  EditorList,
  FoundKind,
  FoundView,
  Verdict
} from '../api/types'
import { dayText, listText, numberText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import type { Said } from '../state/useDecisions'
import { valueText } from './reportTexts'

/** What was found of a new editor, that with a day or without one. */
const found: Record<Exclude<FoundKind, 'works'>, MessageKey> = {
  registered: 'found-registered',
  'registered-unknown': 'found-registered-unknown',
  'registered-long-ago': 'found-registered-long-ago',
  'registered-elsewhere': 'found-registered-elsewhere',
  unified: 'found-unified',
  'unified-unknown': 'found-unified-unknown',
  edited: 'found-edited',
  'not-edited': 'found-not-edited',
  'edited-unknown': 'found-edited-unknown'
}

/** What a named editor lacks, by the bot's word for it. */
const named: Record<string, MessageKey> = {
  'any-edit': 'named-no-edit',
  'works-edit': 'named-no-work',
  'works-bot': 'named-bot'
}

/** Why a person is asked about the account of `card`, each reason once. */
export function whyAsked({ rule, compared }: CardView): string[] {
  if (rule === 'new') return [msg('differs-new'), ...compared.flatMap(newBy)].filter(isFirst)
  return compared.map((one) => msg(whyKey(rule, one))).filter(isFirst)
}

/** What each of two values says of a new editor. An account that is not new may be one of which it
 * is not known, so the text says no more than what counts. */
function newBy({ value, compare, byValue, byCompare }: ComparedView): string[] {
  const ways: [string, boolean][] = [
    [value, byValue],
    [compare, byCompare]
  ]
  return ways
    .map(([way, isNew]) => ({ words: valueText('new', way), way, isNew }))
    .filter(({ words, way }) => words !== way)
    .map(({ words, isNew }) => msg(isNew ? 'new-when' : 'new-not-when', words))
}

function whyKey(
  rule: Exclude<DecisionRule, 'new'>,
  { value, compare, byValue }: ComparedView
): MessageKey {
  switch (rule) {
    case 'photo-person':
      return (byValue ? value : compare) === 'uploader' ? 'differs-uploader' : 'differs-author'
    case 'improved':
      return byValue ? 'differs-improved-first' : 'differs-improved-second'
    // Whoever counts by a source counts by the hashtag too, so it differs in one way only.
    case 'tagged':
      return 'differs-tagged'
    case 'named':
      return keyIn(named, compare) ?? 'named-no-edit'
  }
}

/** What the figures have of an account on which nobody decided. */
export function countsNow({ rule, compared }: CardView): string {
  const isCounted = compared[0]?.byValue === true
  if (rule === 'new') return msg(isCounted ? 'counts-now-new' : 'counts-now-new-not')
  return msg(isCounted ? 'counts-now' : 'counts-now-not')
}

/** The works of a rule, by what they are. */
const evidence: Partial<Record<DecisionRule, MessageKey>> = {
  'photo-person': 'evidence-photo-person',
  improved: 'evidence-improved',
  tagged: 'evidence-tagged'
}

/** What the bot found of the account, each once, in the language of the page. */
export function foundTexts({ rule, compared }: CardView): string[] {
  return compared.flatMap((one) => one.found.map((of) => foundText(rule, of))).filter(isFirst)
}

function foundText(rule: DecisionRule, { kind, date, works, more }: FoundView): string {
  if (kind !== 'works') return msg(found[kind], date === null ? '' : dayText(date))
  const names = more ? msg('found-more', works, numberText(more)) : works
  return msg(evidence[rule] ?? 'evidence-photo-person', names)
}

/** What the bot wrote of the account and the page has no words for, in English. */
export function ownWords({ compared }: CardView): string[] {
  return compared
    .filter((one) => !one.found.length && one.detail !== '')
    .map(({ detail }) => detail)
    .filter(isFirst)
}

/** The rule by which an account counts now, and each compared with it. */
export function rulesTexts({ rule, compared }: CardView): string[] {
  const isNew = rule === 'new'
  return [
    msg(isNew ? 'details-rule-new' : 'details-rule', valueText(rule, compared[0]?.value ?? '')),
    ...compared.map(({ compare }) =>
      msg(isNew ? 'details-compared-new' : 'details-compared', valueText(rule, compare))
    )
  ]
}

/** What a decision to leave the account out does not touch; nothing to say of who is new. */
export function limitText(rule: DecisionRule): string {
  if (rule === 'new') return ''
  return msg(rule === 'tagged' ? 'details-still-editor-tagged' : 'details-still-editor')
}

/** The name of an activity, or that nothing tells it. */
export function activityText(
  { activity, activityName }: Pick<CardView, 'activity' | 'activityName'>
): string {
  return activityName ?? msg('activity-unknown', activity)
}

/** What a decision does to the figures. */
export function verdictText(rule: DecisionRule, verdict: Verdict): string {
  if (rule === 'new') return msg(verdict === 'count' ? 'decide-count-new' : 'decide-leave-out-new')
  return msg(verdict === 'count' ? 'decide-count' : 'decide-leave-out')
}

/** What was said on a card, in a line; empty when nothing was. */
export function saidText(rule: DecisionRule, { verdict, reason }: Said): string {
  const told = [...(verdict ? [verdictText(rule, verdict)] : []), ...(reason ? [reason] : [])]
  return told.join(' · ')
}

/** Where to take the name of an editor off. */
export function takeOffText(lists: EditorList[]): string {
  if (!lists.length) return msg('named-take-off-unknown')
  return msg(
    'named-take-off',
    listText(lists.map(({ source, name, wiki }) => msg(`list-${source}`, name, wiki)))
  )
}

/** How many of so many cards wait for a decision. */
export function toDecideText(waiting: number, all: number): string {
  return waiting
    ? msg('group-to-decide', numberText(waiting), numberText(all))
    : msg('group-decided', numberText(all))
}

function keyIn(texts: Record<string, MessageKey>, id: string): MessageKey | undefined {
  return Object.hasOwn(texts, id) ? texts[id] : undefined
}

function isFirst(text: string, at: number, all: string[]): boolean {
  return all.indexOf(text) === at
}
