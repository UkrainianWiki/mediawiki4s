// What is kept in the browser of the photos of changed ids: the changes that are offered, and the
// pages that are still to be edited. No name of an account is kept. The tabs of a list share it, so
// every change is made to what stands there at that moment. The time of the last edit is kept apart.
import type { IdChange } from './idChange.ts'

/** A page whose id is to be changed. */
export interface Task {
  wiki: 'commons' | 'list'
  page: number
  title: string
  from: string
  to: string
  /** Of the text that the person was shown the page by: another one is not edited. */
  hash: string
  /** An edit was sent, and no answer has told how it ended. */
  sent?: true
}

export interface PhotoRecord {
  changes: IdChange[]
  left: Task[]
  /** How many pages were taken out of `left`, as the list has another id now, until the person is told. */
  withdrawn?: number
}

const version = 1
export const none: PhotoRecord = { changes: [], left: [] }

/** Short, and told apart for certain enough: it is only held against the text of the same page. */
export function hashOf(text: string): string {
  // The wiki composes a text and trims its end.
  const kept = text.normalize('NFC').trimEnd()
  let a = 0xdeadbeef
  let b = 0x41c6ce57
  for (let at = 0; at < kept.length; at++) {
    const code = kept.charCodeAt(at)
    a = Math.imul(a ^ code, 2654435761)
    b = Math.imul(b ^ code, 1597334677)
  }
  return `${kept.length} ${(a >>> 0).toString(36)} ${(b >>> 0).toString(36)}`
}

type Fields = Record<string, unknown>
const isObject = (value: unknown): value is Fields => typeof value === 'object' && value !== null
const isText = (value: unknown): value is string => typeof value === 'string' && value !== ''

export const isIdChange = (value: unknown): value is IdChange =>
  isObject(value) &&
  isText(value.from) &&
  (value.to === undefined || isText(value.to)) &&
  (value.shared === undefined || value.shared === true) &&
  (value.row === undefined || (Array.isArray(value.row) && value.row.length === 2 && value.row.every(isText)))

const isTask = (value: unknown): value is Task =>
  isObject(value) &&
  (value.wiki === 'commons' || value.wiki === 'list') &&
  Number.isInteger(value.page) &&
  [value.title, value.from, value.to, value.hash].every(isText) &&
  (value.sent === undefined || value.sent === true)

/** A record as far as it is whole: a page that cannot be read is not edited. */
function read(text: string | null): PhotoRecord {
  let value: unknown
  try {
    value = JSON.parse(text ?? 'null')
  } catch {
    return none
  }
  if (!isObject(value) || value.version !== version) return none
  const { changes, left, withdrawn } = value
  return {
    changes: Array.isArray(changes) ? changes.filter(isIdChange) : [],
    left: Array.isArray(left) ? left.filter(isTask) : [],
    ...(Number.isInteger(withdrawn) && { withdrawn: withdrawn as number })
  }
}

export const photosKey = (wiki: string, page: number): string =>
  `monument-lists-photos:${wiki}#${page}`

export function photoStore(storage: Storage, key: string) {
  /** What the browser would not keep, which this tab goes by then. */
  let own: PhotoRecord | undefined
  const now = (): PhotoRecord => {
    if (own) return own
    try {
      return read(storage.getItem(key))
    } catch {
      return none
    }
  }
  return {
    now,
    /** Changes what stands there now. */
    update(make: (record: PhotoRecord) => PhotoRecord): PhotoRecord {
      const made = make(now())
      try {
        if (made.changes.length + made.left.length === 0) storage.removeItem(key)
        else {
          const text = JSON.stringify({ version, ...made })
          storage.setItem(key, text)
          if (storage.getItem(key) !== text) throw new Error('not written')
        }
        own = undefined
      } catch {
        own = made
      }
      return made
    },
    /** Whether the browser did not keep the last change. */
    failed: (): boolean => own !== undefined
  }
}

const lastKey = 'monument-lists-photos-last'

/** When the last edit was sent or answered, for the pause before the next: one time for all lists and tabs of the browser. */
export function lastEdit(storage: Storage) {
  /** Of this tab, should the browser not keep it. */
  let own = 0
  return {
    at(): number {
      try {
        return own || Number(storage.getItem(lastKey)) || 0
      } catch {
        return own
      }
    },
    now(): void {
      try {
        storage.setItem(lastKey, String(Date.now()))
        own = 0
      } catch {
        own = Date.now()
      }
    }
  }
}
