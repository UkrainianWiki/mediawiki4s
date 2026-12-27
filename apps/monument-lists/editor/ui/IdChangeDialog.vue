<script setup lang="ts">
/**
 * The photos of a monument whose id was changed in the saved list: whose each may be, the choice of
 * the person, and the edits of the pages chosen. These are pages other than the list, some on
 * another wiki, so the window says which and how many before its button, and who edits them.
 */
import {
  CdxButton,
  CdxDialog,
  CdxMessage,
  CdxProgressBar,
  CdxTextInput
} from '@wikimedia/codex'
import { computed, nextTick, ref, shallowRef, useId, useTemplateRef, watch } from 'vue'

import { shownText } from '../checks.ts'
import { nameFieldOf } from '../fields.ts'
import { useMessages, type MessageKey } from '../i18n/messages.ts'
import { pagesIn, taskOf, type Found, type IdChange, type Task, type useIdChange } from '../state/useIdChange.ts'
import { WikiError } from '../wiki/api.ts'
import { plainTitle, type Grouped, type Use } from '../wiki/uses.ts'
import { useEditor } from './context.ts'
import TickBox from './TickBox.vue'

const props = defineProps<{
  open: boolean
  photos: ReturnType<typeof useIdChange>
  /** The change to be looked at; none where only what is left is shown. */
  change?: IdChange
  /** The rows of the list as it is saved. */
  rows: readonly { values: ReadonlyMap<string, string> }[]
  language: string
}>()
const emit = defineEmits<{ close: [] }>()
const msg = useMessages()
const { address, config } = useEditor()
const { changes, left, withdrawn, running, done, passed, halt, storageFailed } = props.photos

const commonsPage = (title: string): string =>
  `https://commons.wikimedia.org/wiki/${encodeURIComponent(title.replaceAll(' ', '_'))}`
const linkOf = ({ wiki, title }: Pick<Use, 'wiki' | 'title'>): string =>
  wiki === 'commons' ? commonsPage(title) : address(title)
const wikiName = (wiki: Task['wiki']): string => (wiki === 'commons' ? msg('photos-commons') : config.wiki)
const keyOf = ({ wiki, page }: Pick<Use, 'wiki' | 'page'>): string => `${wiki} ${page}`

const found = shallowRef<Found>()
const failure = ref<string>()
/** The list was saved again since the window was opened, with another id for these photos. */
const outdated = ref(false)
const ticked = ref(new Set<string>())
/** The ids given in place of the row's, by page, as typed; a field stands for each. */
const others = ref(new Map<string, string>())
/** The pages that were ticked by an id being typed, and not by the person: only such a tick goes with the id. */
const byTyping = new Set<string>()
const who = shallowRef<Awaited<ReturnType<typeof props.photos.who>>>()
let asks = 0

async function ask(): Promise<void> {
  const run = ++asks
  who.value = undefined
  const answer = await props.photos.who()
  if (run === asks) who.value = answer
}

let looks = 0
/** Whether the photos were looked for since the window was opened or what was left was dropped. */
let looked = false
/** What was found belongs to one opening: the next may be of another change. */
function reset(): void {
  looks++
  looked = false
  found.value = failure.value = undefined
  ticked.value = new Set()
  others.value = new Map()
  byTyping.clear()
}
async function look(): Promise<void> {
  const { change } = props
  reset()
  if (!change) return
  looked = true
  outdated.value = !changes.value.some(({ from, to }) => from === change.from && to === change.to)
  if (outdated.value) return
  const run = looks
  try {
    const answer = await props.photos.look(change)
    if (run !== looks) return
    found.value = answer
    if (!answer.untold && !answer.many) {
      const likely = answer.uses.filter(({ group }) => group === 'likely')
      ticked.value = new Set(likely.map(({ use }) => keyOf(use)))
    }
  } catch (error) {
    if (run === looks) failure.value = error instanceof WikiError ? error.code : msg('no-answer')
  }
}

