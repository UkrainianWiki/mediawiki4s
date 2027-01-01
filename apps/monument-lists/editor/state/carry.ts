// Carrying the changes to a newer reading of a page: what is read of the revisions they were made
// on, and what reapplying them gives. Changes in conflict keep speaking of their own revision, and
// are reapplied from it each time the page moves on.
import type { ListConfig } from '../../config/lists.ts'
import { rowRules } from '../../config/lists.ts'
import { WikiError, type WikiApi } from '../wiki/api.ts'
import {
  readRevision,
  revisionsBetween,
  savesSince,
  type Revision,
  type Savers
} from '../wiki/pages.ts'
import type { Change, Layout } from '../wikitext/change.ts'
import { carried, mendedText, occurrences, type Mend } from '../wikitext/mend.ts'
import { readPage, type Page } from '../wikitext/page.ts'
import { reapply, type Conflict } from '../wikitext/reapply.ts'
import { withChange, type ListConflict, type Pending } from './conflicts.ts'
import type { IdChange } from './idChange.ts'
import { itemsOf, stands, unlisted, type Item, type Left } from './left.ts'
import { fits, type Group } from './record.ts'
import { remapped } from './mending.ts'
import type { Entry, Sheet } from './rows.ts'
import { valuesOf } from './views.ts'

/** Changes with their revision, and its page where it has been read before. */
export type Held = Group & { page?: Page }

export interface Carried {
  revision: number
  /** The page of that revision, without the mends. */
  old: Page
  mends?: Mend[]
  changes: Change[]
  /** Null when the versions in between could not all be had. */
  between: Page[] | null
}

/**
 * Whether the wiki may have stored `b` for `a`: it composes a text (NFC) and trims its end. It
 * also writes out signatures and `subst:`, which is not covered: such a save is not recognised.
 */
export const sameText = (a: string, b: string): boolean =>
  a.normalize('NFC').trimEnd() === b.normalize('NFC').trimEnd()

/** A save that was sent and whose answer never came. */
export interface Sent {
  text: string
  /** The revision that it was to be made over. */
  revision: number
  /** As sent, and the account that was shown; without them it is not known by who made it. */
  summary?: string
  account?: string
  /** The changes that it held, as they spoke of that revision. */
  made?: string[]
  /** What it was to leave on the page; nothing where that would not tell it. */
  left?: Left
  /** Its changes of rows in words, to tell which of them the list has no more. */
  items?: Item[]
  /** The ids that it changed: their photos are spoken of once it is known to have arrived. */
  ids?: IdChange[]
}

/** A save that a reading did not find to have arrived: it had not, or that cannot be told. */
export interface Doubt extends Sent {
  /** 'late': it arrived after all, beside changes that it did not hold as they are now. */
  verdict: 'not-arrived' | 'unknown' | 'late'
  /** Of 'late': what it held that the list had no more. */
  beyond?: Item[]
}

export type Arrival =
  /** `over` is the last revision of others before it, where there is one after that it was made on. */
  | { kind: 'arrived'; revision: number; over?: number }
  | { kind: 'not-arrived' }
  | { kind: 'unknown' }

const plainSummary = (summary: string): string => summary.normalize('NFC').trim()

/**
 * Whether a save is on the page that was read anew. The wiki writes out signatures and the like,
 * and merges, so a save need not be its text: a revision by the account with its summary is it
 * where what it was to leave stands there. That it had not arrived is said only where nobody can
 * have made it.
 */
export async function arrivalOf(
  api: WikiApi,
  title: string,
  config: ListConfig,
  sent: Sent,
  fresh: Revision
): Promise<Arrival> {
  if (sameText(fresh.text, sent.text)) return { kind: 'arrived', revision: fresh.id }
  if (fresh.id === sent.revision) return { kind: 'not-arrived' }
  return ownSave(api, title, config, sent, fresh)
}

