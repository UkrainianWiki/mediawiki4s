import { ref } from 'vue'

import { useClosed } from './useClosed'

/**
 * What a person has opened in the tree of the results, by its keys, and whether only what is behind
 * its target is shown. It is kept apart from the tree, since several tabs show the same.
 */
export function useTree() {
  const opened = ref(new Set<string>())
  const onlyBehind = ref(false)
  /** The directions, where only what is behind is shown: that is to be seen at once. */
  const found = useClosed()

  function isDirectionOpen(key: string, behind: boolean): boolean {
    return behind ? found.isOpen(key) : opened.value.has(key)
  }

  function toggle(key: string): void {
    if (!opened.value.delete(key)) opened.value.add(key)
  }

  function toggleDirection(key: string, behind: boolean): void {
    if (behind) found.toggle(key)
    else toggle(key)
  }

  /** Opens these, and leaves open what is. */
  function open(directions: string[], others: string[], behind: boolean): void {
    for (const key of directions) if (!isDirectionOpen(key, behind)) toggleDirection(key, behind)
    for (const key of others) opened.value.add(key)
  }

  /** Closes these directions and everything else. */
  function closeAll(directions: string[], behind: boolean): void {
    opened.value.clear()
    for (const key of directions) if (isDirectionOpen(key, behind)) toggleDirection(key, behind)
  }

  return {
    onlyBehind,
    isOpen: (key: string) => opened.value.has(key),
    isDirectionOpen,
    toggle,
    toggleDirection,
    open,
    closeAll
  }
}

export type Tree = ReturnType<typeof useTree>
