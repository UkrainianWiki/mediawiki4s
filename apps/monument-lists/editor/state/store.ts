// The place in the browser where the record of a page's unsaved changes is kept. Tabs share it: the
// last one to write has its changes there, and those of another tab that it writes over are set
// apart, not lost. What could not be put on the page (`apart`) stands in the same record, so that
// it is kept in one write with the changes, however full the storage is. The record lies under the
// number of the page, which stays when the page gets another title.
import { isEmpty, readRecord, version, type Apart, type Group, type Stored } from './record.ts'
import type { Doubt } from './carry.ts'

export interface InStore {
  stored?: Stored
  /** What can be told of a record that a newer editor made, which only it can use. */
  newer?: { apart: Apart; doubt?: Doubt }
  /** A record that was to be brought here did not fit in: it is given, and lies where it lay. */
  full?: true
}

/** What a write has found of another tab's: what it set apart, and the notes dropped there. */
export type Told = (found: Apart[], gone: Apart[]) => void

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

/** One record of two, with what `more` holds and it does not set apart. */
function joined(record: Stored, more: Stored): Stored {
  const had = record.apart ?? []
  const here = new Set([
    ...groupsOf(record).flatMap(keysOf),
    ...had.flatMap(one => [...one.groups.flatMap(keysOf), ...one.rest])
  ])
  const own = overwritten(more, record, here)
  const added = [...(own ? [own] : []), ...(more.apart ?? [])].filter(
    one => ![...one.groups.flatMap(keysOf), ...one.rest].every(key => here.has(key))
  )
  return added.length > 0 ? { ...record, apart: [...had, ...added] } : record
}

/**
 * Where ours is kept while the record of a newer editor stands in its place: that one is for the
 * newer editor to find, in another tab or once it is back. No title has a `#`.
 */
export const besideOf = (key: string): string => `${key}#${version}`