/** Whether one of the revisions since is the save, by its account, its summary and what it left. */
export async function ownSave(
  api: WikiApi,
  title: string,
  config: ListConfig,
  sent: Sent,
  fresh: Revision
): Promise<Arrival> {
  const { account, summary } = sent
  if (account === undefined) return { kind: 'unknown' }
  let since
  try {
    since = await savesSince(api, title, sent.revision, fresh.id)
  } catch (error) {
    // The revision it was based on may be gone.
    if (error instanceof WikiError) return { kind: 'unknown' }
    throw error
  }
  // An empty summary tells no save from another.
  const named = summary
    ? since.revisions.filter(
        one =>
          one.user === account &&
          one.comment !== undefined &&
          plainSummary(one.comment) === plainSummary(summary)
      )
    : []
  for (const { id } of sent.left || sameText(fresh.text, sent.text) ? named : []) {
    let text
    try {
      text = (await readRevision(api, id)).text
    } catch (error) {
      if (error instanceof WikiError) continue
      throw error
    }
    const isIt =
      sameText(text, sent.text) ||
      (sent.left && stands(sent.left, readPage(text, config.templates), config))
    if (isIt) {
      const over = since.revisions[since.revisions.findIndex(one => one.id === id) - 1]?.id
      return { kind: 'arrived', revision: id, ...(over !== undefined && { over }) }
    }
  }
  const others = since.revisions.every(one => one.user !== undefined && one.user !== account)
  return { kind: since.all && others ? 'not-arrived' : 'unknown' }
}

/** The changes as they are held beside what was sent. */
export const madeOf = (changes: readonly Change[], mends: readonly Mend[]): string[] =>
  [...changes, ...mends].map(one => JSON.stringify(one))

/** The page that the changes of a group speak of. */
const mendedPage = ({ old, mends = [] }: Carried, config: ListConfig): Page =>
  mends.length ? readPage(mendedText(old.text, mends)!, config.templates) : old

/** What a save held that is in none of the groups. */
export function beyond(read: Carried[], sent: Sent, config: ListConfig): Item[] {
  const listed = read.flatMap(group =>
    itemsOf(mendedPage(group, config), group.changes, config)
  )
  return unlisted(sent.items ?? [], listed)
}

/**
 * The groups without the changes that a save held, of those that speak of its revision; the
 * others, and all where it is not known what was sent, are left to the reapplying. Mends stay
 * where something else does: the changes beside them speak of the rows that the mends leave.
 */
export function without<G extends Group>(read: G[], { made, revision }: Sent): G[] {
  if (!made) return read
  const held = [...made]
  const left = (one: Change | Mend): boolean => {
    const at = held.indexOf(JSON.stringify(one))
    if (at >= 0) held.splice(at, 1)
    return at < 0
  }
  return read.flatMap(group => {
    if (group.revision !== revision) return [group]
    const changes = group.changes.filter(left)
    const own = group.mends?.filter(left) ?? []
    return changes.length + own.length > 0 ? [{ ...group, changes }] : []
  })
}

/** What the wiki says of a revision that is gone or hidden, or is of no page. */
const unreadable = ['texthidden', 'nosuchrevid', 'missingtitle', 'invalidtitle']

/**
 * Reads what carrying these changes to `fresh` takes. `arrived` says that the text of an unanswered
 * save is that of `fresh` or of a version before it; `apart` are the changes that cannot be
 * carried: their revision cannot be read, or has not what they name. `savers` are those who saved
 * since the oldest revision that the changes were made on.
 */
export async function readGroups(
  api: WikiApi,
  title: string,
  config: ListConfig,
  fresh: Revision,
  page: Page,
  groups: Held[],
  sent?: string
): Promise<{ read: Carried[]; arrived: boolean; apart: Group[]; savers?: Savers }> {
  const pageOf = (text: string): Page => readPage(text, config.templates)
  const read: Carried[] = []
  const apart: Group[] = []
  let oldest = Infinity
  let savers: Savers | undefined
  let arrived = sent !== undefined && sameText(fresh.text, sent)
  const pageAt = async (revision: number): Promise<Page | undefined> => {
    if (revision === fresh.id) return page
    if (revision === 0) return undefined
    try {
      const found = await readRevision(api, revision)
      return found.title === fresh.title ? pageOf(found.text) : undefined
    } catch (error) {
      if (error instanceof WikiError && unreadable.includes(error.code)) return undefined
      throw error
    }
  }
  for (const { page: known, ...group } of groups) {
    const { revision, changes, mends = [] } = group
    if (changes.length === 0 && mends.length === 0) continue
    const old = known ?? (await pageAt(revision))
    const text = old && mendedText(old.text, mends)
    if (old === undefined || text === undefined) {
      apart.push(group)
      continue
    }
    const mended = mends.length ? pageOf(text) : old
    const fitting = changes.filter(change => fits(change, mended))
    if (fitting.length < changes.length) {
      apart.push({ revision, changes: changes.filter(change => !fitting.includes(change)) })
      if (fitting.length === 0 && mends.length === 0) continue
    }
    let versions: Revision[] | null = []
    if (revision !== fresh.id) {
      const found = await revisionsBetween(api, title, revision, fresh.id)
      versions = found.versions
      if (revision < oldest) {
        oldest = revision
        savers = found.savers
      }
    }
    if (sent !== undefined) {
      arrived ||= versions?.some(version => sameText(version.text, sent)) ?? false
    }
    const between = versions?.map(version => pageOf(version.text)) ?? null
    read.push({ revision, old, mends, changes: fitting, between })
  }
  return { read, arrived, apart, ...(savers && { savers }) }
}

