// The wikitext that the person is writing for a row. There is one for a row, shown by whatever
// shows the row, so that no two places write over each other, and it outlives a reading of the
// page.
import { shallowRef, watch } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import type { Draft, Kept } from '../state/record.ts'
import type { RowView } from '../state/useList.ts'
import { idIn } from './notes.ts'

export type { Draft }

/** Where the texts are kept between two openings of the page. */
export interface Keeper {
  /** Those of the last opening, once they are read. */
  kept: () => readonly Kept[] | undefined
  /** `write` when the person has done something with a text. */
  keep: (texts: readonly Kept[], write: boolean) => void
}

/** Whether a row is not as it was when the text was opened. */
export const outdated = (draft: Draft | undefined, wikitext: string): boolean =>
  draft !== undefined && draft.from.trim() !== wikitext.trim()

export function useDrafts(
  rows: () => readonly RowView[],
  wikitext: (row: number) => string,
  config: ListConfig,
  keeper?: Keeper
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

  /** Whether an id names one row, as the page stood when the counts were made. */
  const alone = (id: string | undefined, among = counts): boolean =>
    id !== undefined && among.get(id) === 1

  // A text in which nothing was written is nothing to keep, and one that lost its row is given
  // back only to a row that reads as it did.
  function keep(write: boolean): void {
    const written = (one: Draft): boolean => one.text !== one.from
    keeper?.keep(
      [
        ...[...drafts.value.values()]
          .filter(written)
          .map(one => ({ ...one, alone: alone(idIn(one.from, config)) })),
        ...orphans.value.filter(written).map(one => ({ ...one, alone: false }))
      ],
      write
    )
  }

  function setDraft(key: number, draft?: Draft): void {
    if (draft && drafts.value.size === 0) counts = countIds()
    const next = new Map(drafts.value)
    if (draft) next.set(key, draft)
    else next.delete(key)
    drafts.value = next
    keep(true)
  }

  function dismiss(draft: Draft): void {
    orphans.value = orphans.value.filter(one => one !== draft)
    keep(true)
  }

  /**
   * Gives each text a row of the page as it is now: the one that reads as it did, else the one of
   * its id. `before` says whether the id named one row when the text was last placed. Those that
   * find none are set aside to be copied.
   */
  function place(
    left: readonly { draft: Draft; before: boolean }[],
    next: Map<number, Draft>,
    now: readonly RowView[]
  ): void {
    const texts = now.flatMap(row =>
      row.row === undefined ? [] : [{ key: row.key, text: wikitext(row.row) }]
    )
    const lost: Draft[] = []
    for (const { draft, before } of left) {
      const free = texts.filter(one => !next.has(one.key))
      const id = idIn(draft.from, config)
      // By the id alone only where it named one row then and names one now: a text given to
      // another row of the id would be written over it.
      const found =
        free.find(one => !outdated(draft, one.text)) ??
        (before && alone(id) ? free.find(one => idIn(one.text, config) === id) : undefined)
      if (found) next.set(found.key, draft)
      else lost.push(draft)
    }
    drafts.value = next
    if (lost.length) orphans.value = [...orphans.value, ...lost]
  }

  // A newer reading of the page makes its rows anew: each text goes to the row it was written for.
  watch(rows, now => {
    if (drafts.value.size === 0) return
    const before = counts
    counts = countIds()
    const keys = new Set(now.map(row => row.key))
    const left = [...drafts.value].filter(([key]) => !keys.has(key))
    if (left.length === 0) return
    place(
      left.map(([, draft]) => ({ draft, before: alone(idIn(draft.from, config), before) })),
      new Map([...drafts.value].filter(([key]) => keys.has(key))),
      now
    )
    keep(false)
  })

  // Those of the last opening find their rows once, when the page is first read.
  let restored = false
  watch(
    () => keeper?.kept(),
    kept => {
      if (restored || !kept) return
      restored = true
      if (kept.length === 0) return
      counts = countIds()
      place(
        kept.map(({ alone, ...draft }) => ({ draft, before: alone })),
        new Map(),
        rows()
      )
    }
  )

  return { drafts, setDraft, orphans, dismiss }
}
