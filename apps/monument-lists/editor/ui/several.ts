// A field that holds several choices, parted by a comma or what the list uses: which part is being
// typed, and what a pick makes of the value. What is not picked over stays as it is written.

export interface Several {
  value: string
  /** Where the cursor stands in the value. */
  cursor: number
  /** Whether something was typed since the editing began or the last pick. */
  typed: boolean
  /** What stands between two values: `, `. */
  joined: string
}

const separatorOf = (joined: string): string => joined.trim() || joined

const partsOf = ({ value, joined }: Several): string[] => value.split(separatorOf(joined))

/** The number of the part that the cursor is in. */
const partAt = (field: Several): number =>
  field.value.slice(0, field.cursor).split(separatorOf(field.joined)).length - 1

/** The values held, without the blanks around them. */
export const heldIn = (field: Several): string[] =>
  partsOf(field)
    .map(part => part.trim())
    .filter(part => part !== '')

/** What the menu is narrowed by: the part being typed, nothing when nothing was typed. */
export const soughtIn = (field: Several): string =>
  field.typed ? (partsOf(field)[partAt(field)]?.trim() ?? '') : ''

/** Whether a choice is one of those sought, by its value or by a word of its label. */
export function matches(sought: string, value: string, label: string): boolean {
  const wanted = sought.toLocaleLowerCase()
  return (
    value.toLocaleLowerCase().startsWith(wanted) ||
    label
      .toLocaleLowerCase()
      .split(/\s+/)
      .some(word => word.startsWith(wanted))
  )
}

/** The value after a choice is picked. */
export function picked(field: Several, choice: string): string {
  const { value, joined, typed } = field
  const separator = separatorOf(joined)
  const parts = partsOf(field)
  // The blank after the separator, as a part that follows another begins with.
  const space = joined.slice(joined.indexOf(separator) + separator.length)
  const put = (at: number): string => {
    const before = at === 0 ? '' : /^\s*/.exec(parts[at]!)![0] || space
    return parts.map((part, i) => (i === at ? `${before}${choice}` : part)).join(separator)
  }
  const at = typed ? partAt(field) : parts.length - 1
  // A part that a separator has begun, and that holds nothing yet.
  if (parts.length > 1 && parts[at]!.trim() === '') return put(at)
  if (typed) return put(at)
  const held = heldIn(field)
  if (held.length <= 1) return held[0] === choice ? value : choice
  if (!held.includes(choice)) return `${value}${joined}${choice}`
  return parts
    .filter(part => part.trim() !== choice)
    .join(separator)
    .trim()
}

/** The value without a separator at its end, which nothing follows. */
export function closed(value: string, joined: string): string {
  const separator = separatorOf(joined)
  let text = value.trimEnd()
  while (text.endsWith(separator)) text = text.slice(0, -separator.length).trimEnd()
  return text
}
