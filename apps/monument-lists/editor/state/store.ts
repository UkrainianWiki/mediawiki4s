// The place in the browser where the record of a page's unsaved changes is kept. Tabs share it: the
// last one to write has its changes there. What could not be put on the page (`apart`) stands in
// the same record, so that it is kept in one write with the changes, however full the storage is.
import { isEmpty, readRecord, version, type Apart, type Stored } from './record.ts'
import type { Doubt } from './carry.ts'

export interface InStore {
  stored?: Stored
  /** What can be told of a record that a newer editor made, which only it can use. */
  newer?: { apart: Apart; doubt?: Doubt }
}

export type Store = ReturnType<typeof storeOf>

export function storeOf(storage: Storage, key: string) {
  /**
   * Where ours is kept while the record of a newer editor stands in its place: that one is for the
   * newer editor to find, in another tab or once it is back. No title has a `#`.
   */
  const beside = `${key}#${version}`
  /** The record as this tab last read or wrote it. */
  let seen: string | null = null
  /** All that this tab has had in `apart`, dropped or not. */
  const known = new Set<string>()
  /** What other tabs have put there since. */
  const others: Apart[] = []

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
    const text = JSON.stringify(one)
    if (known.has(text)) return false
    known.add(text)
    return true
  }

  /** What is kept; nothing when the browser refuses. */
  function read(): InStore | undefined {
    try {
      const newer = newerText()
      seen = storage.getItem(place())
      const found = seen === null ? undefined : readRecord(seen)
      const stored = found && 'stored' in found ? found.stored : undefined
      stored?.apart?.forEach(isNew)
      if (newer === undefined) return { stored }
      told = newer
      const { newer: apart, doubt } = readRecord(newer) as { newer: Apart; doubt?: Doubt }
      return { stored, newer: { apart, doubt } }
    } catch {
      return undefined
    }
  }

  /** Keeps the record in the place of the one there. False when the browser refuses. */
  function write(record: Stored): boolean {
    try {
      const at = place()
      const there = storage.getItem(at)
      record.apart?.forEach(isNew)
      if (there !== null && there !== seen) {
        const found = readRecord(there)
        if ('stored' in found) others.push(...(found.stored.apart ?? []).filter(isNew))
      }
      const apart = [...(record.apart ?? []), ...others]
      const kept = { ...record, ...(apart.length > 0 && { apart }) }
      const text = isEmpty(kept) ? null : JSON.stringify({ version, ...kept })
      if (text === null) storage.removeItem(at)
      else storage.setItem(at, text)
      seen = text
      return true
    } catch {
      return false
    }
  }

  /** Removes the record if it is as this tab last had it, so that what another wrote since stays. */
  function remove(): boolean {
    try {
      const at = place()
      if (seen !== null && storage.getItem(at) === seen && others.length === 0) storage.removeItem(at)
      return true
    } catch {
      return false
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

  return { read, write, remove, dropNewer }
}
