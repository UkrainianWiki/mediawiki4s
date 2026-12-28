// The state of one edited page, which is all that the screens use: its rows as they will be saved,
// the person's changes, what is wrong with them, and reading and saving the page.
import { computed, shallowRef } from 'vue'

import { layoutOf, type ListConfig } from '../../config/lists.ts'
import type { Known } from '../checks.ts'
import { messagesIn } from '../i18n/messages.ts'
import { isLocked, labelOf } from '../fields.ts'
import { WikiError, type WikiApi } from '../wiki/api.ts'
import type { Apis } from '../wiki/lookups.ts'
import {
  isGone,
  readNow,
  save as savePage,
  UnknownOutcome,
  type Now,
  type Revision,
  type Saved,
  type Savers
} from '../wiki/pages.ts'
import { takesAt, type applyChanges, type Change, type Layout, type Place, type Source } from '../wikitext/change.ts'
import { mendedText, type Mend } from '../wikitext/mend.ts'
import { readPage, writtenName, type Page, type Span } from '../wikitext/page.ts'
import type { Conflict } from '../wikitext/reapply.ts'
import {
  arrivalOf,
  beyond,
  madeOf,
  ownSave,
  readGroups,
  reapplyGroups,
  sameText,
  without,
  type Carried,
  type Doubt,
  type Held,
  type Sent
} from './carry.ts'
import {
  refusalOf,
  changesAlong,
  mendedRow,
  settle,
  type Choice,
  type ListConflict,
  type Resolution,
  type State
} from './conflicts.ts'
import { damage, rowStarts } from '../damage.ts'
import { pieces } from '../detect.ts'
import { signsOf } from '../signs.ts'
import { findingsOf, type ListFinding } from './findings.ts'
import { changedIds, type IdChange } from './idChange.ts'
import { mendsOf, remapped, type Edit } from './mending.ts'
import { itemsOf, leftOf, type Item } from './left.ts'
import { offersOf, type Offer } from './offers.ts'
import { textToSave, type Written } from './text.ts'
import type { Apart, Group, Kept } from './record.ts'
import {
  addRow,
  indexOf,
  isBlank,
  keyOf,
  moveRow,
  removeRow,
  restoreRow,
  setValue,
  withField,
  settled,
  worthSaving,
  type Entry,
  type Sheet
} from './rows.ts'
import { besideOf, keptFor, storeOf } from './store.ts'
import { editedRows, fullSummary, summaryOf } from './summary.ts'
import { rowViews, valuesOf, type RowView } from './views.ts'

export type { Choice, ListConflict, ListFinding, Offer, Resolution, RowView }

/**
 * 'gone' where the fix is of a page or a value that are no longer there, or would not go with the
 * person's changes; 'conflicts' while changes wait to be settled, which speak of rows by number.
 */
export type Applied = 'done' | 'gone' | 'conflicts' | 'busy'

/** All done but these, which write over what another of them wrote: to be taken after it. */
export interface Partly {
  kind: 'left'
  offers: Offer[]
}

/**
 * 'harms' where the person's text would change or remove other rows, `rows` their numbers, or what
 * stands between them (`around`); 'splits' where it makes of the row another number than one,
 * which is to be agreed to.
 */
export type Rewritten =
  | Applied
  | { kind: 'harms'; rows: number[]; around: boolean }
  | { kind: 'splits'; count: number }
  /** While changes wait, the page would not keep its rows and tables by their numbers. */
  | { kind: 'renumbers' }
  /** The text is without `count` of the rows that the row holds inside. */
  | { kind: 'held'; count: number }

/** Why something cannot be done with a row, or with the place asked for. */
export type Blocked =
  /** Its markup is broken: it can only be mended. */
  | { kind: 'broken' }
  /** It holds `count` rows inside, which would be lost, carried off or written twice. */
  | { kind: 'held'; count: number }
  /** It stands inside another row. */
  | { kind: 'nested' }
  /** No row can be put there, for the broken markup that stands by it. */
  | { kind: 'place' }
  /** Without it the markup around it would read otherwise. */
  | { kind: 'remove' }
  /** It is the first, or the last, of its section. */
  | { kind: 'first' | 'last' }
  /** The page has no other section. */
  | { kind: 'one' }

/** What was done with a row, `key` telling it or the one made; else why not. */
export type Placed = { kind: 'done'; key: number } | { kind: 'busy' } | { kind: 'gone' } | Blocked

export type Way = 'up' | 'down'

/** Why each action of a row's menu cannot be taken; none where it can. */
export interface RowBlocks {
  add?: Blocked
  addEnd?: Blocked
  duplicate?: Blocked
  remove?: Blocked
  up?: Blocked
  down?: Blocked
  /** Of every other section. */
  toSection?: Blocked
}

/** One value of a row to be written, with the value that it is to take the place of. */
export interface Write {
  key: number
  field: string
  from: string
  to: string
}

export type SaveOutcome =
  | Exclude<Saved, { kind: 'stale' | 'unchanged' }>
  /**
   * There was nothing to save; with `already` the page had all of it by an edit that was not this
   * save, somebody else's, or it cannot be told whose.
   */
  | { kind: 'unchanged'; already?: 'other' | 'unknown' }
  /** The page had moved on: the changes are reapplied to it and nothing is saved. */
  | { kind: 'stale' }
  /** The page is no longer the list that was opened, which `away` tells more of. */
  | { kind: 'away' }
  /** An earlier save may be on the page, and the person has not said that they looked. */
  | { kind: 'doubt' }
  /** No answer told how the save ended; the next save or reload reads the page first. */
  | { kind: 'unknown' }
  /** Nothing was sent. */
  | { kind: 'failed'; code?: string }
  | { kind: 'stopped' }
  | { kind: 'conflicts' }
  | { kind: 'busy' }
  /** The page or the changes are not what the person was shown; nothing was sent. */
  | { kind: 'changed' }
  /** The text to send did not hold what was meant; nothing was sent. */
  | { kind: 'unmeant'; places: Extract<Written, { refused: unknown }>['refused'] }

/** What the person was shown before saving: only that is sent. */
export interface Shown {
  revision: number
  text: string
  /** The account that was shown, where the session told it. */
  account?: string
  /** The person has looked at the page for what an earlier save held, where that was asked. */
  looked?: boolean
}

/**
 * What is known of a save whose answer was lost: the page is not read again yet, or it arrived, or
 * it had not, or that cannot be told, or it arrived late, beside changes still listed.
 */
export type Arrival = 'unread' | 'arrived' | Doubt['verdict']

/** What became of the page that was opened, where it is no longer the list under its title. */
export type Away =
  /**
   * `kept` says whether the browser keeps unsaved changes, which open with the page under its new
   * title; 'not' where it could not. `outside` is there where no editor opens under that title.
   */
  | { kind: 'moved'; title: string; kept: 'none' | 'kept' | 'not'; outside?: true }
  | { kind: 'redirect' }
  | { kind: 'deleted' }

/** Who saved the page since the revision that the changes were made on. */
export interface Meanwhile extends Savers {
  /** The page was deleted, and this is a new one. */
  remade?: true
}

export type Status = 'loading' | 'ready' | 'saving' | 'failed'

/** The page with its mends, which all rows and changes speak of, and the page as read. */
interface Base extends Sheet {
  revision: Revision
  read: Page
}

