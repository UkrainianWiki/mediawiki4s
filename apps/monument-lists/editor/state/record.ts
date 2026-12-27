// The record of a page's unsaved changes, as store.ts keeps it in the browser. It may be damaged or
// written by another version, so nothing is taken from it unchecked, and nothing passed over.
import type { Change } from '../wikitext/change.ts'
import type { Mend } from '../wikitext/mend.ts'
import { valueOf, type Page } from '../wikitext/page.ts'
import type { Doubt, Sent } from './carry.ts'
import { isIdChange } from './photoRecord.ts'

/** Changes with the revision whose rows and tables they speak of. */
export interface Group {
  revision: number
  changes: Change[]
  /** Made before the changes, which speak of the rows they leave. */
  mends?: Mend[]
}

export interface Stored extends Group {
  /** The title that the page had, by which another page made under it finds what was kept. */
  title?: string
  /** The changes in conflict, which still speak of the revisions they were made on. */
  held: Group[]
  /** The text of a save that no answer has told the end of, and what else it is known by. */
  sent?: string
  about?: Omit<Sent, 'text'>
  /** A save that a reading has not found to have arrived. */
  doubt?: Doubt
  /** Mends that found no place in a newer page, until the person has seen to them. */
  lost?: Mend[]
  /** Wikitexts begun and not applied. A record without them has none. */
  drafts?: Kept[]
  /** What could not be put on the page, until the person drops it. */
  apart?: Apart[]
}

/** What was kept of unsaved changes and cannot be put on the page. */
export interface Apart {
  /** The changes, as far as they can be read; of revision 0 where theirs is not known. */
  groups: Group[]
  /** What cannot be read as changes, as it was stored. */
  rest: string[]
  /** The changes were made in another tab, whose place in the browser this tab's took. */
  other?: boolean
}

/** A wikitext that the person is writing for a row. */
export interface Draft {
  text: string
  /** The sign it was opened at, where its buttons stand. */
  sign: number
  /** The row's wikitext when it was opened, by which a change made meanwhile is told. */
  from: string
}

/** A draft as it is kept: rows are known anew at each opening, so it says how to find its own. */
export interface Kept extends Draft {
  /** Whether the id of its row stood on that row alone, so that the id finds it again. */
  alone: boolean
}

/** The form of the record; one of a higher number is of a newer editor, and is not ours. */
export const version = 1

/** A record as far as it can be read; or what can be told of one that a newer editor made. */
export type Found = { stored: Stored } | { newer: Apart; doubt?: Doubt }

/**
 * Reads a record. Nothing of it is passed over: what is damaged is given in `apart`, and what
 * stands beside it is still used.
 */
export function readRecord(text: string): Found {
  let value: unknown
  try {
    value = JSON.parse(text)
  } catch {
    // Told below, as far as it can be read.
  }
  if (isObject(value) && value.version === version) return { stored: partsOf(value) }
  // A save on its way is told by its name alone, which no value can hold unescaped.
  const doubt = /"(?:sent|doubt)":/.test(text) && { doubt: untold() }
  if (isObject(value) && Number(value.version) > version) return { newer: salvaged(text), ...doubt }
  return { stored: { revision: 0, changes: [], held: [], apart: [salvaged(text)], ...doubt } }
}

/** A save of which nothing more is known than that it was sent. */
const untold = (text = ''): Doubt => ({ text, revision: 0, verdict: 'unknown' })

const person = { kind: 'person' } as const

