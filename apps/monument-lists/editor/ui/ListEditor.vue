<script setup lang="ts">
/**
 * The editor of one list page, to be put into a wiki's page or a site. The page it is for is taken
 * once: give it a `key` by the page, and another is made for another page.
 */
import {
  CdxButton,
  CdxDialog,
  CdxIcon,
  CdxMessage,
  CdxProgressBar,
  CdxSearchInput,
  CdxSelect,
  CdxToggleButton
} from '@wikimedia/codex'
import { cdxIconClose, cdxIconUndo } from '@wikimedia/codex-icons'
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  provide,
  ref,
  shallowRef,
  useTemplateRef,
  watch
} from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { shownText } from '../checks.ts'
import { messagesIn, messagesKey } from '../i18n/messages.ts'
import {
  useList,
  type Offer,
  type Partly,
  type Rewritten,
  type RowView,
  type Write
} from '../state/useList.ts'
import { sightsOf } from '../state/idChange.ts'
import { pagesIn, useIdChange, type IdChange } from '../state/useIdChange.ts'
import { valuesOf } from '../state/views.ts'
import { unlinked } from '../parts.ts'
import type { Apis } from '../wiki/lookups.ts'
import type { applyChanges } from '../wikitext/change.ts'
import type { Given } from './bulk.ts'
import { fixLabel } from './broken.ts'
import { columnsOf, labelOf } from '../fields.ts'
import { contextKey, type Address } from './context.ts'
import { useDrafts, type Draft } from './drafts.ts'
import { useIdChecks } from './idChecks.ts'
import { fileLookups, lookUpOrders } from './known.ts'
import ArrivalNote from './ArrivalNote.vue'
import IdChangeDialog from './IdChangeDialog.vue'
import PhotoOffers from './PhotoOffers.vue'
import ConflictDialog from './ConflictDialog.vue'
import WikidataPanel from './WikidataPanel.vue'
import ListTable from './ListTable.vue'
import { findingText } from './notes.ts'
import PasteDialog, { type Pasted } from './PasteDialog.vue'
import ReviewDialog from './ReviewDialog.vue'
import RowForm from './RowForm.vue'
import { rowsTold } from './told.ts'
import { blockedText, menuItems, rowsKey, type RowAction } from './rowMenu.ts'
import PageNote from './PageNote.vue'
import SaversLine from './SaversLine.vue'
import SafeFixes from './SafeFixes.vue'
import SetFieldDialog from './SetFieldDialog.vue'
import ShortList from './ShortList.vue'
import { useTicks } from './ticks.ts'
import UnappliedNote from './UnappliedNote.vue'

const props = defineProps<{
  apis: Apis
  config: ListConfig
  title: string
  /** The number of the page, by which it is known though its title may be another's by now. */
  page?: number
  language: string
  /** The addresses of the wiki's pages. */
  address: Address
  /** The id of the row to go to first: any text, as an address may give it. */
  openAt?: string
  /** See `useList`: for the page of `npm run dev` to show a refusal of the guard. */
  textMaker?: typeof applyChanges
}>()
const emit = defineEmits<{
  /** The editor is to be closed; with what the person should be told where it was. */
  close: [told?: string]
  /** The page is saved, or may be, no answer having come: what the wiki shows of it is old. */
  saved: []
}>()
const msg = messagesIn(() => props.language)
provide(messagesKey, msg)

/** A browser may refuse even to name its storage; the editor then goes on without it. */
function browserStorage(): Storage {
  try {
    return window.localStorage
  } catch {
    const refuse = (): never => {
      throw new Error('no storage')
    }
    return { length: 0, key: refuse, getItem: refuse, setItem: refuse, removeItem: refuse, clear: refuse }
  }
}

const list = useList(props.apis, props.config, props.title, browserStorage(), {
  page: props.page,
  textMaker: props.textMaker,
  onSaved: (ids, account) => photos.offer(ids, account)
})
const {
  rows,
  listed,
  tables,
  findings: listFindings,
  conflicts,
  count,
  lost,
  status,
  revision,
  failure,
  uncertain,
  arrival,
  away,
  meanwhile,
  unapplied,
  storageFailed,
  versionsUnused,
  canUndo,
  blank
} = list

const {
  findings,
  unchecked,
  again: checkAgain
} = useIdChecks(
  props.apis,
  props.config,
  props.title,
  () => listFindings.value,
  () => listed.value,
  row => {
    if (row.row === undefined) return []
    const as = list.original(row.row)
    return props.config.idFields.map(field => shownText(as.get(field) ?? '')).filter(Boolean)
  }
)
const files = fileLookups(props.apis, list.known)

/** The rows as the page has them: what is changed since is not saved, and no photo is judged by it. */
const savedRows = computed(() =>
  (list.written()?.read.rows ?? []).map(row => ({ values: valuesOf(row) }))
)
/** The photos of the ids that a save has changed, on pages other than the list. */
const photos = useIdChange({
  apis: props.apis,
  config: props.config,
  title: props.title,
  storage: browserStorage(),
  page: () => revision.value?.page ?? props.page,
  sights: () => sightsOf(savedRows.value, props.config)
})
const { changes: idChanges, left: photosLeft, storageFailed: photosUnkept } = photos
void list.ready.then(photos.refresh)
onMounted(() => window.addEventListener('storage', photos.refresh))
onBeforeUnmount(() => {
  window.removeEventListener('storage', photos.refresh)
  // What is left is kept, and offered when the editor is opened again.
  photos.stop()
})
const photosOpen = ref(false)
const photosOf = shallowRef<IdChange>()
function openPhotos(change?: IdChange): void {
  photosOf.value = change
  photosOpen.value = true
}
function closePhotos(): void {
  photosOpen.value = false
  void afterDialog(keepFocus)
}
provide(contextKey, {
  address: props.address,
  apis: props.apis,
  config: props.config,
  rows,
  files
})
void list.ready.then(() => lookUpOrders(props.apis, props.config, list.known))

