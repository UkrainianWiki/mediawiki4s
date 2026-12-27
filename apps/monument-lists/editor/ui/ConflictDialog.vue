<script setup lang="ts">
/**
 * The changes that clash with somebody else's edits, one at a time. Each is settled only by the
 * person's own press of a button: nothing is chosen beforehand, and closing settles nothing.
 */
import { CdxButton, CdxDialog, CdxMessage } from '@wikimedia/codex'
import { computed, nextTick, ref, shallowRef, useTemplateRef, watch } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import { namesOf } from '../state/review.ts'
import type { Choice, ListConflict, Resolution, useList } from '../state/useList.ts'
import type { Change } from '../wikitext/change.ts'
import { columnsOf, monumentOf } from '../fields.ts'
import RowsCompare, { type ComparedRow } from './RowsCompare.vue'

const props = defineProps<{
  open: boolean
  list: ReturnType<typeof useList>
  config: ListConfig
  language: string
  numberOf: (key: number) => number
}>()
const emit = defineEmits<{
  close: []
  /** The last one is settled: the changes are to be reviewed anew. */
  done: []
  /** The person goes to a row, to look at it. */
  go: [key: number]
  /** The person turns to the wikitext of a row that cannot be changed as it is. */
  mend: [key: number]
}>()
const msg = useMessages()

const conflicts = computed(() => (props.open ? props.list.conflicts.value : []))

/** The change of the one shown, and where it stood: the next takes its place when it goes. */
const shownChange = shallowRef<Change>()
let shownAt = 0
const at = computed(() => {
  const found = conflicts.value.findIndex(one => one.change === shownChange.value)
  return found >= 0 ? found : Math.min(shownAt, conflicts.value.length - 1)
})
const current = computed<ListConflict | undefined>(() => conflicts.value[at.value])

interface Told {
  text: string
  type: 'notice' | 'warning'
  /** A row to go to, or another conflict. */
  row?: number
  other?: Change
}
const told = shallowRef<Told>()
const settled = ref('')
/** The conflict of the last answer and where it stood, to come back to when that is undone. */
const answered = shallowRef<{ change: Change; index: number }>()
const all = ref(false)
const heading = useTemplateRef<HTMLElement>('heading')

function show(change: Change | undefined, index: number): void {
  shownChange.value = change
  shownAt = index
  all.value = false
}

/**
 * A press this soon after another conflict came up was meant for what stood there before: the
 * second of a double click, or a key held down.
 */
const settling = 500
let cameUp = 0
watch(current, () => (cameUp = performance.now()), { flush: 'sync' })
const tooSoon = (): boolean => performance.now() - cameUp < settling

/** Another conflict has other elements, so that no button stands for two of them. */
const keys = new WeakMap<Change, number>()
let made = 0
function keyOf(change: Change): number {
  if (!keys.has(change)) keys.set(change, made++)
  return keys.get(change)!
}

async function focusHeading(): Promise<void> {
  await nextTick()
  heading.value?.focus()
}

watch(
  () => props.open,
  open => {
    if (!open) return
    show(props.list.conflicts.value[0]?.change, 0)
    told.value = undefined
    settled.value = ''
  },
  { immediate: true }
)

async function step(by: 1 | -1): Promise<void> {
  const next = at.value + by
  show(conflicts.value[next]!.change, next)
  told.value = undefined
  await focusHeading()
}

const viewOf = (row: number) => props.list.listed.value.find(view => view.row === row)
const numberOfRow = (row: number): number => {
  const view = viewOf(row)
  return view ? props.numberOf(view.key) : row + 1
}
const rowTitle = (row: number): string => msg('conflicts-row', numberOfRow(row))

const fields = computed(() => {
  const known = columnsOf(props.config, props.language, true).map(({ field, label }) => ({
    name: field.name,
    label
  }))
  const names = new Set(known.map(field => field.name))
  const others = [...(current.value?.was.keys() ?? [])].filter(name => !names.has(name))
  return [...known, ...others.map(name => ({ name, label: name }))]
})
const labelOf = (name: string): string =>
  fields.value.find(field => field.name === name)?.label ?? name

const nameOf = (conflict: ListConflict): string => {
  const { id, name } = namesOf(conflict.was, props.config)
  return [id, name].filter(Boolean).join(' · ') || msg('review-unnamed')
}
const did = computed(() => {
  const conflict = current.value!
  const { change } = conflict
  if (change.kind === 'set') return msg('conflicts-did-set', labelOf(change.field), nameOf(conflict))
  return msg(`conflicts-did-${change.kind}`, nameOf(conflict))
})

