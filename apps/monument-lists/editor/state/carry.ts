// Carrying the changes to a newer reading of a page: what is read of the revisions they were made
// on, and what reapplying them gives. Changes in conflict keep speaking of their own revision, and
// are reapplied from it each time the page moves on.
import type { ListConfig } from '../../config/lists.ts'
import { rowRules } from '../../config/lists.ts'
import { WikiError, type WikiApi } from '../wiki/api.ts'
import { readRevision, revisionsBetween, type Revision } from '../wiki/pages.ts'
import type { Change, Layout } from '../wikitext/change.ts'
import { carried, mendedText, type Mend } from '../wikitext/mend.ts'
import { readPage, type Page } from '../wikitext/page.ts'
import { reapply, type Conflict } from '../wikitext/reapply.ts'
import { withChange, type ListConflict, type Pending } from './conflicts.ts'
import { fits, type Group } from './record.ts'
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

const unreadable = ['texthidden', 'nosuchrevid']

/** The revision that stored changes were made on cannot be read, so they cannot be carried. */
export class StoredUnreadable extends WikiError {
  readonly stored: Group

  constructor(code: string, stored: Group) {
    super(code, `the revision ${stored.revision} of the stored changes cannot be read`)
    this.name = 'StoredUnreadable'
    this.stored = stored
  }
}

/**
 * Reads what carrying these changes to `fresh` takes. `arrived` says that the text of an unanswered
 * save is that of `fresh` or of a version before it; `unchecked`, that it may have been that of a
 * version that could not be had; `dropped`, that a group named rows that its revision does not have.
 *
 * Throws StoredUnreadable with every change of the groups, since dropping them drops all.
 */
export async function readGroups(
  api: WikiApi,
  title: string,
  config: ListConfig,
  fresh: Revision,
  page: Page,
  groups: Held[],
  sent?: string
): Promise<{ read: Carried[]; arrived: boolean; unchecked: boolean; dropped: boolean }> {
  const pageOf = (text: string): Page => readPage(text, config.templates)
  const read: Carried[] = []
  let arrived = sent !== undefined && sameText(fresh.text, sent)
  let dropped = false
  const textOf = async (revision: number): Promise<string> => {
    try {
      return (await readRevision(api, title, revision)).text
    } catch (error) {
      if (!(error instanceof WikiError) || !unreadable.includes(error.code)) throw error
      const changes = groups.flatMap(group => group.changes)
      const mends = groups.flatMap(group => group.mends ?? [])
      throw new StoredUnreadable(error.code, { revision, changes, ...(mends.length > 0 && { mends }) })
    }
  }
  for (const { revision, changes, mends = [], page: known } of groups) {
    if (changes.length === 0 && mends.length === 0) continue
    const same = revision === fresh.id
    const old = known ?? (same ? page : pageOf(await textOf(revision)))
    const text = mendedText(old.text, mends)
    const mended = text === undefined ? undefined : mends.length ? pageOf(text) : old
    if (!mended || !changes.every(change => fits(change, mended))) {
      dropped = true
      continue
    }
    const versions = same ? [] : await revisionsBetween(api, title, revision, fresh.id)
    if (sent !== undefined) {
      arrived ||= versions?.some(version => sameText(version.text, sent)) ?? false
    }
    const between = versions?.map(version => pageOf(version.text)) ?? null
    read.push({ revision, old, mends, changes, between })
  }
  const unchecked = sent !== undefined && !arrived && read.some(group => group.between === null)
  return { read, arrived, unchecked, dropped }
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

/**
 * The mends made in the newer page as far as their places are there; those made there already are
 * neither made nor lost.
 */
function mendsIn(page: Page, mends: Mend[]) {
  let { text } = page
  const made: Mend[] = []
  const lost: Mend[] = []
  for (const mend of mends) {
    const found = carried(text, mend)
    if (found) {
      text = mendedText(text, [found])!
      made.push(found)
    } else if (mend.to === '' || !text.includes(mend.to)) lost.push(mend)
  }
  return { text, made, lost }
}

/** The groups in their order, so that of two sets of a field the one of the later group stays. */
export function reapplyGroups(
  sheet: Sheet,
  read: Carried[],
  config: ListConfig,
  written: Layout,
  newKey: () => number
): Reapplied {
  const rules = rowRules(config)
  const pageOf = (text: string): Page => readPage(text, config.templates)
  let entries: Entry[] = []
  const pending: Pending[] = []
  const origins = new Map<number, { page: Page; mends: Mend[] }>()
  let versionsUnused = false
  const { text, made, lost } = mendsIn(sheet.page, read.flatMap(group => group.mends ?? []))
  let mended = sheet
  if (made.length > 0) {
    const page = pageOf(text)
    // The rows that the mends wrote are those whose text the newer page did not have.
    const was = new Set(sheet.page.rows.map(r => sheet.page.text.slice(r.span.start, r.span.end)))
    const rewritten = page.rows.filter(r => !was.has(page.text.slice(r.span.start, r.span.end)))
    const keys = page.rows.map(r => sheet.first + r.index)
    mended = {
      ...sheet,
      page,
      keys,
      mended: new Map(rewritten.map(r => [keys[r.index]!, new Set<string>()]))
    }
    // Past every key given, so that a row added later takes none of these.
    for (let i = sheet.page.rows.length; i < page.rows.length; i += 1) keys[i] = newKey()
  }
  for (const { revision, old, mends = [], changes, between } of read) {
    const before = mends.length ? pageOf(mendedText(old.text, mends)!) : old
    const versions = (between ?? []).map(version =>
      mends.length ? pageOf(mendsIn(version, mends).text) : version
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