const query = ref('')
const onlyProblems = ref(false)
const allFields = ref(false)
const opened = shallowRef<number>()

const troubled = computed(
  () => new Set(findings.value.filter(finding => !finding.calm).map(finding => finding.row))
)
const filtering = computed(() => query.value.trim() !== '' || onlyProblems.value)

/** Every row is shown again. */
function reveal(): void {
  query.value = ''
  onlyProblems.value = false
}

function holds(row: RowView, sought: string): boolean {
  const values = [...row.values.values()]
  if (row.problem) values.push(list.wikitext(row.row!))
  // By its template only when the whole name is asked for, or after its brackets: a part of the
  // name, which nearly all rows have, would find them all.
  const call = `{{${list.template(row.row)}`.toLocaleLowerCase()
  if (sought.startsWith('{{') ? call.startsWith(sought) : call === `{{${sought}`) return true
  return values.some(value => value.toLocaleLowerCase().includes(sought))
}

const { drafts, setDraft, orphans, dismiss } = useDrafts(() => listed.value, list.wikitext, props.config, {
  kept: () => list.drafts.value,
  keep: list.keepDrafts
})

// A row stays in sight once shown, though an edit leaves it matching no more, until what is asked
// for changes: it would else vanish from under the person who mends it. A row with a text not
// applied is shown whatever is asked for: the text must not be out of sight.
let kept = { asked: '', keys: new Set<number>() }
const shown = computed(() => {
  if (!filtering.value) {
    kept = { asked: '', keys: new Set() }
    return listed.value
  }
  const sought = query.value.trim().toLocaleLowerCase()
  const asked = JSON.stringify([sought, onlyProblems.value])
  if (kept.asked !== asked) kept = { asked, keys: new Set() }
  return listed.value.filter(row => {
    if (!kept.keys.has(row.key)) {
      // A new row holds nothing to be found by, and is not to be added out of sight.
      if (!drafts.value.has(row.key) && !row.added) {
        if (sought !== '' && !holds(row, sought)) return false
        if (onlyProblems.value && !row.problem && !troubled.value.has(row.key)) return false
      }
      kept.keys.add(row.key)
    }
    return true
  })
})

const moved = computed(() => away.value?.kind === 'moved')
const readonly = computed(() => status.value !== 'ready' || uncertain.value || moved.value)
/** The newest revision of others that the person was told of and wants told no more. */
const seen = shallowRef<number>()
const news = computed(() => {
  const told = meanwhile.value
  const has = count.value + conflicts.value.length > 0
  return has && !away.value && told?.to !== seen.value ? told : undefined
})

/** By which a tick finds its row after a new reading: none where the row has no id of the form. */
const idShape = props.config.idPattern === undefined ? undefined : new RegExp(props.config.idPattern)
const idText = (row: RowView): string =>
  props.config.idFields.map(field => shownText(row.values.get(field) ?? '')).join('-')
function idOf(row: RowView): string {
  const id = idText(row)
  return idShape && !idShape.test(id) ? '' : id
}
const ticks = useTicks(() => rows.value, idOf)
const tickedRows = computed(() => rows.value.filter(row => ticks.ticked.value.has(row.key)))
/** Those shown that will be saved: the removed ones are only looked at. */
const shownLive = computed(() => shown.value.filter(row => !row.removed))
const shownKeys = computed(() => new Set(shownLive.value.map(row => row.key)))
const tickedText = computed(() => {
  const all = tickedRows.value
  if (all.length === 0) return ''
  const unseen = all.filter(row => !shownKeys.value.has(row.key)).length
  return unseen ? msg('ticked-unseen', all.length, unseen) : msg('ticked', all.length)
})
/** Said aloud only: the bar goes with the last tick, and cannot tell of it. */
const unticked = ref('')
watch(tickedText, (now, before) => (unticked.value = now || !before ? '' : msg('ticked-none')))

function untick(): void {
  ticks.clear()
  // The bar goes, and with it the button that had the focus.
  keepFocus()
}

/** The dialog open over the ticked rows, or over a paste. */
const setting = ref(false)
const pasting = shallowRef<Pasted>()
/** Whether there is anything to draw: rows, or sections that one can be added to. */
const drawn = computed(() => shown.value.length > 0 || (!filtering.value && tables.value.length > 0))
const failed = computed(() => failure.value?.code ?? msg('no-answer'))
const pageFindings = computed(() => findings.value.filter(finding => finding.row === undefined))

const table = useTemplateRef<InstanceType<typeof ListTable>>('table')

/** Said aloud only, where the toolbar shows nothing: that no change is left. */
const undone = ref('')

async function undo(): Promise<void> {
  done.value = ''
  list.undo()
  undone.value = count.value ? '' : msg('changes', 0)
  await nextTick()
  // With nothing left to undo the button takes no focus, and the focus would be nowhere.
  if (canUndo.value) return
  if (!phone.value) table.value?.refocus()
  else if (openRow.value) form.value?.focusHeading()
  else short.value?.refocus()
}

/** What was done to a value typed or pasted in a cell, which has no room to say it. */
const done = ref('')
function tell(text: string): void {
  done.value = text
}

/**
 * A screen as narrow as a phone's shows the rows as short entries, or one form. It is narrow by
 * the size of the text too, and by the room the editor has where it is put.
 *
 * It is narrow under 40 rem and wide again only from 42: the table and the short list differ in
 * height, so one brings the page a scrollbar and the other takes it away, and with one bound the
 * two would change places without end.
 */
