<script setup lang="ts">
/**
 * The changes before they are saved, and the save. What is listed here is all that the save changes,
 * and the text that is sent is the one that was shown: where anything changes meanwhile, the window
 * is made anew and that is told.
 */
import {
  CdxButton,
  CdxCheckbox,
  CdxDialog,
  CdxMessage,
  CdxProgressBar,
  CdxTextArea,
  CdxToggleSwitch
} from '@wikimedia/codex'
import { computed, ref, shallowRef, useTemplateRef, watch } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import { inLine, reviewOf, titleOf, type FieldChange, type Named, type ReviewItem } from '../state/review.ts'
import { longest, summaryToSend } from '../state/summary.ts'
import type { ListFinding } from '../state/findings.ts'
import type { ListConflict, Meanwhile, SaveOutcome, useList } from '../state/useList.ts'
import { account, compare, type Apis, type DiffLine } from '../wiki/lookups.ts'
import { saversBetween } from '../wiki/pages.ts'
import type { Unmeant } from '../damage.ts'
import ArrivalNote from './ArrivalNote.vue'
import AsText from './AsText.vue'
import { choicesIn } from './columns.ts'
import { useEditor } from './context.ts'
import { labelOf } from '../fields.ts'
import type { Draft } from './drafts.ts'
import { findingText } from './notes.ts'
import { pageNote } from './pageNote.ts'
import PageNote from './PageNote.vue'
import { saversText } from './savers.ts'
import SaversLine from './SaversLine.vue'

const props = defineProps<{
  open: boolean
  list: ReturnType<typeof useList>
  apis: Apis
  config: ListConfig
  title: string
  language: string
  findings: ListFinding[]
  drafts: ReadonlyMap<number, Draft>
  orphans: readonly Draft[]
  numberOf: (key: number) => number
}>()
const emit = defineEmits<{
  close: []
  /** The person goes back to a row. */
  go: [key: number]
  /** The person turns to the clashes, to settle them. */
  settle: []
}>()

const msg = useMessages()
const { address } = useEditor()

const switchKey = 'monument-lists:show-diff'
function remembered(): boolean {
  try {
    return window.localStorage.getItem(switchKey) !== 'off'
  } catch {
    return true
  }
}
const showDiff = ref(remembered())
watch(showDiff, show => {
  try {
    window.localStorage.setItem(switchKey, show ? 'on' : 'off')
  } catch {
    // Without storage the switch is on again next time.
  }
})

/** The summary as the person has typed it; until then the proposed one is shown. */
const typed = ref<string>()
const summary = computed(() => typed.value ?? (props.open ? props.list.summary() : ''))
const added = computed(() =>
  [props.config.summaryTag, props.config.summaryLink].filter(Boolean).join(' ')
)
const cut = computed(
  () => summaryToSend(summary.value, props.config.summaryTag, props.config.summaryLink).cut
)

type Account = 'asking' | { name?: string; anonymous?: boolean }
const who = shallowRef<Account>('asking')
let asks = 0
/** How long the account is waited for before the save goes without its name. */
const accountWait = 8000
async function askAccount(): Promise<void> {
  const ask = ++asks
  who.value = 'asking'
  // Where the wiki does not tell, the save asserts only that somebody is logged in.
  const waiting = setTimeout(() => {
    if (ask === asks) who.value = {}
  }, accountWait)
  const found: Account = await account(props.apis).catch(() => ({}))
  clearTimeout(waiting)
  if (ask !== asks) return
  who.value = found
  const made = result.value
  if (found.name !== undefined && made?.kind === 'refused' && loggedOut.has(made.code)) {
    result.value = undefined
  }
}
const name = computed(() => (who.value === 'asking' ? undefined : who.value.name))
const anonymous = computed(() => who.value !== 'asking' && who.value.anonymous === true)

const items = computed(() => (props.open ? reviewOf(props.list, props.config) : []))
/** What was listed when the save was pressed: after it the changes are on the page. */
const saved = shallowRef<ReviewItem[]>()
const listed = computed(() =>
  saving.value || items.value.length === 0 ? (saved.value ?? items.value) : items.value
)

