// The id of a monument in the wikitext of a photo's or a category's page: the first parameter of a
// template that the configuration names. It is read as MediaWiki reads it, by the page's own reader;
// what cannot be read or written for certain is left alone.
import { readPage, type Row, type Span } from './wikitext/page.ts'

/** The templates that hold an id, by all their names, and the local names of their namespace. */
export interface PhotoTemplates {
  names: readonly string[]
  prefixes?: readonly string[]
}

const comment = /<!--[\s\S]*?(?:-->|$)/g
/** What a text can hold only as more than an id. */
const markup = /[{}[\]<>|=\n]/
/** Signs that begin a list, a heading, a table or the like where a line starts with them. */
const lineSign = /^(?:[*#:;=!|\n]|\{\||----)/

const without = (text: string): string => text.replace(comment, '')
/** One look over the text: a pattern for blanks at an end alone starts anew at every blank within. */
const trimmed = (text: string): string => /^[ \t\r\n]*([^]*[^ \t\r\n])?/.exec(without(text))![1] ?? ''

/** Where the wiki leaves out all that follows: at the first <includeonly> without an end after it. */
function cutOf(text: string): number {
  const closing = [...text.matchAll(/<\/includeonly\s*>/gi)].at(-1)?.index
  // A tag that ends before the last closing one is closed; the text is gone through only once so.
  const opening = /<includeonly(?=[\s/>])/gi
  opening.lastIndex = closing === undefined ? 0 : text.lastIndexOf('>', closing) + 1
  const at = opening.exec(text)?.index
  return at !== undefined && text.includes('>', at) ? at : Infinity
}

interface Call {
  row: Row
  /** What stands in the first parameter, and where; none where it is not certain which that is. */
  value?: Span
  id: string
}

function callsOf(text: string, { names, prefixes = [] }: PhotoTemplates): Call[] {
  const { rows } = readPage(text, { row: [...names], header: [], prefixes: [...prefixes] })
  // The reader does not know of it.
  const cut = cutOf(text)
  return rows.flatMap((row): Call[] => {
    if (row.problem === 'unclosed' || row.span.end > cut) return []
    const named = row.params.filter(param => param.name === '1').map(param => param.valueSpan)
    const first = row.unnamed?.[0]
    // Of a number given twice the wiki takes the later one.
    const value = [...named, ...(first ? [first] : [])].sort((a, b) => b.start - a.start)[0]
    const sure = row.params.every(({ name }) => !/[{}<>&]/.test(name))
    if (!value || !sure) return [{ row, id: '' }]
    const id = trimmed(text.slice(value.start, value.end))
    return [{ row, value, id: markup.test(id) ? '' : id }]
  })
}

/** The ids that a page carries, each once. */
export const idsIn = (text: string, templates: PhotoTemplates): string[] => [
  ...new Set(callsOf(text, templates).flatMap(({ id }) => (id ? [id] : [])))
]

/** The text without a call, and without its line where it stood there alone; null where the rest would read otherwise. */
function withoutCall(text: string, { row: { span, params, unnamed = [] } }: Call): string | null {
  if (params.length + unnamed.length > 1) return null
  const before = text.slice(0, span.start)
  const line = before.slice(before.lastIndexOf('\n') + 1)
  let after = text.slice(span.end)
  if (line.trim() !== '') return before + after
  after = after.replace(/^[ \t]+/, '')
  const start = before.slice(0, before.length - line.length)
  if (after === '') return start
  if (after.startsWith('\n')) return start + after.slice(1)
  return lineSign.test(after) ? null : start + after
}

/**
 * The text with the id `from` changed to `to` in each call that has it; where the page has a call
 * with `to` already, the old one is taken out. Null where there is no such call, or where it cannot
 * be changed for certain.
 */
export function replaceId(
  text: string,
  templates: PhotoTemplates,
  from: string,
  to: string
): string | null {
  if (to.trim() !== to || to === '' || markup.test(to) || from === '' || from === to) return null
  const calls = callsOf(text, templates)
  const old = calls.filter(call => call.id === from)
  if (old.length === 0) return null
  if (calls.some(call => call.id === to)) return old.length === 1 ? withoutCall(text, old[0]!) : null
  // Put together at the end: a new text for each call would take a time that grows with its square.
  const parts: string[] = []
  let kept = 0
  for (const { value } of old.sort((a, b) => a.value!.start - b.value!.start)) {
    // The comments are blotted out, so that the id is found where it counts.
    const seen = text
      .slice(value!.start, value!.end)
      .replace(comment, found => '\0'.repeat(found.length))
    const at = seen.indexOf(from)
    if (at < 0) return null
    const start = value!.start + at
    parts.push(text.slice(kept, start), to)
    kept = start + from.length
  }
  return parts.join('') + text.slice(kept)
}
