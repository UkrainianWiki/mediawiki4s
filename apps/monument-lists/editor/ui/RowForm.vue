<script setup lang="ts">
/**
 * Every field of one row, those the list does not name by their own names, each with what is wrong
 * with it. A broken row shows its wikitext instead, and takes no input.
 */
import { CdxButton, CdxIcon, CdxTextArea } from '@wikimedia/codex'
import {
  cdxIconClose,
  cdxIconNext,
  cdxIconPrevious
} from '@wikimedia/codex-icons'
import { computed, inject, nextTick, onMounted, useTemplateRef, watch } from 'vue'

import type { Field } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import type { ListFinding, Offer, RowView } from '../state/useList.ts'
import type { Span } from '../wikitext/page.ts'
import { asking } from './asking.ts'
import type { brokenRow } from './broken.ts'
import BrokenRow from './BrokenRow.vue'
import { labelIn, monumentOf } from '../fields.ts'
import { useEditor } from './context.ts'
import { outdated, type Draft } from './drafts.ts'
import FieldNotes from './FieldNotes.vue'
import FormField from './FormField.vue'
import RowMenu from './RowMenu.vue'
import { rowsKey } from './rowMenu.ts'
import CoordinateInput, { type Axis } from './inputs/CoordinateInput.vue'
import { rowNotes, type Note } from './notes.ts'

const props = defineProps<{
  view: RowView
  /** Its place among the rows of the page, from 1, and how many there are. */
  number: number
  count: number
  /** The rows before and after it. */
  previous?: number
  next?: number
  rows: RowView[]
  findings: ListFinding[]
  numberOf: (key: number) => number
  language: string
  /** What a broken row shows. */
  broken?: ReturnType<typeof brokenRow>
  /** The fixes of a finding that is a sign. */
  offers: (finding: ListFinding) => Offer[]
  /** The wikitext being written for this row. */
  draft?: Draft
  /** Takes the wikitext of a broken row mended by hand; `done` is told once it is taken. */
  mend: (key: number, wikitext: string, done: () => void) => void
  readonly: boolean
}>()
const emit = defineEmits<{
  close: []
  go: [key: number]
  commit: [key: number, values: [string, string][]]
  apply: [offers: Offer[]]
  draft: [draft?: Draft]
  /** The person turns to the row's wikitext, at a piece of the page where one is known. */
  mendAt: [key: number, span?: Span]
}>()

const msg = useMessages()
const { config } = useEditor()
const rowsOf = inject(rowsKey)
const itemField = config.fields.some(field => field.kind === 'wikidata')

/** The fields to show: the list's in its order, then those of the row that it does not name. */
const fields = computed((): { field: Field; label: string }[] => {
  const known = new Map(config.fields.map(field => [field.name, field]))
  const names = [...new Set([...config.order, ...known.keys(), ...props.view.values.keys()])]
  return names.flatMap(name => {
    const field = known.get(name) ?? { name, label: {}, kind: 'text' as const }
    // A field that no screen shows is in sight only where a row has something in it.
    if (!known.has(name) && !props.view.values.has(name)) return []
    if (field.kind === 'hidden' && !props.view.values.get(name)) return []
    return [{ field, label: labelIn(field.label, props.language, name) }]
  })
})

const noted = rowNotes()
const notes = computed(() => {
  const own = props.findings.filter(finding => finding.row === props.view.key)
  const columns = fields.value.map(one => ({ ...one, id: false }))
  const made = noted(
    [props.view],
    own,
    columns,
    config,
    props.language,
    msg,
    props.numberOf
  )
  return made.get(props.view.key)
})
const isLocked = (name: string): boolean => {
  const locked = props.view.locked
  return locked !== undefined && (locked.fields === undefined || locked.fields.has(name))
}
/** What tells of the rows held stands beside each field it closes, else over them all. */
const rowNoted = computed(() =>
  (notes.value?.row ?? []).filter(note => !note.holds || note.holds.length === 0)
)
function notesOf(name: string): Note[] | undefined {
  const own = notes.value?.cells[name]
  const held = notes.value?.row.filter(note => note.holds?.includes(name)) ?? []
  return held.length ? [...held, ...(own ?? [])] : own
}