const stopping = computed(() => props.findings.filter(finding => finding.stops))
/** A finding in words, with the value it speaks of, as at its cell. */
function stopText(finding: ListFinding): string {
  const row = props.list.rows.value.find(one => one.key === finding.row)
  const value = finding.field === undefined ? undefined : row?.values.get(finding.field)
  return findingText(msg, finding, props.numberOf, value)
}
/** The new rows with nothing in them, which a save leaves out. */
const blank = computed(() => [...props.list.blank.value])
const warnings = computed(
  () =>
    props.findings.filter(
      ({ stops, calm, row }) => !stops && !calm && !props.list.blank.value.has(row!)
    ).length
)
const conflicts = computed(() => props.list.conflicts.value)
const unfinished = computed(() =>
  [...props.drafts].filter(([, draft]) => draft.text !== draft.from)
)
const lostTexts = computed(() => props.orphans.filter(draft => draft.text !== draft.from).length)

const revision = computed(() => props.list.revision.value?.id)
/** The text that a save would send. */
const text = computed(() => (props.open ? props.list.diff() : ''))

const result = shallowRef<SaveOutcome>()
/** Those whose edits the wiki merged with the one saved. */
const merged = shallowRef<Meanwhile>()
const moved = computed(() => props.list.away.value?.kind === 'moved')
const saving = ref(false)
const arrival = computed(() => props.list.arrival.value)
/** Whether an edit was sent to the wiki since the window was opened. */
const sentAway = ref(false)
/** Whether the person has said that they looked at the page, where that is asked. */
const looked = ref(false)
const mustLook = computed(
  () => (arrival.value === 'unknown' || arrival.value === 'late') && props.list.count.value > 0
)
/** Whether what is shown is not what was shown before. */
const anew = ref(false)
/** How often the window was opened: what is answered late is not of a later opening. */
let openings = 0
/** What the person has on the screen; only this is sent. */
let shown: { revision: number; text: string } | undefined

watch(
  () => [revision.value, text.value, stopping.value.length, conflicts.value.length] as const,
  ([now, made]) => {
    if (!props.open || saving.value || result.value?.kind === 'saved' || now === undefined) return
    if (shown && (shown.revision !== now || shown.text !== made)) anew.value = true
    shown = { revision: now, text: made }
  },
  // Once it is on the screen.
  { flush: 'post' }
)

watch(
  () => props.open,
  open => {
    if (!open) return
    openings++
    result.value = saved.value = merged.value = undefined
    anew.value = sentAway.value = looked.value = false
    shown = revision.value === undefined ? undefined : { revision: revision.value, text: text.value }
    void askAccount()
  },
  { immediate: true }
)

// What was said of the page holds for that reading of it.
watch([revision, arrival], () => (looked.value = false))

// A save whose answer was lost is found to have arrived when the page is read again.
watch(arrival, now => {
  if (now !== 'arrived') return
  result.value = props.list.outcome.value
  typed.value = undefined
})

type Diff = 'waiting' | 'failed' | DiffLine[]
const difference = shallowRef<Diff>('waiting')
let compared = 0
/** What the difference shown or awaited is of. */
let comparedOf = ''
watch(
  [() => props.open, showDiff, revision, text, saving, () => stopping.value.length],
  async () => {
    if (!props.open) comparedOf = ''
    // While it is saved the difference stays, and a saved page has nothing left to compare.
    if (!props.open || saving.value || result.value?.kind === 'saved') return
    // Refused changes give the text as read.
    if (!showDiff.value || revision.value === undefined || stopping.value.length > 0) return
    const of = JSON.stringify([revision.value, text.value])
    if (of === comparedOf) return
    comparedOf = of
    const ask = ++compared
    difference.value = 'waiting'
    let found: Diff
    try {
      found = await compare(props.apis, revision.value, text.value, props.language)
    } catch {
      found = 'failed'
    }
    if (ask !== compared) return
    difference.value = found
  },
  { immediate: true }
)

