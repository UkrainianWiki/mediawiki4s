import type { CardView, ComparedView, DecisionRule, EditorList, Verdict } from '../api/types'
import { listText, numberText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import type { Said } from '../state/useDecisions'

/** Why somebody is asked about a new editor: by what the account is new, then by what it is not. */
const newness: Record<string, MessageKey> = {
  'wiki global': 'differs-wiki-global',
  'wiki no-edits-before': 'differs-wiki-no-edits',
  'global wiki': 'differs-global-wiki',
  'global no-edits-before': 'differs-global-no-edits',
  'no-edits-before wiki': 'differs-no-edits-wiki',
  'no-edits-before global': 'differs-no-edits-global'
}

/** What a named editor lacks, by the bot's word for it. */
const named: Record<string, MessageKey> = {
  'any-edit': 'named-no-edit',
  'works-edit': 'named-no-work',
  'works-bot': 'named-bot'
}

/** Why a person is asked about the account of `card`, each reason once. */
export function whyAsked({ rule, compared }: CardView): string[] {
  return [...new Set(compared.map((one) => msg(whyKey(rule, one))))]
}

function whyKey(rule: DecisionRule, one: ComparedView): MessageKey {
  const { value, compare, byValue } = one
  switch (rule) {
    case 'photo-person':
      return (byValue ? value : compare) === 'uploader' ? 'differs-uploader' : 'differs-author'
    case 'new': {
      const kinds = [value, compare].map((text) => text.split(':')[0] ?? '')
      const [met, unmet] = byValue ? kinds : kinds.toReversed()
      if (met === unmet) return 'differs-days'
      return keyIn(newness, `${met} ${unmet}`) ?? 'differs-other'
    }
    case 'improved':
      return byValue ? 'differs-improved-first' : 'differs-improved-second'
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

/** What the bot found of the account, each once: names of works, or a text in English. */
export function evidenceOf({ compared }: CardView): string[] {
  return [...new Set(compared.map(({ detail }) => detail))].filter((detail) => detail !== '')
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
