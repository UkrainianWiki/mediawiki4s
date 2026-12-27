// The photos of the ids that a save has changed: what is offered, whose each photo may be, and the
// edits that give them the new id, one page after another. Nothing here begins by itself: a person
// chooses the pages, and after a stop or a reload says that it goes on.
import { computed, shallowRef } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { messagesIn } from '../i18n/messages.ts'
import { onlyIdChanged } from '../photoGuard.ts'
import { idsIn, replaceId } from '../photoId.ts'
import { WikiError, type WikiApi } from '../wiki/api.ts'
import { account, itemsWith, listsWith, type Apis } from '../wiki/lookups.ts'
import { readNow, save, UnknownOutcome, Withdrawn, type Now, type Saved } from '../wiki/pages.ts'
import {
  borderOf,
  farFrom,
  groupOf,
  markHidden,
  photoNames,
  usesOf,
  type Grouped,
  type Sight,
  type Use
} from '../wiki/uses.ts'
import { offersAfter, type IdChange } from './idChange.ts'
import { hashOf, lastEdit, none, photosKey, photoStore, type PhotoRecord, type Task } from './photoRecord.ts'
import { fullSummary } from './summary.ts'

export type { IdChange, Task }

/** Over so many pages none is edited here: it is work for a bot. */
export const mostUses = 200
/** The least time from one edit to the next. */
const pauseBetween = 5000

/** Why a page was passed over: it stays as it was, and the others go on. */
export type Why = 'gone' | 'moved' | 'changed' | 'protected' | 'blocked' | 'hidden' | 'unsure' | 'refused' | 'failed'

export interface Passed {
  task: Task
  why: Why
  /** The wiki's own words of a refusal or a failure. */
  message?: string
}

export interface Done {
  task: Task
  /** The page had the new id when it was read: nothing was sent now. */
  already?: true
}

/** Why the edits ended before all were made. */
export type Halt =
  | 'stopped'
  /** Another tab is at such edits. */
  | 'other-tab'
  /** Nobody can say yet whether the last edit was made. */
  | 'unknown'
  /** The same, though the wiki answered: it failed within the edit. */
  | 'failed'
  | 'no-answer'
  | 'blocked'
  | 'too-often'
  | 'busy'
  | 'logged-out'
  /** The browser cannot keep two tabs from editing at once. */
  | 'no-locks'
  /** The offer that the pages were chosen for is no more: the list has another id, or another tab was done with it. */
  | 'outdated'

export type Who =
  | { name: string }
  /** `none`: this place gives no way to edit there. */
  | { name?: undefined; why: 'anonymous' | 'failed' | 'none' }

export interface Found {
  uses: { use: Use; group: Grouped; metres?: number }[]
  /** More than are edited here. */
  many: boolean
  /** The other lists that have the old id. */
  lists: string[]
  /** The items of Wikidata with the old id. */
  items: string[]
  /** Whether the sight's border was known, or only its point. */
  by: 'border' | 'point' | 'none'
  /** Why nothing is ticked beforehand, though something speaks for it. */
  untold?: 'shared' | 'lists' | 'no-row' | 'unasked'
  /** What did not answer: whether other lists or items have the id is then not known. */
  unasked: ('lists' | 'items')[]
}

type Locks = Pick<LockManager, 'request'>

const keyOf = ({ from, to, row }: IdChange): string => JSON.stringify([from, to, row])
const spaced = (name: string): string => name.replaceAll('_', ' ')
type OfPage = Pick<Task, 'wiki' | 'page'>
const isOnPage = (a: OfPage) => (b: OfPage): boolean => a.wiki === b.wiki && a.page === b.page
/** Of the same id on the same page, whatever it is to become. */
const sameTask = (a: Task, b: Task): boolean => isOnPage(a)(b) && a.from === b.from
/** How many pages these are: one may have two ids to be changed. */
export const pagesIn = (all: readonly OfPage[]): number =>
  new Set(all.map(({ wiki, page }) => `${wiki} ${page}`)).size

/** What a refusal ends all with; nothing where it is of the one page. */
function haltOf(code: string, partial?: true): Halt | undefined {
  // Of a block of some pages alone.
  if (partial) return undefined
  if (/^(?:auto)?blocked$|globalblock/i.test(code)) return 'blocked'
  if (code === 'ratelimited') return 'too-often'
  if (/^(?:readonly|maxlag)$|too-busy/.test(code)) return 'busy'
  if (/^(?:assert\w*failed|notloggedin|badtoken)$/.test(code)) return 'logged-out'
  return undefined
}