const off = computed(
  () =>
    saving.value ||
    props.list.status.value !== 'ready' ||
    props.list.uncertain.value ||
    moved.value ||
    stopping.value.length > 0 ||
    conflicts.value.length > 0 ||
    props.list.count.value === 0 ||
    (mustLook.value && !looked.value) ||
    who.value === 'asking' ||
    anonymous.value
)

async function save(): Promise<void> {
  if (off.value || !shown) return
  const sent = {
    ...shown,
    ...(name.value !== undefined && { account: name.value }),
    ...(looked.value && { looked: true })
  }
  const what = items.value
  anew.value = false
  result.value = undefined
  saved.value = what
  saving.value = true
  const outcome = await props.list.save(summary.value, sent)
  saving.value = false
  result.value = outcome
  sentAway.value ||= ['saved', 'unknown', 'refused', 'stale'].includes(outcome.kind)
  if (outcome.kind === 'saved') typed.value = undefined
  else if (outcome.kind !== 'unknown') saved.value = undefined
  if (outcome.kind === 'changed') anew.value = true
  // What the next save would send is what is on the screen now.
  shown = revision.value === undefined ? undefined : { revision: revision.value, text: text.value }
  if (outcome.kind === 'saved' && outcome.over !== undefined) {
    const opening = openings
    // Without an answer it is told without names.
    const found = await saversBetween(
      props.apis.list,
      props.title,
      sent.revision,
      outcome.over
    ).catch(() => undefined)
    if (opening === openings) merged.value = found
  }
}

/** Not where the one who saved meanwhile was the person, which the note of the arrival tells. */
const stale = computed(() => result.value?.kind === 'stale' && arrival.value !== 'late')
/** Told by names where the page was read anew, and the wiki said who saved it. */
const others = computed(() =>
  stale.value && !props.list.failure.value ? props.list.meanwhile.value : undefined
)
const staleWords = computed(() => {
  if (props.list.failure.value) return msg('review-stale-unread')
  return msg(others.value ? 'review-stale-read' : 'review-stale')
})

/** Why nothing was saved, where the page had it all. */
const unchanged = computed(() => {
  const already = result.value?.kind === 'unchanged' ? result.value.already : undefined
  return msg(already ? `review-already-${already}` : 'review-unchanged')
})

/** What is said aloud of the save; an error says itself. */
const announced = computed(() => {
  if (saving.value) return msg('review-saving')
  if (props.list.uncertain.value) return msg('outcome-unknown')
  const kind = result.value?.kind
  if (kind === 'saved') return msg('review-saved')
  if (kind === 'unchanged') return unchanged.value
  if (kind === 'away') return pageNote(msg, props.list).join(' ')
  if (!stale.value) return ''
  return others.value ? `${saversText(msg, others.value)} ${staleWords.value}` : staleWords.value
})

// The button that was pressed may go with its outcome, and the focus would be nowhere.
const outcomes = useTemplateRef<HTMLElement>('outcomes')
watch(
  [result, arrival],
  () => !saving.value && result.value && outcomes.value?.focus(),
  { flush: 'post' }
)

function close(): void {
  // Closing while the save is on its way would look as if it had not begun.
  if (!saving.value) emit('close')
}

const loggedOut = new Set(['assertuserfailed', 'assertnameduserfailed', 'notloggedin'])
const blocked = new Set(['blocked', 'autoblocked'])
/** Whether the refusal is of who saves, which may be otherwise by now. */
const ofAccount = computed(() => {
  const made = result.value
  return made?.kind === 'refused' && (loggedOut.has(made.code) || blocked.has(made.code))
})
const refusal = computed(() => {
  const made = result.value
  if (made?.kind !== 'refused') return ''
  if (made.code === 'captcha') return msg('review-captcha')
  // A limit of the account's own comes with the wiki's words, a wiki that is busy with none.
  if (made.code === 'ratelimited') return msg(made.message ? 'review-too-often' : 'review-busy')
  // Some refusals come without words: the code is what there is to tell.
  const words = made.message || made.code
  if (loggedOut.has(made.code)) return msg('review-logged-out', words)
  if (blocked.has(made.code)) return msg('review-blocked', words)
  return msg('review-refused', words)
})

