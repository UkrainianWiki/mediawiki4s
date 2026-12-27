// Finding broken rows in the lists, now and in their history:
//   npm run broken -- {config} [{more}] --pages {folder}
//   npm run broken -- {config} [{more}] --history {file} --api {address} --out {file}
//   npm run broken -- --summary {file}
// The config and the pages of a folder are as corpus.ts takes them. The history file holds page ids
// or titles, a line each. No account name is asked for or written.
import { createHash } from 'node:crypto'
import {
  appendFileSync,
  createReadStream,
  existsSync,
  readdirSync,
  readFileSync,
  renameSync,
  writeFileSync
} from 'node:fs'

import {
  listConfig,
  type ErfgoedSource,
  type ListConfig,
  type MoreConfig
} from '../config/lists.ts'
import { found, type Found } from '../editor/detect.ts'
import { readPage, valueOf, type Page } from '../editor/wikitext/page.ts'
import { lines } from './corpus.ts'

export interface Deps {
  fetch: (url: string, init: RequestInit) => Promise<Response>
  sleep: (ms: number) => Promise<void>
  /** A file's text, nothing when there is none. */
  read: (path: string) => string | undefined
  write: (path: string, text: string) => void
  rename: (from: string, to: string) => void
  append: (path: string, text: string) => void
  /** The pages of a folder's *.jsonl. */
  pages: (folder: string) => AsyncIterable<{ title: string; text: string }>
  print: (line: string) => void
  tell: (line: string) => void
  env: Record<string, string | undefined>
}

export interface Broken {
  kind: Found['kind']
  row?: number
  id: string
  field?: string
  name?: string
  near?: string
  count?: number
}

interface Version {
  revid: number
  timestamp: string
  content: string
}

/** The signs of one kind that an edit brought, and the edit after which none of them was left. */
interface Break {
  revid: number
  at: string
  kind: string
  keys: string[]
  ids: string[]
  mended?: Version
}

const usage = [
  'Usage: npm run broken -- {config} [{more}] --pages {folder}',
  '       npm run broken -- {config} [{more}] --history {file} --api {address} --out {file}',
  '       npm run broken -- --summary {file}'
].join('\n')
const project = 'mediawiki4s/0.1 (https://github.com/UkrainianWiki/mediawiki4s)'
const columns = 'revision\ttime\tkind\trows\trow_ids\tmended_by\tmended_at\tpage_id'
const summaryColumns = 'kind\tedits\tpages\tmended\tmedian_days\tover_a_year\tnot_mended'
// The signs of what is no row: told apart by their number, not by the row they stand by.
const counted = new Set([
  ...['stray-close', 'text-after', 'commented-out', 'swallowed', 'no-header', 'row-name']
])
const refusals = new Set(['maxlag', 'ratelimited', 'readonly'])
const tries = 10
const pause = 5000
const day = 24 * 60 * 60 * 1000
const year = 365

export function userAgent(env: Deps['env']): string {
  const given = env.MEDIAWIKI4S_USER_AGENT
  return given?.trim() ? given : project
}

const clean = (text: string): string => text.replace(/[\t\r\n]+/g, ' ')

/** The page as the finder reads it, the old names of the templates included. */
function readList(text: string, { templates, aliases }: ListConfig): Page {
  return readPage(text, {
    ...templates,
    row: [...templates.row, ...(aliases?.row ?? [])],
    header: [...templates.header, ...(aliases?.header ?? [])]
  })
}

function brokenOf(page: Page, config: ListConfig): Broken[] {
  const ids = page.rows.map(row => {
    const parts = config.idFields.map(field => valueOf(row, field).replace(/<!--[\s\S]*?-->/g, ''))
    return parts.every(part => part.trim() === '') ? '' : clean(parts.map(p => p.trim()).join('-'))
  })
  return found(page, config).map(({ kind, row, field, name, near, count }) => ({
    kind,
    ...(row !== undefined && { row }),
    ...(field !== undefined && { field }),
    ...(name !== undefined && { name }),
    ...(near !== undefined && { near }),
    ...(count !== undefined && { count }),
    // A row name that runs on is told by the row after it, whose id it is not.
    id: (row === undefined || kind === 'row-name' ? undefined : ids[row]) ?? ''
  }))
}

