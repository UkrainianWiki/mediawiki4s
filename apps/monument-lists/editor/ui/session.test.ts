// One person at a list for a while: mixed steps through the mounted editor, each held against a
// plain model of what they meant. The seeds are fixed, so a failure comes again as it was.
import type { VueWrapper } from '@vue/test-utils'
import { afterEach, expect, test, vi } from 'vitest'

import type { useList } from '../state/useList.ts'
import { memoryWiki } from '../testing/memory.ts'
import { readPage, valueOf } from '../wikitext/page.ts'
import {
  agree,
  choose,
  dialog,
  pasteAt,
  press as pressButton,
  settings,
  settle,
  write
} from './bulk.testing.ts'
import { closeEditors, focused, openEditor, press as pressKey, row, shut, title, type } from './testing.ts'

const seeds = [1, 2, 3]
const steps = 24

afterEach(() => {
  vi.restoreAllMocks()
  closeEditors()
  document.body.innerHTML = ''
})

interface Row {
  id: string
  name: string
  note: string
}
/** The rows of each section, in the page's order. */
type Rows = Row[][]

/** Numbers that look random and are the same for the same seed (mulberry32). */
function numbers(seed: number): (below: number) => number {
  let state = seed
  return below => {
    state = (state + 0x6d2b79f5) | 0
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state)
    mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed
    return ((mixed ^ (mixed >>> 14)) >>> 0) % below
  }
}

const rowsIn = (text: string): Rows => {
  const page = readPage(text, settings.templates)
  return page.tables.map(table =>
    table.rows.map(at => {
      const value = (field: string): string => valueOf(page.rows[at]!, field) ?? ''
      return { id: value('ID'), name: value('name'), note: value('note') }
    })
  )
}

class Session {
  readonly random: (below: number) => number
  readonly wiki
  readonly done: string[] = []
  editor!: VueWrapper
  /** What the person means the list to be, and what it was before each step that can be undone. */
  meant: Rows
  before: Rows[] = []
  /** The ids of the rows whose note the person changed: nobody else gives them a note. */
  touched = new Set<string>()
  private last = 100
  private words = 0

  constructor(seed: number) {
    this.random = numbers(seed)
    this.meant = [0, 1].map(() =>
      Array.from({ length: 4 + this.random(2) }, () => ({
        id: this.id(),
        name: this.word(),
        note: this.random(2) ? this.word() : ''
      }))
    )
    const sections = this.meant.map(
      (rows, at) =>
        `== Part ${at} ==\n{{Head}}\n${rows.map(one => row(one.id, one.name, { note: one.note })).join('')}|}\n`
    )
    this.wiki = memoryWiki({ [title]: sections.join('') })
  }

  id = (): string => `01-${++this.last}`
  /** Every value is another one, so that a value in a wrong place is seen. */
  word = (): string => `word ${++this.words}`

  async open(): Promise<void> {
    this.editor = (await openEditor('', { wiki: this.wiki, settings })).editor
    await settle()
  }

  get list(): ReturnType<typeof useList> {
    return (this.editor.vm as unknown as { list: ReturnType<typeof useList> }).list
  }

  /** The rows on the screen, without the removed ones. */
  get lines() {
    return this.editor
      .findAll('[role="row"][data-key]')
      .filter(line => !line.classes().some(name => name.includes('removed')))
  }
  cell = (at: number, column: 1 | 2 | 3) => this.lines[at]!.find(`[data-col="${column}"]`)

  /** A place among all rows: its section and its number there. */
  place(at: number): [Row[], number] {
    const [first, second] = this.meant as [Row[], Row[]]
    return at < first.length ? [first, at] : [second, at - first.length]
  }
  get size(): number {
    return this.meant.flat().length
  }

  /** Writes down a change that the person makes, as one step of undoing. */
  mean(change: () => void): void {
    this.before.push(structuredClone(this.meant))
    change()
  }

  set(at: number, field: 'id' | 'name' | 'note', value: string): void {
    const [rows, i] = this.place(at)
    rows[i]![field] = value
    if (field !== 'name') this.touched.add(rows[i]!.id)
  }

  async fill(at: number, field: 'id' | 'name' | 'note', value: string): Promise<void> {
    await this.cell(at, field === 'id' ? 1 : field === 'name' ? 2 : 3).trigger('click')
    await type(value)
    await pressKey(this.editor, 'Enter')
    this.mean(() => this.set(at, field, value))
  }

  async menu(at: number, entry: string): Promise<boolean> {
    await this.lines[at]!.find('.ml-rowmenu button').trigger('click')
    await settle()
    const item = this.lines[at]!.findAll('.cdx-menu-item').find(one => one.text().startsWith(entry))!
    if (item.classes('cdx-menu-item--disabled')) {
      await pressKey(this.editor, 'Escape')
      return false
    }
    await item.trigger('click')
    await settle()
    return true
  }