const diffLink = computed(() =>
  result.value?.kind === 'saved' ? address(`Special:Diff/${result.value.revision}`) : ''
)

const fieldLabel = (name: string): string => labelOf(props.config, name, props.language)
/** A value as it is told; a choice by its label, with the code that the wikitext gets. */
function value(text: string, field: string): string {
  if (text === '') return msg('review-empty')
  const known = props.config.fields.find(one => one.name === field)
  const choices = known ? choicesIn(known, text, props.language) : []
  const all = known?.several === undefined ? 1 : text.split(known.several.trim()).length
  return choices.length === all
    ? choices.map(({ code, label }) => `${label} (${code})`).join(known?.several ?? '')
    : text
}
const rowName = (row: Named): string => inLine(row) || msg('review-unnamed')
const changedLine = ({ field, from, to }: FieldChange): string =>
  `${value(from, field)} → ${value(to, field)}`

/** Whether the changes cannot be saved as things are, and trying again soon would not help. */
const stuck = computed(() => {
  const made = result.value
  if (props.list.locked.value || props.list.away.value) return true
  return made?.kind === 'refused' && made.code !== 'ratelimited' && !loggedOut.has(made.code)
})
/** A change that waits for an answer, by the values that its row had. */
function clashLines({ change, was }: ListConflict): string[] {
  const row = titleOf(was, props.config) || msg('review-unnamed')
  if (change.kind === 'set') return [row, `${fieldLabel(change.field)}: ${changedLine(change)}`]
  if (change.kind !== 'add') {
    return [`${row} (${msg(change.kind === 'delete' ? 'review-removed' : 'review-moved')})`]
  }
  const values = change.values.filter(([, text]) => text !== '')
  return [
    `${row} (${msg('review-new')})`,
    ...values.map(([field, text]) => `${fieldLabel(field)}: ${value(text, field)}`)
  ]
}
/** All that is not saved as plain text: the list below, what waits and what is not applied. */
const asText = computed(() => {
  if (!stuck.value) return ''
  const lines = (item: ReviewItem): string[] => {
    if (item.kind === 'mend') {
      return [msg('review-mend'), msg('review-before'), item.from, msg('review-after-text'), item.to]
    }
    if (item.kind === 'group') {
      const to = value(item.to, item.field)
      return [
        msg('review-group', fieldLabel(item.field), to, item.rows.length),
        ...item.rows.map(row => `${rowName(row)}: ${value(row.from, item.field)} → ${to}`)
      ]
    }
    const { row, how, fields, from, to, after } = item
    const place = after ? msg('review-after', rowName(after)) : msg('review-first')
    return [
      rowName(row) + (how === 'changed' ? '' : ` (${msg(`review-${how}`)})`),
      ...(how === 'moved' ? [`${msg('review-from-to', from!, to!)} ${place}`] : []),
      ...fields.map(
        one =>
          `${fieldLabel(one.field)}: ${how === 'new' ? value(one.to, one.field) : changedLine(one)}`
      )
    ]
  }
  return [
    ...listed.value.map(lines),
    ...conflicts.value.map(clashLines),
    ...unfinished.value.map(([key, draft]) => [unfinishedName(key), draft.text]),
    ...props.orphans.filter(draft => draft.text !== draft.from).map(draft => [draft.text])
  ]
    .map(part => part.join('\n'))
    .join('\n\n')
})
/** A row whose text is not applied, as the others are told, else by its number. */
function unfinishedName(key: number): string {
  const row = props.list.listed.value.find(one => one.key === key)
  return (row && titleOf(row.values, props.config)) || msg('row-ref', props.numberOf(key))
}
function place(one: Unmeant): string {
  const number = (one.row ?? 0) + 1
  if (one.what === 'held') return msg('review-unmeant-held', one.count ?? 1)
  if (one.what === 'field') return msg('review-unmeant-field', number, fieldLabel(one.field ?? ''))
  if (one.what === 'row') return msg('review-unmeant-row', number)
  return msg(`review-unmeant-${one.what}`)
}

