// Which rows are ticked. They are told by their keys, not their places, so that a tick stays with
// its row however the rows are searched or moved, and is gone when the row is.
import { shallowRef, watch } from 'vue'

import type { RowView } from '../state/useList.ts'

export function useTicks(rows: () => readonly RowView[]) {
  const ticked = shallowRef<ReadonlySet<number>>(new Set())
  /** The row ticked or unticked last, from which a range is taken. */
  let anchor: number | undefined

  watch(rows, now => {
    if (ticked.value.size === 0) return
    const held = new Set(now.map(row => row.key))
    const left = [...ticked.value].filter(key => held.has(key))
    if (left.length < ticked.value.size) ticked.value = new Set(left)
  })

  function set(keys: readonly number[], on: boolean): void {
    const next = new Set(ticked.value)
    for (const key of keys) {
      if (on) next.add(key)
      else next.delete(key)
    }
    ticked.value = next
  }

  /**
   * Turns the row's tick over; with `range`, the rows from the last one to it take what it takes.
   * `shown` are the rows in sight, in their order: a range takes none that the person cannot see.
   */
  function toggle(key: number, range: boolean, shown: readonly number[]): void {
    const on = !ticked.value.has(key)
    const from = range && anchor !== undefined ? shown.indexOf(anchor) : -1
    const to = shown.indexOf(key)
    const taken =
      from >= 0 && to >= 0 ? shown.slice(Math.min(from, to), Math.max(from, to) + 1) : [key]
    set(taken, on)
    anchor = key
  }

  const clear = (): void => void (ticked.value = new Set())

  return { ticked, set, toggle, clear }
}
