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
  CdxToggleButton
} from '@wikimedia/codex'
import { cdxIconClose, cdxIconUndo } from '@wikimedia/codex-icons'
import { computed, nextTick, provide, ref, shallowRef, useTemplateRef } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { messagesIn, messagesKey } from '../i18n/messages.ts'
import {
  useList,
  type Offer,
  type Partly,
  type Rewritten,
  type RowView
} from '../state/useList.ts'
import type { Apis } from '../wiki/lookups.ts'
import type { Change } from '../wikitext/change.ts'
import type { Span } from '../wikitext/page.ts'
import { fixLabel } from './broken.ts'
import { labelIn } from './columns.ts'
import ListTable from './ListTable.vue'
import { findingText } from './notes.ts'
import SafeFixes from './SafeFixes.vue'

const props = defineProps<{
  apis: Apis
  config: ListConfig
  title: string
  language: string
}>()
const emit = defineEmits<{
  close: []
  /** The person turns to a row's wikitext, at a piece of the page where one is known. */
  mend: [key: number, span?: Span]
}>()
defineSlots<{
  /** The way to the review of the changes, in the place of the button that does nothing yet. */
  review?(props: { list: ReturnType<typeof useList> }): unknown
  /** The form of the row whose number was chosen. */
  'row-form'?(props: {
    list: ReturnType<typeof useList>
    row: number
    close: () => void
  }): unknown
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

const list = useList(props.apis, props.config, props.title, browserStorage())
const {
  rows,
  tables,
  findings,
  conflicts,
  count,
  lost,
  status,
  revision,
  failure,
  uncertain,
  arrivalUnknown,
  storageFailed,
  versionsUnused,
  canUndo
} = list

const query = ref('')
const onlyProblems = ref(false)
const allFields = ref(false)
const opened = shallowRef<number>()

const troubled = computed(() => new Set(findings.value.map(finding => finding.row)))
const filtering = computed(() => query.value.trim() !== '' || onlyProblems.value)

/** Every row is shown again. */
function reveal(): void {
  query.value = ''
  onlyProblems.value = false
}

function holds(row: RowView, sought: string): boolean {
  const values = [...row.values.values()]
  if (row.problem) values.push(list.wikitext(row.row!))
  return values.some(value => value.toLocaleLowerCase().includes(sought))
}

// A row stays in sight once shown, though an edit leaves it matching no more, until what is asked
// for changes: it would else vanish from under the person who mends it.
let kept = { asked: '', keys: new Set<number>() }
const shown = computed(() => {
  if (!filtering.value) {
    kept = { asked: '', keys: new Set() }
    return rows.value
  }
  const sought = query.value.trim().toLocaleLowerCase()
  const asked = JSON.stringify([sought, onlyProblems.value])
  if (kept.asked !== asked) kept = { asked, keys: new Set() }
  return rows.value.filter(row => {
    if (!kept.keys.has(row.key)) {
      if (sought !== '' && !holds(row, sought)) return false
      if (onlyProblems.value && !row.problem && !troubled.value.has(row.key)) return false
      kept.keys.add(row.key)
    }
    return true
  })
})

const readonly = computed(() => status.value !== 'ready' || uncertain.value)
const failed = computed(() => failure.value?.code ?? msg('no-answer'))
const pageFindings = computed(() => findings.value.filter(finding => finding.row === undefined))

const table = useTemplateRef<InstanceType<typeof ListTable>>('table')

/** Said aloud only, where the toolbar shows nothing: that no change is left. */
const undone = ref('')

async function undo(): Promise<void> {
  list.undo()
  undone.value = count.value ? '' : msg('changes', 0)
  await nextTick()
  // With nothing left to undo the button takes no focus, and the focus would be nowhere.
  if (!canUndo.value) table.value?.refocus()
}

/** Why the last fix, or the person's wikitext, was not made, or what of many was left. */
const refused = shallowRef<Exclude<Rewritten | Partly, 'done'>>()

const refusal = computed((): string => {
  const told = refused.value
  // A question is asked in a dialog, not told here.
  if (told === undefined) return ''
  if (typeof told === 'string') return msg(told === 'conflicts' ? 'fix-wait' : 'fix-gone')
  if (told.kind === 'left') {
    const numbers = new Map(rows.value.map((row, i) => [row.key, i + 1]))
    const places = told.offers.map(({ key, field, sign, fix }) => {
      const number = numbers.get(key) ?? 0
      const what = fixLabel(msg, sign, fix)
      if (field === undefined) return msg('fix-safe-row', number, what)
      const found = props.config.fields.find(one => one.name === field)
      return msg('fix-safe-item', number, found ? labelIn(found.label, props.language, field) : field, what)
    })
    return msg('fix-left', places.join('; '))
  }
  if (told.kind === 'splits') return ''
  if (told.kind === 'held') return msg('rewrite-held', told.count)
  return told.rows.length > 0
    ? msg('rewrite-harms', told.rows.length, told.rows.join(', '))
    : msg('rewrite-around')
})

async function made(applied: Rewritten | Partly): Promise<void> {
  refused.value = applied === 'done' ? undefined : applied
  await nextTick()
  keepFocus()
}

// The button that was pressed goes with its fault, and a dialog gives the focus back to what is
// gone: asked again once those have had their turn.
function keepFocus(): void {
  setTimeout(() => {
    const held = document.activeElement
    if (held === null || held === document.body || !held.isConnected) table.value?.refocus()
  }, 300)
}

function commit(key: number, field: string, value: string): void {
  list.set(key, field, value)
  keepFocus()
}

const apply = (offers: Offer[]) => made(list.apply(offers))
/** The person's text that waits to be agreed to. */
const asked = shallowRef<{ key: number; text: string; done: () => void; count: number }>()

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
  return shown.value.length ? msg('found', shown.value.length) : msg('no-rows-match')
})