export function useIdChange({
  apis,
  config,
  title,
  storage,
  page,
  sights,
  locks = globalThis.navigator?.locks,
  pause = pauseBetween
}: {
  apis: Apis
  config: ListConfig
  title: string
  storage: Storage
  /** The number of the list's page, once it is known. */
  page: () => number | undefined
  /** The rows of the list as it is saved. */
  sights: () => (Sight & { item?: string })[]
  locks?: Locks
  pause?: number
}) {
  const names = { list: photoNames(config, 'list'), commons: photoNames(config, 'commons') }
  const last = lastEdit(storage)
  const record = shallowRef<PhotoRecord>(none)
  const running = shallowRef<Task | 'waiting'>()
  const done = shallowRef<Done[]>([])
  const passed = shallowRef<Passed[]>([])
  const halt = shallowRef<Halt>()
  const storageFailed = shallowRef(false)
  /** The changes that there were when the photos were last looked for. */
  let seen = new Set<string>()
  /** The account that saved the list, where this tab has seen it. */
  let saver: string | undefined

  let kept: { number: number; store: ReturnType<typeof photoStore> } | undefined
  function store(): ReturnType<typeof photoStore> | undefined {
    const number = page()
    if (number === undefined || !config.photoTemplates?.length) return undefined
    if (kept?.number !== number) {
      kept = { number, store: photoStore(storage, photosKey(config.wiki, number)) }
    }
    return kept.store
  }
  /** Takes in what another tab may have changed. */
  function refresh(): void {
    record.value = store()?.now() ?? none
  }
  function update(make: (record: PhotoRecord) => PhotoRecord): void {
    const own = store()
    if (!own) return
    record.value = own.update(make)
    storageFailed.value = own.failed()
  }

  /** The list was saved with these ids changed: what may be done with their photos is offered. */
  function offer(changes: readonly IdChange[], account?: string): void {
    saver = account ?? saver
    if (changes.length === 0) return
    update(all => {
      // A page was approved for one id: with another one it is offered anew, and never edited unasked.
      const isTouched = ({ to }: Task): boolean => changes.some(({ from }) => from === to)
      const touched = all.left.filter(isTouched)
      // The offer may have been dismissed since.
      const lost = touched.filter(task => !all.changes.some(({ from }) => from === task.from))
      const again = lost.map(({ from, to }): IdChange => ({ from, to, shared: true }))
      return {
        changes: offersAfter([...all.changes, ...again], changes),
        left: all.left.filter(task => !isTouched(task)),
        // One whose edit is on its way is none that was left as it is.
        withdrawn: (all.withdrawn ?? 0) + pagesIn(touched.filter(({ sent }) => !sent))
      }
    })
  }
  /** The person has seen how many pages were taken out. */
  const told = (): void => {
    if (record.value.withdrawn) update(({ withdrawn: _, ...all }) => all)
  }
  const dismiss = (change: IdChange): void =>
    update(all => ({
      ...all,
      changes: all.changes.filter(({ from, to }) => from !== change.from || to !== change.to)
    }))

  const apiOf = (wiki: Task['wiki']): WikiApi | undefined =>
    wiki === 'list' ? apis.list : apis.signed

  async function whoOn(wiki: Task['wiki']): Promise<Who> {
    const api = apiOf(wiki)
    if (!api) return { why: 'none' }
    try {
      const { name } = await account({ list: api })
      return name === undefined ? { why: 'anonymous' } : { name }
    } catch (error) {
      const out = error instanceof WikiError && haltOf(error.code) === 'logged-out'
      return { why: out ? 'anonymous' : 'failed' }
    }
  }
  /** Who the two wikis take the person for, and the account that the edits are to be made as. */
  async function who(): Promise<Record<Task['wiki'], Who> & { as?: string }> {
    const [list, commons] = await Promise.all([whoOn('list'), whoOn('commons')])
    return { list, commons, as: saver ?? list.name }
  }

  /** The pages that carry the old id of a change, and whose each may be. */
  async function look({ from, to, shared }: IdChange): Promise<Found> {
    refresh()
    seen = new Set(record.value.changes.map(keyOf))
    // Without these two the photos can still be shown, with what is not known.
    const unasked: Found['unasked'] = []
    const asking = (what: Found['unasked'][number], answer: Promise<string[]>): Promise<string[]> =>
      answer.catch(() => {
        unasked.push(what)
        return []
      })
    const [found, listed, items] = await Promise.all([
      usesOf(apis, config, from),
      asking('lists', listsWith(apis, config, from)),
      asking('items', itemsWith(apis, config, from))
    ])
    const lists = listed.filter(name => spaced(name) !== spaced(title))
    const rows = sights()
    const own = rows.filter(row => row.id === to)
    const row = own.length === 1 && to !== undefined ? own[0] : undefined
    const held = shared || own.length > 1 || rows.some(one => one.id === from)
    const silent = unasked.includes('lists') ? 'unasked' : undefined
    const untold = held ? 'shared' : lists.length > 0 ? 'lists' : row ? silent : 'no-row'
    const many = found.length > mostUses
    // Without this answer the names would tell of files that they may not mean: all is asked again.
    const uses = many || !row ? found : await markHidden(apis.list, found, rows)
    const border =
      row?.item && apis.borders && !many && uses.some(use => use.point)
        ? await borderOf(row.item, apis.borders)
        : null
    const none: Sight = { id: to ?? '', photos: [], categories: [] }
    return {
      uses: uses.map(use => {
        const metres = row && farFrom(use, row, border)
        const group = groupOf(use, row ?? none, row ? rows : [], border)
        return { use, group, ...(metres !== undefined && { metres }) }
      }),
      many,
      lists,
      items,
      unasked,
      by: border ? 'border' : row?.point ? 'point' : 'none',
      ...(untold && { untold })
    }
  }

  const texts = { list: messagesIn(() => config.lang), commons: messagesIn(() => 'en') }
  /** The list as a link from the wiki of the photo; without one where it is no Wikipedia. */
  function linkFrom(wiki: Task['wiki']): string {
    if (wiki === 'list') return `[[${title}]]`
    const language = /^([\w-]+)\.wikipedia\.org$/.exec(config.wiki)?.[1]
    return language ? `[[:w:${language}:${title}|${title}]]` : title
  }
  function summaryOf({ wiki, from, to }: Task, removes: boolean): string {
    const words = texts[wiki](removes ? 'photo-summary-removed' : 'photo-summary', from, to, linkFrom(wiki))
    return fullSummary(words, config.summaryTag)
  }

  let stopping = false
  let wake: (() => void) | undefined
  /** Ends the edits after the one on its way. */
  function stop(): void {
    stopping = true
    wake?.()
  }
  async function rest(until: number): Promise<void> {
    const left = Math.min(until - Date.now(), pause)
    if (left <= 0 || stopping) return
    await new Promise<void>(resolve => {
      const timer = setTimeout(resolve, left)
      wake = () => {
        clearTimeout(timer)
        resolve()
      }
    })
    wake = undefined
  }

  const isTask = (task: Task) => (one: Task): boolean => sameTask(one, task) && one.to === task.to
  /** Another tab may have dropped a task, or saved the list with another id in place of the new one. */
  const stands = (task: Task): boolean => (store()?.now() ?? none).left.some(isTask(task))
  const without = (task: Task): void =>
    update(all => ({ ...all, left: all.left.filter(one => !isTask(task)(one)) }))
  function finish(task: Task, already = false): void {
    without(task)
    done.value = [...done.value, { task, ...(already && { already }) }]
  }
  function pass(task: Task, why: Why, message?: string): void {
    // Taken out meanwhile, which is told by itself.
    if (!stands(task)) return
    without(task)
    passed.value = [...passed.value, { task, why, ...(message && { message }) }]
  }
  const mark = (task: Task, change: (task: Task) => Task): void =>
    update(all => ({ ...all, left: all.left.map(one => (isTask(task)(one) ? change(one) : one)) }))

  /** Edits one page, or tells why not; what ends all is given back. */
  async function edit(task: Task, as: string): Promise<Halt | undefined> {
    const { from, to } = task
    const api = apiOf(task.wiki)
    if (!api) return 'logged-out'
    let now: Now
    try {
      now = await readNow(api, task.title, task.page)
    } catch (error) {
      if (!(error instanceof WikiError)) return 'no-answer'
      if (error.code === 'missingtitle') return void pass(task, 'gone')
      if (error.code === 'texthidden') return void pass(task, 'hidden')
      return haltOf(error.code) ?? 'no-answer'
    }
    const { revision, redirect, locked, remade } = now
    if (remade) return void pass(task, 'gone')
    if (revision.title !== task.title) return void pass(task, 'moved')
    const { text } = revision
    if (!stands(task)) return undefined
    const own = names[task.wiki]
    const ids = idsIn(text, own)
    // Made by an edit whose answer was lost, in another tab, or by somebody else.
    if (ids.includes(to) && !ids.includes(from)) return void finish(task, !task.sent)
    if (redirect || hashOf(text) !== task.hash) return void pass(task, 'changed')
    if (locked) return void pass(task, 'protected')
    const made = replaceId(text, own, from, to)
    if (made === null || !onlyIdChanged(text, made, own, from, to)) return void pass(task, 'unsure')
    if (stopping) return 'stopped'

    /** Kept right before it is sent, so that a page closed meanwhile can tell that it may have arrived. */
    const still = (): boolean => {
      if (!stands(task)) return false
      mark(task, one => ({ ...one, sent: true }))
      return true
    }
    const settled = (): void => mark(task, ({ sent: _, ...one }) => one)
    let result: Saved
    last.now()
    try {
      const tag = task.wiki === 'list' ? config.changeTag : undefined
      result = await save(api, revision, made, summaryOf(task, ids.includes(to)), { account: as, tag, still })
    } catch (error) {
      if (error instanceof UnknownOutcome) {
        // It may have been made just now.
        last.now()
        if (!error.answered) return 'unknown'
        if (!task.sent) return 'failed'
        // Sent before too, and the page still had the old text: it would hold up the others for good.
        const { cause } = error
        return void pass(task, 'failed', cause instanceof WikiError ? cause.message || cause.code : error.message)
      }
      // The look at the page before the edit failed: nothing was sent.
      settled()
      if (error instanceof Withdrawn) return undefined
      return (error instanceof WikiError && haltOf(error.code)) || 'no-answer'
    }
    // One that was refused counts for the pause as well.
    last.now()
    if (result.kind === 'stale') return void pass(task, 'changed')
    if (result.kind === 'refused') {
      const { code, message, partial } = result
      const all = haltOf(code, partial)
      const why = partial ? 'blocked' : code === 'protectedpage' ? 'protected' : 'refused'
      if (all) settled()
      else pass(task, why, message || code)
      return all
    }
    update(all => ({
      ...all,
      // The page may have another id to be changed: its text is known to be this one now.
      left: all.left.map(one => (isOnPage(task)(one) ? { ...one, hash: hashOf(made) } : one))
    }))
    finish(task)
    return undefined
  }

  async function work(chosen: readonly Task[], change?: IdChange): Promise<Halt | undefined> {
    refresh()
    const offered = ({ from, to }: IdChange): boolean => from === change?.from && to === change.to
    if (change && !record.value.changes.some(offered)) return 'outdated'
    // An id typed for one photo may have been changed since it was typed.
    const later = record.value.changes.filter(one => !seen.has(keyOf(one)))
    if (later.some(({ from }) => chosen.some(({ to }) => to === from))) return 'outdated'
    update(all => ({
      ...all,
      left: [...all.left, ...chosen.filter(one => !all.left.some(other => sameTask(one, other)))]
    }))
    const { as, ...on } = await who()
    if (as === undefined) return on.list.name === undefined && on.list.why === 'failed' ? 'no-answer' : 'logged-out'
    for (;;) {
      if (stopping) return 'stopped'
      refresh()
      if (record.value.left.length === 0) return undefined
      running.value = 'waiting'
      await rest(last.at() + pause)
      if (stopping) return 'stopped'
      // Read after the pause: another tab may have dropped it meanwhile.
      refresh()
      const task = record.value.left[0]
      if (!task) return undefined
      if (on[task.wiki].name !== as) {
        const { why } = on[task.wiki] as { why?: string }
        return why === 'failed' ? 'no-answer' : 'logged-out'
      }
      running.value = task
      const ended = await edit(task, as)
      if (ended) return ended
    }
  }

  /**
   * Edits the pages that are left and those chosen. One tab at a time: another is told so, and what
   * was chosen there is not taken. `change` is the offer that the pages were chosen for.
   */
  async function run(chosen: readonly Task[] = [], change?: IdChange): Promise<void> {
    if (running.value || !store()) return
    running.value = 'waiting'
    stopping = false
    halt.value = undefined
    if (chosen.length > 0) done.value = passed.value = []
    try {
      if (!locks) halt.value = 'no-locks'
      await locks?.request('monument-lists-photos', { ifAvailable: true }, async lock => {
        halt.value = lock ? await work(chosen, change) : 'other-tab'
      })
    } catch {
      halt.value = 'no-answer'
    } finally {
      running.value = undefined
      refresh()
    }
  }

  /** The pages that are left are not to be edited. */
  const forget = (): void => {
    if (!running.value) update(all => ({ ...all, left: [] }))
  }

  /** What was done and passed over is told no more. */
  function clear(): void {
    if (running.value) return
    done.value = passed.value = []
    halt.value = undefined
  }

  return {
    /** The changes that are offered, and the pages still to be edited. */
    changes: computed(() => {
      // Two rows may have had the same two ids.
      const all = record.value.changes.map(one => [`${one.from} ${one.to}`, one] as const)
      return [...new Map(all).values()]
    }),
    left: computed(() => record.value.left),
    withdrawn: computed(() => record.value.withdrawn ?? 0),
    running,
    done,
    passed,
    halt,
    storageFailed,
    offer,
    told,
    dismiss,
    refresh,
    who,
    look,
    run,
    stop,
    forget,
    clear
  }
}

/** The edit that a person chose for a page. */
export const taskOf = ({ wiki, page, title, text }: Use, from: string, to: string): Task => ({
  wiki,
  page,
  title,
  from,
  to,
  hash: hashOf(text)
})
