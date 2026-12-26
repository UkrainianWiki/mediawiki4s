// Reading a list page into spans: its row templates, their parameters and the tables they make.
// The reading follows MediaWiki's preprocessor. Whatever is not reported here is never changed.

/** Offsets in Page.text, in UTF-16 units, the end exclusive. */
export interface Span {
  start: number
  end: number
}

/** A named parameter. An empty value has an empty span where it would stand. */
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
  layout: 'lines' | 'inline'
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
}

/** The templates of a list, by name; prefixes are the template namespace's local names. */
export interface Templates {
  row: string[]
  header: string[]
  prefixes?: string[]
}

/** A `{{`, `{{{` or `[[` that is not closed yet, with the separators at its own level. */
interface Open {
  bracket: '{' | '['
  start: number
  count: number
  template?: 'row' | 'header'
  parts: Part[]
}

/** A part after a `|`: where the `|` stands, and the first `=` of the part. */
interface Part {
  pipe: number
  equals?: number
}

/** What a table is built from, in the order of the text. */
type Mark =
  | { at: number; kind: 'heading'; heading: string }
  | { at: number; kind: 'header'; span: Span }
  | { at: number; kind: 'row'; row: Omit<Row, 'index'> }

// Tags whose content the preprocessor does not read.
const opaqueTag =
  /<(nowiki|pre|math|chem|ce|ref|references|gallery|syntaxhighlight|source|score|timeline|hiero|graph|imagemap|mapframe|maplink|templatedata)(?=[\s/>])/iy
const headingLine = /(={1,6})(.+?)\1(?:[ \t]|<!--(?:(?!-->).)*-->)*(?=\r?\n|$)/y
// The text of a template's name, up to what ends it.
const templateName = /(?:<!--[\s\S]*?-->|[^|{}[\]<>])*/y
const comment = /<!--[\s\S]*?(?:-->|$)/g
// MediaWiki trims these only: a no-break space is part of a value.
const blank = ' \t\r\n'

export function readPage(text: string, templates: Templates): Page {
  const templateOf = templateNames(templates)
  const stack: Open[] = []
  const marks: Mark[] = []
  const unclosedTags = new Set<string>()

  const unclosed = (depth: number, end: number): void => {
    const open = stack[depth]!
    marks.push({ at: open.start, kind: 'row', row: readRow(text, open, end, end, 'unclosed') })
    stack.length = depth
  }
  // Three braces or more are an argument until they close as something else.
  const openRow = (): number => stack.findIndex(open => open.template === 'row' && open.count === 2)

  let at = 0
  while (at < text.length) {
    const char = text[at]!
    if (char === '<') {
      at = afterOpaque(text, at, unclosedTags)
    } else if (char === '{' || char === '[') {
      const count = runOf(text, at, char)
      if (count >= 2) {
        const template = char === '{' ? templateOf(nameAt(text, at + count)) : undefined
        if (template === 'row' && count === 2 && startsLine(text, at)) {
          const depth = openRow()
          if (depth >= 0) unclosed(depth, at)
        }
        stack.push({ bracket: char, start: at, count, template, parts: [] })
      }
      at += count
    } else if (char === '}' || char === ']') {
      const open = stack[stack.length - 1]
      if (open === undefined || open.bracket !== (char === '}' ? '{' : '[')) {
        at += 1
        continue
      }
      // Three braces close an argument, two a template or a link; a single one is text.
      const matched = Math.min(runOf(text, at, char), open.count, char === '}' ? 3 : 2)
      if (matched < 2) {
        at += 1
        continue
      }
      stack.pop()
      const start = open.start + open.count - matched
      const end = at + matched
      if (matched === 2 && open.template === 'row') {
        marks.push({ at: start, kind: 'row', row: readRow(text, { ...open, start }, at, end) })
      } else if (matched === 2 && open.template === 'header') {
        marks.push({ at: start, kind: 'header', span: { start, end } })
      }
      // Braces left over open what now holds the closed element.
      const left = open.count - matched
      if (left >= 2) stack.push({ bracket: open.bracket, start: open.start, count: left, parts: [] })
      at = end
    } else {
      const open = stack[stack.length - 1]
      if (char === '=' && (at === 0 || text[at - 1] === '\n')) {
        headingLine.lastIndex = at
        const heading = headingLine.exec(text)
        if (heading) {
          marks.push({ at, kind: 'heading', heading: heading[2]!.replace(comment, '').trim() })
          // The `=` of a heading splits no parameter.
          at += heading[1]!.length
          continue
        }
      }
      if (open?.bracket === '{') {
        if (char === '|') {
          open.parts.push({ pipe: at })
        } else if (char === '=') {
          const part = open.parts[open.parts.length - 1]
          if (part) part.equals ??= at
        }
      }
      at += 1
    }
  }
  const depth = openRow()
  if (depth >= 0) unclosed(depth, text.length)

  return { text, ...tablesOf(marks) }
}

