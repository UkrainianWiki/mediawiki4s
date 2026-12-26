import { expect, test } from 'vitest'

import { menuTop } from './place.ts'

test('the menu of fixes stands above its button, clear of the text below it', () => {
  expect(menuTop({ above: 300, below: 500, height: 100, ceiling: 50 })).toBe(196)
})

test('or below the text, where there is no room above', () => {
  expect(menuTop({ above: 120, below: 260, height: 100, ceiling: 50 })).toBe(264)
})