/** A text that is no record, with the changes that can be read in it, one cut short too. */
function salvaged(text: string): Apart {
  const changes: Change[] = []
  const mends: Mend[] = []
  const take = (object: string): void => {
    try {
      const one: unknown = JSON.parse(object)
      if (isMend(one)) mends.push(one)
      else if (isObject(one)) {
        // Where its value came from does not matter to who reads it.
        const change = isChange(one) ? one : { ...one, source: person }
        if (isChange(change)) changes.push(change)
      }
    } catch {
      // Damaged itself: it is told as it stands.
    }
  }
  /** Where the objects around begin, and the last comma in each. */
  const open: { start: number; comma: number }[] = []
  let quoted = false
  for (let at = 0; at < text.length; at++) {
    const sign = text[at]
    if (quoted) {
      if (sign === '\\') at += 1
      else if (sign === '"') quoted = false
    } else if (sign === '"') quoted = true
    else if (sign === '{') open.push({ start: at, comma: at + 1 })
    else if (sign === ',' && open.length > 0) open.at(-1)!.comma = at
    else if (sign === '}' && open.length > 0) take(text.slice(open.pop()!.start, at + 1))
  }
  for (const { start, comma } of open) take(`${text.slice(start, comma)}}`)
  const found = changes.length + mends.length > 0
  const group = { revision: 0, changes, ...(mends.length > 0 && { mends }) }
  return { groups: found ? [group] : [], rest: [text] }
}

/** The parts of a record that are whole, the others in `apart`. */
function partsOf(value: Fields): Stored {
  const groups: Group[] = []
  const rest: string[] = []
  const damaged = (part: unknown): void => {
    const told = salvaged(JSON.stringify(part))
    groups.push(...told.groups)
    rest.push(...told.rest)
  }
  const whole = <T>(list: unknown, of: (item: unknown) => item is T): T[] => {
    if (list === undefined) return []
    if (Array.isArray(list)) return list.filter(item => of(item) || (damaged(item), false))
    damaged(list)
    return []
  }
  /** Without its revision or one of its mends, no change of a group can be sure of its row. */
  const groupOf = (part: unknown): Group[] => {
    if (isObject(part)) {
      const { revision, changes, mends, ...more } = part
      const sure = isIndex(revision) && (mends === undefined || isList(mends, isMend))
      if (sure && Array.isArray(changes) && Object.keys(more).length === 0) {
        return [{ ...(part as unknown as Group), changes: whole(changes, isChange) }]
      }
    }
    damaged(part)
    return []
  }
  const { version: _, title, held, sent, about, doubt, lost, drafts, apart, ...own } = value
  const [group = { revision: 0, changes: [] }] = groupOf(own)
  const others = whole(held, isObject).flatMap(groupOf)
  const mends = whole(lost, isMend)
  const texts = whole(drafts, isKept)
  const before = whole(apart, isApart)
  const all = groups.length + rest.length > 0 ? [...before, { groups, rest }] : before
  let open: Doubt | undefined
  if (doubt !== undefined) {
    const text = isObject(doubt) && isText(doubt.text) ? doubt.text : ''
    open = isDoubt(doubt) ? doubt : untold(text)
  } else if (sent !== undefined && !isText(sent)) open = untold()
  return {
    ...group,
    ...(isText(title) && { title }),
    held: others,
    // Without what is known of it beside, a save is still told by its text.
    ...(isText(sent) && { sent, ...(isAbout(about) && { about }) }),
    ...(open && { doubt: open }),
    ...(mends.length > 0 && { lost: mends }),
    ...(texts.length > 0 && { drafts: texts }),
    ...(all.length > 0 && { apart: all })
  }
}

/** Whether there is nothing in it to keep: a doubt matters only beside changes. */
export function isEmpty(stored: Stored): boolean {
  const { changes, mends = [], held, sent, lost = [], drafts = [], apart = [] } = stored
  return sent === undefined && [changes, mends, held, lost, drafts, apart].every(list => list.length === 0)
}

/** Whether a change can be of the page: the rows, tables and the old value that it names are there. */
export function fits(change: Change, { rows, tables }: Page): boolean {
  if ('row' in change && change.row >= rows.length) return false
  if (change.kind === 'set') return valueOf(rows[change.row]!, change.field) === change.from
  if (change.kind !== 'add' && change.kind !== 'move') return true
  const table = tables[change.table]
  return table !== undefined && (typeof change.after !== 'number' || change.after < rows.length)
}