/** The one that it waits for, while that one is not settled. */
const waitsFor = computed(() => {
  const because = current.value?.because
  return because && conflicts.value.find(one => one.change === because)
})
const rowUnknown = computed(() => {
  const conflict = current.value!
  const { reason, candidates, mine } = conflict
  return !mine && candidates !== undefined && (reason === 'which-row' || reason === 'row-gone')
})
/**
 * A value in the way that is not the page's: the person's own other change already gives the field
 * of the chosen row, and only one of the two can stand.
 */
function isOwnValue({ change, reason, now, row }: ListConflict): boolean {
  if (change.kind !== 'set' || reason !== 'value' || row === undefined) return false
  return now !== (props.list.original(row).get(change.field) ?? '')
}
const ownValue = computed(() => isOwnValue(current.value!))

/** Whether every value of a row of the page is as the person read it. */
function asRead(row: number): boolean {
  const now = props.list.original(row)
  const { was } = current.value!
  return [...new Set([...now.keys(), ...was.keys()])].every(
    name => (now.get(name) ?? '') === (was.get(name) ?? '')
  )
}

const why = computed(() => {
  const conflict = current.value!
  const { reason, row, now, change } = conflict
  if (waitsFor.value) return msg('conflicts-why-waits', nameOf(waitsFor.value))
  if (ownValue.value) return msg('conflicts-why-own')
  if (reason === 'value') {
    // Asked again after a mend: nothing may have changed since the person saw it.
    if (change.kind === 'delete') {
      return msg(asRead(row!) ? 'conflicts-why-row-as-read' : 'conflicts-why-value-row')
    }
    const same = change.kind === 'set' && now === change.from
    return msg(same ? 'conflicts-why-value-as-read' : 'conflicts-why-value')
  }
  if (reason === 'id-taken') return msg('conflicts-why-id-taken', now!)
  if (reason === 'row-broken') return msg('conflicts-why-row-broken', numberOfRow(row!))
  if (reason === 'which-row') return msg('conflicts-why-which-row')
  if (reason === 'which-section') return msg('conflicts-why-which-section')
  return msg(conflict.candidates ? 'conflicts-why-row-may' : 'conflicts-why-row-gone')
})

/** The page's value of a set, where the row is known. */
const pageValue = computed(() => {
  const { change, reason, now, row } = current.value!
  if (change.kind !== 'set') return undefined
  if (reason === 'value') return now
  // While it is asked which row is meant, no value can be called the page's.
  return reason === 'which-row' || row === undefined ? undefined : (props.list.original(row).get(change.field) ?? '')
})
/** A row with the change's id that is none of the candidates, as it cannot be changed. */
const brokenBeside = computed(() => {
  const { reason, row } = current.value!
  return reason === 'which-row' ? row : undefined
})
/** Three values of a set, or the values of a row to be added. */
const values = computed((): [string, string][] => {
  const { change } = current.value!
  if (change.kind === 'add') {
    return change.values
      .filter(([, value]) => value !== '')
      .map(([name, value]) => [labelOf(name), value])
  }
  if (change.kind !== 'set') return []
  return [
    [msg('conflicts-yours'), change.to],
    ...(pageValue.value === undefined
      ? []
      : [[msg(ownValue.value ? 'conflicts-other' : 'conflicts-page'), pageValue.value]]),
    [msg('conflicts-read'), change.from]
  ] as [string, string][]
})

const namedAs = (values: ReadonlyMap<string, string>): string => {
  const { id, name } = namesOf(values, props.config)
  return [id, name].filter(Boolean).join(' · ')
}
const rowAsRead = (): ComparedRow => ({ title: msg('conflicts-read'), values: current.value!.was })
function rowOfPage(row: number, pick?: string): ComparedRow {
  const broken = viewOf(row)?.problem !== undefined
  return {
    title: rowTitle(row),
    name: namedAs(props.list.original(row)),
    values: props.list.original(row),
    ...(broken && { wikitext: props.list.wikitext(row) }),
    ...(pick && { pick })
  }
}

