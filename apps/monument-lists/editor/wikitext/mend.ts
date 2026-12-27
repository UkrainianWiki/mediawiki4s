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

/** How often a piece stands in a text, those that overlap counted too; an empty one never. */
export function occurrences(text: string, piece: string): number {
  let count = 0
  if (piece === '') return count
  for (let at = text.indexOf(piece); at >= 0; at = text.indexOf(piece, at + 1)) count += 1
  return count
}

/**
 * The mend as it is to be made in a newer text than `was`, which it was made in: at its place if
 * the stretch stands there, else at the one place where it stands. None when it stands nowhere, or
 * where it cannot be told from another: a stretch that stood several times is taken only at its
 * own place, and only while none of them has gone, since the one that went may be it.
 */
export function carried(text: string, mend: Mend, was: string): Mend | undefined {
  const { at, from } = mend
  if (text === was) return mend
  const now = occurrences(text, from)
  const stood = occurrences(was, from)
  if (now > 0 && text.startsWith(from, at)) return now >= stood || stood === 1 ? mend : undefined
  return now === 1 && stood === 1 ? { ...mend, at: text.indexOf(from) } : undefined
}