const editor = useTemplateRef<HTMLElement>('editor')
const narrowRoom = (narrow: boolean): boolean =>
  (editor.value?.offsetWidth || window.innerWidth) <
  (narrow ? 42 : 40) * (parseFloat(getComputedStyle(document.documentElement).fontSize) || 16)
const phone = shallowRef(narrowRoom(false))
/**
 * Whether the bar has room for the safe fixes' words: by the editor's own room, which a wiki's
 * sidebar narrows. With two bounds, as the words may change what the page's scroll bar takes.
 */
const roomyRoom = (roomy: boolean): boolean =>
  (editor.value?.offsetWidth || window.innerWidth) >=
  (roomy ? 87 : 88) * (parseFloat(getComputedStyle(document.documentElement).fontSize) || 16)
const roomy = shallowRef(false)
const resized = (): void => {
  phone.value = narrowRoom(phone.value)
  roomy.value = roomyRoom(roomy.value)
}
let observed: ResizeObserver | undefined
onMounted(() => {
  resized()
  window.addEventListener('resize', resized)
  if (typeof ResizeObserver !== 'undefined') {
    observed = new ResizeObserver(resized)
    observed.observe(editor.value!)
  }
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', resized)
  observed?.disconnect()
})
const form = useTemplateRef<InstanceType<typeof RowForm>>('form')

// The bar of ticked rows lies over the foot of the window, and what has the focus must stand above
// it. Its height goes to the scroll margins and to the height of the form beside the table, neither
// of which changes the bar's: it is laid out by the width, so nothing goes round.
const bar = useTemplateRef<HTMLElement>('bar')
const barHeight = shallowRef(0)
let barSized: ResizeObserver | undefined
watch(
  bar,
  element => {
    barSized?.disconnect()
    barHeight.value = element?.offsetHeight ?? 0
    if (!element || typeof ResizeObserver === 'undefined') return
    barSized = new ResizeObserver(() => (barHeight.value = element.offsetHeight))
    barSized.observe(element)
  },
  { flush: 'post' }
)
onBeforeUnmount(() => barSized?.disconnect())

/** The box in the other layout that does what the one focused does, for all rows or a section. */
function boxLike(held: HTMLElement, narrow: boolean): string | undefined {
  if (!held.closest('.ml-tick')) return undefined
  if (held.closest('.ml-head, .ml-short__all')) {
    return narrow ? '.ml-short__all input' : '.ml-head .ml-tick input'
  }
  const table = held.closest<HTMLElement>('[data-table]')?.dataset.table
  const layout = narrow ? '.ml-short' : '.ml-main__table'
  return table === undefined ? undefined : `${layout} [data-table="${table}"] .ml-tick input`
}

// The table or the list goes, and with it what had the focus: what a cell holds is taken while it
// still stands, and the row gets the focus in what takes its place.
watch(phone, async narrow => {
  const held = document.activeElement
  if (!(held instanceof HTMLElement) || !editor.value?.contains(held)) return
  const like = boxLike(held, narrow)
  if (like) {
    held.blur()
    await nextTick()
    editor.value?.querySelector<HTMLElement>(like)?.focus()
    keepFocus()
    return
  }
  const line = held.closest<HTMLElement>(
    narrow ? '.ml-main__table [data-key]' : '.ml-short [data-key]'
  )
  if (!line) return
  const key = Number(line.dataset.key)
  held.blur()
  await nextTick()
  // With a form open neither is drawn anew: the form has the focus.
  if (openRow.value) form.value?.focusHeading()
  else await (narrow ? short.value : table.value)?.focusRow(key)
})

const numbers = computed(() => new Map(rows.value.map((row, at) => [row.key, at + 1])))
const numberOf = (key: number): number => numbers.value.get(key) ?? 0

/** The rows shown as their wikitext, which take no value from outside it. */
const asText = computed(
  () =>
    new Set(rows.value.filter(row => row.problem || drafts.value.has(row.key)).map(row => row.key))
)
const given = computed(
  (): Given => ({
    msg,
    config: props.config,
    rows: rows.value,
    asText: asText.value,
    numberOf,
    language: props.language
  })
)

const openRow = computed(() => rows.value.find(row => row.key === opened.value))
// A row that is no more has no form: the page was read again, or the row removed.
watch(openRow, row => {
  if (!row) opened.value = undefined
})

/** The rows that the form goes through: those shown, or all where its own is not among them. */
const walked = computed(() =>
  shownLive.value.some(row => row.key === opened.value) ? shownLive.value : rows.value
)
const beside = (step: 1 | -1): number | undefined => {
  const at = walked.value.findIndex(row => row.key === opened.value)
  return walked.value[at + step]?.key
}

const columns = computed(() => columnsOf(props.config, props.language, true))
const told = rowsTold({
  rows: () => rows.value,
  findings: () => findings.value,
  columns: () => columns.value,
  config: props.config,
  language: () => props.language,
  msg,
  numberOf,
  wikitext: list.wikitext,
  offset: list.offset,
  offers: list.offers,
  apply: offers => void apply(offers),
  commit: (key, field, value) => commit(key, field, value),
  go: key => (opened.value = key)
})
const broken = computed(() => {
  const row = openRow.value
  // A row whose text is being written is shown as text wherever it is shown.
  return row && row.row !== undefined && (row.problem || drafts.value.has(row.key))
    ? told.broken(row)
    : undefined
})

const short = useTemplateRef<InstanceType<typeof ShortList>>('short')

async function close(): Promise<void> {
  const key = opened.value
  opened.value = undefined
  await nextTick()
  if (key === undefined) return
  await (phone.value ? short.value : table.value)?.focusRow(key)
}