/** Ten are looked over at a time; the others are there when asked for. */
const firstShown = 10
const candidates = computed(() => {
  const conflict = current.value!
  if (conflict.mine || waitsFor.value) return []
  return conflict.candidates ?? []
})
const offered = computed(() =>
  all.value ? candidates.value : candidates.value.slice(0, firstShown)
)
/** What is compared, the rows that are chosen from where there are some. */
const compared = computed((): ComparedRow[] => {
  const conflict = current.value!
  const { change, reason, row } = conflict
  if (offered.value.length > 0) {
    if (rowUnknown.value) {
      return [rowAsRead(), ...offered.value.map(one => rowOfPage(one, msg('conflicts-pick')))]
    }
    return offered.value.map(one => rowOfPage(one, msg('conflicts-after')))
  }
  if (change.kind === 'delete' && reason === 'value' && row !== undefined) {
    return [rowAsRead(), rowOfPage(row)]
  }
  if (reason === 'row-gone' && change.kind !== 'add' && change.kind !== 'set') return [rowAsRead()]
  return []
})

function toMend(row: number): void {
  const view = viewOf(row)
  if (view) emit('mend', view.key)
}

/** The rows that have the id that a change would give, to look at. */
const holders = computed(() => {
  const { reason, now } = current.value!
  if (reason !== 'id-taken') return []
  return props.list.rows.value.filter(
    view => view.row !== undefined && monumentOf(view.values, props.config).replaceAll('-', ' ') === now?.replaceAll('-', ' ')
  )
})

const places = computed(() => {
  const conflict = current.value!
  const { change, tables } = conflict
  if (!tables || waitsFor.value || (change.kind !== 'add' && change.kind !== 'move')) return []
  return tables.map(table => {
    const after = props.list.placeIn(table, change.after)
    const name = props.list.tables.value[table]?.heading || msg('conflicts-section', table + 1)
    return { table, after, label: msg(after === 'start' ? 'conflicts-into-start' : 'conflicts-into-end', name) }
  })
})

/** Whether there is something of the person's that can be insisted on as it is. */
const mine = computed(() => current.value!.mine !== undefined && !waitsFor.value)
const kindWords = computed(() => {
  const { change, reason, mine } = current.value!
  const lost = !mine && (reason === 'row-gone' || reason === 'row-broken')
  return {
    mine: msg(`conflicts-mine-${change.kind}`),
    theirs: msg(
      ownValue.value
        ? 'conflicts-theirs-own'
        : lost
          ? 'conflicts-drop'
          : rowUnknown.value
            ? 'conflicts-none'
            : `conflicts-theirs-${change.kind}`
    )
  }
})

/** Those that ask what this one asks: the same field and value, over the same value of the page. */
const equal = computed(() => {
  const own = current.value!
  if (own.reason !== 'value' || own.change.kind !== 'set' || !own.mine || own.because) return []
  if (ownValue.value) return []
  const { field, to } = own.change
  const found = conflicts.value.filter(
    ({ reason, change, mine, because, now }) =>
      reason === 'value' &&
      change.kind === 'set' &&
      change.field === field &&
      change.to === to &&
      now === own.now &&
      mine !== undefined &&
      because === undefined
  ).filter(one => !isOwnValue(one))
  return found.length > 1 ? found : []
})

/** The person's other changes that an answer here goes for, told before it is given. */
const along = computed(() =>
  props.list.along(current.value!).map(change => {
    const of = conflicts.value.find(one => one.change === change)!
    if (change.kind === 'set') return `${labelOf(change.field)}: ${change.to || msg('review-empty')}`
    return msg(`conflicts-did-${change.kind}`, nameOf(of))
  })
)

