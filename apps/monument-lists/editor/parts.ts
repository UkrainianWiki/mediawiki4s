// Splitting a piece of wikitext at its bars, where a value or a page holds a template, a switch or a
// link. Reading a whole list page into spans is wikitext/page.ts's.
import { afterTag } from './wikitext/page.ts'

export interface Part {
  text: string
  /** Where the first `=` of the part's own stands in it. */
  equals?: number
}

// Of three `[` or more the last two open a link. A `<` may open a comment or a tag.
const token = /<|\[\[(?!\[)|\{\{\{|\{\{|\}\}\}|\}\}|[|=]|[^<[\]{}|=]+|[\s\S]/y
const linkToken = /<|\[\[(?!\[)|\]\]|\[|\]/g
const linkStart = /<|\[\[(?!\[)/g
const unparsed = /<!--|<nowiki(?=[\s/>])/iy

/**
 * Where reading goes on after the `<` at `at`: past a comment, past a tag whose content the
 * preprocessor does not read, else past the `<`. The places of one reading are asked in order.
 */
function afterOpaque(wikitext: string): (at: number) => number {
  // What the page reader keeps, so that no search for an end is made twice.
  const tags = { unclosed: new Set<string>(), nextEnd: 0 }
  return at => {
    if (!wikitext.startsWith('<!--', at)) return afterTag(wikitext, at, tags)
    const closed = wikitext.indexOf('-->', at + 4)
    return closed < 0 ? wikitext.length : closed + 3
  }
}

/**
 * Where the link ends whose `[[` stands at `start`; nothing when it is not closed. The starts are
 * asked in order. The wikitext is read once for all of them, and no further than needed.
 */
function linkEnds(wikitext: string): (start: number) => number | undefined {
  const ends = new Map<number, number>()
  const open: { start: number; brackets: number }[] = []
  const skip = afterOpaque(wikitext)
  /** The single `[` read so far, less the single `]`. */
  let brackets = 0
  let at: number | undefined
  return start => {
    at ??= start
    while (!ends.has(start) && at < wikitext.length) {
      linkToken.lastIndex = at
      const found = linkToken.exec(wikitext)
      if (found === null) {
        at = wikitext.length
        break
      }
      const [next] = found
      at = linkToken.lastIndex
      if (next === '<') at = skip(found.index)
      else if (next === '[[') open.push({ start: found.index, brackets })
      else if (next !== ']]') brackets += next === '[' ? 1 : -1
      else {
        const link = open.pop()
        if (link === undefined) continue
        // Of `]]]` after a label with an open `[` the first closes that one.
        if (wikitext[at] === ']' && brackets > link.brackets) {
          at += 1
          brackets -= 1
        }
        ends.set(link.start, at)
      }
    }
    return ends.get(start)
  }
}

/**
 * The parts between the bars from `from` on, up to the end or to a closing of braces that was not
 * opened there. The bars of templates, parameters, links, comments and tags whose content the
 * preprocessor does not read part nothing.
 */
export function partsFrom(wikitext: string, from: number): Part[] {
  const parts: Part[] = [{ text: '' }]
  /** The closings that are awaited, of the templates and parameters inside. */
  const open: string[] = []
  const skip = afterOpaque(wikitext)
  const linkEnd = linkEnds(wikitext)
  let at = from
  while (at < wikitext.length) {
    token.lastIndex = at
    let next = token.exec(wikitext)![0]
    if (next === '<') next = wikitext.slice(at, skip(at))
    else if (next === '[[') next = wikitext.slice(at, linkEnd(at) ?? at + 2)
    else if (next === '{{{') open.push('}}}')
    else if (next === '{{') open.push('}}')
    else if (next === '}}}' || next === '}}') {
      const awaited = open.pop()
      if (awaited === undefined) break
      // Three braces may close a template and leave one.
      next = next.slice(0, awaited.length)
    } else if (next === '|' && open.length === 0) {
      parts.push({ text: '' })
      at += 1
      continue
    }
    const part = parts.at(-1)!
    if (next === '=' && open.length === 0) part.equals ??= part.text.length
    part.text += next
    at += next.length
  }
  return parts
}

/** The wikitext with each link replaced by its label; those of comments and nowiki stay. */
export function unlinked(wikitext: string): string {
  const skip = afterOpaque(wikitext)
  const linkEnd = linkEnds(wikitext)
  let written = ''
  let done = 0
  let at = 0
  for (;;) {
    linkStart.lastIndex = at
    const found = linkStart.exec(wikitext)
    if (found === null) return written + wikitext.slice(done)
    const start = found.index
    at = linkStart.lastIndex
    if (found[0] === '<') {
      // A link in a reference is a link; in a comment or nowiki it is text.
      unparsed.lastIndex = start
      if (unparsed.test(wikitext)) at = skip(start)
      continue
    }
    const end = linkEnd(start)
    if (end === undefined) continue
    // The last part is the label, of a link to a file the caption.
    const label = partsFrom(wikitext.slice(start + 2, end - 2), 0).at(-1)!.text
    written += wikitext.slice(done, start) + unlinked(label)
    done = end
    at = end
  }
}
