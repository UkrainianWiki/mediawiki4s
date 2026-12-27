import { describe, expect, it, vi } from 'vitest'

import { framed, widthTaker } from './measure.ts'

describe('widthTaker', () => {
  it('takes a width that changed by more than a pixel', () => {
    const take = widthTaker()
    expect(take(560, 593)).toBe(560)
    expect(take(560.5, 593)).toBeUndefined()
    expect(take(0, 593)).toBeUndefined()
    expect(take(500, 593)).toBe(500)
  })

  it('stays at the narrower of two widths a scroll bar apart while the window stays', () => {
    const take = widthTaker()
    expect(take(560, 593)).toBe(560)
    expect(take(545, 593)).toBe(545)
    // The bar went again: going back would bring it again.
    expect(take(560, 593)).toBeUndefined()
    expect(take(545, 593)).toBeUndefined()
  })

  it('takes a width back once the window changed, or when it is far from what it was', () => {
    const take = widthTaker()
    take(560, 593)
    take(545, 593)
    expect(take(560, 600)).toBe(560)
    take(300, 600)
    expect(take(560, 600)).toBe(560)
  })
})

describe('framed', () => {
  it('runs once a frame however often it is asked', () => {
    vi.useFakeTimers({ toFake: ['requestAnimationFrame', 'cancelAnimationFrame'] })
    const run = vi.fn()
    const { ask, cancel } = framed(run)
    ask()
    ask()
    expect(run).not.toHaveBeenCalled()
    vi.advanceTimersToNextFrame()
    expect(run).toHaveBeenCalledTimes(1)
    ask()
    cancel()
    vi.advanceTimersToNextFrame()
    expect(run).toHaveBeenCalledTimes(1)
    vi.useRealTimers()
  })
})