/** What was made of an answer, and what is shown next. */
async function after(resolution: Resolution, asked: ListConflict, index: number): Promise<void> {
  told.value = undefined
  settled.value = ''
  const stayed = 'stayed' in resolution ? (resolution.stayed ?? []) : []
  const warn = (text: string, more: Partial<Told> = {}): void => {
    told.value = { text, type: 'warning', ...more }
  }
  if (resolution.kind === 'done') {
    if (stayed.length > 0) {
      warn(msg('conflicts-stayed', stayed.length))
      show(stayed[0], index)
    } else {
      show(props.list.conflicts.value[index]?.change, index)
      settled.value = msg('conflicts-done', props.list.conflicts.value.length)
    }
  } else if (resolution.kind === 'removed') {
    told.value = { text: msg('conflicts-removed'), type: 'notice' }
    show(props.list.conflicts.value[index]?.change, index)
  } else if (resolution.kind === 'needs-place') {
    const kept = stayed.length > 0 ? ` ${msg('conflicts-stayed', stayed.length)}` : ''
    warn(msg('conflicts-needs-place') + kept)
    show(asked.change, index)
  } else if (resolution.kind === 'needs-mending') {
    const view = viewOf(resolution.row)
    warn(msg('conflicts-needs-mending', numberOfRow(resolution.row)), { row: view?.key })
  } else if (resolution.kind === 'waits') {
    warn(msg('conflicts-waits'), { other: resolution.for })
  } else if (resolution.kind === 'refused') {
    warn(msg('conflicts-refused', msg(`finding-refused-${resolution.reason}`)))
  } else if (resolution.kind === 'needs-row') warn(msg('conflicts-needs-row'))
  else if (resolution.kind === 'impossible') warn(msg('conflicts-impossible'))
  else warn(msg('conflicts-busy'))
  await nextTick()
  if (props.list.conflicts.value.length === 0 && !told.value) return emit('done')
  await focusHeading()
}

function answer(side: 'mine' | 'theirs', choice?: Choice): void {
  if (tooSoon()) return
  const asked = current.value!
  const index = at.value
  answered.value = { change: asked.change, index }
  void after(props.list.resolve(asked, side, choice), asked, index)
}

function answerEqual(side: 'mine' | 'theirs'): void {
  if (tooSoon()) return
  const asked = current.value!
  const index = at.value
  answered.value = { change: asked.change, index }
  void after(props.list.resolveAll(equal.value, side), asked, index)
}

function pick(position: number): void {
  // Beside the row as read, the first button is the second column.
  answer('mine', { row: offered.value[position - (rowUnknown.value ? 1 : 0)]! })
}

async function takeBack(): Promise<void> {
  if (tooSoon()) return
  props.list.undo()
  settled.value = ''
  told.value = undefined
  show(answered.value!.change, answered.value!.index)
  await focusHeading()
}

function toOther(change: Change): void {
  const index = conflicts.value.findIndex(one => one.change === change)
  if (index < 0) return
  show(change, index)
  told.value = undefined
  void focusHeading()
}
</script>