export function brokenNow(text: string, config: ListConfig): Broken[] {
  return brokenOf(readList(text, config), config)
}

/** The signs of a version by what tells each from the others, with the ids of their rows. */
function keyed(broken: Broken[]): Map<string, { kind: string; id: string }> {
  const seen = new Map<string, number>()
  const found = new Map<string, { kind: string; id: string }>()
  for (const { kind, id, field = '', count = 1 } of broken) {
    const what = counted.has(kind) ? kind : `${kind}|${id}|${field}`
    // Swallowed rows are told one by one.
    for (let i = 0; i < count; i += 1) {
      const number = seen.get(what) ?? 0
      seen.set(what, number + 1)
      found.set(`${what}|${number}`, { kind, id })
    }
  }
  return found
}

/** The ids that stand more often in `now` than in `before`. */
function added(now: string[], before: string[]): string[] {
  const left = [...before]
  return now.filter(id => {
    const at = left.indexOf(id)
    if (at >= 0) left.splice(at, 1)
    return at < 0
  })
}

/** Follows a page through its versions, the oldest first. */
function tracker(config: ListConfig): { add: (version: Version) => void; breaks: Break[] } {
  const breaks: Break[] = []
  let before = new Map<string, { kind: string; id: string }>()
  let text: string | undefined
  return {
    breaks,
    add(version) {
      if (version.content === text) return
      const page = readList(version.content, config)
      // A page blanked, or all in a comment, tells nothing of its rows: they may come back.
      if (page.rows.length === 0) return
      text = version.content
      const now = keyed(brokenOf(page, config))
      for (const open of breaks) {
        if (open.mended) continue
        // What is mended once is not this break again when it breaks anew.
        open.keys = open.keys.filter(key => now.has(key))
        if (open.keys.length === 0) open.mended = version
      }
      const fresh = new Map<string, string[]>()
      for (const [key, { kind }] of now) {
        if (!before.has(key)) fresh.set(kind, [...(fresh.get(kind) ?? []), key])
      }
      for (const [kind, keys] of fresh) {
        const ids = (of: typeof now): string[] =>
          [...of.values()].filter(sign => sign.kind === kind).map(sign => sign.id)
        const brought = added(ids(now), ids(before))
        // What is counted may have moved down: then the ids of the new numbers.
        const named = brought.length === keys.length ? brought : keys.map(key => now.get(key)!.id)
        const { revid, timestamp: at } = version
        breaks.push({ revid, at, kind, keys, ids: named })
      }
      before = now
    }
  }
}

interface Answer {
  error?: { code: string }
  continue?: Record<string, string>
  query?: {
    pages: {
      pageid?: number
      missing?: boolean
      invalid?: boolean
      revisions?: {
        revid: number
        timestamp: string
        slots?: { main?: { content?: string } }
      }[]
    }[]
  }
}

/** One answer of the API, asked again while the wiki refuses or cannot be reached. */
async function ask(api: string, params: Record<string, string>, deps: Deps): Promise<Answer> {
  for (let n = 1; ; n += 1) {
    let wait = pause * n
    let refused: string
    try {
      const response = await deps.fetch(api, {
        method: 'POST',
        headers: { 'User-Agent': userAgent(deps.env) },
        body: new URLSearchParams(params)
      })
      const after = Number(response.headers.get('Retry-After'))
      if (after > 0) wait = after * 1000
      if (response.status === 429 || response.status >= 500) refused = `HTTP ${response.status}`
      else {
        if (!response.ok) throw new Refusal(`HTTP ${response.status}`)
        const answer = (await response.json()) as Answer
        if (!answer.error) return answer
        if (!refusals.has(answer.error.code)) throw new Refusal(answer.error.code)
        refused = answer.error.code
      }
    } catch (error) {
      if (error instanceof Refusal) throw error
      refused = 'no answer'
    }
    if (n === tries) throw new Error(`Gave up after ${tries} tries: ${refused}`)
    await deps.sleep(wait)
  }
}

/** An answer that asking again would not change. */
class Refusal extends Error {}

