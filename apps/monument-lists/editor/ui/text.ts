// How wide a text is, near enough to lay the table out before it is drawn. It errs on the wide
// side: a text taken for longer than it is gets some room too much, never a cut line.

const narrow = /[ .,:;!|'’`ijlіїIІ()[\]-]/
const wide = /[mwMWМШЩЮЖФшщюжмф@—]/
const upper = /\p{Lu}/u

/** In em, the font's size. */
function charWidth(char: string): number {
  if (narrow.test(char)) return 0.34
  if (wide.test(char)) return 0.88
  if (upper.test(char)) return 0.72
  // As wide as the widest of the usual sans fonts draws a letter or a digit.
  return 0.62
}

/** In rem, for a text of a font size in rem. */
export function textWidth(text: string, size: number): number {
  let width = 0
  for (const char of text) width += charWidth(char)
  return width * size
}

export const valueSize = 0.875
export const smallSize = 0.75

/** A flag says that it is set, not what is written in it. */
export const shownValue = (kind: string, value: string, yes: string): string =>
  kind === 'flag' && value !== '' ? yes : value

/**
 * The lines of a text of a font size in rem, in a room of that many rem, as a browser wraps it:
 * word by word, and a word longer than a line broken where the line ends.
 */
export function wrappedLines(text: string, room: number, size: number): number {
  const space = textWidth(' ', size)
  // A line holds a letter at least, however small the room.
  const line = Math.max(room, size)
  let lines = 1
  let used = 0
  for (const word of text.split(/\s+/).filter(part => part !== '')) {
    const width = textWidth(word, size)
    const after = used === 0 ? width : used + space + width
    if (after <= line) {
      used = after
      continue
    }
    if (used > 0) lines += 1
    const broken = Math.max(1, Math.ceil(width / line))
    lines += broken - 1
    used = width - (broken - 1) * line
  }
  return lines
}

/** The lines, at most `lines`, of a small text in a room of that many rem. Words leave ends unused. */
export const linesIn = (text: string, room: number, lines = 4): number =>
  Math.max(1, Math.min(lines, Math.ceil((textWidth(text, smallSize) * 1.05) / Math.max(1, room))))
