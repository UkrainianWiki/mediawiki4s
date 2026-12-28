/*
 * What appears in the page while the first mouse button is held down moves what is below it, and the browser
 * then takes the press for none: the button is not under the mouse any more when it is let go. So
 * all that appears as a field is left, or a moment after somebody typed, waits until then.
 */

let isHeld = false
let waiting: (() => void)[] = []

function letGo(): void {
  isHeld = false
  const all = waiting
  waiting = []
  for (const act of all) act()
}

// Before all others, also of an element that keeps its events to itself.
window.addEventListener('mousedown', ({ button }) => button === 0 && (isHeld = true), true)
// Where the mouse is let go is known by now, so the press is not lost by what `act` changes.
window.addEventListener('mouseup', letGo, true)
// After these no `mouseup` may come, and what waits would do so until the next press.
for (const type of ['dragend', 'contextmenu', 'keydown']) window.addEventListener(type, letGo, true)
// Only the window's own: that of a field does not bubble.
window.addEventListener('blur', letGo)

/** Does `act` at once, or, while that button is held down, as it is let go. */
export function whenLetGo(act: () => void): void {
  if (isHeld) waiting.push(act)
  else act()
}