/** Those of the groups that are opened: their rows are drawn only then. */
const unfolded = ref(new Set<number>())
function unfold(at: number, event: Event): void {
  const next = new Set(unfolded.value)
  if ((event.target as HTMLDetailsElement).open) next.add(at)
  else next.delete(at)
  unfolded.value = next
}

/** The row of the conflict on the page as it is now. */
function conflictRow(at: number): Named | undefined {
  const conflict = conflicts.value[at]!
  const row = conflict.row ?? conflict.candidates?.[0]
  const view = props.list.listed.value.find(one => one.row === row && row !== undefined)
  return view && { key: view.key, id: '', name: '' }
}
const wasName = (at: number): string =>
  titleOf(conflicts.value[at]!.was, props.config) || msg('review-unnamed')

const primary = computed(() => {
  if (result.value?.kind === 'saved' || props.list.uncertain.value) return undefined
  return {
    label: msg(saving.value ? 'review-saving' : 'review-save'),
    actionType: 'progressive' as const,
    disabled: off.value
  }
})
const secondary = computed(() => ({
  label: msg(result.value?.kind === 'saved' ? 'close' : 'cancel'),
  disabled: saving.value
}))
</script>

<template>
  <CdxDialog
    class="ml-review"
    :open="open"
    :title="msg('review-title')"
    :use-close-button="!saving"
    :close-button-label="saving ? '' : msg('close')"
    :primary-action="primary"
    :default-action="secondary"
    :lang="language"
    @primary="save"
    @default="close"
    @update:open="close"
  >
    <p class="ml-review__status" role="status">
      {{ announced }}
    </p>
    <CdxProgressBar v-if="saving" :aria-label="msg('review-saving')" />
    <!-- The first that takes the focus: the window opens at its top. -->
    <p v-if="result?.kind !== 'saved'" class="ml-review__count" tabindex="0">
      {{ msg('changes', list.count.value) }}
    </p>

    <div ref="outcomes" class="ml-review__outcomes" tabindex="-1">
      <CdxMessage v-if="result?.kind === 'saved'" type="success" class="ml-review__outcome">
        <p>{{ msg('review-saved') }}</p>
        <template v-if="result.over !== undefined">
          <SaversLine v-if="merged" :meanwhile="merged" />
          <p>{{ msg(merged ? 'review-merged-by' : 'review-merged') }}</p>
        </template>
        <p v-if="result.untagged">{{ msg('review-untagged') }}</p>
        <p>
          <a :href="diffLink" target="_blank" rel="noopener">{{ msg('review-saved-link') }}</a>
        </p>
      </CdxMessage>
      <CdxMessage v-if="result?.kind === 'unchanged'" type="notice" class="ml-review__outcome">
        {{ unchanged }}
      </CdxMessage>
      <CdxMessage v-if="result?.kind === 'unmeant'" type="error" class="ml-review__outcome">
        <p>{{ msg('review-unmeant') }}</p>
        <ul>
          <li v-for="(one, at) in result.places" :key="at">{{ place(one) }}</li>
        </ul>
      </CdxMessage>
      <CdxMessage v-if="stale" type="warning" class="ml-review__outcome">
        <SaversLine v-if="others" :meanwhile="others" />
        <p>{{ staleWords }}</p>
      </CdxMessage>
      <CdxMessage v-if="refusal" type="error" class="ml-review__outcome">
        <p>{{ refusal }}</p>
        <CdxButton v-if="ofAccount" @click="askAccount">
          {{ msg('review-check-again') }}
        </CdxButton>
      </CdxMessage>
      <PageNote :list="list" class="ml-review__outcome" />
      <AsText v-if="asText" :text="asText" :lang="config.lang" />
      <ArrivalNote
        v-if="result?.kind !== 'saved'"
        class="ml-review__outcome"
        :arrival="arrival"
        :beyond="list.beyond.value"
        :title="title"
        @read="list.reload"
      />
      <template v-if="!saving">
        <template v-if="list.status.value === 'loading'">
          <CdxProgressBar :aria-label="msg('loading')" />
          <p>{{ msg('loading') }}</p>
        </template>
        <CdxMessage v-else-if="list.failure.value" type="error" class="ml-review__unread">
          <p>{{ msg('load-failed', list.failure.value.code ?? msg('no-answer')) }}</p>
          <CdxButton v-if="!list.uncertain.value" @click="list.reload">
            {{ msg('try-again') }}
          </CdxButton>
        </CdxMessage>
      </template>
      <CdxMessage v-if="result?.kind === 'failed'" type="error" class="ml-review__outcome">
        {{ msg('review-failed', result.code ?? msg('no-answer')) }}
      </CdxMessage>
      <CdxMessage v-if="anew" type="warning" class="ml-review__anew">
        {{ msg(sentAway || arrival ? 'review-changed' : 'review-anew') }}
      </CdxMessage>
    </div>

    <template v-if="result?.kind !== 'saved'">
      <CdxMessage v-if="anonymous" type="error">
        <p>{{ msg('review-anonymous') }}</p>
        <CdxButton @click="askAccount">{{ msg('review-check-again') }}</CdxButton>
      </CdxMessage>
      <CdxMessage v-if="conflicts.length" type="error" class="ml-review__conflicts">
        <p>{{ msg('review-conflicts', conflicts.length) }}</p>
        <CdxButton class="ml-review__settle" :disabled="list.status.value !== 'ready'" @click="emit('settle')">
          {{ msg('conflicts-open') }}
        </CdxButton>
        <ul>
          <li v-for="(_, at) in conflicts" :key="at">
            {{ wasName(at) }}
            <CdxButton
              v-if="conflictRow(at)"
              weight="quiet"
              action="progressive"
              @click="emit('go', conflictRow(at)!.key!)"
            >
              {{ msg('review-go') }}
            </CdxButton>
          </li>
        </ul>
      </CdxMessage>
      <CdxMessage v-if="stopping.length" type="error" class="ml-review__stops">
        <p>{{ msg('review-stops', stopping.length) }}</p>
        <ul>
          <li v-for="(finding, at) in stopping" :key="at">
            {{ stopText(finding) }}
            <CdxButton
              v-if="finding.row !== undefined"
              weight="quiet"
              action="progressive"
              @click="emit('go', finding.row)"
            >
              {{ msg('review-go') }}
            </CdxButton>
          </li>
        </ul>
      </CdxMessage>
      <CdxMessage v-if="unfinished.length || lostTexts" type="warning" class="ml-review__unfinished">
        <p>{{ msg('review-unfinished', unfinished.length + lostTexts) }}</p>
        <ul>
          <li v-for="[key] in unfinished" :key="key">
            {{ unfinishedName(key) }}
            <CdxButton weight="quiet" action="progressive" @click="emit('go', key)">
              {{ msg('review-go') }}
            </CdxButton>
          </li>
          <li v-if="lostTexts">{{ msg('review-unfinished-lost', lostTexts) }}</li>
        </ul>
      </CdxMessage>
      <CdxMessage v-if="blank.length" class="ml-review__blank">
        <p>{{ msg('review-blank', blank.length) }}</p>
        <ul>
          <li v-for="key in blank" :key="key">
            {{ msg('row-ref', numberOf(key)) }}
            <CdxButton weight="quiet" action="progressive" @click="emit('go', key)">
              {{ msg('review-go') }}
            </CdxButton>
          </li>
        </ul>
      </CdxMessage>
      <p v-if="warnings" class="ml-review__warnings">{{ msg('review-warnings', warnings) }}</p>
    </template>

    <p v-if="listed.length === 0" class="ml-review__none">{{ msg('review-nothing') }}</p>
    <ul v-else class="ml-review__changes">
      <li v-for="(item, at) in listed" :key="at" class="ml-review__item">
        <template v-if="item.kind === 'row'">
          <p class="ml-review__row">
            <b>{{ rowName(item.row) }}</b>
            <span v-if="item.how !== 'changed'" class="ml-review__how">
              {{ msg(`review-${item.how}`) }}
            </span>
          </p>
          <p v-if="item.how === 'moved'" class="ml-review__move">
            {{ msg('review-from-to', item.from!, item.to!) }}
            {{ item.after ? msg('review-after', rowName(item.after)) : msg('review-first') }}
          </p>
          <dl v-if="item.fields.length">
            <template v-for="change in item.fields" :key="change.field">
              <dt>{{ fieldLabel(change.field) }}</dt>
              <dd :lang="config.lang">
                {{ item.how === 'new' ? value(change.to, change.field) : changedLine(change) }}
              </dd>
            </template>
          </dl>
        </template>
        <details v-else-if="item.kind === 'group'" @toggle="unfold(at, $event)">
          <summary>
            <b>{{ msg('review-group', fieldLabel(item.field), value(item.to, item.field), item.rows.length) }}</b>
          </summary>
          <ul v-if="unfolded.has(at)">
            <li v-for="row in item.rows" :key="row.key">
              {{ rowName(row) }}: <span :lang="config.lang">{{ value(row.from, item.field) }}</span>
            </li>
          </ul>
        </details>
        <template v-else>
          <p class="ml-review__row">
            <b>{{ msg('review-mend') }}</b>
            {{ item.rows.map(rowName).join('; ') }}
          </p>
          <p class="ml-review__label">{{ msg('review-before') }}</p>
          <pre class="ml-review__removed" :lang="config.lang">{{ item.from }}</pre>
          <p class="ml-review__label">{{ msg('review-after-text') }}</p>
          <pre class="ml-review__added" :lang="config.lang">{{ item.to }}</pre>
        </template>
      </li>
    </ul>

    <template v-if="result?.kind !== 'saved'">
      <!-- With a page that was deleted the wiki compares nothing. -->
      <template v-if="list.away.value?.kind !== 'deleted'">
        <CdxToggleSwitch v-model="showDiff" class="ml-review__switch">
          {{ msg('review-show-diff') }}
        </CdxToggleSwitch>
        <div v-if="showDiff && stopping.length === 0" class="ml-review__diff">
          <template v-if="difference === 'waiting'">
            <CdxProgressBar :aria-label="msg('review-diff-waiting')" />
            <p>{{ msg('review-diff-waiting') }}</p>
          </template>
          <CdxMessage v-else-if="difference === 'failed'" type="warning">
            {{ msg('review-diff-failed') }}
          </CdxMessage>
          <p v-else-if="difference.length === 0">{{ msg('review-diff-none') }}</p>
          <div v-else class="ml-review__lines" :lang="config.lang">
            <template v-for="(line, at) in difference" :key="at">
              <p v-if="line.kind === 'place'" class="ml-review__place" :lang="language">
                {{ line.text }}
              </p>
              <div v-else class="ml-review__line" :class="`ml-review__line--${line.kind}`">
                <span class="ml-review__sign" aria-hidden="true">{{
                  line.kind === 'removed' ? '−' : line.kind === 'added' ? '+' : ''
                }}</span>
                <span v-if="line.kind !== 'context'" class="ml-hidden">{{
                  msg(`review-line-${line.kind}`)
                }}</span>
                <span class="ml-review__text"
                  ><template v-for="(part, n) in line.parts" :key="n"
                    ><mark v-if="part.changed">{{ part.text }}</mark
                    ><template v-else>{{ part.text }}</template></template
                  ></span
                >
              </div>
            </template>
          </div>
        </div>
      </template>

      <label class="ml-review__summary">
        <span>{{ msg('review-summary') }}</span>
        <CdxTextArea
          :model-value="summary"
          autosize
          :disabled="saving"
          @update:model-value="typed = String($event)"
        />
      </label>
      <p v-if="added" class="ml-review__added-to">{{ msg('review-summary-adds', added) }}</p>
      <p v-if="cut" class="ml-review__cut">{{ msg('review-summary-cut', longest) }}</p>
      <p v-if="name" class="ml-review__as">{{ msg('review-as', name) }}</p>
      <p v-if="who === 'asking'" class="ml-review__as">{{ msg('review-asking-account') }}</p>
      <CdxCheckbox v-if="mustLook" v-model="looked" class="ml-review__looked">
        {{ msg(arrival === 'late' ? 'review-looked-late' : 'review-looked-unknown') }}
      </CdxCheckbox>
    </template>
  </CdxDialog>
