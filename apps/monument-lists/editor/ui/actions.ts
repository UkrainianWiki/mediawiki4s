// What a menu of a fault offers to do: its fixes, or for an id that stands twice the way to the
// other row and an id that is free.
import type { Fix } from '../signs.ts'

export interface Action {
  label: string
  /** What would be lost. */
  description?: string
  /** Whether it may be a button of its own, doing nothing that needs a thought. */
  safe: boolean
  /** The fix to show in the text while the entry is looked at. */
  preview?: Fix
  run: () => void
}