/**
 * The person goes on at a row: in its form where one is open or a new row is to be filled in on a
 * phone, else in the table or the list.
 */
async function goOn(key: number | undefined, at: 'new' | 'row' | 'column'): Promise<void> {
  await nextTick()
  // The menu that was used gives the focus back to its button first.
  await new Promise(resolve => setTimeout(resolve))
  if (key === undefined) return keepFocus()
  const fresh = at === 'new'
  if (openRow.value !== undefined || (fresh && phone.value)) {
    opened.value = key
    await nextTick()
    if (fresh) form.value?.focusEmpty()
    else form.value?.focusHeading()
    return
  }
  if (phone.value) await short.value?.focusRow(key)
  else if (fresh) await table.value?.focusEmpty(key)
  else if (at === 'column') await table.value?.focusKept(key)
  else await table.value?.focusRow(key)
}

/** A row that waits for the section it is to go to. */
const moving = ref<number>()
const section = ref<string | null>(null)
const sections = computed(() =>
  moving.value === undefined
    ? []
    : list.sectionsFor(moving.value).map(at => ({
        value: String(at),
        label: unlinked(tables.value[at]!.heading) || msg('table', at + 1)
      }))
)
function moveToSection(): void {
  const key = moving.value!
  moving.value = undefined
  list.moveToEnd(key, Number(section.value))
  void goOn(key, 'column')
}
function stay(): void {
  const key = moving.value
  moving.value = undefined
  void goOn(key, 'column')
}

function addNew(key: number | undefined, table: number): void {
  if (key !== undefined) return void goOn(key, 'new')
  const why = list.blockedEnd(table)
  if (why) tell(blockedText(msg, why))
}

/** The row that is held against its Wikidata item. */
const comparing = ref<number>()
async function closeWikidata(): Promise<void> {
  const key = comparing.value
  comparing.value = undefined
  await afterDialog(() => {
    if (key !== undefined && opened.value !== key) void goOn(key, 'row')
    else keepFocus()
  })
}
/** How often the person was taken to a row that they or an address named. */
let taken = 0
/**
 * `run` once a dialog that closes has given the focus back, which it does in its own time; not
 * where the person is taken to a row meanwhile, which keeps the focus.
 */
async function afterDialog(run: () => void): Promise<void> {
  const before = taken
  await nextTick()
  setTimeout(() => {
    if (taken === before) run()
  })
}
/** The window that a button opened is closed: the focus goes back to it. */
const backTo = (button: InstanceType<typeof CdxButton> | null): Promise<void> =>
  afterDialog(() => {
    const opener = button?.$el as HTMLButtonElement | undefined
    if (opener && !opener.disabled) opener.focus()
    else keepFocus()
  })

function runRow(key: number, action: RowAction): void {
  done.value = ''
  const view = listed.value.find(row => row.key === key)
  if (!view) return
  if (action === 'add') addNew(list.add(key, view.table), view.table)
  else if (action === 'addEnd') addNew(list.addAtEnd(view.table), view.table)
  else if (action === 'duplicate') {
    const made = list.duplicate(key)
    if (made.kind === 'done') void goOn(made.key, 'new')
  } else if (action === 'up' || action === 'down') {
    list.moveBy(key, action)
    void goOn(key, 'column')
  } else if (action === 'toSection') {
    section.value = null
    moving.value = key
  } else if (action === 'wikidata') {
    comparing.value = key
  } else if (action === 'restore') {
    list.restore(key)
    void goOn(key, 'row')
  } else {
    const at = shownLive.value.findIndex(row => row.key === key)
    const inForm = opened.value === key
    if (list.remove(key).kind !== 'done') return
    // Of those in sight, the one that took its place, else the one before; else the removed row.
    const next = shownLive.value[at] ?? shownLive.value[at - 1]
    if (inForm) opened.value = next?.key
    void goOn(next?.key ?? key, 'row')
  }
}

const rowsClosed = (): string | undefined => {
  if (!readonly.value) return undefined
  if (moved.value) return msg('row-why-moved')
  return msg(uncertain.value ? 'row-why-uncertain' : 'row-why-saving')
}

provide(rowsKey, {
  closed: rowsClosed,
  moved: () => moved.value,
  items: key => {
    const view = rows.value.find(row => row.key === key)
    if (!view) return []
    // Nothing is tried on the page where nothing can be done.
    const why = rowsClosed()
    return menuItems(msg, view, why ? {} : list.blocked(key), props.config, why)
  },
  run: runRow,
  addAtEnd: at => {
    done.value = ''
    addNew(list.addAtEnd(at), at)
  }
})

const reviewing = ref(false)
const reviewButton = useTemplateRef<InstanceType<typeof CdxButton>>('reviewButton')
/** There is something to look at: changes, conflicts, or a text that is not applied. */
const reviewable = computed(
  () =>
    count.value > 0 ||
    conflicts.value.length > 0 ||
    orphans.value.length > 0 ||
    [...drafts.value.values()].some(draft => draft.text !== draft.from)
)

function closeReview(): void {
  reviewing.value = false
  void backTo(reviewButton.value)
}

/** Whether the clashes are being settled. */
const settling = ref(false)
const settleButton = useTemplateRef<InstanceType<typeof CdxButton>>('settleButton')

function closeConflicts(): void {
  settling.value = false
  void backTo(settleButton.value)
}

/** The window of review opens over the list; from it the clashes are settled. */
function toConflicts(): void {
  reviewing.value = false
  settling.value = true
}