</template>

<style>
@media (min-width: 640px) {
  .ml-review.cdx-dialog {
    max-width: 56rem;
  }
}

@media (max-width: 40rem) {
  .ml-review.cdx-dialog {
    width: 100vw;
    height: 100vh;
    height: 100dvh;
    max-height: none;
    border: 0;
  }
}

.ml-review .cdx-dialog__body {
  overflow-wrap: anywhere;
}

/* The browser's own blue cannot be read on a dark ground. */
.ml-review a {
  color: var(--color-progressive, #36c);
}

.ml-review .ml-review__status {
  position: absolute;
  overflow: hidden;
  width: 1px;
  height: 1px;
  clip-path: inset(50%);
  white-space: nowrap;
}

.ml-review .cdx-message {
  margin-bottom: 0.5rem;
}

.ml-review .cdx-message p {
  margin: 0 0 0.5rem;
}

.ml-review .ml-review__count {
  margin: 0 0 0.5rem;
  color: var(--color-subtle, #54595d);
}

.ml-review .ml-review__changes {
  margin: 0 0 1rem;
  padding: 0;
  list-style: none;
}

.ml-review .ml-review__item {
  padding: 0.5rem 0;
  border-bottom: 1px solid var(--border-color-subtle, #c8ccd1);
}

.ml-review .ml-review__item p {
  margin: 0;
}

.ml-review .ml-review__how {
  margin-left: 0.5rem;
  color: var(--color-subtle, #54595d);
}

.ml-review dl {
  display: grid;
  grid-template-columns: minmax(6rem, max-content) minmax(0, 1fr);
  gap: 0 0.75rem;
  margin: 0.25rem 0 0;
}

.ml-review dt {
  color: var(--color-subtle, #54595d);
}

.ml-review dd {
  margin: 0;
  white-space: pre-wrap;
}

.ml-review pre,
.ml-review .ml-review__lines {
  margin: 0.25rem 0;
  padding: 0.25rem;
  font-family: monospace;
  font-size: 0.8125rem;
  white-space: pre-wrap;
}

.ml-review .ml-review__removed,
.ml-review .ml-review__line--removed {
  background-color: var(--background-color-destructive-subtle, #ffe9e5);
}

.ml-review .ml-review__added,
.ml-review .ml-review__line--added {
  background-color: var(--background-color-success-subtle, #dff2eb);
}

.ml-review .ml-review__line {
  display: grid;
  grid-template-columns: 1.25rem minmax(0, 1fr);
}

.ml-review .ml-review__line mark {
  color: inherit;
  background-color: var(--background-color-progressive-subtle--hover, #d9e2ff);
  font-weight: 700;
}

.ml-review .ml-review__place {
  margin: 0.5rem 0 0.25rem;
  font-weight: 700;
}

.ml-review .ml-review__summary {
  display: block;
  margin-top: 0.75rem;
}

.ml-review .ml-review__added-to,
.ml-review .ml-review__cut,
.ml-review .ml-review__as {
  margin: 0.25rem 0 0;
  color: var(--color-subtle, #54595d);
  font-size: 0.875rem;
}

.ml-review .ml-review__looked {
  margin-top: 0.75rem;
  font-weight: 700;
}

.ml-review .ml-review__switch {
  margin-top: 0.5rem;
}
</style>
