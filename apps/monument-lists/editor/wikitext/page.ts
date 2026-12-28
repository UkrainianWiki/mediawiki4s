// Reading a list page into spans: its row templates, their parameters and the tables they make.
// The reading follows MediaWiki's preprocessor. Whatever is not reported here is never changed.

/** Offsets in Page.text, in UTF-16 units, the end exclusive. */
export interface Span {
  start: number
  end: number
}

/**
 * A named parameter. An empty value has an empty span where it would stand.
 * The name leaves out comments, so nameSpan may hold one that is not in it.
 */
export interface Param {
  name: string
  value: string
  nameSpan: Span
  valueSpan: Span
}

export interface Row {
  index: number
  span: Span
  params: Param[]
  /** The parts without a name, each whole between its bars; absent where every part has one. */
  unnamed?: Span[]
  layout: 'lines' | 'inline'
  /** An unclosed row may run to the end of the text: it must not be edited, moved or deleted. */
  problem?: 'unclosed' | 'positional' | 'duplicate-param'
}

export interface Table {
  heading: string
  header?: Span
  rows: number[]
}

export interface Page {
  text: string
  rows: Row[]
  tables: Table[]
  /** Where the lines start that are read as headings, those within templates and links too. */
  headingLines: number[]
  /** What the page was read with, to read a changed text the same way. */
  templates: Templates
}

/** The templates of a list, by name; prefixes are the template namespace's local names. */
export interface Templates {
  row: string[]
  header: string[]
  prefixes?: string[]
}

/**
 * What is not closed yet, with the separators at its own level: a `{{`, `{{{`, `[[` or `-{`
 * (language conversion, whose bracket is `-`), or a line that starts with `=`, whose bracket is `=`
 * and whose count is that of the `=`.
 */
interface Open {
  bracket: '{' | '[' | '-' | '='
  start: number
  count: number
  template?: 'row' | 'header'
  /** Braces that a `-` stands right before. */
  dash?: true | boolean
  parts: Part[]
}

/** A part after a `|`: where the `|` stands, and the first `=` of the part. */
interface Part {
  pipe: number
  equals?: number
  /** Whether anything but blanks and comments stands in the part. */
  filled?: boolean
}

/** The comments read so far. */
interface Comments {
  starts: number[]
  startByEnd: Map<number, number>
}

/** What a table is built from, in the order of the text. */
type Mark =
  | { at: number; kind: 'heading'; heading: string }
  | { at: number; kind: 'header'; span: Span }
  | { at: number; kind: 'row'; row: Omit<Row, 'index'> }

// Tags whose content the preprocessor does not read: the extension tags of the Ukrainian, Dutch
// and German Wikipedias, Commons and Wikidata together (their siteinfo, 2026-12-26), and
// includeonly, whose content a viewed page leaves out.
export const opaqueTags = [
  ...['abschnitt', 'article-guidance', 'categorytree', 'ce', 'charinsert', 'chem', 'gallery'],
  ...['graph', 'hiero', 'imagemap', 'indicator', 'inputbox', 'langconvert', 'languages'],
  ...['mapframe', 'maplink', 'math', 'nowiki', 'page-collection', 'phonos', 'poem', 'pre', 'ref'],
  ...['references', 'score', 'section', 'source', 'syntaxhighlight', 'templatedata'],
  ...['templatestyles', 'timeline', 'includeonly']
]
const opaqueTag = new RegExp(`<(${opaqueTags.join('|')})(?=[\\s/>])`, 'iy')
// The text of a template's name, up to what ends it.
const templateName = /(?:<!--[\s\S]*?-->|[^|{}[\]<>])*/y
const comment = /<!--[\s\S]*?(?:-->|$)/g
// MediaWiki trims these only: a no-break space is part of a value.
const blank = ' \t\r\n'
const longName = 200

