// Checking the reader and the writer against real list pages:
//   npm run corpus -- {folder} {config} [{more}] [--compare {file} | --fields]
// Every *.jsonl of the folder holds pages as lines of {title, text}. The config is JSON with the
// templates of the lists and their id fields, or a source of the monuments database with, or
// without, the file beside it: then the fields that neither names are counted, and --fields does
// only that. The file to compare with holds another reading of the pages as lines of
// {title, rows: [[name, value], ...][]}. The rows of the two readings are matched by what they
// hold: their order is not compared.
import { createReadStream, readdirSync, readFileSync } from 'node:fs'

import { listConfig, type ErfgoedSource, type MoreConfig } from '../config/lists.ts'
import { applyChanges, ChangeError, type Change } from '../editor/wikitext/change.ts'
import { readPage, type Page, type Row, type Templates } from '../editor/wikitext/page.ts'

export interface Config {
  templates: Templates
  idFields: string[]
  /** The fields a country's files know. */
  named?: string[]
}

export interface Checked {
  rows: number
  /** The rows that may not be changed, by their problem. */
  problems: Partial<Record<NonNullable<Row['problem']>, number>>
  /** The sound rows whose value was changed and set back. */
  changed: number
  /** The sound rows left alone, having no filled field but ids. */
  unfilled: number
  /** What did not give the text of the page again. */
  failures: string[]
}

type Params = [string, string][]
type SetChange = Extract<Change, { kind: 'set' }>

const usage = 'Usage: npm run corpus -- {folder} {config} [{more}] [--compare {file} | --fields]'
const probe = 'ZZ'
const shown = 100

/** What the checks take, of a config file as read: itself, or made of a source. */
export function configFrom(json: Config | ErfgoedSource, more?: MoreConfig): Config {
  if (!('rowTemplate' in json)) return json as Config
  const { templates, idFields, fields } = listConfig(json, more)
  return { templates, idFields, named: fields.map(field => field.name) }
}

/** Counts, for every field that is not named, the rows that hold it. */
export function tallyUnnamed(
  text: string,
  { templates }: Config,
  named: Set<string>,
  counts: Map<string, number>
): void {
  for (const row of readPage(text, templates).rows) {
    for (const name of new Set(row.params.map(param => param.name))) {
      if (!named.has(name)) counts.set(name, (counts.get(name) ?? 0) + 1)
    }
  }
}

export function mostFrequent(counts: Map<string, number>): [string, number][] {
  return [...counts].sort(([, a], [, b]) => b - a)
}

/** Writes nothing back, then changes a value of every sound row and puts it back again. */
export function checkPage(text: string, { templates, idFields }: Config): Checked {
  const page = readPage(text, templates)
  const problems: Checked['problems'] = {}
  for (const { problem } of page.rows) {
    if (problem) problems[problem] = (problems[problem] ?? 0) + 1
  }
  const failures: string[] = []
  const layout = { rowTemplate: templates.row[0]!, order: [] }
  const write = (on: Page, changes: Change[]): string => applyChanges(on, changes, layout)
  let changed = 0
  let unfilled = 0
  try {
    if (write(page, []) !== text) failures.push('No change gives another text')
    let changes: SetChange[] = page.rows.flatMap(row => {
      const param = row.params.find(p => p.value !== '' && !idFields.includes(p.name))
      if (row.problem) return []
      if (param === undefined) {
        unfilled += 1
        return []
      }
      const { name: field, value: from } = param
      return [{ kind: 'set', row: row.index, field, from, to: probe, source: { kind: 'person' } }]
    })
    // A refusal names the change at fault: it is told, and the others are tried without it.
    let written: string | undefined
    while (written === undefined) {
      try {
        written = write(page, changes)
      } catch (error) {
        const at = changes.indexOf((error as ChangeError).change as SetChange)
        if (at < 0) throw error
        failures.push((error as ChangeError).message)
        changes = changes.toSpliced(at, 1)
      }
    }
    const back = changes.map(change => ({ ...change, from: probe, to: change.from }))
    changed = changes.length
    if (write(readPage(written, templates), back) !== text) {
      failures.push('The values set back give another text')
    }
  } catch (error) {
    if (!(error instanceof ChangeError)) throw error
    failures.push(error.message)
  }
  return { rows: page.rows.length, problems, changed, unfilled, failures }
}

/** The titles of another reading that no page of the folder has. */
export function lacking(titles: Iterable<string>, read: Set<string>): string[] {
  return [...titles].filter(title => !read.has(title))
}

/** Where the rows read here differ from those of another reading. */
export function differences(text: string, theirs: Params[], { templates }: Config): string[] {
  const ours = readPage(text, templates).rows.map(row =>
    row.params.map(({ name, value }): [string, string] => [name, value])
  )
  // Rows that both have are set aside first, so that one missing row does not shift the rest.
  const unmatched = new Map<string, number[]>()
  theirs.forEach((row, i) => {
    const key = JSON.stringify(row)
    if (unmatched.has(key)) unmatched.get(key)!.push(i)
    else unmatched.set(key, [i])
  })
  const here = ours.flatMap((row, i) => {
    return unmatched.get(JSON.stringify(row))?.shift() === undefined ? [i] : []
  })
  const there = [...unmatched.values()].flat().sort((a, b) => a - b)

  const found: string[] = []
  if (ours.length !== theirs.length) found.push(`${ours.length} rows here, ${theirs.length} there`)
  // With rows missing on one side, those left are paired only where they share a parameter.
  for (const i of here) {
    const mine = ours[i]!
    const alike = (row: Params): boolean =>
      row.some(([name, value]) => mine.some(([n, v]) => n === name && v === value))
    const at = there.findIndex(j => ours.length === theirs.length || alike(theirs[j]!))
    if (at < 0) found.push(`row ${i} only here: ${clipped(Object.fromEntries(mine))}`)
    else found.push(...fieldDifferences(i, mine, theirs[there.splice(at, 1)[0]!]!))
  }
  found.push(...there.map(j => `row ${j} only there: ${clipped(Object.fromEntries(theirs[j]!))}`))
  return found
}

