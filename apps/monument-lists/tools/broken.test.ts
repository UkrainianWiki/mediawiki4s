// @vitest-environment node
import { describe, expect, test } from 'vitest'

import { configFor } from '../config/lists.ts'
import { brokenNow, history, run, summaryOf, userAgent, type Deps } from './broken.ts'

const config = configFor('uk.wikipedia.org', ['ВЛП-рядок'])!
const api = 'https://example.org/w/api.php'

const header = '{{WLM-шапка}}\n'
const row = (id: string, name: string): string =>
  `{{ВЛП-рядок\n|ID = 99-999-${id}\n|назва = ${name}\n}}`
const sound = `${header}${row('0001', 'a')}\n${row('0002', 'b')}`
const twice = `${header}${row('0001', 'a\n|назва = c')}\n${row('0002', 'b')}`
const both = `${header}${row('0001', 'a\n|назва = c')}\n${row('0002', 'b [[d')}`

const version = (revid: number, day: number, content?: string) => ({
  revid,
  timestamp: `2020-01-${String(day).padStart(2, '0')}T00:00:00Z`,
  slots: { main: content === undefined ? {} : { content } }
})

const answer = (body: object, status = 200, headers: Record<string, string> = {}): Response =>
  new Response(JSON.stringify(body), { status, headers })

const page = (pageid: number, revisions: object[], next?: string): Response =>
  answer({
    query: { pages: [{ pageid, revisions }] },
    ...(next && { continue: { rvcontinue: next, continue: '||' } })
  })

/** Deps over scripted answers, with files in memory. */
function deps(answers: (Response | Error)[], files: Record<string, string> = {}) {
  const sent: { url: string; body: Record<string, string>; agent: string | null }[] = []
  const waits: number[] = []
  const told: string[] = []
  const printed: string[] = []
  const written: string[] = []
  const all: Deps = {
    fetch: async (url, init) => {
      sent.push({
        url: String(url),
        body: Object.fromEntries(new URLSearchParams(String(init?.body))),
        agent: new Headers(init?.headers).get('User-Agent')
      })
      const next = answers.shift()
      if (next === undefined) throw new Error('an unscripted request')
      if (next instanceof Error) throw next
      return next
    },
    sleep: async ms => void waits.push(ms),
    read: path => files[path],
    write: (path, text) => {
      written.push(path)
      files[path] = text
    },
    rename: (from, to) => {
      written.push(`${from} -> ${to}`)
      files[to] = files[from]!
      delete files[from]
    },
    append: (path, text) => void (files[path] = (files[path] ?? '') + text),
    tell: line => void told.push(line),
    print: line => void printed.push(line),
    pages: async function* () {
      yield { title: 'Project:Example/list', text: both }
    },
    env: {}
  }
  return { all, sent, waits, told, printed, written, files }
}

const lines = (text: string | undefined): string[] => (text ?? '').split('\n').filter(Boolean)
const columns = 'revision\ttime\tkind\trows\trow_ids\tmended_by\tmended_at\tpage_id'

describe('what is broken now', () => {
  test('a line per sign, with the row and its id', () => {
    expect(brokenNow(both, config)).toEqual([
      { kind: 'duplicate-param', row: 0, id: '99-999-0001', field: 'назва' },
      { kind: 'unclosed', row: 1, id: '99-999-0002' },
      { kind: 'unbalanced', row: 1, id: '99-999-0002', field: 'назва' }
    ])
  })
})

test('the agent is the project page unless one is given', () => {
  const project = 'mediawiki4s/0.1 (https://github.com/UkrainianWiki/mediawiki4s)'
  expect(userAgent({})).toBe(project)
  expect(userAgent({ MEDIAWIKI4S_USER_AGENT: ' ' })).toBe(project)
  expect(userAgent({ MEDIAWIKI4S_USER_AGENT: 'ExampleBot (example.org)' })).toBe(
    'ExampleBot (example.org)'
  )
})

