<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed, nextTick, ref, useId, useTemplateRef, watch } from 'vue'

import type { PublishedView } from '../api/types'
import { listText, numberText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { keyOfName, type PublishedName } from '../state/publishedName'
import { usePageSeen } from '../state/usePageSeen'
import { usePublished, type NotSaved } from '../state/usePublished'
import { publishedDirection, type PublishedWords } from './findingTexts'
import GroupToggle from './GroupToggle.vue'
import NameRow from './NameRow.vue'
import { matchedOf, namesOf, rowKey, waitingOf } from './names'
import NotSavedText from './NotSavedText.vue'

/**
 * The names of the published report that are not among the project's, each to be matched with what
 * it is there, and those that a person matched. One that is matched stays in its place until a
 * person comes back to the page, so that nothing moves under the pointer.
 */
const props = defineProps<{ view: PublishedView; words: PublishedWords }>()
const emit = defineEmits<{ told: [text: string] }>()

/** A name in the upper list, with what it is matched with meanwhile. */
interface Row {
  name: PublishedName
  matched?: string[]
  otherYears?: number[]
}

/** The file of the matches, as the bot names it. */
const file = 'published-names.tsv'

const { match, matching } = usePublished()

const id = useId()
const root = useTemplateRef('root')
const lostWarning = useTemplateRef('lostWarning')
const isOpen = ref(false)
/** The names that waited since a person came to the page, in the order of the report. */
const seen = ref<PublishedName[]>([])

const waiting = computed(() => waitingOf(props.view))
const rows = computed(() => {
  const still = new Set(waiting.value.map(keyOfName))
  return seen.value.flatMap((name): Row[] => {
    // It may be matched with what the project has no more, in the reports of other years too.
    if (still.has(keyOfName(name))) return [{ name, otherYears: yearsOf(name) }]
    const matched = matchedOf(props.view, name)
    return matched ? [{ name, matched }] : []
  })
})
const made = computed(() => {
  const { programmes, directions } = props.view.names.paired
  return [
    ...directions.map(({ name, directions, otherYears }) => ({
      name: { kind: 'direction', name, direction: null } as PublishedName,
      matched: directions,
      otherYears
    })),
    ...programmes.map(({ name, direction, programmes, otherYears }) => ({
      name: { kind: 'programme', name, direction } as PublishedName,
      matched: programmes,
      otherYears
    }))
  ]
})
/** What was not saved of names whose row is not shown, as of those that are gone since. */
const lost = computed(() => {
  const own = (name: PublishedName, isMade: boolean): string => rowKey(props.view.year, name, isMade)
  const there = new Set([
    ...rows.value.map(({ name }) => own(name, false)),
    ...(isOpen.value ? made.value.map(({ name }) => own(name, true)) : [])
  ])
  return [...matching]
    .filter(([key, { problem }]) => problem !== undefined && !there.has(key))
    .filter(([key]) => key.startsWith(`${props.view.year} `))
    .map(([key, { title, problem }]) => ({ key, title, problem: problem! }))
})
const gone = computed(() => namesOf(props.view.names.gone).map(titleOf))
/** Without the project's programmes and directions there is nothing to match a name with. */
const hasOurs = computed(() => {
  const { programmes, directions } = props.view.names.ours
  return programmes.length + directions.length > 0
})
const cannotSave = computed(() => {
  if (props.view.names.canSave) return undefined
  const isBroken = props.view.problems.some((one) => one.file === file)
  return msg(isBroken ? 'names-not-read' : 'names-own-columns', file)
})

/** The other years that have the match which a person made of `name`. */
function yearsOf(name: PublishedName): number[] | undefined {
  return made.value.find((one) => keyOfName(one.name) === keyOfName(name))?.otherYears
}

function titleOf({ kind, name }: PublishedName): string {
  return kind === 'direction' ? publishedDirection(name) : name
}

function shownRows(): HTMLElement[] {
  return [...(root.value?.querySelectorAll<HTMLElement>('[data-name]') ?? [])]
}

/** What a person can do first in a row; nothing in that of a name that is matched now. */
function firstOf(row: HTMLElement | undefined): HTMLElement | null | undefined {
  return row?.querySelector<HTMLElement>('input:not(:disabled), [data-choose]')
}

/** Takes the warning of `key` away; what was chosen stays where only the list of its row is folded. */
function forget(key: string): void {
  const of = matching.get(key)
  const isFolded = made.value.some(({ name }) => rowKey(props.view.year, name, true) === key)
  if (isFolded && of?.ids) matching.set(key, { ...of, problem: undefined })
  else matching.delete(key)
}

/** Does it at a person's word, whose focus would be lost with the button. */
async function dismiss(key: string): Promise<void> {
  const tab = root.value?.parentElement
  forget(key)
  await nextTick()
  const target =
    lostWarning.value ??
    shownRows()
      .map(firstOf)
      .find((one) => one) ??
    root.value?.querySelector<HTMLElement>('[data-made] button') ??
    tab?.querySelector<HTMLElement>('button')
  target?.focus()
}

/**
 * Saves what `name` is, of the row `from`. The focus stays with a match that was changed, and goes
 * from one that was taken back to where the name waits again; from a name that is matched now it
 * goes to the next that waits, to one before it, or to the matched ones. It stays with a person who
 * went elsewhere meanwhile.
 */
async function save(
  name: PublishedName,
  ids: string[] | null,
  from: string
): Promise<NotSaved | undefined> {
  const title = titleOf(name)
  for (const { key } of lost.value) forget(key)
  const waited = rows.value.map((one) => rowKey(props.view.year, one.name, false))
  const own = [false, true].map((isMade) => rowKey(props.view.year, name, isMade))
  const problem = await match(name, ids)
  const of = matching.get(from)
  if (problem === undefined) own.forEach((key) => matching.delete(key))
  else if (of) matching.set(from, { ...of, isSaving: false, problem })
  await nextTick()
  // Another tab is open, or was: what came of it is told once a person is back.
  if (!root.value) return problem
  const now = shownRows()
  const find = (key: string) => now.find((row) => row.dataset.name === key)
  const focused = document.activeElement
  const isFree = focused === document.body || Boolean(find(from)?.contains(focused))
  if (problem !== undefined) {
    if (find(from)) return problem
    if (isFree) lostWarning.value?.focus()
    return problem
  }
  emit('told', msg(ids ? 'said-matched' : 'said-match-back', title))
  // The row of a match that was changed takes the focus itself, once it can be used again.
  if (!isFree || find(from)?.querySelector('[data-choose]')) return undefined
  const at = waited.indexOf(from)
  const target =
    [rowKey(props.view.year, name, false), ...waited.slice(at + 1), ...waited.reverse()]
      .map((key) => firstOf(find(key)))
      .find((one) => one) ?? root.value?.querySelector<HTMLElement>('[data-made] button')
  target?.focus()
  return undefined
}

watch(
  () => props.view.year,
  () => {
    seen.value = []
    isOpen.value = false
  }
)
watch(
  waiting,
  (names) => {
    const known = new Set(seen.value.map(keyOfName))
    seen.value.push(...names.filter((name) => !known.has(keyOfName(name))))
  },
  { immediate: true }
)
usePageSeen(() => (seen.value = [...waiting.value]))
</script>

<template>
  <section v-if="hasOurs && (rows.length || made.length || gone.length || lost.length)" ref="root">
    <cdx-message v-if="gone.length" type="warning" class="names__notice">
      {{ msg('names-gone', listText(gone)) }}
    </cdx-message>
    <template v-if="rows.length || lost.length">
      <h3 :id="`${id}-names`" class="names__heading">{{ msg('names-heading') }}</h3>
      <p v-if="waiting.length">
        {{ msg('published-unpaired', waiting.length, numberText(waiting.length)) }}
        {{ cannotSave ?? msg('names-means') }}
      </p>
      <p v-else-if="rows.length">{{ msg('names-all-matched') }}</p>
      <div v-if="lost.length" ref="lostWarning" tabindex="-1">
        <cdx-message v-for="one in lost" :key="one.key" type="warning" class="names__notice">
          <p><strong>{{ one.title }}</strong></p>
          <p><not-saved-text of="match" :problem="one.problem" /></p>
          <cdx-button
            :aria-label="msg('finding-act', one.title, msg('dismiss'))"
            @click="dismiss(one.key)"
          >
            {{ msg('dismiss') }}
          </cdx-button>
        </cdx-message>
      </div>
      <ul v-if="rows.length" class="names__list" :aria-labelledby="`${id}-names`">
        <name-row
          v-for="{ name, matched, otherYears } in rows"
          :key="keyOfName(name)"
          :name="name"
          :view="view"
          :words="words"
          :matched="matched"
          :other-years="otherYears"
          :save="(ids) => save(name, ids, rowKey(view.year, name, false))"
        />
      </ul>
    </template>
    <template v-if="made.length">
      <h3 :id="`${id}-made`" class="names__low" data-made>
        <group-toggle
          :name="msg('names-made', numberText(made.length))"
          :open="isOpen"
          @toggle="isOpen = !isOpen"
        />
      </h3>
      <template v-if="isOpen">
        <p v-if="cannotSave && !waiting.length">{{ cannotSave }}</p>
        <ul class="names__list" :aria-labelledby="`${id}-made`">
          <name-row
            v-for="{ name, matched, otherYears } in made"
            :key="keyOfName(name)"
            :name="name"
            :view="view"
            :words="words"
            :matched="matched"
            is-made
            :other-years="otherYears"
            :save="(ids) => save(name, ids, rowKey(view.year, name, true))"
          />
        </ul>
      </template>
    </template>
  </section>
</template>

<style scoped>
.names__notice {
  margin: 0.75rem 0;
}

.names__heading {
  margin: 1.5rem 0 0.25rem;
  font-size: var(--font-size-large);
}

.names__low {
  margin: 1.25rem 0 0.25rem;
  font-size: var(--font-size-medium);
}

.names__list {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 0.75rem;
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}
</style>
