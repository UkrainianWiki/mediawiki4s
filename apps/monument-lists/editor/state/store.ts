// The place in the browser where the record of a page's unsaved changes is kept. Tabs share it: the
// last one to write has its changes there, and those of another tab that it writes over are set
// apart, not lost. What could not be put on the page (`apart`) stands in the same record, so that
// it is kept in one write with the changes, however full the storage is.
import { isEmpty, readRecord, version, type Apart, type Group, type Stored } from './record.ts'
import type { Doubt } from './carry.ts'

export interface InStore {
  stored?: Stored
  /** What can be told of a record that a newer editor made, which only it can use. */
  newer?: { apart: Apart; doubt?: Doubt }
}

/** What a write has found of another tab's: what it set apart, and the notes dropped there. */
export type Told = (found: Apart[], gone: Apart[]) => void

/**
 * What became of a record for the page's new title: there was none, it is there, it stands beside
 * changes that were kept there already, or it could not be put there.
 */
export type Copied = 'none' | 'copied' | 'beside' | 'not'

const textOf = (one: unknown): string => JSON.stringify(one)

/** The changes of a record as it was made on them: of its own group, held and lost. */
const groupsOf = ({ revision, changes, mends = [], lost = [], held }: Stored): Group[] => [
  { revision, changes, mends: [...mends, ...lost] },
  ...held
]

/** Each change and mend by the revision it speaks of, as its row numbers go with that one. */
const keysOf = ({ revision, changes, mends = [] }: Group): string[] =>
  [...changes, ...mends].map(one => textOf([revision, one]))

/** What `theirs` holds that `ours` does not, nor any note here: undefined when nothing. */
function overwritten(theirs: Stored, ours: Stored, noted: Set<string>): Apart | undefined {
  const mine = new Set(groupsOf(ours).flatMap(keysOf))
  const isNew = (key: string): boolean => !mine.has(key) && !noted.has(key)
  const groups = groupsOf(theirs).flatMap(({ revision, changes, mends = [] }) => {
    const of = <T>(all: T[]): T[] => all.filter(one => isNew(textOf([revision, one])))
    const [own, mended] = [of(changes), of(mends)]
    if (own.length + mended.length === 0) return []
    return [{ revision, changes: own, ...(mended.length > 0 && { mends: mended }) }]
  })
  const written = new Set(ours.drafts?.map(draft => draft.text))
  const rest = (theirs.drafts ?? [])
    .map(draft => draft.text)
    .filter(text => !written.has(text) && !noted.has(text))
  return groups.length + rest.length > 0 ? { groups, rest, other: true } : undefined
}