/** A change kept in the browser that cannot be put on the page, in words. */
function told(change: Change): string {
  const label = (name: string): string => {
    const field = props.config.fields.find(one => one.name === name)
    return field ? labelIn(field.label, props.language, name) : name
  }
  if (change.kind === 'add') {
    const filled = change.values.filter(([, value]) => value !== '')
    return msg('stored-add', filled.map(([name, value]) => `${label(name)}: ${value}`).join('; '))
  }
  const number = change.row + 1
  if (change.kind === 'set') {
    return msg('stored-set', number, label(change.field), change.from, change.to)
  }
  return msg(`stored-${change.kind}`, number)
}

async function dropStored(): Promise<void> {
  list.drop()
  await list.reload()
}
</script>

<template>
  <div class="ml-editor" :lang="language">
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
      <slot name="review" :list="list">
        <CdxButton action="progressive" weight="primary" disabled>{{ msg('review') }}</CdxButton>
      </slot>
      <CdxButton weight="quiet" :aria-label="msg('close')" @click="emit('close')">
        <CdxIcon :icon="cdxIconClose" />
      </CdxButton>
    </header>

    <CdxMessage v-if="failure?.stored" type="error">
      <p>{{ msg('stored-unreadable') }}</p>
      <ul>
        <li v-for="(change, at) in failure.stored.changes" :key="at">{{ told(change) }}</li>
        <li v-for="(mend, at) in failure.stored.mends" :key="`mend ${at}`">
          {{ msg('stored-mend', mend.from, mend.to) }}
        </li>
      </ul>
      <CdxButton action="destructive" @click="dropStored">{{ msg('stored-drop') }}</CdxButton>
    </CdxMessage>
    <CdxMessage v-else-if="failure" type="error">
      <p>{{ msg('load-failed', failed) }}</p>
      <CdxButton @click="list.reload">{{ msg('try-again') }}</CdxButton>
    </CdxMessage>
    <CdxMessage v-if="uncertain" type="warning">
      <p>{{ msg('outcome-unknown') }}</p>
      <CdxButton @click="list.reload">{{ msg('read-again') }}</CdxButton>
    </CdxMessage>
    <CdxMessage v-if="conflicts.length" type="warning">
      {{ msg('conflicts', conflicts.length) }}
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
    <CdxMessage v-if="arrivalUnknown" type="warning">{{ msg('arrival-unknown') }}</CdxMessage>
    <CdxMessage v-if="versionsUnused" type="warning">{{ msg('versions-unused') }}</CdxMessage>
    <CdxMessage v-if="storageFailed" type="warning">{{ msg('storage-failed') }}</CdxMessage>
    <CdxMessage v-for="(finding, at) in pageFindings" :key="at" type="error">
      {{ findingText(msg, finding, () => 0) }}
    </CdxMessage>

    <div v-if="status === 'loading'" class="ml-loading">
      <CdxProgressBar :aria-label="msg('loading')" />
      <p>{{ msg('loading') }}</p>
    </div>
    <template v-if="revision">
      <p v-if="rows.length === 0" class="ml-empty">{{ msg('no-rows') }}</p>
      <p v-else-if="shown.length === 0" class="ml-empty">{{ msg('no-rows-match') }}</p>
      <ListTable
        ref="table"
        v-show="shown.length"
        :rows="rows"
        :shown="shown"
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
        @apply="apply"
        @mend="(key: number, span?: Span) => emit('mend', key, span)"
        @rewrite="rewrite"
        @reveal="reveal"
        @commit="commit"
        @open="opened = $event"
      />
      <slot
        v-if="opened !== undefined"
        name="row-form"
        :list="list"
        :row="opened"
        :close="() => (opened = undefined)"
      />
    </template>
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

/* The icon alone on a narrow screen; the button keeps its name. */
@media (max-width: 640px) {
  .ml-editor .ml-bar__word {
    display: none;
  }
}

.ml-editor .ml-lost textarea {
  display: block;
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
