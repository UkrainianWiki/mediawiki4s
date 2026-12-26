// A value's wikilinks as a reader sees them, for a cell that is not being edited. Other markup, a
// file put into the page, and a link with more than a target and a text stay as written.

export interface Piece {
  text: string
  /** The page a link leads to. */
  target?: string
}

const wikilink = /\[\[([^[\]{}|\n]+)(?:\|([^[\]|\n]*))?\]\]/g

/** The names of the file namespace that every wiki knows. */
const anyFiles = ['File', 'Image']

export function linked(value: string, files: readonly string[] = []): Piece[] {
  const names = [...anyFiles, ...files].map(name => name.toLocaleLowerCase())
  // With a colon before it, a file's name is a link to its page like any other.
  const put = (target: string): boolean => {
    const colon = target.indexOf(':')
    return names.includes(target.slice(0, Math.max(0, colon)).trim().toLocaleLowerCase())
  }
  const made: Piece[] = []
  let from = 0
  for (const match of value.matchAll(wikilink)) {
    const [all, written, text] = match
    if (put(written!.trim())) continue
    const target = written!.trim().replace(/^:/, '')
    if (match.index > from) made.push({ text: value.slice(from, match.index) })
    made.push({ text: text || target, target })
    from = match.index + all.length
  }
  if (from < value.length) made.push({ text: value.slice(from) })
  return made
}

export const plain = (value: string, files?: readonly string[]): string =>
  linked(value, files)
    .map(piece => piece.text)
    .join('')