/** Whether the edits are shown, and not the choice. */
const working = computed(
  () =>
    running.value !== undefined ||
    left.value.length > 0 ||
    done.value.length + passed.value.length > 0
)
const stopping = ref(false)
watch(
  () => props.open,
  open => {
    reset()
    if (!open) return
    props.photos.clear()
    stopping.value = false
    void ask()
    // What is left goes first: the choice is made once that is done or left as it is.
    if (left.value.length === 0) void look()
  },
  { immediate: true }
)
// What was left may be dropped here or in another tab.
watch(working, on => {
  if (on || !props.open || looked) return
  if (props.change) void look()
  else close()
})

/** How many pages were taken out, told until the window is closed, though another tab has told it too. */
const taken = ref(0)
watch(
  [() => props.open, withdrawn],
  ([open, count], [was]) => {
    if (open) taken.value = was ? Math.max(taken.value, count) : count
  },
  { immediate: true }
)

const oldId = computed(() => props.change?.from ?? '')
const newId = computed(() => props.change?.to)
const editable = computed(() => newId.value !== undefined && found.value?.many === false)
const order: Grouped[] = ['likely', 'unknown', 'against', 'has-new']
const groups = computed(() =>
  order.flatMap(group => {
    const uses = found.value?.uses.filter(one => one.group === group) ?? []
    const label = msg(`photos-group-${group}`, uses.length, newId.value ?? '')
    const count = uses.filter(({ use }) => ticked.value.has(keyOf(use))).length
    return uses.length > 0 ? [{ group, uses, label, count }] : []
  })
)

function tick(uses: readonly Use[], on: boolean): void {
  const next = new Set(ticked.value)
  for (const use of uses) {
    byTyping.delete(keyOf(use))
    if (on) next.add(keyOf(use))
    else next.delete(keyOf(use))
  }
  ticked.value = next
}

/** The ids of the list's rows, to choose from. */
const known = computed(() => {
  const [field] = config.idFields
  const named = nameFieldOf(config)
  const all = props.rows.map(({ values }) => ({
    id: shownText(values.get(field!) ?? ''),
    name: named === undefined ? '' : shownText(values.get(named) ?? '')
  }))
  return all.filter(({ id }) => id !== '' && id !== oldId.value)
})
const knownList = useId()
const shape = config.idPattern === undefined ? undefined : new RegExp(config.idPattern)
/** The id that a page is to get: none while what is typed for it is no id. */
function idFor(use: Use): string | undefined {
  const typed = others.value.get(keyOf(use))?.trim()
  if (!typed) return newId.value
  return typed !== oldId.value && (shape?.test(typed) ?? !/[{}|<>[\]]/.test(typed)) ? typed : undefined
}
async function other(use: Use, event: Event): Promise<void> {
  const item = (event.currentTarget as HTMLElement).closest('li')
  others.value = new Map(others.value).set(keyOf(use), '')
  await nextTick()
  item?.querySelector<HTMLElement>('.ml-photos__other input')?.focus()
}
async function give(use: Use, id: string | number): Promise<void> {
  const key = keyOf(use)
  others.value = new Map(others.value).set(key, String(id))
  if (String(id).trim() === '') {
    // The page would else get the row's new id, which nobody chose for it.
    if (byTyping.has(key)) tick([use], false)
  } else if (!ticked.value.has(key)) {
    tick([use], true)
    byTyping.add(key)
  }
  if (idFor(use) !== undefined) return
  // What is wrong with the id is said under its field, which may be the last that is in sight.
  await nextTick()
  document.querySelector('.ml-photos__other [role="alert"]')?.scrollIntoView?.({ block: 'nearest' })
}

function distance(metres: number): string {
  const number = (value: number, digits: number): string =>
    value.toLocaleString(props.language, { maximumFractionDigits: digits })
  if (metres < 1000) return msg('photos-metres', number(Math.max(10, Math.round(metres / 10) * 10), 0))
  return msg('photos-kilometres', number(metres / 1000, metres < 10000 ? 1 : 0))
}
function where({ metres }: Found['uses'][number]): string {
  if (metres === undefined) return ''
  if (found.value!.by !== 'border') return msg('photos-far-point', distance(metres))
  return metres === 0 ? msg('photos-inside') : msg('photos-far-border', distance(metres))
}
const shownCategories = 4
function categories({ categories: all }: Use): string {
  const names = all.slice(0, shownCategories).map(plainTitle).join('; ')
  const more = all.length - shownCategories
  return more > 0 ? msg('photos-categories-more', names, more) : msg('photos-categories', names)
}