/** '' when absent; the last of a repeated name, as MediaWiki has it. */
export function valueOf(row: Row, field: string): string {
  return row.params.findLast(param => param.name === field)?.value ?? ''
}

/** Where reading goes on after a `<`: past a comment or an opaque tag, else past the `<` alone. */
function afterOpaque(text: string, at: number, unclosedTags: Set<string>): number {
  if (text.startsWith('<!--', at)) {
    const end = text.indexOf('-->', at + 4)
    return end < 0 ? text.length : end + 3
  }
  opaqueTag.lastIndex = at
  const tag = opaqueTag.exec(text)?.[1]?.toLowerCase()
  if (tag === undefined) return at + 1
  const opened = text.indexOf('>', at)
  if (opened < 0) return at + 1
  // Self-closing, or without a closing tag: the tag alone, with its attributes.
  if (text[opened - 1] === '/' || unclosedTags.has(tag)) return opened + 1
  const closing = new RegExp(`</${tag}\\s*>`, 'ig')
  closing.lastIndex = opened + 1
  if (closing.exec(text)) return closing.lastIndex
  // Remembered, so that a page of unclosed tags is not searched to its end at each.
  unclosedTags.add(tag)
  return opened + 1
}

function runOf(text: string, at: number, char: string): number {
  let end = at + 1
  while (text[end] === char) end += 1
  return end - at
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
function templateNames(templates: Templates): (name: string) => 'row' | 'header' | undefined {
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

function spaced(title: string): string {
  return title.replace(/[_ \t\u00a0]+/g, ' ').trim()
}

/** The row that `open` starts, its parameters ending at `close` and itself at `end`. */
function readRow(
  text: string,
  open: Open,
  close: number,
  end: number,
  problem?: 'unclosed'
): Omit<Row, 'index'> {
  const params: Param[] = []
  const names = new Set<string>()
  let positional = false
  let repeated = false
  open.parts.forEach((part, i) => {
    const partEnd = open.parts[i + 1]?.pipe ?? close
    if (part.equals === undefined) {
      // A part of blanks and comments alone, as before `}}`, is nothing to keep a row from editing.
      if (text.slice(part.pipe + 1, partEnd).replace(comment, '').trim() !== '') positional = true
      return
    }
    const nameSpan = trimmedName(text, part.pipe + 1, part.equals)
    const name = text.slice(nameSpan.start, nameSpan.end).replace(comment, '')
    const valueSpan = trimmedValue(text, part.equals + 1, partEnd)
    params.push({ name, value: text.slice(valueSpan.start, valueSpan.end), nameSpan, valueSpan })
    repeated ||= names.has(name)
    names.add(name)
  })
  const found = problem ?? (positional ? 'positional' : repeated ? 'duplicate-param' : undefined)
  return {
    span: { start: open.start, end },
    params,
    layout: open.parts.some(part => onOwnLine(text, part.pipe)) ? 'lines' : 'inline',
    ...(found && { problem: found })
  }
}

/** A name without the blanks and comments around it. */
function trimmedName(text: string, start: number, end: number): Span {
  const bare = text.slice(start, end).replace(comment, found => ' '.repeat(found.length))
  const first = bare.search(/[^ \t\r\n]/)
  if (first < 0) return { start: end, end }
  let last = bare.length
  while (blank.includes(bare[last - 1]!)) last -= 1
  return { start: start + first, end: start + last }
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
function tablesOf(marks: Mark[]): { rows: Row[]; tables: Table[] } {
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
