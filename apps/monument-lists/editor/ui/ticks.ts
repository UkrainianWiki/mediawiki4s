// Which rows are ticked. They are told by their keys, not their places, so that a tick stays with
// its row however the rows are searched or moved, and is gone when the row is.
import { shallowRef, watch } from 'vue'

import type { RowView } from '../state/useList.ts'

export function useTicks(rows: () => readonly RowView[], idOf: (row: RowView) => string) {
  const ticked = shallowRef<ReadonlySet<number>>(new Set())
  /** The row ticked or unticked last, from which a range is taken. */
  let anchor: number | undefined

  /** The rows before the last change, by which a tick is found again after a new reading. */
  let told: readonly RowView[] = []
  watch(
    rows,
    now => {
      const before = told
      // Between two readings there is no row at all.
      if (now.length === 0) return
      told = now
      if (ticked.value.size === 0) return
      const held = new Set(now.map(row => row.key))
      const gone = [...ticked.value].filter(key => !held.has(key))
      if (gone.length === 0) return
      const was = before.filter(row => gone.includes(row.key))
      const found = was.flatMap(row => {
        const id = idOf(row)
        const alone = (list: readonly RowView[]) => list.filter(one => idOf(one) === id)
        if (id === '' || alone(before).length !== 1) return []
        const [like, ...more] = alone(now)
        return like && more.length === 0 ? [like.key] : []
      })
      ticked.value = new Set([...[...ticked.value].filter(key => held.has(key)), ...found])
    },
    { immediate: true }
  )

  function set(keys: readonly number[], on: boolean): void {
    const next = new Set(ticked.value)
    for (const key of keys) {
      if (on) next.add(key)
      else next.delete(key)
    }
    ticked.value = next
  }

  /**
   * Turns the row's tick over; with `range`, the rows from the last one to it take that one's tick,
   * as in a mail program.
   * `shown` are the rows in sight, in their order: a range takes none that the person cannot see.
   */
  function toggle(key: number, range: boolean, shown: readonly number[]): void {
    const from = range && anchor !== undefined ? shown.indexOf(anchor) : -1
    const to = shown.indexOf(key)
    const on = from >= 0 && to >= 0 ? ticked.value.has(anchor!) : !ticked.value.has(key)
    const taken =
      from >= 0 && to >= 0 ? shown.slice(Math.min(from, to), Math.max(from, to) + 1) : [key]
    set(taken, on)
    anchor = key
  }

  function clear(): void {
    ticked.value = new Set()
    anchor = undefined
  }

  return { ticked, set, toggle, clear }
}