export function readPage(text: string, templates: Templates): Page {
  const templateOf = templateNames(templates)
  const stack: Open[] = []
  const marks: Mark[] = []
  const headingLines: number[] = []
  const comments: Comments = { starts: [], startByEnd: new Map() }
  const tags: Tags = { unclosed: new Set(), nextEnd: 0 }
  // Where in the stack the outermost open row is, -1 when no row is open.
  let openRow = -1

  const unclosedRow = (end: number): void => {
    const open = stack[openRow]!
    const row = readRow(text, comments, open, end, end, 'unclosed')
    marks.push({ at: open.start, kind: 'row', row })
    stack.length = openRow
    openRow = -1
  }
  // Something but blanks and comments stands in the current part.
  const fill = (): void => {
    const open = stack[stack.length - 1]
    const part = open?.parts[open.parts.length - 1]
    if (part) part.filled = true
  }
  const endHeading = (end: number): void => {
    const { start, count } = stack.pop()!
    const heading = headingOf(text, comments, start, count, end)
    if (heading !== undefined) marks.push({ at: start, kind: 'heading', heading })
  }

  let at = 0
  while (at < text.length) {
    const char = text[at]!
    const open = stack[stack.length - 1]
    if (char === '<') {
      if (text.startsWith('<!--', at)) {
        const closed = text.indexOf('-->', at + 4)
        const end = closed < 0 ? text.length : closed + 3
        comments.starts.push(at)
        comments.startByEnd.set(end, at)
        at = end
      } else {
        fill()
        at = afterTag(text, at, tags)
      }
    } else if (char === '-' && text[at + 1] === '{' && text[at + 2] !== '{') {
      // Before two braces or more the `-` is text and they open as ever (Preprocessor_Hash).
      fill()
      stack.push({ bracket: '-', start: at, count: 2, parts: [] })
      at += 2
    } else if (char === '-' && text[at + 1] === '{') {
      fill()
      const count = runOf(text, at + 1, '{', text.length)
      at += 1
      const template = templateOf(nameAt(text, at + count))
      if (template === 'row' && count === 2) {
        if (openRow >= 0 && startsLine(text, at)) unclosedRow(at)
        if (openRow < 0) openRow = stack.length
      }
      stack.push({ bracket: '{', start: at, count, template, parts: [], dash: true })
      at += count
    } else if (char === '}' && open?.bracket === '-' && text[at + 1] === '-') {
      stack.pop()
      at += 2
    } else if (char === '{' || char === '[') {
      fill()
      const count = runOf(text, at, char, text.length)
      if (count >= 2) {
        const template = char === '{' ? templateOf(nameAt(text, at + count)) : undefined
        // Three braces or more are an argument until they close as something else.
        if (template === 'row' && count === 2) {
          if (openRow >= 0 && startsLine(text, at)) unclosedRow(at)
          if (openRow < 0) openRow = stack.length
        }
        stack.push({ bracket: char, start: at, count, template, parts: [] })
      }
      at += count
    } else if (char === '}' || char === ']') {
      // Three braces close an argument, two a template or a link; a single one is text.
      const most = char === '}' ? 3 : 2
      const matched =
        open?.bracket === (char === '}' ? '{' : '[')
          ? runOf(text, at, char, Math.min(open.count, most))
          : 0
      if (open === undefined || matched < 2) {
        fill()
        at += 1
        continue
      }
      stack.pop()
      if (stack.length === openRow) openRow = -1
      const start = open.start + open.count - matched
      const end = at + matched
      if (matched === 2 && open.template === 'row') {
        const row = readRow(text, comments, { ...open, start }, at, end)
        marks.push({ at: start, kind: 'row', row })
      } else if (matched === 2 && open.template === 'header') {
        marks.push({ at: start, kind: 'header', span: { start, end } })
      }
      // Braces left over open what now holds the closed element.
      const left = open.count - matched
      if (left >= 2) {
        const { bracket, dash } = open
        stack.push({ bracket, start: open.start, count: left, parts: [], dash })
      } else if (left === 1 && open.dash) {
        // The one brace left of `-{{{` is conversion markup with the `-`.
        stack.push({ bracket: '-', start: open.start - 1, count: 2, parts: [] })
      }
      at = end
    } else if (char === '\n' && open?.bracket === '=') {
      endHeading(at)
      at += 1
    } else if (char === '|' && (open?.bracket === '{' || open?.bracket === '-')) {
      open.parts.push({ pipe: at })
      at += 1
    } else {
      if (!blank.includes(char)) fill()
      const part =
        open?.bracket === '{' || open?.bracket === '-' ? open.parts[open.parts.length - 1] : undefined
      if (char === '=' && (at === 0 || text[at - 1] === '\n')) {
        const count = runOf(text, at, char, 6)
        // A single `=` that the part waits for separates it; any other starts a heading.
        if (count > 1 || part === undefined || part.equals !== undefined) {
          stack.push({ bracket: '=', start: at, count, parts: [] })
          headingLines.push(at)
          at += count
          continue
        }
      }
      if (char === '=' && part) part.equals ??= at
      at += 1
    }
  }
  while (stack[stack.length - 1]?.bracket === '=') endHeading(text.length)
  if (openRow >= 0) unclosedRow(text.length)

  return { text, headingLines, templates, ...tablesOf(marks) }
}

