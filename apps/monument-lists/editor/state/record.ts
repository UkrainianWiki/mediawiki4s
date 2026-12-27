// What is kept in the browser of the unsaved changes of a page. The storage may refuse, and what
// it holds may be damaged or written by another version, so nothing is taken from it unchecked.
import type { Change } from '../wikitext/change.ts'
import type { Mend } from '../wikitext/mend.ts'
import type { Page } from '../wikitext/page.ts'
import type { Doubt, Sent } from './carry.ts'

/** Changes with the revision whose rows and tables they speak of. */
export interface Group {
  revision: number
  changes: Change[]
  /** Made before the changes, which speak of the rows they leave. */
  mends?: Mend[]
}

export interface Stored extends Group {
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

const version = 1

/** `failed` when the storage threw or what it held cannot be read. */
export function readRecord(storage: Storage, key: string): { stored?: Stored; failed?: true } {
  try {
    const text = storage.getItem(key)
    if (text === null) return {}
    const { version: written, drafts, ...stored } = JSON.parse(text) ?? {}
    if (written === version && isStored(stored)) {
      if (drafts === undefined) return { stored }
      // A damaged text costs that text alone, not the changes beside it.
      const good: Kept[] = Array.isArray(drafts) ? drafts.filter(isKept) : []
      return {
        stored: { ...stored, ...(good.length > 0 && { drafts: good }) },
        ...(good.length !== drafts.length && { failed: true })
      }
    }
  } catch {
    // Told below.
  }
  return { failed: true }
}

/** The record as it is kept, or null when there is none or the storage threw. */
export function recordText(storage: Storage, key: string): string | null {
  try {
    return storage.getItem(key)
  } catch {
    return null
  }
}

/** Removes the record if it is still `text`, so that what was written since stays. */
export function removeRecord(storage: Storage, key: string, text: string): boolean {
  try {
    if (storage.getItem(key) === text) storage.removeItem(key)
    return true
  } catch {
    return false
  }
}

/** Removes the record when there is nothing to keep. False when the storage threw. */
export function writeRecord(storage: Storage, key: string, stored: Stored): boolean {
  try {
    const { changes, mends = [], held, sent, lost = [], drafts = [] } = stored
    const empty = [changes, mends, held, lost, drafts].every(list => list.length === 0)
    if (empty && sent === undefined) storage.removeItem(key)
    else storage.setItem(key, JSON.stringify({ version, ...stored }))
    return true
  } catch {
    return false
  }
}

/** Whether the rows and tables that a change names are on the page. */
export function fits(change: Change, { rows, tables }: Page): boolean {
  if ('row' in change && change.row >= rows.length) return false
  if (change.kind !== 'add' && change.kind !== 'move') return true
  const table = tables[change.table]
  return table !== undefined && (typeof change.after !== 'number' || change.after < rows.length)
}

type Fields = Record<string, unknown>

const isObject = (value: unknown): value is Fields => typeof value === 'object' && value !== null
const isText = (value: unknown): boolean => typeof value === 'string'
const isIndex = (value: unknown): boolean => Number.isInteger(value) && (value as number) >= 0
const isPlace = (value: unknown): boolean =>
  value === null || value === 'start' || isIndex(value)
const isList = (value: unknown, of: (item: unknown) => boolean): boolean =>
  Array.isArray(value) && value.every(of)
const isPair = (value: unknown): boolean =>
  isList(value, isText) && (value as unknown[]).length === 2

function isChange(value: unknown): boolean {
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

const isMend = (value: unknown): boolean =>
  isObject(value) && isIndex(value.at) && isText(value.from) && isText(value.to)

const isKept = (value: unknown): value is Kept =>
  isObject(value) &&
  isText(value.text) &&
  isText(value.from) &&
  isIndex(value.sign) &&
  typeof value.alone === 'boolean'

function isGroup(value: unknown): boolean {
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
  isList(value.skip, isText) &&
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
  isList(value.pieces, one => isObject(one) && isText(one.text) && isIndex(one.count)) &&
  isIndex(value.size) &&
  isList(value.items, isItem)

const isAbout = (value: unknown): boolean =>
  isObject(value) &&
  isIndex(value.revision) &&
  [value.summary, value.account].every(one => one === undefined || isText(one)) &&
  (value.made === undefined || isList(value.made, isText)) &&
  (value.left === undefined || isLeft(value.left))

const verdicts: unknown[] = ['not-arrived', 'unknown', 'late']
const isDoubt = (value: unknown): boolean =>
  isAbout(value) &&
  isText((value as Fields).text) &&
  verdicts.includes((value as Fields).verdict) &&
  ((value as Fields).beyond === undefined || isList((value as Fields).beyond, isItem))

function isStored(value: Fields): value is Fields & Stored {
  const { held, sent, about, doubt, lost } = value
  return (
    isGroup(value) &&
    isList(held, isGroup) &&
    (sent === undefined || isText(sent)) &&
    (about === undefined || isAbout(about)) &&
    (doubt === undefined || isDoubt(doubt)) &&
    (lost === undefined || isList(lost, isMend))
  )
}
