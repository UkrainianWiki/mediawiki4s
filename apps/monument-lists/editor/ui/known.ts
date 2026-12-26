// What is looked up about the values on the screen: whether a file is there and its small picture,
// and the orders that references name. It is asked in batches, only for what is wanted now, and
// once. A lookup that fails says nothing of any value, and is made again when wanted anew.
import { getCurrentScope, onScopeDispose, shallowReactive, type Ref } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import type { Known } from '../checks.ts'
import { lookUpFiles, orders, type Apis } from '../wiki/lookups.ts'

/** A scroll passes rows by: what is wanted is asked when it has stood a moment. */
const pause = 150

export interface FileLookups {
  /** What a part of the screen now shows, in place of what it showed before. */
  want(source: string, names: string[]): void
  /** The address of the small picture of a file, when known to have one. */
  picture(name: string): string | undefined
}

export function fileLookups(apis: Apis, known: Ref<Known>): FileLookups {
  const pictures = shallowReactive(new Map<string, string>())
  const asked = new Set<string>()
  const wanted = new Map<string, string[]>()
  let timer: ReturnType<typeof setTimeout> | undefined

  async function ask(): Promise<void> {
    const names = [...new Set([...wanted.values()].flat())].filter(
      name => name !== '' && !asked.has(name)
    )
    if (names.length === 0) return
    for (const name of names) asked.add(name)
    try {
      const { missing, thumbs } = await lookUpFiles(apis, names)
      for (const [name, thumb] of thumbs) pictures.set(name, thumb)
      if (missing.size) {
        const missingFiles = new Set([...known.value.missingFiles, ...missing])
        known.value = { ...known.value, missingFiles }
      }
    } catch {
      for (const name of names) asked.delete(name)
    }
  }

  if (getCurrentScope()) onScopeDispose(() => clearTimeout(timer))

  return {
    want(source, names) {
      wanted.set(source, names)
      clearTimeout(timer)
      timer = setTimeout(ask, pause)
    },
    picture: name => pictures.get(name)
  }
}

/** The orders that the references of a list may name, so that one it lacks is warned of. */
export async function lookUpOrders(
  apis: Apis,
  config: ListConfig,
  known: Ref<Known>
): Promise<void> {
  const { references = [] } = config
  if (references.length === 0) return
  try {
    const read = await Promise.all(references.map(one => orders(apis, one.titlesFrom)))
    known.value = { ...known.value, orders: new Set(read.flat().map(order => order.key)) }
  } catch {
    // Without them no reference is warned of.
  }
}