const chosen = computed(() =>
  (found.value?.uses ?? []).filter(({ use }) => ticked.value.has(keyOf(use))).map(({ use }) => use)
)
const unfit = computed(() => chosen.value.some(use => idFor(use) === undefined))
const counted = computed(() => {
  const all: readonly Pick<Use, 'wiki' | 'page'>[] = working.value ? left.value : chosen.value
  const on = (wiki: Task['wiki']): number => pagesIn(all.filter(one => one.wiki === wiki))
  const [commons, list] = [on('commons'), on('list')]
  const parts = [
    commons ? msg('photos-on-commons', commons) : '',
    list ? msg('photos-on-list', list, config.wiki) : ''
  ]
  return all.length
    ? msg('photos-count', pagesIn(all), parts.filter(Boolean).join(', '))
    : msg('photos-count-none')
})

/** The wikis that are to be edited, or that there is anything of to choose. */
const wikis = computed(() => {
  const all = working.value ? left.value : (found.value?.uses.map(({ use }) => use) ?? [])
  return (['commons', 'list'] as const).filter(wiki => all.some(one => one.wiki === wiki))
})
/** What keeps the person from editing a wiki, in words. */
function barred(wiki: Task['wiki']): string | undefined {
  const answer = who.value
  if (!answer) return undefined
  const own = answer[wiki]
  if (own.name === undefined) {
    return msg(own.why === 'anonymous' ? 'photos-anonymous' : 'photos-account-failed', wikiName(wiki))
  }
  return answer.as !== undefined && own.name !== answer.as
    ? msg('photos-other-account', wikiName(wiki), own.name, answer.as)
    : undefined
}
const bars = computed(() =>
  editable.value || working.value ? wikis.value.flatMap(wiki => barred(wiki) ?? []) : []
)
const ready = computed(() => {
  const on = new Set((working.value ? left.value : chosen.value).map(({ wiki }) => wiki))
  return who.value !== undefined && [...on].every(wiki => barred(wiki) === undefined)
})

/** Too many pages to edit, or none to edit them for: their titles as links, by the wiki. */
const asList = computed(() =>
  (found.value?.uses ?? [])
    .map(({ use }) => `${use.wiki === 'commons' ? '' : `${config.wiki} `}[[:${use.title}]]`)
    .join('\n')
)
const valueOf = (id: string): string => `${config.wikidataPrefix ?? ''}${id}`

const total = computed(() => done.value.length + passed.value.length + left.value.length)
const settled = computed(() => done.value.length + passed.value.length)
const outcomes = useTemplateRef<HTMLElement>('outcomes')
const now = computed(() => {
  if (stopping.value) return msg('photos-stopping')
  const at = running.value
  return at === undefined || at === 'waiting' ? msg('photos-waiting') : msg('photos-now', at.title)
})

async function run(tasks: Task[] = [], change?: IdChange): Promise<void> {
  stopping.value = false
  await props.photos.run(tasks, change)
  stopping.value = false
  void ask()
  await nextTick()
  outcomes.value?.focus()
}
const start = (): Promise<void> =>
  run(chosen.value.map(use => taskOf(use, oldId.value, idFor(use)!)), props.change)
function stop(): void {
  stopping.value = true
  props.photos.stop()
}
function forget(): void {
  props.photos.forget()
  outcomes.value?.focus()
  if (done.value.length + passed.value.length === 0) looked = false
}