/** To the wikitext of a row that is to be mended, opened as it stands. */
async function toMend(key: number): Promise<void> {
  const view = listed.value.find(row => row.key === key)
  if (view?.row !== undefined && !drafts.value.has(key)) {
    const text = list.wikitext(view.row)
    setDraft(key, { text, from: text, sign: 0 })
  }
  // On a phone the form is where the text is written.
  if (phone.value) opened.value = key
  await goTo(key)
  await nextTick()
  const within = phone.value ? '.ml-main__form' : `[data-key="${key}"]`
  editor.value?.querySelector<HTMLElement>(`${within} textarea`)?.focus()
}

/** With none left, the changes are looked over again. */
function toReview(): void {
  settling.value = false
  reviewing.value = true
}

/** From the window to a row, which is shown whatever the search asks for. */
async function goTo(key: number): Promise<void> {
  taken++
  settling.value = false
  reviewing.value = false
  reveal()
  // A removed row has no form: the one of another row gives way to the list.
  if (!rows.value.some(row => row.key === key)) opened.value = undefined
  await nextTick()
  await goOn(key, 'row')
}

/** The id that an address asks for, until the person can be taken to its row. */
let wantedId: string | undefined
/** A window is open over the list: what is chosen or typed in it is not to be lost. */
const busy = computed(
  () =>
    reviewing.value ||
    settling.value ||
    setting.value ||
    photosOpen.value ||
    askingClose.value ||
    [pasting, moving, comparing, asked].some(one => one.value !== undefined)
)
async function goToWanted(): Promise<void> {
  const id = wantedId
  wantedId = undefined
  if (!id || !revision.value) return
  tell('')
  await nextTick()
  // One that will be saved before one that is removed.
  const found = [...rows.value, ...listed.value].find(row => idText(row) === id)
  if (found) await goTo(found.key)
  else tell(msg('open-not-found', id))
}
async function goToId(id: string): Promise<void> {
  wantedId = id
  await list.ready
  if (!busy.value) await goToWanted()
}
if (props.openAt) void goToId(props.openAt)
defineExpose({ goToId })

watch(list.outcome, outcome => {
  if (outcome?.kind === 'saved' || outcome?.kind === 'unknown') emit('saved')
})

// Closing loses nothing where the browser keeps the changes: it is told, not asked. Where it
// cannot, the person is asked first, also as the page is left.
const losing = computed(() => storageFailed.value && reviewable.value)
const askingClose = ref(false)
function askClose(): void {
  if (losing.value) askingClose.value = true
  else emit('close', reviewable.value ? msg('close-kept') : undefined)
}
function lose(): void {
  askingClose.value = false
  emit('close')
}
const leaving = (event: BeforeUnloadEvent): void => {
  if (!losing.value) return
  event.preventDefault()
  // Chrome before 119 asks by this alone.
  event.returnValue = true
}
onMounted(() => window.addEventListener('beforeunload', leaving))
onBeforeUnmount(() => window.removeEventListener('beforeunload', leaving))

// Back from another tab of the list, which may have saved what is told here of it.
const back = (): void => void list.lookAgain()
onMounted(() => window.addEventListener('focus', back))
onBeforeUnmount(() => window.removeEventListener('focus', back))

/** Why the last fix, or the person's wikitext, was not made, or what of many was left. */
const refused = shallowRef<Exclude<Rewritten | Partly, 'done'>>()

const refusal = computed((): string => {
  const why = refused.value
  // A question is asked in a dialog, not told here.
  if (why === undefined) return ''
  if (moved.value) return msg('row-why-moved')
  if (typeof why === 'string') return msg(why === 'conflicts' ? 'fix-wait' : 'fix-gone')
  if (why.kind === 'left') {
    const places = why.offers.map(({ key, field, sign, fix }) => {
      const number = numberOf(key)
      const what = fixLabel(msg, sign, fix)
      if (field === undefined) return msg('fix-safe-row', number, what)
      return msg('fix-safe-item', number, labelOf(props.config, field, props.language), what)
    })
    return msg('fix-left', places.join('; '))
  }
  if (why.kind === 'splits') return ''
  if (why.kind === 'renumbers') return msg('mend-waits')
  if (why.kind === 'held') return msg('rewrite-held', why.count)
  return why.rows.length > 0
    ? msg('rewrite-harms', why.rows.length, why.rows.join(', '))
    : msg('rewrite-around')
})

async function made(applied: Rewritten | Partly): Promise<void> {
  refused.value = applied === 'done' ? undefined : applied
  await nextTick()
  keepFocus()
}

// The button that was pressed goes with its fault, and a dialog gives the focus back to what is
// gone: asked again once those have had their turn.
let refocusing: ReturnType<typeof setTimeout> | undefined
onBeforeUnmount(() => clearTimeout(refocusing))
function keepFocus(): void {
  clearTimeout(refocusing)
  refocusing = setTimeout(() => {
    const held = document.activeElement
    if (held !== null && held !== document.body && held.isConnected) return
    if (openRow.value) form.value?.focusHeading()
    else (phone.value ? short.value : table.value)?.refocus()
  }, 300)
}

function commit(key: number, field: string, value: string): void {
  list.set(key, field, value)
  keepFocus()
}

function commitAll(key: number, values: [string, string][]): void {
  list.setValues(key, values)
  keepFocus()
}

const apply = (offers: Offer[]) => made(list.apply(offers))

function write(writes: Write[]) {
  done.value = ''
  return list.setEach(writes)
}

/** A dialog is closed: the focus goes back to where the paste was, else to where it was. */
async function closed(): Promise<void> {
  const { key: from, field } = pasting.value ?? {}
  setting.value = false
  pasting.value = undefined
  await nextTick()
  if (from !== undefined && !phone.value) await table.value?.focusCell(from, field)
  keepFocus()
}
/** The person's text that waits to be agreed to. */
const asked = shallowRef<{ key: number; text: string; done: () => void; count: number }>()
watch(busy, is => {
  if (!is) void goToWanted()
})