describe('the history', () => {
  test('reads rows written under another name of their template', async () => {
    const aliased = { ...config, aliases: { row: ['Old row'], header: ['Old header'] } }
    const old = '{{Old header}}\n{{Old row\n|ID = 99-999-0001\n|назва = a\n|назва = b\n}}'
    const d = deps([page(7, [version(1, 1, old)])], { ids: '7' })
    await history('ids', api, 'out', aliased, d.all)
    expect(lines(d.files.out).slice(1)).toEqual([
      '1\t2020-01-01T00:00:00Z\tduplicate-param\t1\t99-999-0001\t\t\t7'
    ])
  })

  test('tells each edit that broke a page, and the one that mended it', async () => {
    const d = deps(
      [
        page(7, [version(1, 1, sound), version(2, 2, twice), version(3, 3, twice)], 'x'),
        page(7, [version(4, 4), version(5, 5, both), version(6, 7, sound)])
      ],
      { ids: '7\n' }
    )
    await history('ids', api, 'out', config, d.all)

    expect(lines(d.files.out)).toEqual([
      columns,
      '2\t2020-01-02T00:00:00Z\tduplicate-param\t1\t99-999-0001\t6\t2020-01-07T00:00:00Z\t7',
      '5\t2020-01-05T00:00:00Z\tunclosed\t1\t99-999-0002\t6\t2020-01-07T00:00:00Z\t7',
      '5\t2020-01-05T00:00:00Z\tunbalanced\t1\t99-999-0002\t6\t2020-01-07T00:00:00Z\t7'
    ])
    expect(d.sent).toHaveLength(2)
    expect(d.sent[0]!.url).toBe(api)
    expect(d.sent[0]!.body).toEqual({
      action: 'query',
      prop: 'revisions',
      pageids: '7',
      rvprop: 'ids|timestamp|content',
      rvslots: 'main',
      rvlimit: '50',
      rvdir: 'newer',
      format: 'json',
      formatversion: '2',
      maxlag: '5'
    })
    expect(d.sent[1]!.body.rvcontinue).toBe('x')
    expect(d.sent[0]!.agent).toBe(userAgent({}))
  })

  test('leaves unmended what still stands, and takes titles', async () => {
    const d = deps([page(8, [version(1, 1, twice)])], { ids: 'Project:Example/list\n' })
    await history('ids', api, 'out', config, d.all)
    expect(lines(d.files.out)[1]).toBe(
      '1\t2020-01-01T00:00:00Z\tduplicate-param\t1\t99-999-0001\t\t\t8'
    )
    expect(d.sent[0]!.body.titles).toBe('Project:Example/list')
    expect(JSON.stringify(d.files)).not.toContain('userids')
  })

  test('mends each break when the last of its own rows is mended', async () => {
    const rows = (first: boolean, second: boolean): string => {
      const name = (bad: boolean) => (bad ? 'a\n|назва = c' : 'a')
      return `${header}${row('0001', name(first))}\n${row('0002', name(second))}`
    }
    const states = [
      [false, false],
      [true, true],
      [false, true],
      [true, true],
      [true, false],
      [false, false]
    ] as const
    const versions = states.map(([a, b], i) => version(i + 1, i + 1, rows(a, b)))
    const d = deps([page(7, versions)], { ids: '7' })
    await history('ids', api, 'out', config, d.all)
    const told = lines(d.files.out).slice(1).map(line => line.split('\t'))
    expect(told.map(c => [c[0], c[4], c[5]])).toEqual([
      ['2', '99-999-0001 99-999-0002', '5'],
      ['4', '99-999-0001', '6']
    ])
  })

  test('takes a version without rows for no change', async () => {
    const versions = [version(1, 1, twice), version(2, 2, ''), version(3, 3, twice)]
    const d = deps([page(7, [...versions, version(4, 4, sound)])], { ids: '7' })
    await history('ids', api, 'out', config, d.all)
    expect(lines(d.files.out).slice(1)).toEqual([
      '1\t2020-01-01T00:00:00Z\tduplicate-param\t1\t99-999-0001\t4\t2020-01-04T00:00:00Z\t7'
    ])
  })

  test('writes a page once, however often it is listed', async () => {
    const d = deps([page(7, [version(1, 1, twice)]), page(7, [version(1, 1, twice)], 'x')], {
      ids: '7\nProject:Example/list\n7'
    })
    await history('ids', api, 'out', config, d.all)
    expect(d.sent).toHaveLength(2)
    expect(lines(d.files.out)).toHaveLength(2)
  })

  test('rewrites what it wrote only to drop a line, through a file beside it', async () => {
    const line = '1\t2020-01-01T00:00:00Z\tunclosed\t1\t\t\t\t7'
    const done = { 'out.done': 'digest\t7\n' }
    const whole = deps([], { ids: '', out: `${columns}\n${line}\n`, ...done })
    await history('ids', api, 'out', config, whole.all)
    expect(whole.written).toEqual([])

    // The last line was cut, so that its page seems to be one of those done.
    const cut = deps([], { ids: '', out: `${columns}\n${line}\n${line}`, ...done })
    await history('ids', api, 'out', config, cut.all)
    expect(cut.written).toEqual(['out.tmp', 'out.tmp -> out'])
    expect(cut.files.out).toBe(`${columns}\n${line}\n`)
    expect(cut.files['out.tmp']).toBeUndefined()
  })

  test('counts what has no row to be told by', async () => {
    const bare = `== One ==\n${row('0001', 'a')}`
    const more = `${bare}\n|}\n== Two ==\n${row('0002', 'b')}`
    const d = deps([page(7, [version(1, 1, bare), version(2, 2, more)])], { ids: '7' })
    await history('ids', api, 'out', config, d.all)
    expect(lines(d.files.out).slice(1)).toEqual([
      '1\t2020-01-01T00:00:00Z\tno-header\t1\t99-999-0001\t\t\t7',
      '2\t2020-01-02T00:00:00Z\tno-header\t1\t99-999-0002\t\t\t7'
    ])
  })

  test('resumes after the pages done, dropping what was cut off', async () => {
    const first = deps([page(7, [version(1, 1, twice)]), new Error('cut')], { ids: '7\n8\n' })
    first.all.sleep = async () => {
      throw new Error('stopped')
    }
    await expect(history('ids', api, 'out', config, first.all)).rejects.toThrow('stopped')
    first.files.out += '9\t2020-01-01T00:00:00Z\tunclosed\t1\t\t\t\t8\n'

    const second = deps([page(8, [version(2, 1, sound)])], first.files)
    await history('ids', api, 'out', config, second.all)
    expect(second.sent.map(s => s.body.pageids)).toEqual(['8'])
    expect(lines(second.files.out)).toHaveLength(2)
  })

  test('waits when refused, and gives up on another error', async () => {
    const d = deps(
      [
        answer({ error: { code: 'maxlag' } }, 200, { 'Retry-After': '7' }),
        answer({}, 429),
        new Error('no network'),
        page(7, [version(1, 1, sound)]),
        answer({ error: { code: 'badvalue' } })
      ],
      { ids: '7\n8' }
    )
    await expect(history('ids', api, 'out', config, d.all)).rejects.toThrow('badvalue')
    expect(d.waits).toEqual([7000, 10000, 15000])
  })

  test('tells a page that is not there by its place in the list', async () => {
    const missing = answer({ query: { pages: [{ title: 'x', missing: true }] } })
    const d = deps([missing], { ids: 'x' })
    await history('ids', api, 'out', config, d.all)
    expect(d.told).toEqual(['line 1: no such page'])
    expect(lines(d.files.out)).toEqual([columns])
  })
})

