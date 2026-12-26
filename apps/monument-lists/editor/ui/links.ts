// A value's wikilinks as a reader sees them, for a cell that is not being edited. Other markup, and
// a link with more than a target and a text (a file's), stay as written.

export interface Piece {
  text: string
  /** The page a link leads to. */
  target?: string
}

const wikilink = /\[\[([^[\]{}|\n]+)(?:\|([^[\]|\n]*))?\]\]/g

export function linked(value: string): Piece[] {
  const made: Piece[] = []
  let from = 0
  for (const match of value.matchAll(wikilink)) {
    const [all, written, text] = match
    const target = written!.trim().replace(/^:/, '')
    if (match.index > from) made.push({ text: value.slice(from, match.index) })
    made.push({ text: text || target, target })
    from = match.index + all.length
  }
  if (from < value.length) made.push({ text: value.slice(from) })
  return made
}

export const plain = (value: string): string =>
  linked(value)
    .map(piece => piece.text)
    .join('')
