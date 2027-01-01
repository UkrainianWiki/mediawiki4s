// What a person pastes to fill a column: lines of one cell each, or of two with tabs between, as
// spreadsheets copy them and as lists stand on other wikis.

/**
 * A cell that a spreadsheet has put in quotes: from a quote to the one before a tab or a line end,
 * quotes inside doubled.
 */
const quoted = /"((?:[^"]|"")*)"(?=\t|\n|$)/y
const plain = /[^\t\n]*/y

const at = (form: RegExp, text: string, from: number): RegExpExecArray | null => {
  form.lastIndex = from
  return form.exec(text)
}

/**
 * The lines of the text, each as its cells. The line end of the last line begins no further one.
 *
 * A cell is taken out of its quotes only where they hold what a spreadsheet quotes for: a line
 * end, a tab or a quote. A name written in quotes keeps them.
 */
export function pastedLines(pasted: string): string[][] {
  const text = pasted.replace(/\r\n?/g, '\n')
  const lines: string[][] = []
  let line: string[] = []
  let from = 0
  while (from < text.length) {
    const inside = at(quoted, text, from)?.[1]
    let cell: string
    if (inside !== undefined && /[\t\n]|""/.test(inside)) {
      cell = inside.replace(/""/g, '"')
      from = quoted.lastIndex
    } else {
      cell = at(plain, text, from)![0]
      from = plain.lastIndex
    }
    line.push(cell)
    const next = text[from]
    from += 1
    if (next === '\t') {
      if (from === text.length) line.push('')
      else continue
    }
    lines.push(line)
    line = []
  }
  // One cell with empty lines after it is one value copied with its line ends, not a column.
  const trailing = lines.slice(1).every(more => more.length === 1 && more[0] === '')
  return lines.length > 1 && trailing ? lines.slice(0, 1) : lines
}