const value = (name: string): string => props.view.values.get(name) ?? ''
const changed = (name: string): boolean => !props.view.added && props.view.changed.has(name)

const monument = computed(() => monumentOf(props.view.values, config))

const axis = ({ field, label }: { field: Field; label: string }): Axis => ({
  name: field.name,
  label,
  value: value(field.name),
  changed: changed(field.name),
  notes: notesOf(field.name)
})

type Drawn = { field: Field; label: string; point?: { lat: Axis; lon: Axis } }

/** The fields as they are drawn: latitude and longitude as one, where the first of them stands. */
const drawn = computed((): Drawn[] => {
  const lat = fields.value.find(one => one.field.kind === 'lat')
  const lon = fields.value.find(one => one.field.kind === 'lon')
  if (!lat || !lon || isLocked(lat.field.name) || isLocked(lon.field.name)) return fields.value
  let placed = false
  return fields.value.flatMap((one): Drawn[] => {
    if (one !== lat && one !== lon) return [one]
    if (placed) return []
    placed = true
    return [{ ...one, point: { lat: axis(lat), lon: axis(lon) } }]
  })
})

const bare = (text: string): string => text.replace(/\n+$/, '')
const written = computed(() => props.draft?.text ?? bare(props.broken?.wikitext ?? ''))
const unmended = computed(
  () => !props.draft || bare(props.draft.text) === bare(props.broken?.wikitext ?? '')
)
const stale = computed(() => outdated(props.draft, props.broken?.wikitext ?? ''))

function write(value: string | number): void {
  const { wikitext } = props.broken!
  emit('draft', {
    text: String(value),
    sign: props.draft?.sign ?? 0,
    from: props.draft?.from ?? wikitext
  })
}

const root = useTemplateRef<HTMLElement>('root')
const heading = useTemplateRef<HTMLElement>('heading')
const area = (): HTMLTextAreaElement | null | undefined =>
  root.value?.querySelector<HTMLTextAreaElement>('.ml-form__mend textarea')

const asked = asking({
  findings: () => props.findings,
  rows: () => props.rows,
  config,
  msg,
  numberOf: key => props.numberOf(key),
  offers: finding => props.offers(finding),
  apply: offers => emit('apply', offers),
  commit: (key, field, value) => emit('commit', key, [[field, value]]),
  go: key => emit('go', key)
})

const { askSign } = asked
const ask = (field?: string) =>
  asked.ask(props.view.key, new Set(fields.value.map(one => one.field.name)), field)

/** The input of a field, for what is mended by hand. */
const manualOf = (field?: string): (() => void) | undefined =>
  field === undefined || isLocked(field) || !fields.value.some(one => one.field.name === field)
    ? undefined
    : () => inputFor(field)?.focus()
const inputFor = (field: string): HTMLElement | null | undefined =>
  root.value?.querySelector<HTMLElement>(`[data-field="${field}"] :is(input, textarea)`)

/** The button goes with what was written: the focus goes to the text, or where the text was. */
async function giveUp(): Promise<void> {
  emit('draft')
  await nextTick()
  const box = area()
  if (box) box.focus()
  else focusHeading()
}

/** «By hand» leads to where it is done. */
function byHand(span?: Span): void {
  emit('mendAt', props.view.key, span)
  const box = area()
  if (!box) return
  box.focus()
  // The place is known in the wikitext as the page has it, not in what has been written over it.
  if (!span || !unmended.value) return
  const offset = props.broken!.offset
  box.setSelectionRange(span.start - offset, span.end - offset)
}

const focusHeading = (): void => heading.value?.focus({ preventScroll: true })
/** To the first input that holds nothing, where a new row is filled in. */
function focusEmpty(): void {
  const inputs = root.value?.querySelectorAll<HTMLInputElement>(
    '.ml-form__body :is(input:not([type="checkbox"]), textarea)'
  )
  const empty = [...(inputs ?? [])].find(input => !input.value && !input.disabled)
  if (empty) empty.focus()
  else focusHeading()
}
defineExpose({ focusHeading, focusEmpty })

/**
 * Brings the start of the form into sight: it may have been left scrolled to its end, and on a
 * phone the page itself is where the list was.
 */