/** A conflict with the values that its change was made over. */
function shown(old: Page, conflict: Conflict): ListConflict {
  const { change } = conflict
  const was = change.kind === 'add' ? new Map(change.values) : valuesOf(old.rows[change.row]!)
  return { ...conflict, was }
}

export interface Reapplied {
  /** The page with the mends that found their places, which the entries speak of. */
  sheet: Sheet
  mends: Mend[]
  /** Those that did not. */
  lost: Mend[]
  entries: Entry[]
  pending: Pending[]
  /** The pages that the conflicts speak of, by revision, and the mends of each. */
  origins: Map<number, { page: Page; mends: Mend[] }>
  versionsUnused: boolean
}

/** Whether what the mend writes stands around the place found for it already. */
function madeAlready(text: string, { from, to }: Mend, at: number): boolean {
  const within = to === from ? -1 : to.indexOf(from)
  return within >= 0 && at >= within && text.startsWith(to, at - within)
}

/** Mends, each with the text that it was made in, `text` being that of the first. */
function* steps(text: string, mends: Mend[]): Generator<{ mend: Mend; was: string }> {
  let was = text
  for (const mend of mends) {
    yield { mend, was }
    was = mendedText(was, [mend])!
  }
}

/**
 * The mends made in the newer page as far as their places are there; those made there already are
 * neither made nor lost. `moved` says that the page is not the one they were made on, so that one
 * may be there, having been saved.
 */
function mendsIn(page: Page, mends: Iterable<{ mend: Mend; was: string }>, moved: boolean) {
  let { text } = page
  const made: Mend[] = []
  const lost: Mend[] = []
  for (const { mend, was } of mends) {
    const found = carried(text, mend, was)
    if (found && moved && madeAlready(text, mend, found.at)) continue
    if (found) {
      text = mendedText(text, [found])!
      made.push(found)
    } else if (occurrences(text, mend.to) <= occurrences(was, mend.to)) lost.push(mend)
  }
  return { text, made, lost }
}

/**
 * The groups in their order, so that of two sets of a field the one of the later group stays.
 * `saved` are the changes and mends that the page is known to have.
 */
export function reapplyGroups(
  sheet: Sheet,
  read: Carried[],
  config: ListConfig,
  written: Layout,
  newKey: () => number,
  saved: readonly string[] = []
): Reapplied {
  const rules = rowRules(config)
  const pageOf = (text: string): Page => readPage(text, config.templates)
  let entries: Entry[] = []
  const pending: Pending[] = []
  const origins = new Map<number, { page: Page; mends: Mend[] }>()
  let versionsUnused = false
  const { made, lost } = mendsIn(
    sheet.page,
    // One that is known to be saved is not looked for: its old stretch may stand elsewhere too.
    read
      .flatMap(({ old, mends = [] }) => [...steps(old.text, mends)])
      .filter(({ mend }) => !saved.includes(JSON.stringify(mend))),
    read.some(group => group.old.text !== sheet.page.text)
  )
  // One after another, as they were made, so that each row keeps its key.
  let mended = sheet
  for (const mend of made) {
    const { page } = mended
    const next = pageOf(mendedText(page.text, [mend])!)
    const edit = { at: { start: mend.at, end: mend.at + mend.from.length }, to: mend.to }
    mended = remapped(mended, [], next, [edit], newKey)!.sheet
  }
  for (const { revision, old, mends = [], changes, between } of read) {
    const before = mends.length ? pageOf(mendedText(old.text, mends)!) : old
    const versions = (between ?? []).map(version =>
      mends.length ? pageOf(mendsIn(version, steps(old.text, mends), true).text) : version
    )
    const result = reapply(before, mended.page, changes, rules, versions)
    versionsUnused ||= between === null || result.versionsIgnored === true
    for (const change of result.changes) {
      entries = withChange(mended, entries, change, written.order, newKey)
    }
    for (const conflict of result.conflicts) {
      origins.set(revision, { page: old, mends })
      pending.push({ revision, rules, conflict: shown(before, conflict) })
    }
  }
  return { sheet: mended, mends: made, lost, entries, pending, origins, versionsUnused }
}