/** Closing ends the edits too: what is left is kept, and offered in the editor. */
function close(): void {
  if (running.value) stop()
  // Nothing more is to be offered of an id that no page has.
  const { change } = props
  if (change && found.value && left.value.length === 0) {
    const { uses, items, unasked } = found.value
    const isDone = ({ use }: Found['uses'][number]): boolean =>
      done.value.some(({ task }) => task.from === change.from && keyOf(task) === keyOf(use))
    const over = uses.length > 0 ? uses.every(isDone) : items.length === 0 && !unasked.includes('items')
    if (over) props.photos.dismiss(change)
  }
  props.photos.told()
  emit('close')
}

const primary = computed(() => {
  if (running.value) return undefined
  const label = working.value
    ? left.value.length > 0 && msg('photos-go-on')
    : editable.value && msg('photos-change', chosen.value.length)
  if (!label) return undefined
  const none = !working.value && (chosen.value.length === 0 || unfit.value)
  return { label, actionType: 'progressive' as const, disabled: none || !ready.value }
})
const secondary = computed(() =>
  running.value
    ? { label: msg('photos-stop'), disabled: stopping.value }
    : { label: msg('close') }
)
const act = (): void => (running.value ? stop() : close())
const whyText = ({ why, message }: (typeof passed.value)[number]): string =>
  msg(`photos-why-${why}` as MessageKey, message ?? '')
const copy = (text: string): void => void navigator.clipboard?.writeText(text).catch(() => {})
</script>