function toStart(): void {
  const form = root.value!
  form.scrollTop = 0
  const { top } = form.getBoundingClientRect()
  if (top < 0 || top >= window.innerHeight) form.scrollIntoView?.({ block: 'start' })
}

onMounted(() => {
  focusHeading()
  toStart()
})
// What led to another row may be gone, or be of no use there: the focus is not to be lost.
watch(
  () => props.view.key,
  async () => {
    await nextTick()
    const held = document.activeElement as HTMLButtonElement | null
    if (!held || !root.value?.contains(held) || held.disabled) focusHeading()
    toStart()
  }
)

function keydown(event: KeyboardEvent): void {
  if (event.key !== 'Escape' || event.defaultPrevented || event.isComposing) return
  // A menu that is open is closed by it first.
  if ((event.target as HTMLElement).getAttribute('aria-expanded') === 'true') return
  event.preventDefault()
  emit('close')
}
</script>

<template>
  <section ref="root" class="ml-form" :aria-labelledby="'ml-form-heading'" @keydown="keydown">
    <header class="ml-form__head">
      <!-- First, so that its menu, which starts at it, has the form's width. -->
      <RowMenu :key="view.key" :row="view.key" :number="number" />
      <h3 id="ml-form-heading" ref="heading" tabindex="-1">{{ msg('row-of', number, count) }}</h3>
      <CdxButton
        weight="quiet"
        :disabled="previous === undefined"
        :aria-label="msg('previous-row')"
        :title="msg('previous-row')"
        @click="previous === undefined || emit('go', previous)"
      >
        <CdxIcon :icon="cdxIconPrevious" />
      </CdxButton>
      <CdxButton
        weight="quiet"
        :disabled="next === undefined"
        :aria-label="msg('next-row')"
        :title="msg('next-row')"
        @click="next === undefined || emit('go', next)"
      >
        <CdxIcon :icon="cdxIconNext" />
      </CdxButton>
      <CdxButton
        weight="quiet"
        :aria-label="msg('close-row')"
        :title="msg('close-row')"
        @click="emit('close')"
      >
        <CdxIcon :icon="cdxIconClose" />
      </CdxButton>
    </header>
    <div v-for="row in [view]" :key="row.key" class="ml-form__body">
      <CdxButton
        v-if="itemField"
        class="ml-form__wikidata"
        @click="rowsOf!.run(row.key, 'wikidata')"
      >
        {{ msg('row-wikidata') }}
      </CdxButton>
      <p v-if="row.added || row.moved" class="ml-form__state">
        {{ msg(row.added ? 'row-new' : 'row-moved') }}
      </p>
      <FieldNotes
        v-for="(note, at) in rowNoted"
        :key="at"
        :notes="[note]"
        :ask="() => ask(note.field)"
        :manual="manualOf(note.field)"
        @go="emit('go', $event)"
      />
      <template v-if="broken">
        <BrokenRow
          v-bind="broken"
          :most="48"
          :lang="config.lang"
          :ui-lang="language"
          :label="msg('broken-wikitext', number)"
          tabbable
          :ask="sign => askSign(view.key, sign)"
          :draft="draft"
          outside
          @mend="byHand"
        />
        <div class="ml-form__mend">
          <p v-if="stale" class="ml-form__stale" role="status">{{ msg('draft-changed') }}</p>
          <CdxTextArea
            :model-value="written"
            @update:model-value="write"
            :aria-label="msg('broken-wikitext', number)"
            :lang="config.lang"
            :disabled="readonly"
            :rows="Math.min(20, written.split('\n').length + 1)"
          />
          <CdxButton
            action="progressive"
            :disabled="readonly || unmended"
            @click="mend(row.key, written, () => emit('draft'))"
          >
            {{ msg('mend-apply') }}
          </CdxButton>
          <CdxButton v-if="draft" @click="giveUp">{{ msg('cancel') }}</CdxButton>
        </div>
      </template>
      <template v-else>
        <template v-for="one in drawn" :key="one.field.name">
          <CoordinateInput
            v-if="one.point"
            :lat="one.point.lat"
            :lon="one.point.lon"
            :disabled="readonly"
            :ask="ask"
            @commit="emit('commit', row.key, $event)"
            @go="emit('go', $event)"
          />
          <FormField
            v-else
            :data-field="one.field.name"
            :ask="() => ask(one.field.name)"
            :locked="isLocked(one.field.name)"
            :field="one.field"
            :label="one.label"
            :value="value(one.field.name)"
            :changed="changed(one.field.name)"
            :notes="notesOf(one.field.name)"
            :language="language"
            :lang="config.lang"
            :id="monument || undefined"
            :disabled="readonly"
            @commit="(text: string) => emit('commit', row.key, [[one.field.name, text]])"
            @go="emit('go', $event)"
          />
        </template>
      </template>
    </div>
  </section>