function rewrite(key: number, text: string, done: () => void, agreed = false): void {
  asked.value = undefined
  const applied = list.rewrite(key, text, agreed)
  if (applied === 'done') done()
  if (typeof applied === 'object' && applied.kind === 'splits') {
    asked.value = { key, text, done, count: applied.count }
  }
  void made(applied)
}

function agree(): void {
  const { key, text, done } = asked.value!
  rewrite(key, text, done, true)
}

// A browser may refuse the clipboard; the text stands there to be selected.
const copy = (text: string): void => void navigator.clipboard?.writeText(text).catch(() => {})

/** What the search and the filter leave, told as it changes. */
const found = computed(() => {
  if (!filtering.value) return ''
  const count = shownLive.value.length
  return count ? msg('found', count) : msg('no-rows-match')
})
</script>

<template>
  <div
    ref="editor"
    class="ml-editor"
    :class="{
      'ml-editor--row': phone && openRow,
      'ml-editor--roomy': roomy,
      'ml-editor--ticked': tickedText
    }"
    :style="barHeight ? { '--ml-ticked': `${barHeight}px` } : undefined"
    :lang="language"
  >
    <header class="ml-bar">
      <h2 class="ml-bar__title" :lang="config.lang">{{ title }}</h2>
      <CdxSearchInput
        v-model="query"
        class="ml-bar__search"
        :aria-label="msg('search')"
        :placeholder="msg('search')"
        clearable
      />
      <CdxToggleButton v-model="onlyProblems">{{ msg('only-problems') }}</CdxToggleButton>
      <SafeFixes
        :findings="findings"
        :rows="rows"
        :offers="list.offers"
        :config="config"
        :language="language"
        :disabled="readonly"
        @apply="apply"
      />
      <CdxToggleButton v-if="config.columns" v-model="allFields">
        {{ msg('all-fields') }}
      </CdxToggleButton>
      <span class="ml-bar__changes" role="status">{{
        count ? msg('changes', count) : ''
      }}</span>
      <CdxButton
        class="ml-bar__undo"
        :disabled="!canUndo"
        :aria-label="msg('undo')"
        :title="msg('undo')"
        @click="undo"
      >
        <CdxIcon :icon="cdxIconUndo" />
        <span class="ml-bar__word">{{ msg('undo') }}</span>
      </CdxButton>
      <span class="ml-hidden" role="status">{{ count ? '' : undone }}</span>
      <span class="ml-hidden" role="status">{{ found }}</span>
      <CdxButton
        ref="reviewButton"
        action="progressive"
        weight="primary"
        :disabled="(readonly && !moved) || !(reviewable || blank.size > 0)"
        @click="reviewing = true"
      >
        {{ msg('review') }}
      </CdxButton>
      <CdxButton weight="quiet" :aria-label="msg('close')" @click="askClose">
        <CdxIcon :icon="cdxIconClose" />
      </CdxButton>
    </header>

    <CdxMessage v-if="failure" type="error">
      <p>{{ msg('load-failed', failed) }}</p>
      <CdxButton @click="list.reload">{{ msg('try-again') }}</CdxButton>
    </CdxMessage>
    <UnappliedNote
      v-for="(one, at) in unapplied"
      :key="`unapplied ${at}`"
      :unapplied="one"
      :config="config"
      :language="language"
      :disabled="status !== 'ready'"
      @drop="list.dropUnapplied(one)"
    />
    <ArrivalNote
      :arrival="arrival"
      :beyond="list.beyond.value"
      :title="title"
      @read="list.reload"
    />
    <PageNote :list="list" />
    <PhotoOffers
      :changes="idChanges"
      :left="pagesIn(photosLeft)"
      :unkept="photosUnkept"
      @open="openPhotos"
      @dismiss="photos.dismiss"
    />
    <IdChangeDialog
      :open="photosOpen"
      :photos="photos"
      :change="photosOf"
      :rows="savedRows"
      :language="language"
      @close="closePhotos"
    />
    <CdxMessage v-if="news" class="ml-meanwhile">
      <SaversLine :meanwhile="news" />
      <p v-if="!conflicts.length">{{ msg('meanwhile-carried') }}</p>
      <CdxButton @click="seen = news.to">{{ msg('dismiss') }}</CdxButton>
    </CdxMessage>
    <CdxMessage v-if="conflicts.length" type="warning" class="ml-clashing">
      <p>{{ msg('conflicts', conflicts.length) }}</p>
      <CdxButton ref="settleButton" class="ml-settle" :disabled="readonly" @click="settling = true">
        {{ msg('conflicts-open') }}
      </CdxButton>
    </CdxMessage>
    <CdxMessage v-if="refusal" type="warning">{{ refusal }}</CdxMessage>
    <CdxMessage v-for="(mend, at) in lost" :key="`lost ${at}`" class="ml-lost" type="warning">
      <p>{{ msg(mend.to === '' ? 'lost-removal' : 'lost-mend') }}</p>
      <textarea
        readonly
        :lang="config.lang"
        :value="mend.to || mend.from"
        :rows="Math.min(8, (mend.to || mend.from).split('\n').length)"
        :aria-label="msg(mend.to === '' ? 'lost-removal' : 'lost-mend')"
      />
      <CdxButton @click="copy(mend.to || mend.from)">{{ msg('copy') }}</CdxButton>
      <CdxButton @click="list.dismiss(mend)">{{ msg('dismiss') }}</CdxButton>
    </CdxMessage>
    <CdxMessage v-for="(draft, at) in orphans" :key="`orphan ${at}`" class="ml-lost" type="warning">
      <p>{{ msg('lost-mend') }}</p>
      <textarea
        readonly
        :lang="config.lang"
        :value="draft.text"
        :rows="Math.min(8, draft.text.split('\n').length)"
        :aria-label="msg('lost-mend')"
      />
      <CdxButton @click="copy(draft.text)">{{ msg('copy') }}</CdxButton>
      <CdxButton @click="dismiss(draft)">{{ msg('dismiss') }}</CdxButton>
    </CdxMessage>
    <CdxDialog
      :open="asked !== undefined"
      :title="msg('rewrite-title')"
      :primary-action="{ label: msg('mend-apply'), actionType: 'progressive' }"
      :default-action="{ label: msg('cancel') }"
      @primary="agree"
      @default="asked = undefined"
      @update:open="asked = undefined"
    >
      <p v-if="asked">
        {{ asked.count ? msg('rewrite-splits', asked.count) : msg('rewrite-removes') }}
      </p>
    </CdxDialog>
    <CdxMessage v-if="unchecked" class="ml-unchecked" type="warning">
      <p>{{ msg('ids-unchecked', unchecked) }}</p>
      <CdxButton @click="checkAgain">{{ msg('try-again') }}</CdxButton>
    </CdxMessage>
    <CdxMessage v-if="versionsUnused" type="warning">{{ msg('versions-unused') }}</CdxMessage>
    <CdxMessage v-if="storageFailed" type="warning">{{ msg('storage-failed') }}</CdxMessage>
    <CdxMessage
      v-for="(finding, at) in pageFindings"
      :key="at"
      :type="finding.stops ? 'error' : 'warning'"
    >
      <p>{{ findingText(msg, finding, () => 0) }}</p>
      <CdxButton v-if="finding.retry" @click="finding.retry">{{ msg('try-again') }}</CdxButton>
    </CdxMessage>

    <div v-if="status === 'loading'" class="ml-loading">
      <CdxProgressBar :aria-label="msg('loading')" />
      <p>{{ msg('loading') }}</p>
    </div>
    <p v-if="done" class="ml-told-line" role="status">
      <span class="ml-told">{{ done }}</span>
      <CdxButton weight="quiet" :aria-label="msg('dismiss')" @click="done = ''">
        <CdxIcon :icon="cdxIconClose" size="small" />
      </CdxButton>
    </p>
    <template v-if="revision">
      <p v-if="listed.length === 0" class="ml-empty">{{ msg('no-rows') }}</p>
      <p v-else-if="shown.length === 0 && !openRow" class="ml-empty">{{ msg('no-rows-match') }}</p>
      <div class="ml-main" :class="{ 'ml-main--beside': openRow && !phone }">
        <template v-if="phone">
          <div v-if="!openRow" v-show="drawn">
            <ShortList
              ref="short"
              :rows="shown"
              :filtering="filtering"
              :tables="tables"
              :notes="told.notes.value"
              :faults="told.faults"
              :number-of="numberOf"
              :config="config"
              :language="language"
              :label="title"
              :ask="told.ask"
              :drafts="drafts"
              :ticked="ticks.ticked.value"
              @tick="ticks.toggle"
              @tick-all="ticks.set"
              @open="opened = $event"
            />
          </div>
        </template>
        <div v-else v-show="drawn" class="ml-main__table">
          <ListTable
            ref="table"
            :rows="listed"
            :shown="shown"
            :number-of="numberOf"
            :filtering="filtering"
            :tables="tables"
            :findings="findings"
            :config="config"
            :language="language"
            :label="title"
            :readonly="readonly"
            :all="allFields"
            :wikitext="list.wikitext"
            :offset="list.offset"
            :offers="list.offers"
            :drafts="drafts"
            :current="opened"
            :ticked="ticks.ticked.value"
            @tick="ticks.toggle"
            @tick-all="ticks.set"
            @paste="pasting = $event"
            @apply="apply"
            @draft="setDraft"
            @rewrite="rewrite"
            @reveal="reveal"
            @commit="commit"
            @told="tell"
            @open="opened = $event"
          />
        </div>
        <RowForm
          v-if="openRow"
          ref="form"
          class="ml-main__form"
          :view="openRow"
          :number="numberOf(openRow.key)"
          :count="rows.length"
          :previous="beside(-1)"
          :next="beside(1)"
          :rows="rows"
          :findings="findings"
          :number-of="numberOf"
          :language="language"
          :broken="broken"
          :offers="list.offers"
          :draft="drafts.get(openRow.key)"
          :mend="rewrite"
          :readonly="readonly"
          @close="close"
          @go="opened = $event"
          @commit="commitAll"
          @apply="apply"
          @draft="(draft?: Draft) => setDraft(openRow!.key, draft)"
        />
      </div>
    </template>
    <CdxDialog
      :open="moving !== undefined"
      :title="msg('section-title')"
      :use-close-button="true"
      :close-button-label="msg('cancel')"
      :primary-action="{
        label: msg('section-apply'),
        actionType: 'progressive',
        disabled: section === null
      }"
      :default-action="{ label: msg('cancel') }"
      @primary="moveToSection"
      @default="stay"
      @update:open="stay"
    >
      <p v-if="moving !== undefined && sections.length === 0">{{ msg('row-why-place') }}</p>
      <CdxSelect
        v-else
        v-model:selected="section"
        :menu-items="sections"
        :default-label="msg('section-field')"
        :aria-label="msg('section-field')"
      />
    </CdxDialog>
    <span class="ml-hidden" role="status">{{ tickedText || unticked }}</span>
    <div v-if="tickedText && !(phone && openRow)" ref="bar" class="ml-ticked">
      <span class="ml-ticked__count">{{ tickedText }}</span>
      <CdxButton :disabled="readonly" @click="setting = true">{{ msg('set-field') }}</CdxButton>
      <CdxButton :disabled="readonly" @click="pasting = { text: '' }">
        {{ msg('paste-column') }}
      </CdxButton>
      <CdxButton weight="quiet" @click="untick">{{ msg('untick-all') }}</CdxButton>
    </div>
    <ReviewDialog
      :open="reviewing"
      :list="list"
      :apis="apis"
      :config="config"
      :title="title"
      :language="language"
      :findings="findings"
      :drafts="drafts"
      :orphans="orphans"
      :number-of="numberOf"
      @close="closeReview"
      @go="goTo"
      @settle="toConflicts"
    />
    <WikidataPanel
      :row="comparing"
      :list="list"
      :language="language"
      :readonly="readonly"
      @close="closeWikidata"
    />
    <ConflictDialog
      :open="settling"
      :list="list"
      :config="config"
      :language="language"
      :number-of="numberOf"
      @close="closeConflicts"
      @done="toReview"
      @go="goTo"
      @mend="toMend"
    />
    <CdxDialog
      :open="askingClose"
      :title="msg('close')"
      :primary-action="{ label: msg('close-lose'), actionType: 'destructive' }"
      :default-action="{ label: msg('close-stay') }"
      @primary="lose"
      @default="askingClose = false"
      @update:open="askingClose = false"
    >
      <p>{{ msg('close-ask') }}</p>
    </CdxDialog>
    <SetFieldDialog
      :open="setting"
      :given="given"
      :targets="tickedRows"
      :shown="shownKeys"
      :language="language"
      :readonly="readonly"
      :apply="write"
      @close="closed"
    />
    <PasteDialog
      :pasted="pasting"
      :given="given"
      :ticked="tickedRows"
      :shown="shownLive"
      :language="language"
      :readonly="readonly"
      :apply="write"
      @close="closed"
    />
  </div>