<template>
  <CdxDialog
    class="ml-photos"
    :open="open"
    :title="change && !(working && left.length) ? msg('photos-title', oldId) : msg('photos-title-left')"
    use-close-button
    :close-button-label="msg('close')"
    :primary-action="primary"
    :default-action="secondary"
    :lang="language"
    @primary="working ? run() : start()"
    @default="act"
    @update:open="close"
  >
    <CdxMessage v-if="taken" class="ml-photos__taken" type="warning">{{ msg('photos-withdrawn', taken) }}</CdxMessage>
    <template v-if="working">
      <div v-if="running" class="ml-photos__running">
        <p role="status">{{ msg('photos-progress', settled, total) }}</p>
        <CdxProgressBar :aria-label="msg('photos-progress', settled, total)" />
        <p>{{ now }}</p>
      </div>
      <div ref="outcomes" class="ml-photos__outcomes" tabindex="-1">
        <CdxMessage v-if="halt && !running" :type="halt === 'stopped' ? 'notice' : 'warning'">
          {{ msg(`photos-halt-${halt}`) }}
        </CdxMessage>
        <details v-if="done.length" class="ml-photos__done">
          <summary>{{ msg('photos-done', pagesIn(done.map(({ task }) => task))) }}</summary>
          <ul>
            <li v-for="{ task, already } in done" :key="`${keyOf(task)} ${task.from}`">
              <a :href="linkOf(task)" target="_blank" rel="noopener">{{ task.title }}</a>
              <span v-if="already" class="ml-photos__note">{{ msg('photos-already') }}</span>
            </li>
          </ul>
        </details>
        <template v-if="passed.length">
          <h3>{{ msg('photos-passed', passed.length) }}</h3>
          <ul class="ml-photos__passed">
            <li v-for="one in passed" :key="`${keyOf(one.task)} ${one.task.from}`">
              <a :href="linkOf(one.task)" target="_blank" rel="noopener">{{ one.task.title }}</a>
              <span class="ml-photos__note">{{ whyText(one) }}</span>
            </li>
          </ul>
        </template>
        <template v-if="left.length && !running">
          <h3>{{ msg('photos-still', left.length) }}</h3>
          <p>{{ msg(storageFailed ? 'photos-not-kept' : 'photos-kept') }}</p>
          <ul class="ml-photos__left">
            <li v-for="task in left" :key="`${keyOf(task)} ${task.from}`">
              <a :href="linkOf(task)" target="_blank" rel="noopener">{{ task.title }}</a>
              <span class="ml-photos__note ml-photos__ids">{{ task.from }} → {{ task.to }}</span>
              <span v-if="task.sent" class="ml-photos__note">{{ msg('photos-sent') }}</span>
            </li>
          </ul>
          <CdxButton class="ml-photos__forget" @click="forget">{{ msg('photos-forget') }}</CdxButton>
        </template>
      </div>
    </template>

    <template v-else>
      <CdxMessage v-if="halt || outdated" type="warning">
        {{ msg(`photos-halt-${halt ?? 'outdated'}`) }}
      </CdxMessage>
      <p v-if="newId !== undefined && !outdated" class="ml-photos__about">
        {{ msg('photos-about', oldId, newId) }}
      </p>
      <CdxMessage v-if="failure" type="error">
        <p>{{ msg('photos-failed', failure) }}</p>
        <CdxButton @click="look">{{ msg('try-again') }}</CdxButton>
      </CdxMessage>
      <div v-else-if="!found && !outdated" role="status">
        <CdxProgressBar :aria-label="msg('photos-looking')" />
        <p>{{ msg('photos-looking') }}</p>
      </div>
    </template>

    <template v-if="!running">
      <CdxMessage v-for="bar in bars" :key="bar" class="ml-photos__bar" type="warning">
        <p>{{ bar }}</p>
        <CdxButton @click="ask">{{ msg('review-check-again') }}</CdxButton>
      </CdxMessage>
    </template>

    <template v-if="!working && found">
      <p v-if="found.uses.length === 0">{{ msg('photos-none', oldId) }}</p>
      <template v-else-if="!editable">
        <p>{{ newId === undefined ? msg('photos-gone') : msg('photos-many', found.uses.length) }}</p>
        <textarea readonly rows="10" :value="asList" :aria-label="msg('photos-pages')" />
        <CdxButton @click="copy(asList)">{{ msg('copy') }}</CdxButton>
      </template>
      <template v-else>
        <CdxMessage v-if="found.untold" type="warning">
          {{
            found.untold === 'lists'
              ? msg('photos-untold-lists', oldId, found.lists.join(', '))
              : found.untold === 'unasked'
              ? msg('photos-untold-unasked', oldId)
              : msg(`photos-untold-${found.untold}`, newId!)
          }}
        </CdxMessage>
        <p v-if="found.by === 'point' && found.uses.some(one => one.metres !== undefined)" class="ml-photos__note">
          {{ msg('photos-by-point') }}
        </p>
        <datalist :id="knownList">
          <option v-for="one in known" :key="one.id" :value="one.id">{{ one.name }}</option>
        </datalist>
        <section v-for="{ group, uses, label, count } in groups" :key="group" :data-group="group">
          <h3>
            <TickBox
              :checked="count === uses.length"
              :some="count > 0"
              :label="msg('photos-tick-group', label)"
              @tick="tick(uses.map(one => one.use), count < uses.length)"
            />
            {{ label }}
          </h3>
          <ul class="ml-photos__uses">
            <li v-for="one in uses" :key="keyOf(one.use)">
              <TickBox
                :checked="ticked.has(keyOf(one.use))"
                :label="msg('photos-tick', one.use.title)"
                @tick="tick([one.use], !ticked.has(keyOf(one.use)))"
              />
              <span class="ml-photos__picture">
                <img v-if="one.use.thumb" :src="one.use.thumb" alt="" loading="lazy" />
              </span>
              <div class="ml-photos__words">
                <a :href="linkOf(one.use)" target="_blank" rel="noopener">{{ one.use.title }}</a>
                <span v-if="one.use.wiki === 'list'" class="ml-photos__note">{{ config.wiki }}</span>
                <span v-if="one.use.category" class="ml-photos__note">{{ msg('photos-category') }}</span>
                <p v-if="where(one)">{{ where(one) }}</p>
                <p v-if="one.use.categories.length">{{ categories(one.use) }}</p>
                <div v-if="others.has(keyOf(one.use))" class="ml-photos__other">
                  <CdxTextInput
                    :model-value="others.get(keyOf(one.use))!"
                    :list="knownList"
                    :placeholder="newId"
                    :aria-label="msg('photos-other-of', one.use.title)"
                    :status="idFor(one.use) === undefined ? 'error' : 'default'"
                    @update:model-value="give(one.use, $event)"
                  />
                  <p v-if="idFor(one.use) === undefined" role="alert">{{ msg('photos-other-wrong') }}</p>
                </div>
                <CdxButton
                  v-else
                  class="ml-photos__give"
                  weight="quiet"
                  size="small"
                  :aria-label="msg('photos-other-of', one.use.title)"
                  @click="other(one.use, $event)"
                >
                  {{ msg('photos-other') }}
                </CdxButton>
              </div>
            </li>
          </ul>
        </section>
      </template>
      <p v-if="found.unasked.includes('items')" class="ml-photos__note">
        {{ msg('photos-items-unasked', oldId) }}
      </p>
      <div v-if="found.items.length" class="ml-photos__items">
        <p>{{ msg(newId === undefined || !config.wikidataPrefix ? 'photos-items-gone' : 'photos-items') }}</p>
        <ul>
          <li v-for="item in found.items" :key="item">
            <a :href="`https://www.wikidata.org/wiki/${item}`" target="_blank" rel="noopener">{{ item }}</a>
            <template v-if="newId !== undefined && config.wikidataPrefix">
              {{ `: ${valueOf(oldId)} → ${valueOf(newId)}` }}
            </template>
          </li>
        </ul>
      </div>
    </template>

    <template v-if="!running && primary" #footer-text>
      <span class="ml-photos__count" role="status">
        {{ counted }}
        <template v-if="!who">{{ ' ' + msg('photos-asking') }}</template>
        <template v-else-if="who.as && ready && (working || chosen.length)">{{ ' ' + msg('photos-as', who.as) }}</template>
      </span>
    </template>
  </CdxDialog>
