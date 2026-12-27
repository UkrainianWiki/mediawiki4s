import type { OursView, PublishedFigureView, PublishedNameLists, PublishedView } from '../api/types'
import { msg } from '../i18n/messages'
import { keyOfName, nameKey, type PublishedName } from '../state/publishedName'
import { isByOrder } from './findingTexts'
import { tabOf } from './findingCards'

/*
 * The names of the published report that are not among the project's: where they stand, and which of
 * the project's a person may mean.
 */

/** Stands among chosen ids for none of the project's, as in the file of the matches. */
export const noneOfOurs = '-'

/** By what the row of a name is found on the page: of a match that a person made, or of any other. */
export function rowKey(year: number, name: PublishedName, isMade: boolean): string {
  return `${year} ${isMade ? 'made' : 'open'} ${keyOfName(name)}`
}

type Known = Pick<PublishedView, 'figures' | 'names'>

/** `lists` as names, the directions first. */
export function namesOf({ programmes, directions }: PublishedNameLists): PublishedName[] {
  return [
    ...directions.map((name): PublishedName => ({ kind: 'direction', name, direction: null })),
    ...programmes.map((one): PublishedName => ({ kind: 'programme', ...one }))
  ]
}

/**
 * The names without a match in the order of the report. A direction in which such a programme stands
 * comes before all others, since an equal name is found by it.
 */
export function waitingOf(view: Known): PublishedName[] {
  const names = namesOf(view.names.unpaired)
  const within = new Set(
    view.names.unpaired.programmes.map(({ direction }) => direction && nameKey(direction))
  )
  const placed = names.map((name) => {
    const [first] = figuresOf(view, name)
    return {
      name,
      isFirst: name.kind === 'direction' && within.has(nameKey(name.name)),
      at: first ? view.figures.indexOf(first) : view.figures.length
    }
  })
  return placed
    .sort((one, other) => Number(other.isFirst) - Number(one.isFirst) || one.at - other.at)
    .map(({ name }) => name)
}

/** The published figures under `name`. */
export function figuresOf(
  { figures }: Pick<PublishedView, 'figures'>,
  { kind, name, direction }: PublishedName
): PublishedFigureView[] {
  const key = nameKey(name)
  const within = direction === null ? null : nameKey(direction)
  return figures.filter((one) => {
    if (nameKey(one.name) !== key) return false
    if (kind === 'direction') return one.level === 'direction' || one.level === 'rows'
    const isWithin = within === null || nameKey(one.direction ?? '') === within
    return one.level === 'programme' && isWithin
  })
}

/** The first place of `name` in each of its rows in the sheets, and in the page. */
export function namePlaces(view: Pick<PublishedView, 'figures'>, name: PublishedName): string[] {
  const places = new Map<string | null, string>()
  for (const { place } of figuresOf(view, name)) {
    const row = tabOf(place) === null ? null : place.replace(/![A-Z]+(\d+)$/, '!$1')
    if (!places.has(row)) places.set(row, place)
  }
  return [...places.values()]
}

/** The ids of the project's that `name` is matched with now; none for a name without a match. */
export function matchedOf(view: Known, name: PublishedName): string[] | undefined {
  const key = keyOfName(name)
  if (namesOf(view.names.unpaired).some((one) => keyOfName(one) === key)) return undefined
  return figuresOf(view, name).find(({ ours }) => ours !== null)?.ours ?? undefined
}

/** The published names of the programmes of a direction, each once. */
export function rowsUnder({ figures }: Pick<PublishedView, 'figures'>, direction: string): string[] {
  const key = nameKey(direction)
  const rows = figures.filter(
    (one) => one.level === 'programme' && nameKey(one.direction ?? '') === key
  )
  return [...new Map(rows.map(({ name }) => [nameKey(name), name])).values()]
}

/**
 * What tells a person which direction is meant by one that the report does not name: the rows under
 * it, in any order. Empty for a name that is in no such direction, which says itself what it is of.
 */
export function basisOf(view: Pick<PublishedView, 'figures'>, of: PublishedName): string {
  const direction = of.kind === 'direction' ? of.name : of.direction
  if (direction === null || !isByOrder(nameKey(direction))) return ''
  return JSON.stringify(rowsUnder(view, direction).map(nameKey).sort())
}

/** The name of a programme of the project's, with its direction where others have the name too, or
 * always. */
export function programmeText(
  { programmes, directions }: OursView,
  { name, direction }: OursView['programmes'][number],
  isAlways = false
): string {
  const key = nameKey(name)
  if (!isAlways && programmes.filter((one) => nameKey(one.name) === key).length < 2) return name
  const within = directions.find(({ id }) => id === direction)?.name ?? direction
  return msg('names-programme-of', name, within)
}

/** More than how much of the shorter of two names has to be in the other for a likely match. */
const enough = 0.5

/**
 * Those of `ours` whose names have words in common with the `published` one, the likeliest first. A
 * word that several of ours have counts for less, as it tells them apart less.
 */
export function likelyOf<A extends { name: string }>(published: string, ours: A[]): A[] {
  if (isByOrder(published)) return []
  const own = wordsOf(published)
  const each = ours.map((one) => ({ one, words: wordsOf(one.name) }))
  const weight = (word: string) =>
    1 / Math.max(1, each.filter(({ words }) => words.has(word)).length)
  const sum = (words: Iterable<string>) =>
    [...words].reduce((total, word) => total + weight(word), 0)
  return each
    .map(({ one, words }) => {
      const common = sum([...words].filter((word) => own.has(word)))
      const [shorter, longer] = [sum(own), sum(words)].sort((a, b) => a - b)
      return { one, common, isLikely: common > enough * shorter!, of: longer! }
    })
    .filter(({ isLikely }) => isLikely)
    .sort((a, b) => b.common / b.of - a.common / a.of)
    .map(({ one }) => one)
}

const apostrophes = /['’ʼ`]/g
const word = /[\p{L}\p{M}\p{N}]+/gu
const year = /^(19|20)\d\d$/
/** Shorter words, such as “of”, tell nothing; numbers do. */
const shortest = 3

function wordsOf(name: string): Set<string> {
  const found = name.normalize('NFC').toLowerCase().replace(apostrophes, '').match(word) ?? []
  return new Set(
    found.filter((one) => !year.test(one) && (one.length >= shortest || /^\d+$/.test(one)))
  )
}
