import { afterEach, describe, expect, test, vi } from 'vitest'
import { shallowRef } from 'vue'

import type { Known } from '../checks.ts'
import { memoryWiki } from '../testing/memory.ts'
import { fileLookups } from './known.ts'

afterEach(() => vi.useRealTimers())

describe('files looked up', () => {
  test('are asked once what is wanted has stood a moment', async () => {
    vi.useFakeTimers()
    const wiki = memoryWiki({})
    const files = fileLookups(
      { list: wiki, commons: wiki, wikidata: wiki },
      shallowRef<Known>({ missingFiles: new Set() })
    )
    for (const name of ['A.jpg', 'B.jpg', 'C.jpg']) {
      files.want('table', [name])
      await vi.advanceTimersByTimeAsync(100)
    }
    expect(wiki.asked).toHaveLength(0)
    await vi.advanceTimersByTimeAsync(100)
    expect(wiki.asked.map(params => params.titles)).toEqual(['File:C.jpg'])
  })
})
