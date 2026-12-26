// A mend: one stretch of a page's text written anew, as a fix or the person's own hand does it
// where a change of rows cannot (their markup is broken, or what is wrong stands beside them).
// The mends of a page are made first, one after another, and the changes of rows are then of the
// page as the mends leave it.

export interface Mend {
  /** Where the stretch begins, in the text that the mends before this one leave. */
  at: number
  from: string
  to: string
}

/** The text with the mends made; none when one of them does not find its stretch. */
export function mendedText(text: string, mends: Mend[]): string | undefined {
  let made = text
  for (const { at, from, to } of mends) {
    if (made.slice(at, at + from.length) !== from) return undefined
    made = made.slice(0, at) + to + made.slice(at + from.length)
  }
  return made
}

/**
 * The mend as it is to be made in a newer text: at its place if the stretch stands there, else at
 * the one place where it stands. None when it stands nowhere, or at several places.
 */
export function carried(text: string, mend: Mend): Mend | undefined {
  const { at, from } = mend
  if (text.slice(at, at + from.length) === from) return mend
  const found = text.indexOf(from)
  if (found < 0 || text.indexOf(from, found + 1) >= 0) return undefined
  return { ...mend, at: found }
}