/** The page's id and its breaks, none for a page already told; nothing when there is none. */
async function breaksOf(
  api: string,
  wanted: string,
  config: ListConfig,
  deps: Deps,
  told: Set<string>
): Promise<{ pageId: number; breaks: Break[] } | undefined> {
  const { add, breaks } = tracker(config)
  const params = {
    action: 'query',
    prop: 'revisions',
    [/^\d+$/.test(wanted) ? 'pageids' : 'titles']: wanted,
    rvprop: 'ids|timestamp|content',
    rvslots: 'main',
    rvlimit: '50',
    rvdir: 'newer',
    format: 'json',
    formatversion: '2',
    maxlag: '5'
  }
  let next: Record<string, string> | undefined = {}
  let pageId: number | undefined
  while (next) {
    const answer: Answer = await ask(api, { ...params, ...next }, deps)
    const page = answer.query?.pages[0]
    if (!page || page.missing || page.invalid || page.pageid === undefined) return undefined
    pageId = page.pageid
    if (told.has(`${pageId}`)) return { pageId, breaks: [] }
    for (const { revid, timestamp, slots } of page.revisions ?? []) {
      const content = slots?.main?.content
      // A hidden text is not a change of the page.
      if (content !== undefined) add({ revid, timestamp, content })
    }
    next = answer.continue
  }
  return { pageId: pageId!, breaks }
}

function breakLine({ revid, at, kind, ids, mended }: Break, pageId: number): string {
  const rowIds = ids.filter(id => id !== '').join(' ')
  const end = [mended?.revid ?? '', mended?.timestamp ?? '', pageId]
  return [revid, at, kind, ids.length, rowIds, ...end].join('\t')
}

const written = (text: string | undefined): string[] => (text ?? '').split('\n').filter(Boolean)

/**
 * The whole lines of a file that are wanted, after its header. Where one is not, or was cut, the
 * file is replaced by one written beside it, so that a run that is killed loses nothing.
 */
function keep(path: string, header: string[], wanted: (line: string) => boolean, deps: Deps): void {
  const text = deps.read(path)
  if (text === undefined) {
    if (header.length > 0) deps.write(path, `${header.join('\n')}\n`)
    return
  }
  const whole = text.split('\n').slice(0, -1)
  const lines = [...header, ...whole.slice(header.length).filter(wanted)]
  const next = lines.map(line => `${line}\n`).join('')
  if (next === text) return
  deps.write(`${path}.tmp`, next)
  deps.rename(`${path}.tmp`, path)
}

/**
 * The breaks of the listed pages, added to `out` page by page. Beside it, `{out}.done` tells the
 * pages done, by a digest of their line, which may be a title of a person's page.
 */
export async function history(
  list: string,
  api: string,
  out: string,
  config: ListConfig,
  deps: Deps
): Promise<void> {
  const file = deps.read(list)
  if (file === undefined) throw new Error('No file of pages')
  const doneFile = `${out}.done`
  keep(doneFile, [], () => true, deps)
  const done = new Map(written(deps.read(doneFile)).map(l => l.split('\t') as [string, string]))
  // A page cut off while it was written is written anew.
  const pages = new Set(done.values())
  keep(out, [columns], line => pages.has(line.slice(line.lastIndexOf('\t') + 1)), deps)
  for (const [at, line] of file.split('\n').entries()) {
    const wanted = line.trim()
    const digest = createHash('sha256').update(wanted).digest('hex')
    if (wanted === '' || done.has(digest)) continue
    const found = await breaksOf(api, wanted, config, deps, pages)
    if (!found) {
      deps.tell(`line ${at + 1}: no such page`)
      continue
    }
    const added = found.breaks.map(b => breakLine(b, found.pageId) + '\n').join('')
    if (added) deps.append(out, added)
    deps.append(doneFile, `${digest}\t${found.pageId}\n`)
    done.set(digest, `${found.pageId}`)
    pages.add(`${found.pageId}`)
  }
}