<template>
  <CdxDialog
    class="ml-conflicts"
    :open="open"
    :title="msg('conflicts-title')"
    use-close-button
    :close-button-label="msg('close')"
    :lang="language"
    @update:open="emit('close')"
  >
    <div class="ml-conflicts__settled" :class="{ 'ml-conflicts__settled--told': settled }">
      <span role="status">{{ settled }}</span>
      <CdxButton v-if="settled && list.canUndo.value" weight="quiet" @click="takeBack">
        {{ msg('undo') }}
      </CdxButton>
    </div>
    <h3 ref="heading" class="ml-conflicts__at" tabindex="0">
      {{ current ? msg('conflicts-at', at + 1, conflicts.length) : msg('conflicts-none-left') }}
    </h3>
    <CdxMessage v-if="told" :type="told.type" class="ml-conflicts__told">
      <p>{{ told.text }}</p>
      <CdxButton v-if="told.row !== undefined" @click="emit('mend', told.row)">
        {{ msg('conflicts-open-row') }}
      </CdxButton>
      <CdxButton v-if="told.other" @click="toOther(told.other)">
        {{ msg('conflicts-to-other') }}
      </CdxButton>
    </CdxMessage>
    <CdxButton v-if="!current" action="progressive" weight="primary" @click="emit('done')">
      {{ msg('conflicts-review') }}
    </CdxButton>
    <div v-else :key="keyOf(current.change)">
      <div v-if="conflicts.length > 1" class="ml-conflicts__steps">
        <CdxButton :disabled="at === 0" @click="step(-1)">{{ msg('conflicts-previous') }}</CdxButton>
        <CdxButton :disabled="at === conflicts.length - 1" @click="step(1)">
          {{ msg('conflicts-next') }}
        </CdxButton>
      </div>
      <p class="ml-conflicts__did">
        <b>{{ did }}</b>
      </p>
      <p class="ml-conflicts__why">{{ why }}</p>
      <div v-if="brokenBeside !== undefined" class="ml-conflicts__beside">
        <p>{{ msg('conflicts-beside-broken', numberOfRow(brokenBeside)) }}</p>
        <CdxButton action="progressive" @click="toMend(brokenBeside)">
          {{ msg('conflicts-open-row') }}
        </CdxButton>
      </div>
      <CdxButton v-if="waitsFor" class="ml-conflicts__go" @click="toOther(waitsFor.change)">
        {{ msg('conflicts-to-other') }}
      </CdxButton>

      <dl v-if="values.length" class="ml-conflicts__values">
        <template v-for="[label, value] in values" :key="label">
          <dt>{{ label }}</dt>
          <dd :lang="config.lang">{{ value || msg('review-empty') }}</dd>
        </template>
      </dl>

      <ul v-if="holders.length" class="ml-conflicts__holders">
        <li v-for="view in holders" :key="view.key">
          {{ msg('conflicts-row', numberOf(view.key)) }}
          <CdxButton weight="quiet" action="progressive" @click="emit('go', view.key)">
            {{ msg('review-go') }}
          </CdxButton>
        </li>
      </ul>

      <RowsCompare
        v-if="compared.length"
        :fields="fields"
        :rows="compared"
        :marked="rowUnknown || current.reason === 'value'"
        :lang="config.lang"
        @pick="pick"
      />
      <CdxButton
        v-if="candidates.length > offered.length"
        class="ml-conflicts__all"
        weight="quiet"
        action="progressive"
        @click="all = true"
      >
        {{ msg('conflicts-show-all', candidates.length) }}
      </CdxButton>

      <div v-if="along.length" class="ml-conflicts__along">
        <p>{{ msg('conflicts-along', along.length) }}</p>
        <ul>
          <li v-for="(line, at) in along" :key="at">{{ line }}</li>
        </ul>
      </div>
      <div class="ml-conflicts__answers">
        <CdxButton
          v-if="current.reason === 'row-broken' && current.row !== undefined"
          action="progressive"
          @click="toMend(current.row)"
        >
          {{ msg('conflicts-open-row') }}
        </CdxButton>
        <CdxButton v-if="mine" @click="answer('mine')">{{ kindWords.mine }}</CdxButton>
        <CdxButton
          v-for="place in places"
          :key="place.table"
          @click="answer('mine', { after: place.after, table: place.table })"
        >
          {{ place.label }}
        </CdxButton>
        <CdxButton @click="answer('theirs')">{{ kindWords.theirs }}</CdxButton>
        <p v-if="rowUnknown" class="ml-conflicts__hint">{{ msg('conflicts-none-hint') }}</p>
      </div>
      <div v-if="equal.length" class="ml-conflicts__answers ml-conflicts__equal">
        <CdxButton @click="answerEqual('mine')">
          {{ msg('conflicts-mine-all', equal.length) }}
        </CdxButton>
        <CdxButton @click="answerEqual('theirs')">
          {{ msg('conflicts-theirs-all', equal.length) }}
        </CdxButton>
      </div>
    </div>
  </CdxDialog>
</template>

<style>
@media (min-width: 640px) {
  .ml-conflicts.cdx-dialog {
    max-width: 56rem;
  }
}

@media (max-width: 40rem) {
  .ml-conflicts.cdx-dialog {
    width: 100vw;
    height: 100vh;
    height: 100dvh;
    max-height: none;
    border: 0;
  }
}

.ml-conflicts .cdx-dialog__body {
  overflow-wrap: anywhere;
}

.ml-conflicts .ml-conflicts__at {
  margin: 0 0 0.5rem;
  font-size: 1rem;
}

.ml-conflicts p {
  margin: 0 0 0.5rem;
}

.ml-conflicts__settled {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.ml-conflicts__settled--told {
  margin-bottom: 0.5rem;
}

.ml-conflicts__steps,
.ml-conflicts__answers {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin-bottom: 0.75rem;
}

.ml-conflicts__answers {
  margin-top: 0.75rem;
}

/* A long answer takes a second line, where the button would be cut at both ends. */
.ml-conflicts__answers .cdx-button {
  max-width: 100%;
  height: auto;
  white-space: normal;
}

.ml-conflicts__hint {
  flex-basis: 100%;
  color: var(--color-subtle, #54595d);
  font-size: 0.875rem;
}

.ml-conflicts .cdx-message {
  margin-bottom: 0.5rem;
}

.ml-conflicts__values dt {
  color: var(--color-subtle, #54595d);
}

.ml-conflicts__values dd {
  margin: 0 0 0.5rem;
  white-space: pre-wrap;
}
</style>