export function storeOf(storage: Storage, key: string) {
  /**
   * Where ours is kept while the record of a newer editor stands in its place: that one is for the
   * newer editor to find, in another tab or once it is back. No title has a `#`.
   */
  const beside = `${key}#${version}`
  /** The record as this tab last read or wrote it, and the key it stood under. */
  let seen: string | null = null
  let seenAt = key
  /** All that this tab has had in `apart`, dropped or not, and all that stood in those notes. */
  const known = new Set<string>()
  const noted = new Set<string>()
  /** The notes in `seen`: one that is gone from the record since was dropped in another tab. */
  let had = new Set<string>()

  /**
   * Notes of another tab about changes that stand in this tab's own record: kept in the record for
   * that tab, which shows them, and not told here.
   */
  let unsaid: Apart[] = []

  /** The record of a newer editor as last found, to read it once, and as the person was told it. */
  let newest: string | undefined
  let told: string | undefined

  function newerText(): string | undefined {
    const text = storage.getItem(key)
    if (text === null || text === seen) return undefined
    if (text !== newest) newest = 'newer' in readRecord(text) ? text : undefined
    return newest
  }
  const place = (): string =>
    storage.getItem(beside) !== null || newerText() !== undefined ? beside : key

  const isNew = (one: Apart): boolean => {
    const text = textOf(one)
    if (known.has(text)) return false
    known.add(text)
    for (const key of [...one.groups.flatMap(keysOf), ...one.rest]) noted.add(key)
    return true
  }

  /** What is kept; nothing when the browser refuses. */
  function read(): InStore | undefined {
    try {
      const newer = newerText()
      seenAt = place()
      seen = storage.getItem(seenAt)
      const found = seen === null ? undefined : readRecord(seen)
      const stored = found && 'stored' in found ? found.stored : undefined
      stored?.apart?.forEach(isNew)
      had = new Set(stored?.apart?.map(textOf))
      unsaid = []
      if (newer === undefined) return { stored }
      told = newer
      const { newer: apart, doubt } = readRecord(newer) as { newer: Apart; doubt?: Doubt }
      return { stored, newer: { apart, doubt } }
    } catch {
      return undefined
    }
  }

  /** Keeps the record in the place of the one there. False when the browser refuses. */
  function write(record: Stored, told?: Told): boolean {
    try {
      const at = place()
      const there = storage.getItem(at)
      record.apart?.forEach(isNew)
      let apart = record.apart ?? []
      const found: Apart[] = []
      let gone: Apart[] = []
      const theirs = there === null || there === seen ? undefined : readRecord(there)
      // Written or removed by another tab since this one last saw it. Where ours moves beside the
      // record of a newer editor, nothing that is missing there was dropped by anybody.
      const last = at === seenAt ? seen : null
      if (there !== last && (there === null || (theirs && 'stored' in theirs))) {
        const stored = theirs && 'stored' in theirs ? theirs.stored : undefined
        const left = new Set(stored?.apart?.map(textOf))
        if (at === seenAt) gone = apart.filter(one => had.has(textOf(one)) && !left.has(textOf(one)))
        apart = apart.filter(one => !gone.includes(one))
        unsaid = unsaid.filter(one => left.has(textOf(one)))
        const mine = new Set(groupsOf(record).flatMap(keysOf))
        for (const one of (stored?.apart ?? []).filter(isNew)) {
          const own = one.other && one.rest.length === 0 && one.groups.flatMap(keysOf)
          ;(own && own.every(key => mine.has(key)) ? unsaid : found).push(one)
        }
        const lost = stored && overwritten(stored, record, noted)
        if (lost && isNew(lost)) found.push(lost)
      }
      apart = [...apart, ...found]
      const all = [...apart, ...unsaid]
      const { apart: _, ...own } = record
      const kept: Stored = { ...own, ...(all.length > 0 && { apart: all }) }
      const text = isEmpty(kept) ? null : JSON.stringify({ version, ...kept })
      if (text === null) storage.removeItem(at)
      else storage.setItem(at, text)
      seen = text
      seenAt = at
      had = new Set(all.map(textOf))
      if (found.length + gone.length > 0) told?.(found, gone)
      return true
    } catch {
      return false
    }
  }

  /** Removes the record if it is as this tab last had it, so that what another wrote since stays. */
  function remove(): boolean {
    try {
      const at = place()
      if (seen !== null && storage.getItem(at) === seen) storage.removeItem(at)
      return true
    } catch {
      return false
    }
  }

  /** Keeps the record under another key too, beside what is there, which stays as it is. */
  function copyTo(other: string): Copied {
    try {
      const text = storage.getItem(place())
      if (text === null) return 'none'
      const there = storage.getItem(other)
      if (there === null || there === text) {
        storage.setItem(other, text)
        return 'copied'
      }
      const [ours, theirs] = [readRecord(text), readRecord(there)]
      if (!('stored' in ours) || !('stored' in theirs)) return 'not'
      const { drafts = [], apart = [] } = ours.stored
      const groups = groupsOf(ours.stored).flatMap(({ revision, changes, mends = [] }) =>
        changes.length + mends.length === 0
          ? []
          : [{ revision, changes, ...(mends.length > 0 && { mends }) }]
      )
      const own = { groups, rest: drafts.map(draft => draft.text) }
      const had = theirs.stored.apart ?? []
      const seen = new Set(had.map(textOf))
      const added = [own, ...apart].filter(
        one => one.groups.length + one.rest.length > 0 && !seen.has(textOf(one))
      )
      if (added.length > 0) {
        const all = { version, ...theirs.stored, apart: [...had, ...added] }
        storage.setItem(other, JSON.stringify(all))
      }
      return 'beside'
    } catch {
      return 'not'
    }
  }

  /** Removes the record of a newer editor, as the person asks: that which was told, no later one. */
  function dropNewer(): boolean {
    try {
      if (told !== undefined && storage.getItem(key) === told) storage.removeItem(key)
      return true
    } catch {
      return false
    }
  }

  return { read, write, remove, copyTo, dropNewer }
}
