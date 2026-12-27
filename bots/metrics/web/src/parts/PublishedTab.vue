<script setup lang="ts">
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed, nextTick, onMounted, ref, useId, useTemplateRef, watch } from 'vue'

import type { ProblemView, ReportView } from '../api/types'
import { numberText, percentText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import { usePageSeen } from '../state/usePageSeen'
import { botKey, provided } from '../state/bot'
import { usePublished, type NotSaved } from '../state/usePublished'
import type { Tree } from '../state/useTree'
import FindingCardView from './FindingCard.vue'
import {
  cardsOf,
  draftKeyOf,
  explainedCardsOf,
  type FindingCard,
  smallBelow
} from './findingCards'
import { headingOf, notReadText, wordsFor } from './findingTexts'
import GroupToggle from './GroupToggle.vue'
import { placesOf } from './groups'
import NotSavedText from './NotSavedText.vue'
import PairNames from './PairNames.vue'
import ProblemTable from './ProblemTable.vue'
import PublishedSource from './PublishedSource.vue'
import { publishedRowsOf, rowKeysOf } from './publishedRows'
import ResultsTree from './ResultsTree.vue'
import { columnsOf, treeRowsOf } from './targetRows'
import WithReason from './WithReason.vue'

/**
 * The published report of a year beside the count of it: where it was read, what was not, what does
 * not agree, and the figures of both. Of a year without a count it has what the report alone tells.
 */
const props = defineProps<{
  year: number
  /** The saved report, with which the bot compares; not there for a year without one. */
  saved?: ReportView
  /** Whether the other tabs show another report, of a count that runs or was not saved. */
  isOther: boolean
  tree: Tree
  zone: string
}>()

/** How many lines of what was not read are shown at once. */
const fewLines = 5

const { view, refused, drafts, explaining, again, explain } = usePublished()
const { gone } = provided(botKey)

const id = useId()
const root = useTemplateRef('root')
const lostWarning = useTemplateRef('lostWarning')
const told = ref('')
/** Whether a person left a list open or closed, by its name. */
const opened = ref(new Map<string, boolean>())

const words = computed(() => wordsFor(view.value!))
const cards = computed(() => cardsOf(view.value?.findings ?? [], view.value?.figures ?? []))
const explained = computed(() =>
  explainedCardsOf(view.value?.explained ?? [], view.value?.figures ?? [])
)
const groups = computed(() =>
  (['report', 'count'] as const)
    .map((name) => {
      const own = cards.value.filter(({ group }) => group === name)
      return {
        name,
        large: own.filter(({ small }) => !small),
        small: own.filter(({ small }) => small)
      }
    })
    .filter(({ large, small }) => large.length || small.length)
)
const targets = computed(() => cards.value.filter(({ group }) => group === 'targets'))

const sources = computed(() => view.value?.reading?.sources ?? [])
const hasRead = computed(
  () => view.value !== undefined && (view.value.reading !== null || view.value.figures.length > 0)
)
const problems = computed(() => {
  const files = new Map<string, ProblemView[]>()
  for (const one of view.value?.problems ?? []) {
    files.set(one.file, [...(files.get(one.file) ?? []), one])
  }
  return [...files].map(([file, found]) => ({ file, found, folder: found[0]?.folder ?? undefined }))
})

const placed = computed(() => {
  if (!view.value) return undefined
  const report = props.saved?.report
  // A report without the affiliate's programmes has nothing to stand beside.
  const counted = report?.whole
    ? { rows: treeRowsOf(report, undefined, props.saved!.estimated), places: placesOf(report.whole) }
    : undefined
  return publishedRowsOf(view.value, words.value, counted)
})
const columns = computed(() => (placed.value ? columnsOf(placed.value.rows) : []))
const isBeside = computed(() => Boolean(props.saved?.report?.whole))
const tableName = computed(() => msg(isBeside.value ? 'published-table' : 'published-table-alone'))

/** What to say when no difference is shown: no more than what is known. */
const noFinding = computed((): MessageKey | undefined => {
  const { figures, findings, explained, notRead, problems, compared } = view.value!
  if (findings.length || !figures.length) return undefined
  const isUnsure = notRead === null || problems.length > 0
  if (explained.length) return isUnsure ? 'findings-all-explained-unsure' : 'findings-all-explained'
  if (isUnsure) return 'findings-none-unsure'
  return compared ? 'findings-none' : 'findings-none-alone'
})

/** A few lines are open until they are closed, more only once they are opened. */
const isNotReadOpen = computed(
  () => opened.value.get('not-read') ?? (view.value?.notRead?.length ?? 0) <= fewLines
)

/** Whether a list is open: until a person closes it also when something was typed in it. */
function isOpen(name: string, own: FindingCard[]): boolean {
  const kind = name === 'explained' ? 'explained' : 'open'
  return opened.value.get(name) ?? own.some(({ key }) => drafts.has(keyOf(kind, key)))
}

function toggle(name: string, isOpen: boolean): void {
  opened.value.set(name, !isOpen)
}

const isExplainedOpen = computed(() =>
  isOpen(
    'explained',
    explained.value.map(({ card }) => card)
  )
)

/** What was not saved of cards that are not shown, as those that are gone since. */
const lost = computed(() => {
  const open = groups.value.flatMap(({ name, large, small }) => [
    ...large,
    ...(isOpen(name, small) ? small : [])
  ])
  const own = isExplainedOpen.value ? explained.value.map(({ card }) => card) : []
  const there = new Set([
    ...[...open, ...(isOpen('targets', targets.value) ? targets.value : [])].map(({ key }) =>
      keyOf('open', key)
    ),
    ...own.map(({ key }) => keyOf('explained', key))
  ])
  return [...explaining]
    .filter(([key, { problem }]) => problem !== undefined && !there.has(key))
    .filter(([key]) => key.startsWith(`${props.year} `))
    .map(([key, { heading, problem, reason }]) => ({ key, heading, problem: problem!, reason }))
})

function keyOf(kind: 'open' | 'explained', key: string): string {
  return draftKeyOf(props.year, kind, key)
}

function rowOf({ findings: [first] }: FindingCard): ReturnType<typeof rowKeysOf> {
  return placed.value && rowKeysOf(first!, view.value!, placed.value)
}

/** Opens the direction of a card's programme and goes to its row. */
async function show(card: FindingCard): Promise<void> {
  const keys = rowOf(card)
  if (!keys) return
  props.tree.open(keys.direction === undefined ? [] : [keys.direction], [], false)
  await nextTick()
  const rows = [...(root.value?.querySelectorAll<HTMLElement>('[data-row]') ?? [])]
  rows
    .find((row) => row.dataset.row === keys.row)
    ?.querySelector<HTMLElement>('th :is(button, [tabindex])')
    ?.focus()
}

function shownCards(): HTMLElement[] {
  return [...(root.value?.querySelectorAll<HTMLElement>('[data-finding]') ?? [])]
}

/** Takes away what was not saved at a person's word, whose focus would be lost with the button. */
async function dismiss(key: string): Promise<void> {
  explaining.delete(key)
  await nextTick()
  const target =
    lostWarning.value ??
    ['.finding__heading', '[data-explained] button', 'button']
      .map((one) => root.value?.querySelector<HTMLElement>(one))
      .find((one) => one)
  target?.focus()
}

/**
 * Saves the reason of `card`, which then goes to another list. The focus goes with it where it is
 * shown, else to the card after it, to the one before it, or to the explained ones; it stays with
 * a person who went elsewhere meanwhile.
 */
async function save(
  card: FindingCard,
  reason: string,
  place: string
): Promise<NotSaved | undefined> {
  const heading = headingOf(card, words.value)
  for (const { key } of lost.value) explaining.delete(key)
  explaining.set(place, { heading, reason, isSaving: true })
  const own = [keyOf('open', card.key), keyOf('explained', card.key)]
  const before = shownCards().map((one) => one.dataset.finding)
  const problem = await explain([...card.findings, ...card.also], reason)
  if (problem !== undefined) explaining.set(place, { heading, reason, problem })
  else {
    explaining.delete(place)
    for (const key of own) drafts.delete(key)
  }
  await nextTick()
  // Another tab is open: what came of it is told here once a person is back.
  if (!root.value) return problem
  const now = shownCards()
  const find = (key: string | undefined) => now.find((one) => one.dataset.finding === key)
  const at = before.indexOf(place)
  const focused = document.activeElement
  const isFree = focused === document.body || find(place)?.contains(focused)
  if (problem !== undefined) {
    if (find(place)) return problem
    if (isFree) lostWarning.value?.focus()
    return problem
  }
  told.value = msg(reason ? 'said-explained' : 'said-explained-back', heading)
  const next =
    find(place) ??
    (reason ? undefined : find(keyOf('open', card.key))) ??
    [...before.slice(at + 1), ...before.slice(0, at).reverse()].map(find).find((one) => one)
  const target =
    next?.querySelector<HTMLElement>('.finding__heading') ??
    root.value?.querySelector<HTMLElement>('[data-explained] button')
  if (isFree) target?.focus()
  return undefined
}

onMounted(() => void again())
watch(gone, (isGone) => {
  if (!isGone && !view.value) void again()
})
usePageSeen(() => void again())
watch(
  () => [props.year, props.saved?.report?.countedOn],
  () => void again()
)
</script>

<template>
  <div ref="root" class="published">
    <p class="page__unseen" role="status">{{ told }}</p>
    <cdx-message v-if="refused !== undefined" type="error" class="published__notice">
      <with-reason message="published-not-loaded" :why="refused" />
    </cdx-message>
    <p v-else-if="!view">{{ msg('published-loading') }}</p>
    <template v-if="view">
      <published-source :view="view" :words="words" :zone="zone" @told="told = $event" />

      <template v-if="problems.length">
        <problem-table
          v-for="{ file, found, folder } in problems"
          :key="file"
          :file="file"
          :problems="found"
          :folder="folder"
        />
        <p>{{ msg('decisions-mend') }}</p>
      </template>

      <template v-if="hasRead">
        <p v-if="view.notRead === null">{{ msg('not-read-unknown') }}</p>
        <section v-else-if="view.notRead.length">
          <h3 :id="`${id}-not-read`" class="published__low">
            <group-toggle
              :name="msg('not-read-heading', numberText(view.notRead.length))"
              :open="isNotReadOpen"
              @toggle="toggle('not-read', isNotReadOpen)"
            />
          </h3>
          <ul
            v-if="isNotReadOpen"
            class="published__not-read"
            :aria-labelledby="`${id}-not-read`"
          >
            <li v-for="(one, at) in view.notRead" :key="at">{{ notReadText(one) }}</li>
          </ul>
        </section>

        <pair-names :view="view" :words="words" @told="told = $event" />

        <p v-if="!view.compared">{{ msg('findings-not-counted', year) }}</p>
        <p v-if="noFinding !== undefined">{{ msg(noFinding) }}</p>
        <div v-if="lost.length" ref="lostWarning" tabindex="-1">
          <cdx-message
            v-for="one in lost"
            :key="one.key"
            type="warning"
            class="published__notice"
          >
            <p><strong>{{ one.heading }}</strong></p>
            <p><not-saved-text of="explain" :problem="one.problem" /></p>
            <p v-if="one.reason">{{ msg('explain-typed', one.reason) }}</p>
            <cdx-button
              :aria-label="msg('finding-act', one.heading, msg('dismiss'))"
              @click="dismiss(one.key)"
            >
              {{ msg('dismiss') }}
            </cdx-button>
          </cdx-message>
        </div>

        <section v-for="{ name, large, small } in groups" :key="name">
          <h3 :id="`${id}-${name}`" class="published__group">{{ msg(`findings-${name}`) }}</h3>
          <p>{{ msg(`findings-${name}-means`) }}</p>
          <ul v-if="large.length" class="published__cards" :aria-labelledby="`${id}-${name}`">
            <finding-card-view
              v-for="card in large"
              :key="card.key"
              :card="card"
              :words="words"
              :sources="sources"
              :year="year"
              :has-row="rowOf(card) !== undefined"
              :save="(reason) => save(card, reason, keyOf('open', card.key))"
              @show="show(card)"
            />
          </ul>
          <template v-if="small.length">
            <h4 :id="`${id}-${name}-small`" class="published__low">
              <group-toggle
                :name="msg('findings-small', numberText(small.length), percentText(smallBelow[name]))"
                :open="isOpen(name, small)"
                @toggle="toggle(name, isOpen(name, small))"
              />
            </h4>
            <ul
              v-if="isOpen(name, small)"
              class="published__cards"
              :aria-labelledby="`${id}-${name}-small`"
            >
              <finding-card-view
                v-for="card in small"
                :key="card.key"
                :card="card"
                is-low
                :words="words"
                :sources="sources"
                :year="year"
                :has-row="rowOf(card) !== undefined"
                :save="(reason) => save(card, reason, keyOf('open', card.key))"
                @show="show(card)"
              />
            </ul>
          </template>
        </section>

        <section v-if="targets.length">
          <h3 :id="`${id}-targets`" class="published__low">
            <group-toggle
              :name="msg('findings-targets', numberText(targets.length))"
              :open="isOpen('targets', targets)"
              @toggle="toggle('targets', isOpen('targets', targets))"
            />
          </h3>
          <template v-if="isOpen('targets', targets)">
            <p>{{ msg('findings-targets-means') }}</p>
            <ul class="published__lines" :aria-labelledby="`${id}-targets`">
              <finding-card-view
                v-for="card in targets"
                :key="card.key"
                :card="card"
                :words="words"
                :sources="sources"
                :year="year"
                line
                :has-row="false"
                :save="(reason) => save(card, reason, keyOf('open', card.key))"
              />
            </ul>
          </template>
        </section>

        <section v-if="explained.length">
          <h3 :id="`${id}-explained`" class="published__low" data-explained>
            <group-toggle
              :name="msg('findings-explained', numberText(explained.length))"
              :open="isExplainedOpen"
              @toggle="toggle('explained', isExplainedOpen)"
            />
          </h3>
          <ul
            v-if="isExplainedOpen"
            class="published__cards"
            :aria-labelledby="`${id}-explained`"
          >
            <finding-card-view
              v-for="{ card, reason } in explained"
              :key="`${card.key} ${reason}`"
              :card="card"
              :words="words"
              :sources="sources"
              :year="year"
              :reason="reason"
              :has-row="rowOf(card) !== undefined"
              :save="(now) => save(card, now, keyOf('explained', card.key))"
              @show="show(card)"
            />
          </ul>
        </section>

        <section v-if="placed && columns.length && view.figures.length">
          <h3 class="published__group">{{ tableName }}</h3>
          <p v-if="isBeside">{{ msg('published-table-means') }}</p>
          <p v-if="isBeside && isOther">{{ msg('published-table-saved') }}</p>
          <results-tree
            :rows="placed.rows"
            :places="placed.places"
            :columns="columns"
            :tree="tree"
            :report="saved?.report ?? undefined"
            :report-key="`${year} published`"
            :label="tableName"
            wide
          />
        </section>
      </template>
    </template>
  </div>
</template>

<style scoped>
.published__notice {
  margin: 0.75rem 0;
}

.published__group {
  margin: 1.5rem 0 0.25rem;
  font-size: var(--font-size-large);
}

.published__low {
  margin: 1.25rem 0 0.25rem;
  font-size: var(--font-size-medium);
}

.published__not-read {
  margin: 0 0 0.75rem;
  padding-inline-start: 1.5rem;
}

.published__cards {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 0.75rem;
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}

.published__lines {
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}
</style>