test('the summary tells by kind how long the breaks stood', () => {
  const event = (at: string, kind: string, mended: string, pageId: number) =>
    [1, at, kind, 1, '', mended && 2, mended, pageId].join('\t')
  const text = [
    columns,
    event('2020-01-01T00:00:00Z', 'unclosed', '2020-01-02T00:00:00Z', 1),
    event('2020-01-01T00:00:00Z', 'unclosed', '2020-01-04T00:00:00Z', 1),
    event('2020-01-01T00:00:00Z', 'unclosed', '2022-01-01T00:00:00Z', 2),
    event('2020-01-01T00:00:00Z', 'unclosed', '', 3),
    event('2020-01-01T00:00:00Z', 'swallowed', '', 3)
  ].join('\n')
  expect(summaryOf(text)).toEqual([
    'kind\tedits\tpages\tmended\tmedian_days\tover_a_year\tnot_mended',
    'unclosed\t4\t3\t3\t3.0\t1\t1',
    'swallowed\t1\t1\t0\t\t0\t1'
  ])
})

test('the median of an even number of breaks is between the two in the middle', () => {
  const event = (mended: string) =>
    [1, '2020-01-01T00:00:00Z', 'unclosed', 1, '', 2, mended, 1].join('\t')
  const text = [columns, event('2020-01-02T00:00:00Z'), event('2020-01-05T00:00:00Z')].join('\n')
  expect(summaryOf(text)[1]).toBe('unclosed\t2\t1\t2\t2.5\t0\t0')
})

test('a wrong command line is told how to call', async () => {
  const d = deps([])
  expect(await run(['--history', 'ids'], d.all)).toBe(2)
  expect(d.told[0]).toContain('Usage')
})

test('the pages of a folder are told sign by sign, then counted', async () => {
  const source = {
    country: 'xx',
    lang: 'en',
    project: 'wikipedia',
    rowTemplate: 'ВЛП-рядок',
    primkey: 'id',
    fields: [{ source: 'ID', dest: 'id' }, { source: 'назва' }]
  }
  const d = deps([], { source: JSON.stringify(source) })
  expect(await run(['source', '--pages', 'folder'], d.all)).toBe(0)
  expect(d.printed).toEqual([
    'title\tkind\trow\trow_id\tfield\tnear',
    'Project:Example/list\tduplicate-param\t0\t99-999-0001\tназва\t',
    'Project:Example/list\tunclosed\t1\t99-999-0002\t\t',
    'Project:Example/list\tunbalanced\t1\t99-999-0002\tназва\t'
  ])
  expect(d.told).toEqual(['pages 1', 'duplicate-param 1', 'unclosed 1', 'unbalanced 1'])

  d.files.out = `${columns}\n1\t2020-01-01T00:00:00Z\tunclosed\t1\t\t\t\t7\n`
  d.printed.length = 0
  expect(await run(['--summary', 'out'], d.all)).toBe(0)
  expect(d.printed[1]).toBe('unclosed\t1\t1\t0\t\t0\t1')
})