type Fields = Record<string, unknown>

const isObject = (value: unknown): value is Fields => typeof value === 'object' && value !== null
const isText = (value: unknown): value is string => typeof value === 'string'
const isIndex = (value: unknown): boolean => Number.isInteger(value) && (value as number) >= 0
const isPlace = (value: unknown): boolean =>
  value === null || value === 'start' || isIndex(value)
const isList = (value: unknown, of: (item: unknown) => boolean): boolean =>
  Array.isArray(value) && value.every(of)
const isPair = (value: unknown): boolean =>
  isList(value, isText) && (value as unknown[]).length === 2

function isChange(value: unknown): value is Change {
  if (!isObject(value) || !isObject(value.source)) return false
  const { kind: source, name } = value.source
  if (source !== 'person' && !(source === 'data' && isText(name))) return false
  const { kind, row, field, from, to, after, table, values } = value
  switch (kind) {
    case 'set':
      return isIndex(row) && [field, from, to].every(isText)
    case 'add':
      return isPlace(after) && isIndex(table) && isList(values, isPair)
    case 'delete':
      return isIndex(row)
    case 'move':
      return isIndex(row) && isPlace(after) && isIndex(table)
    default:
      return false
  }
}

const isMend = (value: unknown): value is Mend =>
  isObject(value) && isIndex(value.at) && isText(value.from) && isText(value.to)

const isKept = (value: unknown): value is Kept =>
  isObject(value) &&
  isText(value.text) &&
  isText(value.from) &&
  isIndex(value.sign) &&
  typeof value.alone === 'boolean'

function isGroup(value: unknown): value is Group {
  return (
    isObject(value) &&
    isIndex(value.revision) &&
    isList(value.changes, isChange) &&
    (value.mends === undefined || isList(value.mends, isMend))
  )
}

const isValues = (value: unknown): boolean => isList(value, isPair)

const isMark = (value: unknown): value is Fields =>
  isObject(value) &&
  (value.id === undefined || isText(value.id)) &&
  isValues(value.values) &&
  isIndex(value.count)

const isItem = (value: unknown): boolean =>
  isObject(value) &&
  ['value', 'added', 'removed', 'moved'].includes(value.kind as string) &&
  isText(value.row) &&
  [value.field, value.value].every(one => one === undefined || isText(one))

const isLeft = (value: unknown): boolean =>
  isObject(value) &&
  isList(value.rows, one => isMark(one) && isValues(one.given)) &&
  isList(value.gone, one => isMark(one) && isIndex(one.withId)) &&
  isList(
    value.moved,
    one =>
      isObject(one) &&
      isText(one.heading) &&
      isMark(one.row) &&
      [one.before, one.after].every(beside => beside === undefined || isMark(beside))
  ) &&
  isList(value.pieces, one => isObject(one) && isText(one.text) && isIndex(one.count))

const isAbout = (value: unknown): value is Omit<Sent, 'text'> =>
  isObject(value) &&
  isIndex(value.revision) &&
  [value.summary, value.account].every(one => one === undefined || isText(one)) &&
  (value.made === undefined || isList(value.made, isText)) &&
  (value.left === undefined || isLeft(value.left)) &&
  (value.items === undefined || isList(value.items, isItem)) &&
  (value.ids === undefined || isList(value.ids, isIdChange))

const verdicts: unknown[] = ['not-arrived', 'unknown', 'late']
const isDoubt = (value: unknown): value is Doubt =>
  isAbout(value) &&
  isText((value as Fields).text) &&
  verdicts.includes((value as Fields).verdict) &&
  ((value as Fields).beyond === undefined || isList((value as Fields).beyond, isItem))

const isApart = (value: unknown): value is Apart =>
  isObject(value) && isList(value.groups, isGroup) && isList(value.rest, isText)