/** Earlier unsaved changes that could not be put on the page. */
export interface Unapplied {
  what: Apart
  /** They are of a newer version of the editor, which may still use them. */
  newer: boolean
}

/** What reading the page found: a save that had arrived, a newer revision, or no such list. */
type Read = 'arrived' | 'newer' | 'same' | 'away'

const codeOf = (error: unknown): string | undefined =>
  error instanceof WikiError ? error.code : undefined

/** The fields of these kinds tell one monument from another, so a duplicate leaves them empty. */
const ownKinds = new Set(['id', 'wikidata', 'photo', 'commonscat', 'lat', 'lon'])

/** Whether rows can be put so: the values do not matter to where a row may stand. */
function placeable(sheet: Sheet, entries: Entry[], layout: Layout): boolean {
  const places = entries.flatMap(({ change }): Change[] => {
    if (change.kind === 'set') return []
    return [change.kind === 'add' ? { ...change, values: [] } : change]
  })
  return refusalOf(sheet, places, layout) === undefined
}

/** The page as read and all that is done to it. */
type Work = State & { base?: Base; mends: Mend[] }

/**
 * The page is read at once; `ready` is over when that has ended, however it did.
 *
 * The actions do nothing unless `status` is 'ready' and the outcome of no save is open
 * (`uncertain`). Each action is one step of `undo`, a settled conflict too. The history is emptied
 * whenever another reading of the page is taken (a reload that finds a newer revision, a save),
 * since its changes would speak of rows by the old page's numbers.
 *
 * The storage is written by what the person does, and by a reading only when it settles a save
 * whose answer was lost: a tab that changed nothing leaves what another has kept there. A reading
 * that leaves nothing to keep removes the record, if it is still as this tab last had it.
 */
