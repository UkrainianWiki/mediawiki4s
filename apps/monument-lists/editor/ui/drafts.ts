// The wikitext that the person is writing for a row. There is one for a row, shown by whatever
// shows the row, so that no two places write over each other, and it outlives a reading of the
// page.
import { shallowRef, watch } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import type { RowView } from '../state/useList.ts'
import { idIn } from './notes.ts'

export interface Draft {
  text: string
  /** The sign it was opened at, where its buttons stand. */
  sign: number
  /** The row's wikitext when it was opened, by which a change made meanwhile is told. */
  from: string
}

/** Whether a row is not as it was when the text was opened. */
export const outdated = (draft: Draft | undefined, wikitext: string): boolean =>
  draft !== undefined && draft.from.trim() !== wikitext.trim()

export function useDrafts(
  rows: () => readonly RowView[],
  wikitext: (row: number) => string,
  config: ListConfig
) {
  const drafts = shallowRef<ReadonlyMap<number, Draft>>(new Map())
  /** Those whose row is no more on the page, to be copied. */
  const orphans = shallowRef<readonly Draft[]>([])

  /**
   * How many rows of the page have each id, as long as a text is open: by the time a row has
   * changed, the page it stood on can be read no more.
   */
  let counts = new Map<string, number>()
  function countIds(): Map<string, number> {
    const found = new Map<string, number>()
    for (const { row } of rows()) {
      const id = row === undefined ? undefined : idIn(wikitext(row), config)
      if (id !== undefined) found.set(id, (found.get(id) ?? 0) + 1)
    }
    return found
  }

  function setDraft(key: number, draft?: Draft): void {
    if (draft && drafts.value.size === 0) counts = countIds()
    const next = new Map(drafts.value)
    if (draft) next.set(key, draft)
    else next.delete(key)
    drafts.value = next
  }

  const dismiss = (draft: Draft): void =>
    void (orphans.value = orphans.value.filter(one => one !== draft))

  // A newer reading of the page makes its rows anew: each text goes to the row it was written for,
  // found by its wikitext and then by its id.
  watch(rows, now => {
    if (drafts.value.size === 0) return
    const before = counts
    counts = countIds()
    const keys = new Set(now.map(row => row.key))
    const left = [...drafts.value].filter(([key]) => !keys.has(key))
    if (left.length === 0) return
    const next = new Map([...drafts.value].filter(([key]) => keys.has(key)))
    const texts = now.flatMap(row =>
      row.row === undefined ? [] : [{ key: row.key, text: wikitext(row.row) }]
    )
    const lost: Draft[] = []
    for (const [, draft] of left) {
      const free = texts.filter(one => !next.has(one.key))
      const id = idIn(draft.from, config)
      // By the id alone only where it named one row then and names one now: a text given to
      // another row of the id would be written over it.
      const alone = id !== undefined && before.get(id) === 1 && counts.get(id) === 1
      const found =
        free.find(one => !outdated(draft, one.text)) ??
        (alone ? free.find(one => idIn(one.text, config) === id) : undefined)
      if (found) next.set(found.key, draft)
      else lost.push(draft)
    }
    drafts.value = next
    if (lost.length) orphans.value = [...orphans.value, ...lost]
  })

  return { drafts, setDraft, orphans, dismiss }
}