/** By kind, how many edits broke and how long it stood. */
export function summaryOf(text: string): string[] {
  const kinds = new Map<string, { edits: number; pages: Set<string>; days: number[] }>()
  for (const line of written(text).slice(1)) {
    const [, at = '', kind = '', , , , mendedAt = '', pageId = ''] = line.split('\t')
    let of = kinds.get(kind)
    if (!of) kinds.set(kind, (of = { edits: 0, pages: new Set(), days: [] }))
    of.edits += 1
    of.pages.add(pageId)
    if (mendedAt) of.days.push((Date.parse(mendedAt) - Date.parse(at)) / day)
  }
  const rows = [...kinds].sort(([, a], [, b]) => b.edits - a.edits)
  return [
    summaryColumns,
    ...rows.map(([kind, { edits, pages, days }]) => {
      const sorted = days.sort((a, b) => a - b)
      // The one in the middle, or between the two there.
      const lower = sorted[Math.floor((sorted.length - 1) / 2)]
      const upper = sorted[Math.floor(sorted.length / 2)]
      const median = lower === undefined ? '' : ((lower + upper!) / 2).toFixed(1)
      const long = days.filter(d => d > year).length
      return [kind, edits, pages.size, days.length, median, long, edits - days.length].join('\t')
    })
  ]
}

async function now(folder: string, config: ListConfig, deps: Deps): Promise<void> {
  const counts = new Map<string, number>()
  let pages = 0
  deps.print('title\tkind\trow\trow_id\tfield\tnear')
  for await (const { title, text } of deps.pages(folder)) {
    pages += 1
    for (const { kind, row, id, field, near } of brokenNow(text, config)) {
      counts.set(kind, (counts.get(kind) ?? 0) + 1)
      const told = [title, kind, row ?? '', id, field ?? '', near ?? '']
      deps.print(told.map(v => clean(`${v}`)).join('\t'))
    }
  }
  deps.tell(`pages ${pages}`)
  for (const [kind, count] of counts) deps.tell(`${kind} ${count}`)
}

/** The exit status. */
export async function run(args: string[], deps: Deps): Promise<number> {
  const at = args.findIndex(arg => arg.startsWith('--'))
  const files = args.slice(0, Math.max(at, 0))
  const options = new Map<string, string>()
  for (let i = Math.max(at, 0); i < args.length; i += 2) options.set(args[i]!, args[i + 1] ?? '')
  const given = (...names: string[]): boolean =>
    options.size === names.length && names.every(name => options.get(name))
  const json = (file: string): unknown => {
    const text = deps.read(file)
    if (text === undefined) throw new Error('No config file')
    return JSON.parse(text)
  }
  const config = (): ListConfig =>
    listConfig(
      json(files[0]!) as ErfgoedSource,
      files[1] === undefined ? undefined : (json(files[1]) as MoreConfig)
    )

  if (given('--summary') && files.length === 0) {
    for (const line of summaryOf(deps.read(options.get('--summary')!) ?? '')) deps.print(line)
  } else if (files.length === 0 || files.length > 2) {
    deps.tell(usage)
    return 2
  } else if (given('--pages')) {
    await now(options.get('--pages')!, config(), deps)
  } else if (given('--history', '--api', '--out')) {
    const [list, api, out] = ['--history', '--api', '--out'].map(name => options.get(name)!)
    await history(list!, api!, out!, config(), deps)
  } else {
    deps.tell(usage)
    return 2
  }
  return 0
}

async function* folderPages(folder: string): AsyncIterable<{ title: string; text: string }> {
  const files = readdirSync(folder).filter(name => name.endsWith('.jsonl'))
  for (const file of files.sort()) {
    for await (const line of lines(createReadStream(`${folder}/${file}`, 'utf8'))) {
      yield JSON.parse(line) as { title: string; text: string }
    }
  }
}

if (import.meta.main) {
  process.exitCode = await run(process.argv.slice(2), {
    fetch: (url, init) => fetch(url, init),
    sleep: ms => new Promise(resolve => setTimeout(resolve, ms)),
    read: path => (existsSync(path) ? readFileSync(path, 'utf8') : undefined),
    write: writeFileSync,
    rename: renameSync,
    append: appendFileSync,
    pages: folderPages,
    print: line => console.log(line),
    tell: line => console.error(line),
    env: process.env
  })
}