/** '' when absent; the last of a repeated name, as MediaWiki has it. */
export function valueOf(row: Row, field: string): string {
  return row.params.findLast(param => param.name === field)?.value ?? ''
}

/** What is known of the tags ahead, so that no search for an end is made twice. */
interface Tags {
  unclosed: Set<string>
  /** The first `>` at or after the last tag read, -1 when there is none. */
  nextEnd: number
}

/** Where reading goes on after a `<` that opens no comment: past an opaque tag, else past it. */
export function afterTag(text: string, at: number, tags: Tags): number {
  opaqueTag.lastIndex = at
  const tag = opaqueTag.exec(text)?.[1]?.toLowerCase()
  if (tag === undefined) return at + 1
  if (tags.nextEnd >= 0 && tags.nextEnd <= at) tags.nextEnd = text.indexOf('>', at)
  const opened = tags.nextEnd
  if (opened < 0) return at + 1
  // Self-closing, or without a closing tag: the tag alone, with its attributes.
  if (text[opened - 1] === '/' || tags.unclosed.has(tag)) return opened + 1
  const closing = new RegExp(`</${tag}\\s*>`, 'ig')
  closing.lastIndex = opened + 1
  if (closing.exec(text)) return closing.lastIndex
  // Remembered, so that a page of unclosed tags is not searched to its end at each.
  tags.unclosed.add(tag)
  return opened + 1
}

/** How many of `char` stand at `at`, counted up to `most`. */
function runOf(text: string, at: number, char: string, most: number): number {
  let count = 1
  while (count < most && text[at + count] === char) count += 1
  return count
}

/**
 * The text of the heading that the line from `start` to `end` makes, `open` being the number of
 * its first `=`; nothing when it is no heading, or has more lines than one.
 */
function headingOf(
  text: string,
  comments: Comments,
  start: number,
  open: number,
  end: number
): string | undefined {
  const newline = text.indexOf('\n', start)
  if (newline >= 0 && newline < end) return undefined
  const close = beforeBlanks(text, comments, start, end)
  let equals = 0
  while (close - equals > start && text[close - equals - 1] === '=') equals += 1
  // A line of `=` alone is split in two, with at least one `=` left between.
  const level =
    close - equals === start
      ? Math.min(6, Math.floor((equals - 1) / 2))
      : Math.min(equals, open)
  if (level <= 0) return undefined
  return text.slice(start + level, close - level).replace(comment, '').trim()
}

/** Where the blanks and comments that end the text from `start` to `end` begin. */
function beforeBlanks(text: string, comments: Comments, start: number, end: number): number {
  let at = end
  while (at > start) {
    const opened = comments.startByEnd.get(at)
    if (opened !== undefined && opened >= start) at = opened
    else if (blank.includes(text[at - 1]!)) at -= 1
    else break
  }
  return at
}

function startsLine(text: string, at: number): boolean {
  let before = at - 1
  while (text[before] === ' ' || text[before] === '\t') before -= 1
  return before < 0 || text[before] === '\n'
}

/** The name of the template that opens before `at`, '' when what stands there is no plain name. */
function nameAt(text: string, at: number): string {
  templateName.lastIndex = at
  const name = templateName.exec(text)![0]
  const next = text[at + name.length]
  return next === undefined || next === '|' || next === '}' ? name : ''
}

/** Tells the row and header templates by a name as it stands in the text. */
export function templateNames(templates: Templates): (name: string) => 'row' | 'header' | undefined {
  const prefixes = new Set(
    ['Template', ...(templates.prefixes ?? [])].map(prefix => spaced(prefix.replace(/:$/, '')).toLowerCase())
  )
  const normal = (name: string): string => {
    let title = spaced(name.replace(comment, ''))
    const colon = title.indexOf(':')
    if (colon >= 0 && prefixes.has(title.slice(0, colon).trim().toLowerCase())) {
      title = title.slice(colon + 1).trim()
    }
    return title.charAt(0).toUpperCase() + title.slice(1)
  }
  const rows = new Set(templates.row.map(normal))
  const headers = new Set(templates.header.map(normal))
  return name => {
    const title = normal(name)
    return rows.has(title) ? 'row' : headers.has(title) ? 'header' : undefined
  }
}

/** The template's name as a row is written with it, comments left out. */
export function writtenName(text: string, { span }: Pick<Row, 'span'>): string {
  const call = text.slice(span.start + 2, span.end).replace(comment, '')
  return call.slice(0, call.search(/\||\}\}|$/)).trim()
}