export function useList(
  apis: Apis,
  config: ListConfig,
  title: string,
  storage: Storage,
  {
    page: opened,
    textMaker,
    onSaved
  }: {
    /** The number of the page, where it is known: its title may be another's by now. */
    page?: number
    /** What makes the text of the changes; given to see that a mistake in it is refused. */
    textMaker?: typeof applyChanges
    /**
     * Told the ids that a save has changed, once the page is known to have it: with a lost answer
     * that is at a later reading. The account is the one that it was sent as.
     */
    onSaved?: (ids: readonly IdChange[], account?: string) => void
  } = {}
) {
  const prefix = `monument-lists:${config.wiki}#`
  /** Where records were kept before they were known by the number of the page. */
  const former = `monument-lists:${config.wiki}:${title}`
  /** The place of the page's record, once its number is known, and that number. */
  let store: ReturnType<typeof storeOf> | undefined
  let storeOfPage = 0
  /** Of the save on its way: the record as another tab had left it, null when it was done with. */
  let elsewhere: string | null | undefined
  /** The other places from which the record is taken as it is first read. */
  let bringing: string[] = []
  const written = layoutOf(config)

  /** One value, as its parts change together: a step back brings all of them back. */
  const work = shallowRef<Work>({ entries: [], pending: [], mends: [] })
  const base = computed(() => work.value.base)
  const entries = computed(() => work.value.entries)
  const pending = computed(() => work.value.pending)
  const mends = computed(() => work.value.mends)
  const put = (next: Partial<Work>): void => {
    work.value = { ...work.value, ...next }
  }
  /** Mends that found no place in a newer page, to be told. */
  const lost = shallowRef<Mend[]>([])
  const status = shallowRef<Status>('loading')
  /** A save that may or may not have arrived, until the page is read again. */
  const sent = shallowRef<Sent>()
  const doubt = shallowRef<Doubt>()
  /** A reading has found that a save with no answer had arrived, until the person goes on. */
  const found = shallowRef(false)
  const outcome = shallowRef<SaveOutcome>()
  const failure = shallowRef<{ code?: string } | null>(null)
  const away = shallowRef<Away>()
  /** The page is protected from the edits of the account that reads it. */
  const locked = shallowRef(false)
  const meanwhile = shallowRef<Meanwhile>()
  const storageFailed = shallowRef(false)
  const versionsUnused = shallowRef(false)
  /** What has been looked up for the checks. */
  const known = shallowRef<Known>({ missingFiles: new Set() })

  /** The states before each step, the last step last. */
  const history = shallowRef<Work[]>([])
  let nextKey = 0
  let reads = 0
  let saving = false
  /**
   * From a save that arrived until the page is read again: the changes are on the page, and so are
   * not carried to it or kept. They are still shown meanwhile: without them the rows would be seen
   * as they were before the save.
   */
  const afterSave = shallowRef(false)
  /** What was kept and could not be put on the page, until the person drops it. */
  const apart = shallowRef<Apart[]>([])
  const newer = shallowRef<Apart>()
  /** Whether the storage has been taken in, so that it is not taken twice. */
  let restored = false
  /** The wikitexts not applied, kept beside the changes; undefined until the record is taken in. */
  const drafts = shallowRef<readonly Kept[]>()
  let storedDrafts: Kept[] = []
  const newKey = (): number => nextKey++

  function persist(sending: Sent | undefined = sent.value): void {
    // The page is worked on under its new title now: what was saved or undone there must not come
    // back from here.
    if (!store || (away.value?.kind === 'moved' && !storageFailed.value)) return
    const held = new Map<number, Change[]>()
    for (const { revision, conflict } of pending.value) {
      held.set(revision, [...(held.get(revision) ?? []), conflict.change])
    }
    const own = afterSave.value ? { entries: [], mends: [] } : { entries: meant.value, mends: mends.value }
    const kept = store.write({
      ...(base.value && { title: base.value.revision.title }),
      revision: base.value?.revision.id ?? 0,
      changes: own.entries.map(entry => entry.change),
      ...(own.mends.length > 0 && { mends: own.mends }),
      held: [...held].map(([revision, changes]) => ({
        revision,
        changes,
        ...(origins.get(revision)?.mends.length && { mends: origins.get(revision)!.mends })
      })),
      ...(sending && { sent: sending.text, about: aboutOf(sending) }),
      ...(doubt.value && { doubt: doubt.value }),
      ...(lost.value.length > 0 && { lost: lost.value }),
      ...(drafts.value?.length && { drafts: [...drafts.value] }),
      ...(apart.value.length > 0 && { apart: apart.value })
    }, (found, gone) => {
      apart.value = [...apart.value.filter(one => !gone.includes(one)), ...found]
    }, afterSave.value)
    storageFailed.value = !kept
  }

  const aboutOf = ({ text: _, ...about }: Sent): Omit<Sent, 'text'> => about

  /** The pages that the conflicts speak of, to reapply them again when the page moves on. */
  let origins = new Map<number, { page: Page; mends: Mend[] }>()

  /** The changes to carry to a newer page: those in memory, or else those stored. */
  function held(): {
    groups: Held[]
    sent?: Sent
    lost?: Mend[]
    apart?: Apart[]
    newer?: Apart
  } {
    const current = base.value
    if (current) {
      const revisions = [...new Set(pending.value.map(p => p.revision))]
      const conflicted = revisions.map(revision => ({
        revision,
        ...origins.get(revision),
        changes: pending.value.filter(p => p.revision === revision).map(p => p.conflict.change)
      }))
      const own = {
        revision: current.revision.id,
        page: current.read,
        mends: afterSave.value ? [] : mends.value,
        changes: afterSave.value ? [] : changes.value
      }
      return {
        groups: [...conflicted, own],
        sent: sent.value,
        lost: lost.value,
        apart: apart.value,
        newer: newer.value
      }
    }
    if (restored) return { groups: [], apart: apart.value, newer: newer.value }
    if (!store) return { groups: [] }
    const kept = store.read(bringing)
    if (!kept || kept.full) storageFailed.value = true
    const { stored, newer: theirs } = kept ?? {}
    storedDrafts = stored?.drafts ?? []
    doubt.value = stored?.doubt ?? theirs?.doubt
    if (!stored) return { groups: [], newer: theirs?.apart }
    const { sent: text, about, revision } = stored
    return {
      groups: [...stored.held, stored].map(({ revision, changes, mends }) => ({
        revision,
        // An older version kept new rows with nothing in them too.
        changes: changes.filter(change => !isBlank(change)),
        ...(mends && { mends })
      })),
      sent: text === undefined ? undefined : { revision, ...about, text },
      lost: stored.lost,
      apart: stored.apart,
      newer: theirs?.apart
    }
  }

  /** A reading has found that the save with no answer is not there, or that it cannot tell. */
  function unsettle(): void {
    if (outcome.value?.kind === 'unknown') outcome.value = undefined
  }

  /** The person has seen to what could not be put on the page. */
  function dropUnapplied({ what, newer: isNewer }: Unapplied): void {
    if (status.value !== 'ready') return
    let gone = true
    if (isNewer) {
      gone = store?.dropNewer() ?? true
      newer.value = undefined
    } else apart.value = apart.value.filter(one => one !== what)
    // With nothing left that a save may have held, whether it arrived matters no more.
    if (!isListed.value && !doubt.value?.beyond) doubt.value = undefined
    persist()
    if (!gone) storageFailed.value = true
  }

  /** The page is no longer the list that was opened: what was read before stays as it was. */
  function leave(to: Away, anew: boolean): Read {
    // Of a page that was saved the changes are done with.
    if (anew) put({ base: undefined, entries: [], mends: [] })
    // Without the page there is nothing to put the changes on: they are told as text.
    else if (!base.value && (to.kind !== 'moved' || to.kept === 'not' || to.outside)) {
      tellHeld()
    }
    away.value = to
    failure.value = null
    status.value = base.value ? 'ready' : 'failed'
    return 'away'
  }

  function tellHeld(): void {
    const { groups, apart: before = [], newer: theirs } = held()
    const own = groups.filter(({ changes, mends = [] }) => changes.length + mends.length > 0)
    const rest = storedDrafts.map(draft => draft.text)
    apart.value =
      own.length + rest.length > 0 ? [...before, { groups: own, rest }] : before
    newer.value = theirs
  }

  /** The place of the record of a page whose number is known before the page is read. */
  function enter(page: number): NonNullable<typeof store> {
    if (store) return store
    bringing = [former, besideOf(former)]
    storeOfPage = page
    return (store = storeOf(storage, `${prefix}${page}`))
  }

  /**
   * Takes the place of the record of the page that was read, with what is kept for pages that had
   * its title and are no more: nobody would find it. What is of a page that has another title now
   * is left for it. `gone` is a page known to be no more.
   */
  async function settleStore({ page, title: now }: Revision, gone?: number): Promise<void> {
    if (restored && storeOfPage === page) return
    const run = reads
    const others = gone ? [`${prefix}${gone}`, besideOf(`${prefix}${gone}`)] : []
    for (const one of keptFor(storage, prefix, now)) {
      if (one.page === page || one.page === gone) continue
      if (await isGone(apis.list, one.page).catch(() => false)) others.push(one.key)
    }
    if (run !== reads) return
    if (store && restored) store.moveTo(`${prefix}${page}`, others)
    else {
      store = storeOf(storage, `${prefix}${page}`)
      bringing = [former, besideOf(former), ...others]
    }
    storeOfPage = page
  }

  /** Whether the changes will be found where the page is now. */
  function keptOf(page: number): 'none' | 'kept' | 'not' {
    // The browser may have room again.
    if (storageFailed.value && base.value) persist()
    const place = enter(page)
    // What this tab has was in the record that the other found, so nothing of it is lost.
    if (elsewhere !== undefined) place.putBack(elsewhere)
    if (!base.value && !restored) {
      const { stored, full } = place.read(bringing) ?? {}
      return full ? 'not' : stored ? 'kept' : 'none'
    }
    const has = isListed.value || lost.value.length > 0 || !!drafts.value?.length
    if (storageFailed.value) return has ? 'not' : 'none'
    return place.has() ? 'kept' : 'none'
  }

  /** What this tab holds was worked on elsewhere since: the record is what counts. */
  function forget(): void {
    put({ base: undefined, entries: [], pending: [], mends: [] })
    history.value = []
    lost.value = []
    apart.value = []
    newer.value = drafts.value = sent.value = doubt.value = undefined
    restored = false
  }

  /** Whether changes of another tab, told here, are still to be saved. */
  async function isUnsaved(one: Apart, reading: WikiApi, fresh: Revision, page: Page): Promise<boolean> {
    if (!one.other || one.rest.length > 0) return true
    const own = base.value
    const groups = one.groups.map(group =>
      own && group.revision === own.revision.id ? { ...group, page: own.read } : group
    )
    try {
      const { read, apart } = await readGroups(reading, title, config, fresh, page, groups)
      const made = reapplyGroups({ page, first: 0 }, read, config, written, () => 0)
      return [apart, made.entries, made.pending, made.mends, made.lost].some(all => all.length > 0)
    } catch {
      return true
    }
  }

  /**
   * Another tab may have saved the changes of its that are told here: asked when the person comes
   * back to this one. Nothing else of the list changes, and what cannot be read stays told.
   */
  async function lookAgain(): Promise<void> {
    const others = apart.value.filter(one => one.other)
    const current = base.value
    const idle = (): boolean => !saving && status.value === 'ready' && !away.value
    if (!others.length || !current || !idle()) return
    const run = reads
    try {
      const { revision: fresh } = await readNow(apis.list, title, current.revision.page ?? opened)
      const page = readPage(fresh.text, config.templates)
      const unsaved = await Promise.all(others.map(one => isUnsaved(one, apis.list, fresh, page)))
      if (run !== reads || !idle()) return
      const done = others.filter((_, at) => !unsaved[at])
      if (done.length === 0) return
      apart.value = apart.value.filter(one => !done.includes(one))
      persist()
    } catch {
      // The next save reads the page in any case.
    }
  }

  /** Reads the newest revision and carries the changes to it. `anew` takes it in any case. */
  async function load(anew = false): Promise<Read | undefined> {
    const run = ++reads
    status.value = 'loading'
    try {
      let current = base.value
      const number = current?.revision.page ?? opened
      if (number && !store) enter(number)
      let now: Now
      try {
        now = await readNow(apis.list, title, number)
      } catch (error) {
        if (run !== reads || codeOf(error) !== 'missingtitle') throw error
        return leave({ kind: 'deleted' }, anew)
      }
      if (run !== reads) return undefined
      const { revision: fresh, redirect, remade } = now
      // Asked by its title, a page may have it written otherwise.
      if (number && !remade && fresh.title !== (current?.revision.title ?? title)) {
        const outside =
          fresh.namespace !== undefined && !config.namespaces.includes(fresh.namespace)
        const kept = keptOf(number)
        return leave(
          { kind: 'moved', title: fresh.title, kept, ...(outside && { outside }) },
          anew
        )
      }
      if (redirect) return leave({ kind: 'redirect' }, anew)
      if (away.value?.kind === 'moved' && !storageFailed.value && store?.changed() !== undefined) {
        forget()
        current = undefined
      }
      away.value = undefined
      locked.value = now.locked ?? false
      if (!anew && current && current.revision.id === fresh.id) {
        const unanswered = sent.value
        const arrival = unanswered && (await arrivalOf(apis.list, title, config, unanswered, fresh))
        if (run !== reads) return undefined
        if (arrival?.kind === 'arrived') {
          put({ entries: [], mends: [] })
          history.value = []
          arrivedAs(arrival.revision)
          tellIds(unanswered!)
        } else if (unanswered) {
          doubt.value = { ...unanswered, verdict: arrival!.kind }
        }
        sent.value = undefined
        failure.value = null
        status.value = 'ready'
        if (unanswered) {
          unsettle()
          persist()
        }
        return arrival?.kind === 'arrived' ? 'arrived' : 'same'
      }
      await settleStore(fresh, remade ? number : undefined)
      if (run !== reads) return undefined
      const page = readPage(fresh.text, config.templates)
      /** What the wiki itself answered with is its failure, not the record's. */
      let refused: unknown
      const asked = new Map<string, Promise<unknown>>()
      const reading: WikiApi = {
        // What is asked of the changes of another tab was mostly asked of one's own.
        get: params => {
          const of = JSON.stringify(params)
          const answer =
            asked.get(of) ??
            apis.list.get(params).catch((error: unknown) => {
              refused = error
              throw error
            })
          asked.set(of, answer)
          return answer
        },
        post: params => apis.list.post(params),
        edit: params => apis.list.edit(params)
      }
      const kept = held()
      const { groups, sent: unanswered, lost: before = [] } = kept
      // One that a reading has judged already is looked for again, since it may arrive late; not
      // one of which nothing is known.
      const { verdict, text: judged } = doubt.value ?? {}
      const about: Sent | undefined =
        unanswered ?? (verdict === 'late' || judged === '' ? undefined : doubt.value)
      const setApart = (unfit: Group[]): void => {
        const all = kept.apart ?? []
        apart.value = unfit.length > 0 ? [...all, { groups: unfit, rest: [] }] : all
        newer.value = kept.newer
      }
      try {
        let arrival = about && (await arrivalOf(reading, title, config, about, fresh))
        const carried = await readGroups(
          reading,
          title,
          config,
          fresh,
          page,
          groups,
          about?.text
        )
        const known = kept.apart ?? []
        const unsaved = await Promise.all(known.map(one => isUnsaved(one, reading, fresh, page)))
        if (run !== reads) return undefined
        kept.apart = known.filter((_, at) => unsaved[at])
        if (carried.arrived && arrival?.kind !== 'arrived') {
          arrival = { kind: 'arrived', revision: fresh.id }
        }
        const arrived = arrival?.kind === 'arrived'
        // What a save held is done with. A first reading finds nothing changed since it was sent.
        const still = <G extends Group>(all: G[]): G[] =>
          !arrived ? all : unanswered ? [] : without(all, about!)
        const read = still(carried.read)
        // What cannot be put on the page cannot be named either, to tell it from what is gone.
        const more =
          arrived && !unanswered && carried.apart.length === 0
            ? beyond(carried.read, about!, config)
            : []
        const left = arrived && (read.length > 0 || more.length > 0)
        take(fresh, page, read, before, arrived ? about?.made : undefined)
        // What the screens are made of, so that a record that breaks them is found here.
        void rows.value
        void findings.value
        setApart(still(carried.apart))
        meanwhile.value =
          carried.savers && !arrived ? { ...carried.savers, ...(remade && { remade }) } : undefined
        if (arrival && about) {
          const late = { ...about, verdict: 'late' as const, ...(more.length > 0 && { beyond: more }) }
          if (arrived) doubt.value = left ? late : undefined
          else doubt.value = { ...about, verdict: arrival.kind as Doubt['verdict'] }
        }
        if (arrived && !left) arrivedAs((arrival as { revision: number }).revision)
        if (arrived && about) tellIds(about)
        if (about !== undefined) {
          unsettle()
          persist()
        } else if (lost.value.length > before.length) {
          persist()
        } else if (
          count.value === 0 &&
          pending.value.length === 0 &&
          lost.value.length === 0 &&
          !drafts.value?.length &&
          apart.value.length === 0
        ) {
          // The page has every change already: kept longer, they would be asked about again.
          if (!store?.remove()) storageFailed.value = true
        }
        return arrived && !left ? 'arrived' : 'newer'
      } catch (error) {
        if (run !== reads) return undefined
        if (error === refused || error instanceof WikiError) throw error
        // Whatever is wrong with the changes, the list opens, and they are told beside it.
        meanwhile.value = undefined
        take(fresh, page, [], before)
        setApart(
          groups
            .map(({ page: _, ...group }) => group)
            .filter(({ changes, mends = [] }) => changes.length + mends.length > 0)
        )
        if (about) doubt.value = { text: about.text, revision: about.revision, verdict: 'unknown' }
        unsettle()
        return 'newer'
      }
    } catch (error) {
      if (run !== reads) return undefined
      failure.value = { code: codeOf(error) }
      // What was read before is still good to work on, unless it was to be replaced.
      if (anew) put({ base: undefined })
      if (afterSave.value) put({ entries: [], mends: [] })
      status.value = base.value ? 'ready' : 'failed'
      return undefined
    }
  }

  /**
   * Who made the page as a save was to leave it, where the wiki said that this changed nothing: a
   * browser sends a request anew by itself when its connection was cut, and then the first one was
   * the save.
   */
  async function whose(sending: Sent): Promise<SaveOutcome> {
    const fresh = base.value?.revision
    if (fresh?.id === sending.revision) {
      // Nobody has saved since: the wiki composes the letters of a text, or this reading lags behind.
      return { kind: 'unchanged', ...(!sameText(fresh.text, sending.text) && { already: 'unknown' }) }
    }
    const made = fresh && (await ownSave(apis.list, title, config, sending, fresh).catch(() => undefined))
    if (made?.kind === 'arrived') {
      const { revision, over } = made
      return { kind: 'saved', revision, ...(over !== undefined && { over }) }
    }
    return { kind: 'unchanged', already: made?.kind === 'not-arrived' ? 'other' : 'unknown' }
  }

  function tellIds({ ids, account }: Sent): void {
    if (ids?.length) onSaved?.(ids, account)
  }

  function arrivedAs(revision: number): void {
    outcome.value = { kind: 'saved', revision }
    doubt.value = undefined
    found.value = true
  }

  /** `saved` are the changes and mends that the page is known to have. */
  function take(
    revision: Revision,
    page: Page,
    read: Carried[],
    before: Mend[],
    saved: readonly string[] = []
  ): void {
    const sheet = { page, first: nextKey }
    nextKey += page.rows.length
    const carried = reapplyGroups(sheet, read, config, written, newKey, saved)
    const { entries, pending, mends } = carried
    put({
      base: { ...carried.sheet, revision, read: page },
      // A kept move may have been past a row that is not there now.
      entries: settled(carried.sheet, entries),
      pending,
      mends
    })
    lost.value = [...before, ...carried.lost]
    origins = carried.origins
    versionsUnused.value = carried.versionsUnused
    history.value = []
    drafts.value ??= storedDrafts
    restored = true
    sent.value = undefined
    failure.value = null
    status.value = 'ready'
  }

  const views = rowViews()
  const listed = computed(() => (base.value ? views(base.value, entries.value) : []))
  const rows = computed(() => {
    const all = listed.value
    return all.some(row => row.removed) ? all.filter(row => !row.removed) : all
  })
  const tables = computed(() => (base.value?.page.tables ?? []).map(({ heading }) => ({ heading })))
  /** What a save writes, which leaves out the new rows with nothing in them. */
  const meant = computed(() => (base.value ? worthSaving(base.value, entries.value) : entries.value))
  const changes = computed(() => meant.value.map(entry => entry.change))
  /** The keys of the new rows with nothing in them. */
  const blank = computed(
    () => new Set(entries.value.flatMap(({ change, key }) => (isBlank(change) ? [key!] : [])))
  )
  const conflicts = computed(() => pending.value.map(p => p.conflict))
  const revision = computed(() => base.value?.revision)
  /** The changes of the person still to be saved: those of rows and those of the text. */
  const count = computed(() => (afterSave.value ? 0 : meant.value.length + mends.value.length))

  const unapplied = computed((): Unapplied[] => [
    ...apart.value.map(what => ({ what, newer: false })),
    ...(newer.value ? [{ what: newer.value, newer: true }] : [])
  ])
  /** Whether there are changes, on the page or beside it, that a save may have held. */
  const isListed = computed(() => count.value + pending.value.length + unapplied.value.length > 0)

  const findings = computed(() =>
    base.value
      ? findingsOf(base.value, rows.value, meant.value, written, config, known.value)
      : []
  )

  const arrival = computed((): Arrival | undefined => {
    if (sent.value) return 'unread'
    if (found.value) return 'arrived'
    // With nothing to save, nothing can be saved twice.
    return isListed.value || doubt.value?.beyond ? doubt.value?.verdict : undefined
  })
  const more = computed((): Item[] | undefined =>
    arrival.value === 'late' ? doubt.value?.beyond : undefined
  )

  const editable = (): Base | undefined =>
    // Of a page that has another title now, more changes would be kept where nobody finds them.
    status.value === 'ready' && sent.value === undefined && away.value?.kind !== 'moved'
      ? base.value
      : undefined

  function act(next: Partial<Work>): void {
    const before = work.value
    if ((Object.keys(next) as (keyof Work)[]).every(key => next[key] === before[key])) return
    found.value = false
    history.value = [...history.value, before]
    put(next)
    persist()
  }

  /** One action of the person, made of steps on the changes. */
  function edit(step: (sheet: Base, list: Entry[]) => Entry[]): void {
    const sheet = editable()
    if (sheet) act({ entries: step(sheet, entries.value) })
  }

  const set = (row: number, field: string, to: string): void =>
    edit((sheet, list) => setValue(sheet, list, written.order, row, field, to))

  /** Several fields of a row at once, as one step. */
  const setValues = (row: number, values: [string, string][]): void =>
    edit((sheet, list) =>
      values.reduce(
        (made, [field, to]) => setValue(sheet, made, written.order, row, field, to),
        list
      )
    )

  /**
   * Many values at once, as one step, as a preview has told them: none of them is written where a
   * row or a value is no longer as the preview found it, or a row takes none.
   */
  function setEach(writes: readonly Write[], source?: Source): Applied {
    const sheet = editable()
    if (!sheet) return 'busy'
    const views = new Map(rows.value.map(view => [view.key, view]))
    const stale = writes.some(({ key, field, from }) => {
      const view = views.get(key)
      if (!view || view.problem || (view.values.get(field) ?? '') !== from) return true
      return isLocked(view, field)
    })
    if (stale) return 'gone'
    edit((sheet, list) =>
      writes.reduce(
        (made, { key, field, to }) =>
          setValue(sheet, made, written.order, key, field, to, source),
        list
      )
    )
    return 'done'
  }

  const viewOf = (key: number): RowView | undefined => rows.value.find(row => row.key === key)

  /** What keeps a row from being copied, moved or removed. */
  function unchangeable(view: RowView): Blocked | undefined {
    if (view.problem) return { kind: 'broken' }
    if (view.locked) return { kind: 'held', count: view.locked.rows.length }
    return view.nested ? { kind: 'nested' } : undefined
  }

  /** The entries that a step makes, where it changes anything and rows can stand so. */
  function tried(step: (sheet: Base, list: Entry[]) => Entry[]): Entry[] | undefined {
    const sheet = base.value!
    const next = step(sheet, entries.value)
    if (next === entries.value) return undefined
    // Where the changes are refused already, no action is judged by that.
    const fits =
      placeable(sheet, next, written) || !placeable(sheet, entries.value, written)
    return fits ? next : undefined
  }

  type Plan = { next: Entry[]; key: number } | Blocked | { kind: 'gone' }

  function planAdd(after: number | 'start' | null, table: number, values: [string, string][]): Plan {
    const view = typeof after === 'number' ? viewOf(after) : undefined
    // What stands in a row can be followed only by the end of that row.
    if (view?.nested) return { kind: 'nested' }
    const key = nextKey
    const next = tried((sheet, list) => addRow(sheet, list, key, values, after, table))
    return next ? { next, key } : { kind: 'place' }
  }

  /** The row that the last one of a section goes after, `own` left out. */
  function endOf(table: number, own?: number): number | 'start' {
    const last = rows.value.findLast(r => r.table === table && !r.nested && r.key !== own)
    return last?.key ?? 'start'
  }

  function planDuplicate(key: number): Plan {
    const view = viewOf(key)
    if (!view) return { kind: 'gone' }
    const why = unchangeable(view)
    if (why) return why
    // In the order the row is written in, a field it lacked going where applyChanges puts it.
    let values = [...(view.row === undefined ? view.values : original(view.row))]
    for (const [name, value] of view.values) {
      values = withField(values, written.order, name, value)
    }
    const own = new Set(config.fields.filter(f => ownKinds.has(f.kind)).map(f => f.name))
    return planAdd(
      key,
      view.table,
      values.map(([name, value]) => [name, own.has(name) ? '' : value])
    )
  }

  function planRemove(key: number): Plan {
    const view = viewOf(key)
    if (!view) return { kind: 'gone' }
    // A new row is not on the page, and goes whatever it holds.
    const why = view.added ? undefined : unchangeable(view)
    if (why) return why
    const next = tried((sheet, list) => removeRow(sheet, list, key))
    return next ? { next, key } : { kind: 'remove' }
  }

  function planMove(key: number, after: number | 'start', table: number): Plan {
    const next = tried((sheet, list) => moveRow(sheet, list, key, after, table))
    return next ? { next, key } : { kind: 'place' }
  }

  function planBy(key: number, way: Way): Plan {
    const view = viewOf(key)
    if (!view) return { kind: 'gone' }
    const why = unchangeable(view)
    if (why) return why
    // A row and those that stand in it are one place.
    const section = rows.value.filter(r => r.table === view.table && !r.nested)
    const at = section.findIndex(r => r.key === key)
    if (way === 'up') {
      if (at === 0) return { kind: 'first' }
      return planMove(key, section[at - 2]?.key ?? 'start', view.table)
    }
    const next = section[at + 1]
    return next ? planMove(key, next.key, view.table) : { kind: 'last' }
  }

  function planToEnd(key: number, table: number): Plan {
    const view = viewOf(key)
    if (!view) return { kind: 'gone' }
    const why = unchangeable(view)
    if (why) return why
    return planMove(key, endOf(table, key), table)
  }

  /** Takes a plan as one step of `undo`. */
  function place(plan: () => Plan): Placed {
    if (!editable()) return { kind: 'busy' }
    const made = plan()
    if (!('next' in made)) return made
    if (made.key === nextKey) nextKey += 1
    act({ entries: made.next })
    return { kind: 'done', key: made.key }
  }

  const keyIn = (made: Placed): number | undefined => (made.kind === 'done' ? made.key : undefined)

  /** The key of the row made, when one is. */
  const add = (after: number | 'start' | null, table: number): number | undefined =>
    keyIn(place(() => planAdd(after, table, [])))

  /** A new row at the end of a section. */
  const addAtEnd = (table: number): number | undefined => add(endOf(table), table)

  const duplicate = (key: number): Placed => place(() => planDuplicate(key))

  const remove = (key: number): Placed => place(() => planRemove(key))

  function restore(key: number): Placed {
    const sheet = editable()
    if (!sheet) return { kind: 'busy' }
    const next = restoreRow(sheet, entries.value, key)
    if (next === entries.value) return { kind: 'gone' }
    act({ entries: next })
    return { kind: 'done', key }
  }

  /** One place up or down in its section. */
  const moveBy = (key: number, way: Way): Placed => place(() => planBy(key, way))

  const moveToEnd = (key: number, table: number): Placed => place(() => planToEnd(key, table))

  /** A move after a row goes into that row's table, whatever `table` says. */
  const move = (row: number, after: number | 'start' | null, table: number): void =>
    edit((sheet, list) => moveRow(sheet, list, row, after, table))

  const why = (plan: Plan): Blocked | undefined =>
    'next' in plan || plan.kind === 'gone' ? undefined : plan

  /** Why no row can be added at the end of a section. */
  const blockedEnd = (table: number): Blocked | undefined =>
    base.value && why(planAdd(endOf(table), table, []))

  const otherTables = (view: RowView): number[] =>
    tables.value.map((_, at) => at).filter(at => at !== view.table)

  /** The sections that a row can be moved to. */
  function sectionsFor(key: number): number[] {
    const view = viewOf(key)
    return view ? otherTables(view).filter(at => !why(planToEnd(key, at))) : []
  }

  /**
   * What a row's menu cannot do, and why. The sections that would take it are not tried here:
   * each is tried by writing and reading the whole page, which takes long with many of them.
   * `sectionsFor` does it, when they are to be chosen from.
   */
  function blocked(key: number): RowBlocks {
    const view = viewOf(key)
    if (!view) return {}
    const toSection: Blocked | undefined =
      unchangeable(view) ?? (otherTables(view).length ? undefined : { kind: 'one' })
    const found: [keyof RowBlocks, Blocked | undefined][] = [
      ['add', why(planAdd(key, view.table, []))],
      ['addEnd', blockedEnd(view.table)],
      ['duplicate', why(planDuplicate(key))],
      ['remove', why(planRemove(key))],
      ['up', why(planBy(key, 'up'))],
      ['down', why(planBy(key, 'down'))],
      ['toSection', toSection]
    ]
    return Object.fromEntries(found.filter(([, one]) => one))
  }

  const canUndo = computed(() => history.value.length > 0 && editable() !== undefined)

  function undo(): void {
    if (!editable()) return
    const before = history.value.at(-1)
    if (!before) return
    history.value = history.value.slice(0, -1)
    work.value = before
    persist()
  }

  /** The sheet and the entries with the edits made in the page's text; none where they do not go. */
  function mended(sheet: Base, list: Entry[], fixes: { row?: number; edits: Edit[] }[]) {
    const made = mendsOf(sheet.page, fixes)
    const text = mendedText(sheet.page.text, made)
    if (text === undefined || text === sheet.page.text) return undefined
    const page = readPage(text, config.templates)
    const edits = fixes.flatMap(fix => fix.edits)
    const next = remapped(sheet, list, page, edits, newKey)
    if (!next) return undefined
    return {
      base: { ...next.sheet, revision: sheet.revision, read: sheet.read },
      entries: next.entries,
      mends: [...mends.value, ...made],
      edits
    }
  }

  /** Whether the person's changes go on the page: a fix must not be what stops them. */
  const goes = (sheet: Base, list: Entry[]): boolean =>
    refusalOf(sheet, list.map(entry => entry.change), written) === undefined

  /** Whether the edits of many fixes left every other row and the text between as they were. */
  function harmless(sheet: Base, next: Base, touched: number[], edits: Edit[]): boolean {
    const found = damage(sheet.page, next.page, config, {
      rows: touched,
      spans: edits.map(edit => edit.at)
    })
    const kinds = (page: Page): Map<string, number> => {
      const counts = new Map<string, number>()
      for (const { kind } of signsOf(page, config)) counts.set(kind, (counts.get(kind) ?? 0) + 1)
      return counts
    }
    const was = kinds(sheet.page)
    return (
      found.changed.length === 0 &&
      !found.fewer &&
      !found.outside &&
      [...kinds(next.page)].every(([kind, n]) => n <= (was.get(kind) ?? 0))
    )
  }

  /** The offers as one step; those whose text another one takes already are left for later. */
  function taken(
    sheet: Base,
    offers: Offer[]
  ): { next: Parameters<typeof act>[0]; left: Offer[] } | undefined {
    let list = entries.value
    const fixes: { row?: number; edits: Edit[] }[] = []
    const touched: number[] = []
    let used: Edit[] = []
    const set = new Set<string>()
    const left: Offer[] = []
    for (const offer of offers) {
      const { key, fix, field, value, page } = offer
      const row = indexOf(sheet, key)
      const view = rows.value.find(one => one.key === key)
      if (!view || (field !== undefined && value !== undefined && view.values.get(field) !== value)) {
        return undefined
      }
      // A value alone is set as the person would set it; what stands in the row's markup is mended.
      const problem = row === undefined ? undefined : sheet.page.rows[row]!.problem
      if (fix.value !== undefined && field !== undefined && !problem) {
        // A second fix of one value was made of it without the first, and waits.
        if (set.has(`${key} ${field}`)) {
          left.push(offer)
          continue
        }
        set.add(`${key} ${field}`)
        list = setValue(sheet, list, written.order, key, field, fix.value)
        continue
      }
      if (row === undefined || page !== sheet.page) return undefined
      // Pieces that only touch are both written; two put at one place have no order.
      const clash = fix.edits.some(edit =>
        used.some(
          other =>
            (edit.at.start < other.at.end && other.at.start < edit.at.end) ||
            edit.at.start === other.at.start
        )
      )
      if (clash && offers.length > 1) {
        left.push(offer)
        continue
      }
      used = [...used, ...fix.edits]
      fixes.push({ row, edits: fix.edits })
      touched.push(row)
    }
    if (fixes.length === 0) return { next: { entries: list }, left }
    const next = mended(sheet, list, fixes)
    if (!next || (goes(sheet, list) && !goes(next.base, next.entries))) return undefined
    if (offers.length > 1 && !harmless(sheet, next.base, touched, next.edits)) return undefined
    return { next: { base: next.base, entries: next.entries, mends: next.mends }, left }
  }

  /**
   * Takes the fixes as one step of `undo`. Where many at once would not leave the rest of the page
   * as it was, none of them is taken.
   */
  function apply(offers: Offer[]): Applied | Partly {
    const sheet = editable()
    if (!sheet) return 'busy'
    if (pending.value.length > 0) return 'conflicts'
    if (offers.length === 0) return 'gone'
    const made = taken(sheet, offers)
    if (!made) return 'gone'
    act(made.next)
    return made.left.length > 0 ? { kind: 'left', offers: made.left } : 'done'
  }

  /** The person is done with a mend that could not be carried over. */
  function dismiss(mend: Mend): void {
    lost.value = lost.value.filter(one => one !== mend)
    persist()
  }

  /**
   * The person's own wikitext in the place of a row's. Nothing but that row may change; that it is
   * to be gone, or become several, is made only once `agreed`. While changes wait to be settled,
   * which speak of rows and tables by number, the text must leave every number where it was.
   */
  function rewrite(key: number, text: string, agreed = false): Rewritten {
    const sheet = editable()
    if (!sheet) return 'busy'
    const row = indexOf(sheet, key)
    const span = row === undefined ? undefined : sheet.page.rows[row]!.span
    if (!span) return 'gone'
    if (sheet.page.text.slice(span.start, span.end) === text) return 'done'
    // Rows written inside go on being written: only the row itself may be taken off.
    const old = sheet.page.text.slice(span.start, span.end)
    const was = rowStarts(old, config.templates)
    const is = rowStarts(text, config.templates)
    if (was > 1 && is < was) return { kind: 'held', count: was - is }
    const next = mended(sheet, entries.value, [{ row, edits: [{ at: span, to: text }] }])
    if (!next) return 'gone'
    const harm = harmOf(sheet, next.base.page, span, text)
    if (harm) return harm
    const count = next.base.page.rows.filter(
      r => r.span.start >= span.start && r.span.start < span.start + text.length
    ).length
    // Changes that wait speak of rows and tables by number: no number may pass to another.
    if (pending.value.length > 0 && !(count === 1 && sameNumbers(sheet.page, next.base.page, row!))) {
      return { kind: 'renumbers' }
    }
    if (count !== 1 && !agreed) return { kind: 'splits', count }
    act({
      base: next.base,
      entries: next.entries,
      mends: next.mends,
      pending: mendedRow(next.base, pending.value, row!, sheet.page)
    })
    return 'done'
  }

  /** Whether a page has its rows and tables as the other has them, but for the text of one row. */
  function sameNumbers(was: Page, now: Page, mended: number): boolean {
    const table = (page: Page, row: number): number =>
      page.tables.findIndex(one => one.rows.includes(row))
    const text = (page: Page, row: number): string => {
      const { start, end } = page.rows[row]!.span
      return page.text.slice(start, end)
    }
    return (
      now.rows.length === was.rows.length &&
      now.tables.length === was.tables.length &&
      was.rows.every(
        (_, row) =>
          table(now, row) === table(was, row) && (row === mended || text(now, row) === text(was, row))
      )
    )
  }

  /** What the person's text in the place of a row would do beside it. */
  function harmOf(sheet: Base, next: Page, span: Span, text: string): Rewritten | undefined {
    const inside = sheet.page.rows.filter(
      r => r.span.start >= span.start && r.span.start < span.end
    )
    const found = damage(sheet.page, next, config, {
      rows: inside.map(r => r.index),
      spans: [span]
    })
    // A comment left open hides what follows, though not a byte of it is another.
    const hides = (piece: string): boolean => pieces(piece).some(one => one.comment && one.open)
    const around =
      found.outside || (hides(text) && !hides(sheet.page.text.slice(span.start, span.end)))
    if (found.changed.length === 0 && !around) return undefined
    const numbers = new Map(rows.value.map((row, at) => [row.key, at + 1]))
    return {
      kind: 'harms',
      rows: found.changed.flatMap(row => numbers.get(keyOf(sheet, row)) ?? []),
      around
    }
  }

  /** The fixes of a finding that is a sign, each tried on the page. */
  function offers({ row, sign }: ListFinding, safeOnly = false): Offer[] {
    const sheet = base.value
    const view = rows.value.find(one => one.key === row)
    if (!sheet || !sign || !view) return []
    const value = sign.field === undefined ? undefined : view.values.get(sign.field)
    const made = offersOf(sheet.page, config, view.key, sign, value, safeOnly)
    // A value of a field that may not be set is no fix.
    if (!isLocked(view, sign.field ?? '')) return made
    return made.filter(offer => offer.fix.value === undefined || view.problem !== undefined)
  }

  function resolve(conflict: Conflict, side: 'mine' | 'theirs', choice?: Choice): Resolution {
    const sheet = editable()
    if (!sheet) return { kind: 'busy' }
    const state = { entries: entries.value, pending: pending.value }
    const { resolution, next } = settle(sheet, state, conflict, side, choice, written, newKey)
    if (next) act(next)
    return resolution
  }

  /** The person's other changes that an answer to the conflict settles too. */
  const along = (conflict: Conflict): Change[] => changesAlong(pending.value, conflict)

  /** The same answer to several conflicts, as one step of `undo`. */
  function resolveAll(all: Conflict[], side: 'mine' | 'theirs'): Resolution {
    const sheet = editable()
    if (!sheet) return { kind: 'busy' }
    let state = { entries: entries.value, pending: pending.value }
    const stayed: Change[] = []
    // By their changes: an answer may ask another of them anew.
    for (const { change } of all) {
      const conflict = state.pending.find(p => p.conflict.change === change)?.conflict
      if (!conflict) continue
      const { resolution, next } = settle(sheet, state, conflict, side, undefined, written, newKey)
      if (next) state = next
      if (resolution.kind !== 'done' && resolution.kind !== 'removed') stayed.push(change)
      else if (resolution.kind === 'done') stayed.push(...(resolution.stayed ?? []))
    }
    act(state)
    return { kind: 'done', ...(stayed.length > 0 && { stayed }) }
  }

  /** Where in a table a change that is moved there goes: where it did, else an end that takes it. */
  function placeIn(table: number, after: Place): Place {
    if (after === 'start' || after === null) return after
    const sheet = base.value
    return sheet && takesAt(sheet.page, table, null) ? null : 'start'
  }

  /**
   * Takes the wikitexts not applied, and writes them unless a save is on its way: the record then
   * tells what was sent, and is written again when the save ends.
   */
  function keepDrafts(next: readonly Kept[], write: boolean): void {
    if (JSON.stringify(next) === JSON.stringify(drafts.value ?? [])) return
    drafts.value = next
    if (write && base.value && status.value !== 'saving') persist()
  }

  /** The only way to the text to save: what is made is checked against what is meant. */
  const toSave = (sheet: Base): Written =>
    textToSave(sheet.read, sheet.page, mends.value, changes.value, written, textMaker)

  /** The text of the page as it would be saved; as read while the changes are refused. */
  function diff(): string {
    const sheet = base.value
    if (!sheet) return ''
    if (refusalOf(sheet, changes.value, written)) return sheet.read.text
    const made = toSave(sheet)
    return 'text' in made ? made.text : sheet.read.text
  }

  /** The values of a row of the page as read, by the index that changes name. */
  function original(row: number): ReadonlyMap<string, string> {
    const read = base.value?.page.rows[row]
    return read ? valuesOf(read) : new Map()
  }

  /** Where a row of the page as read begins in the page's text. */
  const offset = (row: number): number => base.value?.page.rows[row]?.span.start ?? 0

  /** A row of the page as read, as it stands in the wikitext; '' for none. */
  function wikitext(row: number): string {
    const page = base.value?.page
    const span = page?.rows[row]?.span
    return span ? page!.text.slice(span.start, span.end) : ''
  }

  /** The name of the template that a row of the page is written with; '' for a new one. */
  function template(row: number | undefined): string {
    const page = base.value?.page
    const read = row === undefined ? undefined : page?.rows[row]
    return read ? writtenName(page!.text, read) : ''
  }

  const wikiMsg = messagesIn(() => config.lang)

  /** The proposed summary, without what a save adds to it. */
  function summary(): string {
    const sheet = base.value
    // With nothing but conflicts there is nothing done to tell of.
    if (!sheet || meant.value.length + mends.value.length === 0) return ''
    const edited = editedRows(sheet, rows.value, meant.value, config.idFields)
    const label = (name: string): string => labelOf(config, name, config.lang)
    return summaryOf(edited, wikiMsg, label, config.lang)
  }

  /** The page has moved on, or so the wiki says: it is read anew. */
  async function stale(): Promise<SaveOutcome> {
    const read = await load()
    if (read === 'arrived') return outcome.value!
    return { kind: read === 'away' ? 'away' : 'stale' }
  }

  async function attempt(summaryText: string, shown?: Shown): Promise<SaveOutcome> {
    // Of a page that was moved nothing is written, here or there, until it has its title back.
    if (sent.value !== undefined || away.value?.kind === 'moved') {
      const read = await load()
      if (read === undefined) return { kind: 'failed', code: failure.value?.code }
      if (read === 'arrived') return outcome.value!
      if (read === 'newer') return { kind: 'stale' }
      if (read === 'away') return { kind: 'away' }
    }
    const sheet = base.value!
    if (pending.value.length > 0) return { kind: 'conflicts' }
    const doubted = doubt.value?.verdict
    if ((doubted === 'unknown' || doubted === 'late') && !shown?.looked) return { kind: 'doubt' }
    if (findings.value.some(finding => finding.stops)) return { kind: 'stopped' }
    if (count.value === 0) return { kind: 'unchanged' }
    const made = toSave(sheet)
    if (!('text' in made)) return { kind: 'unmeant', places: made.refused }
    const { text } = made
    if (shown && (shown.revision !== sheet.revision.id || shown.text !== text)) {
      return { kind: 'changed' }
    }
    status.value = 'saving'
    const full = fullSummary(summaryText, config.summaryTag, config.summaryLink)
    const sending: Sent = {
      text,
      revision: sheet.revision.id,
      summary: full,
      account: shown?.account,
      made: madeOf(changes.value, mends.value),
      left: leftOf(sheet.read, sheet, meant.value, mends.value, text, config),
      items: itemsOf(sheet.page, changes.value, config),
      ids: changedIds(sheet.read, sheet, changes.value, text, config)
    }
    elsewhere = storageFailed.value ? undefined : store!.changed()
    // Kept before it is sent, so that a page closed meanwhile can still tell whether it arrived.
    persist(sending)
    let result: Saved
    try {
      const options = { account: shown?.account, tag: config.changeTag }
      result = await savePage(apis.list, sheet.revision, text, full, options)
    } catch (error) {
      status.value = 'ready'
      const unanswered = error instanceof UnknownOutcome
      if (unanswered) {
        sent.value = sending
        doubt.value = undefined
      }
      persist()
      return unanswered ? { kind: 'unknown' } : { kind: 'failed', code: codeOf(error) }
    }
    if (result.kind === 'saved' || result.kind === 'unchanged') {
      doubt.value = undefined
      afterSave.value = true
      history.value = []
      // The list has the new ids, whoever saved them. They are told before the record that holds
      // them is given up, so that a page closed at any moment does not lose them.
      tellIds(sending)
      persist()
      await load(true)
      afterSave.value = false
      const sentIt = text !== sheet.revision.text
      return result.kind === 'unchanged' && sentIt ? whose(sending) : result
    }
    persist()
    if (result.kind === 'stale') return stale()
    status.value = 'ready'
    return result
  }

  async function save(summaryText: string, shown?: Shown): Promise<SaveOutcome> {
    if (saving || status.value !== 'ready') return { kind: 'busy' }
    saving = true
    outcome.value = undefined
    found.value = false
    try {
      const result = await attempt(summaryText, shown)
      outcome.value = result
      return result
    } finally {
      saving = false
      elsewhere = undefined
    }
  }

  /** Reads the page again; not while a save runs, which reads it itself. */
  async function reload(): Promise<void> {
    if (!saving) await load()
  }

  return {
    ready: reload(),
    rows,
    /** The rows and, in their places, those to be removed. */
    listed,
    tables,
    changes,
    findings,
    conflicts,
    status,
    revision,
    /** How the last save ended, or one that a later reading found to have arrived. */
    outcome,
    /** Why the last reading of the page failed. */
    failure,
    away,
    locked,
    /** Who saved the page since the changes were made on it, where somebody did. */
    meanwhile,
    /** True from a save whose answer was lost until the page has been read again. */
    uncertain: computed(() => sent.value !== undefined),
    /** Of a save found late: what it held that the list had no more. */
    beyond: more,
    unapplied,
    dropUnapplied,
    lookAgain,
    /** What is known of a save with no answer; none where there was no such save. */
    arrival,
    /** The storage threw when it was last used; the editor goes on without it. */
    storageFailed,
    /** The versions saved in between were not used to follow the rows. */
    versionsUnused,
    known,
    count,
    blank,
    lost,
    dismiss,
    drafts,
    keepDrafts,
    /** The page as read and with its mends, and those: what a review of the changes is made of. */
    written: () =>
      base.value && { read: base.value.read, page: base.value.page, mends: mends.value },
    /** The page with its mends, another one after each. */
    page: computed(() => base.value?.page),
    offers,
    apply,
    rewrite,
    set,
    setValues,
    setEach,
    add,
    addAtEnd,
    duplicate,
    remove,
    restore,
    moveBy,
    moveToEnd,
    move,
    blocked,
    blockedEnd,
    sectionsFor,
    undo,
    canUndo,
    resolve,
    resolveAll,
    along,
    placeIn,
    diff,
    original,
    wikitext,
    template,
    offset,
    summary,
    save,
    reload
  }
}
