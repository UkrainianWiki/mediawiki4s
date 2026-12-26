// Carrying the changes to a newer reading of a page: what is read of the revisions they were made
// on, and what reapplying them gives. Changes in conflict keep speaking of their own revision, and
// are reapplied from it each time the page moves on.
import type { ListConfig } from '../../config/lists.ts'
import { rowRules } from '../../config/lists.ts'
import { WikiError, type WikiApi } from '../wiki/api.ts'
import { readRevision, revisionsBetween, type Revision } from '../wiki/pages.ts'
import type { Change, Layout } from '../wikitext/change.ts'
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
  old: Page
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
      throw new StoredUnreadable(error.code, { revision, changes })
    }
  }
  for (const { revision, changes, page: known } of groups) {
    if (changes.length === 0) continue
    const same = revision === fresh.id
    const old = known ?? (same ? page : pageOf(await textOf(revision)))
    if (!changes.every(change => fits(change, old))) {
      dropped = true
      continue
    }
    const versions = same ? [] : await revisionsBetween(api, title, revision, fresh.id)
    if (sent !== undefined) {
      arrived ||= versions?.some(version => sameText(version.text, sent)) ?? false
    }
    const between = versions?.map(version => pageOf(version.text)) ?? null
    read.push({ revision, old, changes, between })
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
  entries: Entry[]
  pending: Pending[]
  /** The pages that the conflicts speak of, by revision. */
  origins: Map<number, Page>
  versionsUnused: boolean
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
  let entries: Entry[] = []
  const pending: Pending[] = []
  const origins = new Map<number, Page>()
  let versionsUnused = false
  for (const { revision, old, changes, between } of read) {
    const result = reapply(old, sheet.page, changes, rules, between ?? [])
    versionsUnused ||= between === null || result.versionsIgnored === true
    for (const change of result.changes) {
      entries = withChange(sheet, entries, change, written.order, newKey)
    }
    for (const conflict of result.conflicts) {
      origins.set(revision, old)
      pending.push({ revision, rules, conflict: shown(old, conflict) })
    }
  }
  return { entries, pending, origins, versionsUnused }
}