</template>

<style>
@media (min-width: 640px) {
  .ml-photos.cdx-dialog {
    max-width: 56rem;
  }
}

@media (max-width: 40rem) {
  .ml-photos.cdx-dialog {
    width: 100vw;
    height: 100vh;
    height: 100dvh;
    max-height: none;
    border: 0;
  }
}

.ml-photos .cdx-dialog__body {
  overflow-wrap: anywhere;
}

/* The browser's own blue cannot be read on a dark ground. */
.ml-photos a {
  color: var(--color-progressive, #36c);
}

.ml-photos p {
  margin: 0 0 0.5rem;
}

.ml-photos .cdx-message {
  margin-bottom: 0.75rem;
}

.ml-photos h3 {
  display: flex;
  gap: 0.5rem;
  align-items: center;
  margin: 1rem 0 0.25rem;
  padding: 0;
  font-family: inherit;
  font-size: 1rem;
  font-weight: 700;
}

.ml-photos ul {
  margin: 0 0 0.75rem;
  padding: 0;
  list-style: none;
}

.ml-photos__uses li {
  display: flex;
  gap: 0.5rem;
  align-items: flex-start;
  padding: 0.5rem 0;
  border-bottom: 1px solid var(--border-color-subtle, #c8ccd1);
}

.ml-photos__picture {
  display: block;
  flex: none;
  width: 5rem;
  height: 3.75rem;
  background-color: var(--background-color-neutral-subtle, #f8f9fa);
}

.ml-photos__picture img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
}

.ml-photos__words {
  flex: 1;
  min-width: 0;
}

.ml-photos__words p {
  margin: 0;
  color: var(--color-subtle, #54595d);
  font-size: 0.875rem;
}

.ml-photos__note {
  color: var(--color-subtle, #54595d);
  font-size: 0.875rem;
}

.ml-photos a + .ml-photos__note,
.ml-photos__note + .ml-photos__note {
  margin-left: 0.5rem;
}

.ml-photos__other {
  max-width: 16rem;
  margin-top: 0.25rem;
}

/* Codex's own is wider than what a narrow window has beside the picture. */
.ml-photos__other .cdx-text-input {
  min-width: 0;
}

.ml-photos__ids {
  white-space: nowrap;
}

/* Its words stand under those above it. */
.ml-photos .ml-photos__give {
  display: block;
  margin-left: -0.375rem;
}

.ml-photos textarea {
  box-sizing: border-box;
  width: 100%;
  color: inherit;
  background-color: var(--background-color-base, #fff);
}

.ml-photos summary {
  cursor: pointer;
}
</style>