/** The records of pages that had a title, by the numbers of the pages, which follow `prefix`. */
export function keptFor(
  storage: Storage,
  prefix: string,
  title: string
): { key: string; page: number }[] {
  try {
    const keys = Array.from({ length: storage.length }, (_, at) => storage.key(at) ?? '')
    return keys.flatMap(key => {
      const page = key.startsWith(prefix) && /^(\d+)(?:#\d+)?$/.exec(key.slice(prefix.length))?.[1]
      const found = page && readRecord(storage.getItem(key) ?? '')
      return found && 'stored' in found && found.stored.title === title
        ? [{ key, page: Number(page) }]
        : []
    })
  } catch {
    return []
  }
}

export function storeOf(storage: Storage, key: string) {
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

  /** The records that did not fit in here, all of which this tab has: gone once it has written. */
  const left = new Map<string, string>()

  function newerText(): string | undefined {
    const text = storage.getItem(key)
    if (text === null || text === seen) return undefined
    if (text !== newest) newest = 'newer' in readRecord(text) ? text : undefined
    return newest
  }
  const place = (): string =>
    storage.getItem(besideOf(key)) !== null || newerText() !== undefined ? besideOf(key) : key

  /**
   * Brings records from other places to this one, beside what is here. Each is removed there only
   * once it stands here; those that do not fit in are given.
   */
  function bring(from: readonly string[]): Stored[] {
    return from.flatMap(other => {
      const text = storage.getItem(other)
      const found = text === null ? undefined : readRecord(text)
      const at = place()
      const there = storage.getItem(at)
      const here = there === null ? undefined : readRecord(there)
      if (text === null || !found || !('stored' in found) || (here && !('stored' in here))) return []
      try {
        const next = here
          ? JSON.stringify({ version, ...joined(here.stored, found.stored) })
          : text
        if (there !== text) storage.setItem(at, next)
        if (there !== text && storage.getItem(at) !== next) throw new Error('not written')
        storage.removeItem(other)
        return []
      } catch {
        left.set(other, text)
        return [found.stored]
      }
    })
  }

  /** What did not fit in stands in what was written now, or is done with. */
  function release(): void {
    for (const [other, text] of left) if (storage.getItem(other) === text) storage.removeItem(other)
    left.clear()
  }

  const isOf = (one: Apart, mine: ReadonlySet<string>): boolean =>
    !!one.other && one.rest.length === 0 && one.groups.flatMap(keysOf).every(key => mine.has(key))

  const isNew = (one: Apart): boolean => {
    const text = textOf(one)
    if (known.has(text)) return false
    known.add(text)
    for (const key of [...one.groups.flatMap(keysOf), ...one.rest]) noted.add(key)
    return true
  }

  /**
   * The record that is here now was not made of the one that this tab last had: a note that is
   * missing in it was not dropped, and what this tab was told of may stand nowhere else.
   */
  function anew(): void {
    had = new Set()
    known.clear()
    noted.clear()
  }

  /** What is kept, here and in the places given; nothing when the browser refuses. */
  function read(from: readonly string[] = []): InStore | undefined {
    try {
      const rest = bring(from)
      const newer = newerText()
      seenAt = place()
      seen = storage.getItem(seenAt)
      const found = seen === null ? undefined : readRecord(seen)
      const own = found && 'stored' in found ? found.stored : undefined
      had = new Set(own?.apart?.map(textOf))
      const all = rest.reduce<Stored | undefined>(
        (one, more) => (one ? joined(one, more) : more),
        own
      )
      all?.apart?.forEach(isNew)
      const mine = new Set(all && groupsOf(all).flatMap(keysOf))
      unsaid = all?.apart?.filter(one => isOf(one, mine)) ?? []
      const stored = unsaid.length
        ? { ...all!, apart: all!.apart!.filter(one => !unsaid.includes(one)) }
        : all
      const full = rest.length > 0 && { full: true as const }
      if (newer === undefined) return { stored, ...full }
      told = newer
      const { newer: apart, doubt } = readRecord(newer) as { newer: Apart; doubt?: Doubt }
      return { stored, newer: { apart, doubt }, ...full }
    } catch {
      return undefined
    }
  }

  /**
   * Keeps the record in the place of the one there. False when the browser refuses. `saved` says
   * that the changes kept until now are on the page: the notes of them go too.
   */
  function write(record: Stored, told?: Told, saved = false): boolean {
    try {
      const at = place()
      const there = storage.getItem(at)
      record.apart?.forEach(isNew)
      let apart = record.apart ?? []
      const found: Apart[] = []
      let gone: Apart[] = []
      const mine = new Set(groupsOf(record).flatMap(keysOf))
      if (saved) unsaid = []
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
        for (const one of (stored?.apart ?? []).filter(isNew)) {
          ;(isOf(one, mine) ? unsaid : found).push(one)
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
      release()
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
      release()
      return true
    } catch {
      return false
    }
  }

  /**
   * Goes on in the place of another page, which took this one's title, and brings there what was
   * kept here and in the places given.
   */
  function moveTo(next: string, from: readonly string[]): void {
    try {
      const old = place()
      const same = storage.getItem(old) === seen
      key = next
      newest = told = undefined
      const kept = new Set([old, ...from])
      bring([...kept])
      const stays = left.has(old)
      // Of the records that stay where they are, this tab has its own alone.
      for (const other of kept) if (other !== old || !same) left.delete(other)
      if (stays) seen = null
      // Another tab may have brought the record here first.
      anew()
      seenAt = place()
    } catch {
      // Nothing was removed, and the next write tells that the browser refuses.
    }
  }

  /** Whether anything is kept here. */
  function has(): boolean {
    try {
      return storage.getItem(place()) !== null
    } catch {
      return false
    }
  }

  /** The record as another tab left it since this one last had it; null when it is gone. */
  function changed(): string | null | undefined {
    try {
      const text = storage.getItem(place())
      return text === seen ? undefined : text
    } catch {
      return undefined
    }
  }

  /** Puts such a record in the place of the one that this tab wrote over it. */
  function putBack(text: string | null): void {
    try {
      const at = place()
      if (storage.getItem(at) !== seen) return
      if (text === null) storage.removeItem(at)
      else storage.setItem(at, text)
      anew()
    } catch {
      // The one written since stays, which has the other's changes set apart.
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

  return { read, write, remove, moveTo, has, changed, putBack, dropNewer }
}
