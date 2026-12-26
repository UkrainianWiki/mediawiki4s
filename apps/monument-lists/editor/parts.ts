// Splitting a piece of wikitext at its bars, where a value or a page holds a template, a switch or a
// link. Reading a whole list page into spans is wikitext/page.ts's.

export interface Part {
  text: string
  /** Where the first `=` of the part's own stands in it. */
  equals?: number
}

const nowiki = String.raw`<nowiki\s*>[\s\S]*?<\/nowiki\s*>`
const token = new RegExp(
  String.raw`${nowiki}|\[\[|\{\{\{|\{\{|\}\}\}|\}\}|[|=]|[^<[\]{}|=]+|[\s\S]`,
  'iy'
)
const linkToken = new RegExp(String.raw`${nowiki}|\[\[|\]\]`, 'ig')
const linkStart = new RegExp(String.raw`${nowiki}|\[\[`, 'ig')

/** Where the link ends whose `[[` stands before `from`; nothing when it is not closed. */
function linkEnd(wikitext: string, from: number): number | undefined {
  linkToken.lastIndex = from
  let depth = 1
  for (let found = linkToken.exec(wikitext); found; found = linkToken.exec(wikitext)) {
    if (found[0] === '[[') depth += 1
    else if (found[0] === ']]') depth -= 1
    if (depth > 0) continue
    const end = linkToken.lastIndex
    // Of `]]]` after a label with an open `[` the first closes that one.
    const label = wikitext.slice(from, end - 2)
    const bracketOpen = label.split('[').length > label.split(']').length
    return wikitext[end] === ']' && bracketOpen ? end + 1 : end
  }
  return undefined
}

/**
 * The parts between the bars from `from` on, up to the end or to a closing of braces that was not
 * opened there. The bars of templates, parameters, links and nowiki inside part nothing.
 */
export function partsFrom(wikitext: string, from: number): Part[] {
  const parts: Part[] = [{ text: '' }]
  /** The closings that are awaited, of the templates and parameters inside. */
  const open: string[] = []
  let at = from
  while (at < wikitext.length) {
    token.lastIndex = at
    let next = token.exec(wikitext)![0]
    if (next === '[[') next = wikitext.slice(at, linkEnd(wikitext, at + 2) ?? at + 2)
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

/** The wikitext with each link replaced by its label. */
export function unlinked(wikitext: string): string {
  let written = ''
  let done = 0
  linkStart.lastIndex = 0
  for (let found = linkStart.exec(wikitext); found; found = linkStart.exec(wikitext)) {
    if (found[0] !== '[[') continue
    const from = linkStart.lastIndex
    const end = linkEnd(wikitext, from)
    if (end === undefined) continue
    // The last part is the label, of a link to a file the caption.
    const label = partsFrom(wikitext.slice(from, end - 2), 0).at(-1)!.text
    written += wikitext.slice(done, found.index) + unlinked(label)
    done = end
    linkStart.lastIndex = end
  }
  return written + wikitext.slice(done)
}