  /** Somebody else gives another note to a row whose own the person left; whether there was one. */
  otherEdit(): boolean {
    const left = this.meant.flat().filter(one => !this.touched.has(one.id))
    if (left.length === 0) return false
    const theirs = left[this.random(left.length)]!
    const note = this.word()
    this.wiki.change(title, text => {
      const at = text.indexOf(`| ID = ${theirs.id}\n`)
      return text.slice(0, at) + text.slice(at).replace(/\| note = .*/, `| note = ${note}`)
    })
    theirs.note = note
    this.done.push(`another edits ${theirs.id}`)
    return true
  }

  async step(): Promise<void> {
    const at = this.random(this.size)
    const kinds = {
      cell: () => this.fill(at, this.random(2) ? 'name' : 'note', this.word()),
      form: async () => {
        await this.cell(at, 1).element.parentElement!.querySelector<HTMLElement>('[data-col="0"]')!.click()
        await settle()
        const form = document.querySelector<HTMLElement>('.ml-form')!
        const input = form.querySelector<HTMLInputElement>(
          '[data-field="note"] :is(input, textarea)'
        )!
        input.focus()
        const value = this.word()
        await type(value)
        await pressButton(this.editor, 'Close the row')
        this.mean(() => this.set(at, 'note', value))
      },
      'bulk set': async () => {
        const chosen = [...new Set([at, this.random(this.size)])]
        for (const one of chosen) {
          this.lines[one]!.find<HTMLInputElement>('.ml-tick input').element.click()
          await settle()
        }
        await pressButton(this.editor, 'Set a field…')
        await choose(this.editor, 'note')
        const value = this.word()
        await write(value)
        const only = dialog()!.querySelector<HTMLInputElement>('.ml-bulk__only input')!
        if (only.checked) only.click()
        await settle()
        await agree()
        await pressButton(this.editor, 'Untick all')
        this.mean(() => chosen.forEach(one => this.set(one, 'note', value)))
      },
      paste: async () => {
        const values = Array.from({ length: Math.min(2, this.size - at) }, this.word)
        ;(this.cell(at, 2).element as HTMLElement).focus()
        // One line alone is pasted into the cell as anywhere.
        if (values.length < 2) return
        await pasteAt(focused(), values.join('\n'))
        await agree()
        this.mean(() => values.forEach((value, i) => this.set(at + i, 'name', value)))
      },
      add: async () => {
        await this.menu(at, 'Add a row below')
        this.mean(() => {
          const [rows, i] = this.place(at)
          rows.splice(i + 1, 0, { id: '', name: '', note: '' })
        })
        await this.fill(at + 1, 'id', this.id())
        await this.fill(at + 1, 'name', this.word())
      },
      move: async () => {
        const [rows, i] = this.place(at)
        if (!(await this.menu(at, 'Move down'))) return
        this.mean(() => rows.splice(i + 1, 0, ...rows.splice(i, 1)))
      },
      remove: async () => {
        const [rows, i] = this.place(at)
        if (rows.length < 3) return
        await this.menu(at, 'Remove')
        this.mean(() => rows.splice(i, 1))
      },
      undo: async () => {
        if (!this.before.length) return
        await pressButton(this.editor, 'Undo')
        this.meant = this.before.pop()!
      },
      reopen: async () => {
        shut(this.editor)
        this.otherEdit()
        await this.open()
        this.before = []
      }
    }
    const names = Object.keys(kinds) as (keyof typeof kinds)[]
    const kind = names[this.random(names.length)]!
    this.done.push(`${kind} at ${at}`)
    await kinds[kind]()
    await settle()
    this.check()
  }

  /** The screen and the text to be sent both hold what was meant, each value in its row. */
  check(): void {
    const steps = this.done.join(', ')
    const rows = this.meant.flat().map(one => [one.id, one.name, one.note])
    const shown = this.lines.map(line =>
      ([1, 2, 3] as const).map(at =>
        line.find(`[data-col="${at}"]`).text().replace(/(, )?changed$/, '')
      )
    )
    expect(shown, steps).toEqual(rows)
    expect(rowsIn(this.list.diff()), steps).toEqual(this.meant)
    expect(this.list.conflicts.value, steps).toEqual([])
  }

  /** Saves, with an edit of somebody else that came in between. */
  async save(): Promise<void> {
    const review = async (): Promise<void> => {
      await pressButton(this.editor, 'Review')
      const save = [...dialog()!.querySelectorAll('button')].find(
        one => one.textContent!.trim() === 'Save'
      )!
      save.click()
      await settle()
    }
    if (this.otherEdit()) {
      await review()
      expect(this.list.outcome.value?.kind, this.done.join(', ')).toBe('stale')
    }
    await review()
    expect(this.list.outcome.value?.kind, this.done.join(', ')).toBe('saved')
    const answer = await this.wiki.get({
      action: 'query',
      prop: 'revisions',
      titles: title,
      rvprop: 'ids|content'
    })
    expect(rowsIn(answer.query.pages[0].revisions[0].slots.main.content)).toEqual(this.meant)
  }
}

test.each(seeds)('a session of many steps ends as it was meant, seed %i', async seed => {
  const session = new Session(seed)
  await session.open()
  session.check()
  for (let i = 0; i < steps; i++) await session.step()
  await session.fill(0, 'name', session.word())
  await session.save()
  // Else the seed tries less than it is there for.
  expect(session.done.at(-1)).toMatch(/^another edits/)
}, 60_000)
