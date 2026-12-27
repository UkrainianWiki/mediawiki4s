// How the table is measured, so that its layout cannot depend on its own outcome: at most once a
// frame, only when a width really changed, and never back to what a scroll bar's width away was
// just left. A table that is a bit too high for the page brings the page's scroll bar, which makes
// it narrower, which may make it lower, which takes the bar away: without the last rule that goes
// on for good.

/** No scroll bar is wider. */
const scrollBar = 32

/** Takes a measured width, or nothing where the table is to stay as it is. */
export function widthTaker(): (width: number, window: number) => number | undefined {
  let taken = 0
  let left = 0
  let at = 0
  return (width, window) => {
    // 0 while the table is hidden, which tells nothing.
    if (!width || Math.abs(width - taken) <= 1) return undefined
    const swings =
      window === at && width > taken && width - taken < scrollBar && Math.abs(width - left) <= 1
    if (swings) return undefined
    left = window === at ? taken : 0
    taken = width
    at = window
    return width
  }
}

/** `run` in the next frame, once however often it is asked for before that. */
export function framed(run: () => void): { ask: () => void; cancel: () => void } {
  let waiting: number | undefined
  const frame = (): void => {
    waiting = undefined
    run()
  }
  return {
    ask: () => {
      waiting ??= requestAnimationFrame(frame)
    },
    cancel: () => {
      if (waiting !== undefined) cancelAnimationFrame(waiting)
      waiting = undefined
    }
  }
}