function spaced(title: string): string {
  return title.replace(/[_ \t\u00a0]+/g, ' ').trim()
}

/** The row that `open` starts, its parameters ending at `close` and itself at `end`. */
function readRow(
  text: string,
  comments: Comments,
  open: Open,
  close: number,
  end: number,
  problem?: 'unclosed'
): Omit<Row, 'index'> {
  const params: Param[] = []
  const names = new Set<string>()
  // Long names, which may hold nested rows, are compared and kept out of the Set: measured, a Set
  // of them takes memory by all their lengths together.
  const longNames: string[] = []
  const unnamed: Span[] = []
  let positional = false
  let repeated = false
  open.parts.forEach((part, i) => {
    const partEnd = open.parts[i + 1]?.pipe ?? close
    if (part.equals === undefined) {
      // A part of blanks and comments alone, as before `}}`, is nothing to keep a row from editing.
      positional ||= part.filled === true
      unnamed.push({ start: part.pipe + 1, end: partEnd })
      return
    }
    const nameSpan = trimmedName(text, comments, part.pipe + 1, part.equals)
    const written = text.slice(nameSpan.start, nameSpan.end)
    // Looked up, not searched for: a name may hold rows nested in one another.
    const name = holdsComment(comments, nameSpan) ? written.replace(comment, '') : written
    const valueSpan = trimmedValue(text, part.equals + 1, partEnd)
    params.push({ name, value: text.slice(valueSpan.start, valueSpan.end), nameSpan, valueSpan })
    if (name.length > longName) {
      repeated ||= longNames.includes(name)
      longNames.push(name)
    } else {
      repeated ||= names.has(name)
      names.add(name)
    }
  })
  const found = problem ?? (positional ? 'positional' : repeated ? 'duplicate-param' : undefined)
  return {
    span: { start: open.start, end },
    params,
    ...(unnamed.length > 0 && { unnamed }),
    layout: open.parts.some(part => onOwnLine(text, part.pipe)) ? 'lines' : 'inline',
    ...(found && { problem: found })
  }
}

/** A name without the blanks and comments around it. */
function trimmedName(text: string, comments: Comments, start: number, end: number): Span {
  let first = start
  while (first < end) {
    if (text.startsWith('<!--', first)) first = text.indexOf('-->', first + 4) + 3
    else if (blank.includes(text[first]!)) first += 1
    else break
  }
  if (first >= end) return { start: end, end }
  return { start: first, end: beforeBlanks(text, comments, first, end) }
}

function holdsComment({ starts }: Comments, span: Span): boolean {
  let low = 0
  let high = starts.length
  while (low < high) {
    const middle = (low + high) >> 1
    if (starts[middle]! < span.start) low = middle + 1
    else high = middle
  }
  return low < starts.length && starts[low]! < span.end
}

/** A value without the blanks around it; an empty one stands after `=` and the blanks of its line. */
function trimmedValue(text: string, start: number, end: number): Span {
  let first = start
  while (first < end && blank.includes(text[first]!)) first += 1
  if (first === end) {
    let at = start
    while (at < end && (text[at] === ' ' || text[at] === '\t')) at += 1
    return { start: at, end: at }
  }
  let last = end
  while (blank.includes(text[last - 1]!)) last -= 1
  return { start: first, end: last }
}

/** Whether a line ends next to the `|`, before it or after it. */
function onOwnLine(text: string, pipe: number): boolean {
  let before = pipe - 1
  while (text[before] === ' ' || text[before] === '\t') before -= 1
  let after = pipe + 1
  while (text[after] === ' ' || text[after] === '\t' || text[after] === '\r') after += 1
  return text[before] === '\n' || text[after] === '\n'
}

/** Rows in text order, each in the table of the last header or heading before it. */
function tablesOf(marks: Mark[]): Pick<Page, 'rows' | 'tables'> {
  const rows: Row[] = []
  const tables: Table[] = []
  let heading = ''
  let table: Table | undefined
  for (const mark of marks.sort((a, b) => a.at - b.at)) {
    if (mark.kind === 'heading') {
      heading = mark.heading
      table = undefined
    } else if (mark.kind === 'header') {
      table = { heading, header: mark.span, rows: [] }
      tables.push(table)
    } else {
      if (table === undefined) {
        table = { heading, rows: [] }
        tables.push(table)
      }
      table.rows.push(rows.length)
      rows.push({ index: rows.length, ...mark.row })
    }
  }
  return { rows, tables }
}
