// Where the menu of fixes stands, so that it does not cover the marked text that it shows the fix
// in: above its button, or below that text.

export interface Room {
  /** The top of the button and the bottom of the text, in the window. */
  above: number
  below: number
  /** The menu's height. */
  height: number
  /** What the menu may not go above: the window's top, or the header that stays there. */
  ceiling: number
}

const gap = 4

/** The top of the menu, in the window. */
export function menuTop({ above, below, height, ceiling }: Room): number {
  const top = above - height - gap
  return top >= ceiling ? top : below + gap
}