</template>

<style>
.ml-editor {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  color: var(--color-base, #202122);
  background-color: var(--background-color-base, #fff);
}

.ml-editor .ml-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

/* Large text makes the words of a button wider than a phone. */
.ml-editor .ml-bar .cdx-button,
.ml-editor .ml-bar .cdx-toggle-button {
  max-width: 100%;
  height: auto;
  white-space: normal;
}

.ml-editor .ml-bar__title {
  flex: 1 1 14rem;
  min-width: 0;
  margin: 0;
  padding: 0;
  border: 0;
  font-size: 1.125rem;
  overflow-wrap: anywhere;
}

.ml-editor .ml-bar__search {
  flex: 1 1 12rem;
  max-width: 24rem;
  min-width: 0;
}

/* The library gives the input a width of its own, which would lay it under the next button. */
.ml-editor .ml-bar__search .cdx-text-input {
  min-width: 0;
}

.ml-editor .ml-bar__changes {
  color: var(--color-subtle, #54595d);
  white-space: nowrap;
}

.ml-editor .ml-main--beside {
  display: grid;
  grid-template-columns: minmax(0, 1fr) clamp(18rem, 32%, 26rem);
  align-items: start;
  gap: 0.75rem;
}

.ml-editor .ml-main__table {
  min-width: 0;
}

/* Beside the table the form stays in sight as the page is scrolled, and scrolls in itself. */
.ml-editor .ml-main--beside .ml-main__form {
  position: sticky;
  top: 0;
  max-height: 100vh;
  padding: 0 0.25rem;
  overflow: auto;
}

.ml-editor .ml-told-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  margin: 0;
  color: var(--color-subtle, #54595d);
  font-size: 0.875rem;
}

/* With a row open on a phone, the rows' search has nothing to do. */
.ml-editor--row .ml-bar__search,
.ml-editor--row .ml-bar .cdx-toggle-button {
  display: none;
}

.ml-editor .ml-safe__count {
  display: none;
}

/* The safe fixes' words are long: beside them the bar of a narrower editor takes two lines. */
.ml-editor:not(.ml-editor--roomy) .ml-safe .ml-bar__word {
  display: none;
}

.ml-editor:not(.ml-editor--roomy) .ml-safe__count {
  display: inline;
}

/* The icon alone on a narrow screen; the button keeps its name. */
@media (max-width: 40rem) {
  .ml-editor .ml-bar__word {
    display: none;
  }
}

/* At the window's foot while the page has more below, so that ticking a row moves none. */
.ml-editor .ml-ticked {
  position: sticky;
  bottom: 0;
  z-index: 4;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
  padding: 0.5rem;
  border: 1px solid var(--border-color-progressive, #36c);
  background-color: var(--background-color-progressive-subtle, #e8eeff);
}

.ml-editor .ml-ticked__count {
  font-weight: 700;
}

/* What is brought into sight stands clear of the bar. */
.ml-editor--ticked .ml-grid .ml-body .ml-cell,
.ml-editor--ticked .ml-short__open,
.ml-editor--ticked .ml-main :is(input, textarea, button, a) {
  scroll-margin-bottom: calc(var(--ml-ticked, 4rem) + 0.25rem);
}

/* The form that scrolls in itself ends where the bar begins. */
.ml-editor--ticked .ml-main--beside .ml-main__form {
  max-height: calc(100vh - var(--ml-ticked, 4rem));
}

.ml-editor .ml-lost textarea {
  display: block;
  color: var(--color-base, #202122);
  background-color: var(--background-color-base, #fff);
  border: 1px solid var(--border-color-base, #a2a9b1);
  box-sizing: border-box;
  width: 100%;
  margin-bottom: 0.5rem;
  font-family: monospace;
}

.ml-editor .cdx-message p {
  margin: 0 0 0.5rem;
}

.ml-editor .ml-loading,
.ml-editor .ml-empty {
  padding: 1rem 0;
  text-align: center;
}
</style>