function fieldDifferences(row: number, ours: Params, theirs: Params): string[] {
  const mine = new Map(ours)
  const other = new Map(theirs)
  const names = [...new Set([...mine.keys(), ...other.keys()])]
  const found = names
    .filter(name => mine.get(name) !== other.get(name))
    .map(name => {
      const [here, there] = [clipped(mine.get(name)), clipped(other.get(name))]
      return `row ${row}: ${name}: ${here} here, ${there} there`
    })
  return found.length ? found : [`row ${row}: the parameters differ in order or number`]
}

function clipped(value: unknown): string {
  const written = JSON.stringify(value) ?? 'nothing'
  return written.length > shown ? `${written.slice(0, shown)}…` : written
}

/** The lines of a text that comes in chunks; a line ends at a line feed only, as in JSON lines. */
export async function* lines(chunks: AsyncIterable<string>): AsyncIterable<string> {
  let rest: string[] = []
  for await (const chunk of chunks) {
    const [first, ...others] = chunk.split('\n')
    rest.push(first!)
    if (others.length === 0) continue
    const last = others.pop()!
    for (const line of [rest.join(''), ...others]) if (line !== '') yield line
    rest = [last]
  }
  const line = rest.join('')
  if (line !== '') yield line
}

async function* records<T>(path: string): AsyncIterable<T> {
  for await (const line of lines(createReadStream(path, 'utf8'))) yield JSON.parse(line) as T
}

async function main(args: string[]): Promise<void> {
  const [folder, configFile, ...rest] = args
  const moreFile = rest[0]?.startsWith('--') === false ? rest.shift() : undefined
  const [option, compareFile] = rest
  const compares = option === '--compare' && compareFile !== undefined
  const fieldsOnly = option === '--fields'
  const known = compares ? 2 : fieldsOnly ? 1 : 0
  if (folder === undefined || configFile === undefined || rest.length !== known) {
    console.error(usage)
    process.exitCode = 2
    return
  }
  const json = (file: string): unknown => JSON.parse(readFileSync(file, 'utf8'))
  const more = moreFile === undefined ? undefined : (json(moreFile) as MoreConfig)
  const config = configFrom(json(configFile) as Config | ErfgoedSource, more)
  const named = config.named && new Set(config.named)
  const unnamed = new Map<string, number>()
  if (fieldsOnly && !named) {
    console.error('--fields needs a source, which names the fields')
    process.exitCode = 2
    return
  }
  const theirs = new Map<string, Params[]>()
  if (compares) {
    for await (const { title, rows } of records<{ title: string; rows: Params[] }>(compareFile)) {
      theirs.set(title, rows)
    }
  }
  const files = readdirSync(folder)
    .filter(name => name.endsWith('.jsonl'))
    .sort()
  if (files.length === 0) {
    console.error('No *.jsonl in the folder')
    process.exitCode = 2
  }
  const read = new Set<string>()
  for (const file of files) {
    let pages = 0
    let changed = 0
    let unfilled = 0
    let rows = 0
    let failed = 0
    let differing = 0
    let alone = 0
    const problems: Record<string, number> = {}
    for await (const { title, text } of records<{ title: string; text: string }>(`${folder}/${file}`)) {
      if (named) tallyUnnamed(text, config, named, unnamed)
      if (fieldsOnly) continue
      const checked = checkPage(text, config)
      pages += 1
      read.add(title)
      rows += checked.rows
      changed += checked.changed
      unfilled += checked.unfilled
      for (const [kind, count] of Object.entries(checked.problems)) {
        problems[kind] = (problems[kind] ?? 0) + count
      }
      if (checked.failures.length) failed += 1
      for (const failure of checked.failures) console.log(`${title}: ${failure}`)
      if (!compares) continue
      const other = theirs.get(title)
      if (other === undefined) {
        alone += 1
        continue
      }
      const found = differences(text, other, config)
      if (found.length) differing += 1
      for (const difference of found) console.log(`${title}: ${difference}`)
    }
    if (fieldsOnly) continue
    const counted = Object.entries(problems).map(([kind, count]) => `${kind} ${count}`)
    console.log(
      `${file}: ${pages} pages, ${rows} rows, ${changed} changed, ` +
        `${unfilled} with nothing to change, problems: ${counted.join(', ') || 'none'}; ` +
        `pages that do not give their text again: ${failed}` +
        (compares ? `; pages that differ: ${differing}, not in the comparison: ${alone}` : '')
    )
    if (failed > 0) process.exitCode = 1
  }
  if (named) {
    console.log(`fields that no file names: ${unnamed.size}`)
    for (const [name, rows] of mostFrequent(unnamed)) console.log(`  ${clipped(name)}: ${rows} rows`)
  }
  const missing = lacking(theirs.keys(), read)
  for (const title of missing) console.log(`${title}: in the comparison, not in the folder`)
  if (compares) console.log(`titles of the comparison that the folder lacks: ${missing.length}`)
}

if (import.meta.main) await main(process.argv.slice(2))