</template>

<style>
.ml-form__wikidata {
  margin-bottom: 0.5rem;
}

.ml-form {
  box-sizing: border-box;
  min-width: 0;
  font-size: 0.875rem;
  line-height: 1.4;
}

.ml-form__head {
  position: sticky;
  top: 0;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 0.25rem;
  border-bottom: 1px solid var(--border-color-base, #a2a9b1);
  background-color: var(--background-color-base, #fff);
}

/* The menu is placed by the heading line, from its left end, and is no wider than it. */
.ml-form__head .ml-rowmenu,
.ml-form__head .cdx-menu-button,
.ml-form__head .cdx-menu-button__menu-wrapper {
  position: static;
}

.ml-form__head .ml-rowmenu .cdx-menu {
  left: 0 !important;
  min-width: 0;
  max-width: 100%;
}

.ml-form__head h3 {
  flex: 1;
  margin: 0;
  padding: 0;
  font-size: 1rem;
}

.ml-form__body {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  padding: 0.75rem 0;
}

/* What the focus is brought to is not to end up under the heading that stays in sight. */
.ml-form :is(input, textarea, button, a) {
  scroll-margin-top: 3rem;
}

.ml-form__state {
  margin: 0;
  color: var(--color-subtle, #54595d);
}

/* A narrow form has no room for what is wrong beside its fix. */
.ml-form .ml-sign {
  flex-wrap: wrap;
}

.ml-form .ml-sign__text {
  flex: 1 1 14rem;
}

.ml-form__mend {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 0.5rem;
}

.ml-form__mend .cdx-text-area {
  align-self: stretch;
}

.ml-field__held {
  max-height: 8rem;
  margin: 0;
  overflow: auto;
  font-family: monospace;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.ml-form__stale {
  margin: 0;
  color: var(--color-warning, #886425);
}

.ml-form__mend textarea {
  font-family: monospace;
}

.ml-form .ml-field {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 0.25rem 0.5rem;
  min-width: 0;
}

.ml-form .ml-field > * {
  flex: 1 1 100%;
  min-width: 0;
}

.ml-form .ml-field > .ml-note,
.ml-form .ml-field > .ml-field__told {
  order: 2;
}

.ml-form .ml-field > .ml-field__label {
  flex: 0 1 auto;
  font-weight: 700;
  overflow-wrap: anywhere;
}

/* A bar beside the value and not a colour alone, as in the table. */
.ml-form .ml-field > .ml-field__changed {
  flex: 0 0 auto;
  padding-inline-start: 0.375rem;
  border-inline-start: 4px solid var(--color-progressive, #36c);
  color: var(--color-subtle, #54595d);
  font-size: 0.75rem;
}

.ml-form .ml-field .cdx-text-input,
.ml-form .ml-field .cdx-combobox,
.ml-form .ml-field .cdx-text-area,
.ml-form .ml-field .cdx-lookup {
  width: 100%;
  min-width: 0;
}

.ml-form p.ml-field__told {
  margin: 0;
  color: var(--color-subtle, #54595d);
}

.ml-form .ml-note {
  display: flex;
  gap: 0.25rem;
  margin: 0;
  overflow-wrap: anywhere;
}

.ml-form .ml-note > span:last-child {
  min-width: 0;
}

.ml-form .ml-note .cdx-icon {
  color: var(--color-warning, #886425);
}

.ml-form .ml-note--stops .cdx-icon {
  color: var(--color-error, #bf3c2c);
}

.ml-form .ml-goto {
  padding: 0;
  border: 0;
  color: var(--color-progressive, #36c);
  background: none;
  font: inherit;
  text-decoration: underline;
  cursor: pointer;
}
</style>
