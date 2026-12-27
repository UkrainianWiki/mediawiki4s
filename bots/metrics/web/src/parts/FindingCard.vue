<script setup lang="ts">
import { CdxButton, CdxLabel, CdxTextInput } from '@wikimedia/codex'
import { computed, nextTick, useId, useTemplateRef } from 'vue'

import type { PublishedSourceView } from '../api/types'
import { numberText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { usePublished, type NotSaved } from '../state/usePublished'
import { draftKeyOf, linesOf, type FindingCard, type TotalLine } from './findingCards'
import {
  commentsOf,
  hasTable,
  headingOf,
  numberOf,
  placeLink,
  type PublishedWords,
  remarksOf,
  sentencesOf,
  targetLine,
  ownerText
} from './findingTexts'
import NotSavedText from './NotSavedText.vue'
import { metricText } from './reportTexts'
import TableBox from './TableBox.vue'

/**
 * What the published report was found to have, for a person to look at and to explain. `save` gives
 * the reason to the bot; once it did, the card is another's place.
 */
const props = defineProps<{
  card: FindingCard
  words: PublishedWords
  sources: PublishedSourceView[]
  year: number
  /** There when a person explained it. */
  reason?: string
  /** Whether it is one line in a list, as a target to be added is. */
  line?: boolean
  /** Whether it stands in a list whose heading is as high as that of other cards. */
  isLow?: boolean
  /** Whether the table has its row. */
  hasRow: boolean
  save(reason: string): Promise<NotSaved | undefined>
}>()
const emit = defineEmits<{ show: [] }>()

const { drafts, explaining } = usePublished()

const id = useId()
const root = useTemplateRef('root')

const first = computed(() => props.card.findings[0]!)
const heading = computed(() => headingOf(props.card, props.words))
const title = computed(() =>
  props.line ? targetLine(first.value, props.words) : heading.value
)
const isTable = computed(() => hasTable(props.card))
const lines = computed(() => (isTable.value ? linesOf(props.card) : []))
/** The rows that a table is about, each with a column. */
const rows = computed(() => [
  ...new Set(lines.value.flatMap(({ rows }) => rows.map(({ name }) => name)))
])
const remarks = computed(() => remarksOf(props.card, props.words))
const places = computed(() => {
  if (isTable.value) return []
  const found = props.card.findings.flatMap(({ place }) =>
    place === null ? [] : [placeLink(place, props.sources)]
  )
  return found.filter(({ name }, at) => found.findIndex((one) => one.name === name) === at)
})

const draftKey = computed(() =>
  draftKeyOf(props.year, props.reason === undefined ? 'open' : 'explained', props.card.key)
)
const draft = computed(() => drafts.get(draftKey.value))
const problem = computed(() => explaining.get(draftKey.value)?.problem)
const isSaving = computed(() => explaining.get(draftKey.value)?.isSaving === true)

function linkOf({ place }: TotalLine): { name: string; address?: string } | undefined {
  return place === null ? undefined : placeLink(place, props.sources)
}

/** The name of a link or a button for a screen reader: its text is the same on every card. */
function nameOf(text: string): string {
  return msg('finding-act', title.value, text)
}

/** What is to be added for a row; two of one name in a sheet have one column. */
function figureOf({ rows }: TotalLine, row: string): string {
  return rows
    .filter(({ name }) => name === row)
    .map(({ figure, times }) =>
      times === 1 ? numberOf(figure) : msg('figure-times', numberText(times), numberOf(figure))
    )
    .join(' + ')
}

async function open(): Promise<void> {
  drafts.set(draftKey.value, props.reason ?? '')
  await nextTick()
  root.value?.querySelector('input')?.focus()
}

async function close(): Promise<void> {
  if (isSaving.value) return
  drafts.delete(draftKey.value)
  explaining.delete(draftKey.value)
  await nextTick()
  root.value?.querySelector<HTMLElement>('[data-explain]')?.focus()
}

async function give(reason: string): Promise<void> {
  if (isSaving.value) return
  const found = await props.save(reason)
  await nextTick()
  // The focus is lost with the field that could not be used, unless a person went elsewhere.
  if (found !== undefined && document.activeElement === document.body) {
    root.value?.querySelector<HTMLElement>('input, [data-explain]')?.focus()
  }
}

function submit(): void {
  const reason = draft.value?.trim()
  if (reason) void give(reason)
}
</script>

<template>
  <li ref="root" class="finding" :class="{ 'finding--line': line }" :data-finding="draftKey">
    <component
      :is="line ? 'p' : isLow ? 'h5' : 'h4'"
      class="finding__heading"
      tabindex="-1"
    >{{ title }}</component>
    <p v-if="sentencesOf(card, words).length">{{ sentencesOf(card, words).join(' ') }}</p>
    <table-box v-if="isTable" :label="heading">
      <thead>
        <tr>
          <th scope="col">{{ msg('column-figure') }}</th>
          <th scope="col" class="finding__number">{{ msg('column-in-report') }}</th>
          <th v-for="row in rows" :key="row" scope="col" class="finding__number finding__row">
            {{ first.level === 'year' ? words.direction(row) : row }}
          </th>
          <th scope="col" class="finding__number">{{ msg('column-all-rows') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="one in lines" :key="one.key">
          <th scope="row">{{ metricText(one.metric ?? '') }}</th>
          <td class="finding__number">
            <a
              v-if="linkOf(one)?.address"
              class="page__link"
              :href="linkOf(one)!.address"
              target="_blank"
              rel="noopener noreferrer"
              :aria-label="nameOf(msg('figure-at', numberOf(one.published), linkOf(one)!.name))"
            >{{ numberOf(one.published) }}</a>
            <template v-else>{{ numberOf(one.published) }}</template>
          </td>
          <td v-for="row in rows" :key="row" class="finding__number">{{ figureOf(one, row) }}</td>
          <td class="finding__number">{{ numberOf(one.counted) }}</td>
        </tr>
      </tbody>
    </table-box>
    <p v-for="text in remarks" :key="text" class="finding__remark">{{ text }}</p>
    <template v-if="commentsOf(card).length">
      <p class="finding__remark">{{ msg('comment-of-sheet') }}</p>
      <blockquote v-for="comment in commentsOf(card)" :key="comment" class="finding__comment">
        {{ comment }}
      </blockquote>
    </template>
    <template v-if="card.also.length">
      <p :id="`${id}-also`">{{ msg('finding-also') }}</p>
      <ul class="finding__also" :aria-labelledby="`${id}-also`">
        <li v-for="one in card.also" :key="`${one.key} ${one.published}`">
          {{
            msg(
              one.part === 'target' ? 'finding-also-target' : 'finding-also-one',
              msg('finding-of', ownerText(one, words), metricText(one.metric ?? '')),
              numberOf(one.published),
              numberOf(one.counted)
            )
          }}
        </li>
      </ul>
    </template>
    <p v-if="reason !== undefined">{{ msg('explained-as', reason) }}</p>
    <p v-if="places.length || hasRow" class="finding__links">
      <template v-for="place in places" :key="place.name">
        <a
          v-if="place.address"
          class="page__link"
          :href="place.address"
          target="_blank"
          rel="noopener noreferrer"
          :aria-label="nameOf(place.name)"
        >{{ place.name }}</a>
        <span v-else>{{ place.name }}</span>
      </template>
      <a
        v-if="hasRow"
        class="page__link"
        href="#results/published"
        :aria-label="nameOf(msg('show-in-table'))"
        @click.prevent="emit('show')"
      >{{ msg('show-in-table') }}</a>
    </p>

    <form v-if="draft !== undefined" class="finding__form" @submit.prevent="submit">
      <div class="finding__reason">
        <cdx-label :input-id="`${id}-reason`">{{ msg('reason') }}</cdx-label>
        <cdx-text-input
          :id="`${id}-reason`"
          :model-value="draft"
          :aria-label="msg('reason-on', title)"
          :aria-describedby="`${id}-means`"
          :disabled="isSaving"
          @update:model-value="drafts.set(draftKey, String($event))"
          @keydown.esc="close"
        />
      </div>
      <p :id="`${id}-means`" class="finding__remark">{{ msg('explain-means') }}</p>
      <p class="finding__buttons">
        <cdx-button
          type="submit"
          action="progressive"
          weight="primary"
          :disabled="isSaving || !draft.trim()"
        >
          {{ msg('save') }}
        </cdx-button>
        <cdx-button type="button" :disabled="isSaving" @click="close">
          {{ msg('cancel') }}
        </cdx-button>
      </p>
    </form>
    <p v-else class="finding__buttons">
      <cdx-button
        data-explain
        :aria-label="reason === undefined ? msg('explain-one', title) : nameOf(msg('explain-change'))"
        :disabled="isSaving"
        @click="open"
      >
        {{ msg(reason === undefined ? 'explain' : 'explain-change') }}
      </cdx-button>
      <cdx-button
        v-if="reason !== undefined"
        weight="quiet"
        :aria-label="nameOf(msg('explain-back'))"
        :disabled="isSaving"
        @click="give('')"
      >
        {{ msg('explain-back') }}
      </cdx-button>
    </p>
    <p v-if="isSaving" class="finding__remark" role="status">{{ msg('being-saved') }}</p>
    <p v-if="problem !== undefined" class="finding__problem" role="alert">
      <not-saved-text of="explain" :problem="problem" />
      <cdx-button
        v-if="draft === undefined"
        weight="quiet"
        :aria-label="nameOf(msg('dismiss'))"
        @click="close"
      >
        {{ msg('dismiss') }}
      </cdx-button>
    </p>
  </li>
</template>

<style scoped>
.finding {
  padding: 0.75rem;
  border: 1px solid var(--border-color-subtle);
  border-radius: var(--border-radius-base);
  overflow-wrap: anywhere;
}

.finding--line {
  padding: 0.5rem 0;
  border-width: 0 0 1px;
  border-radius: 0;
}

.finding p {
  margin: 0 0 0.25rem;
}

/* The target, its place and the button beside each other; what else there is goes below them. */
.finding--line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.25rem 1rem;
}

.finding--line > * {
  flex: 0 0 100%;
  order: 1;
}

.finding--line > .finding__heading {
  flex: 1 1 16rem;
  order: 0;
}

.finding--line > .finding__links,
.finding--line > .finding__buttons {
  flex: 0 1 auto;
  order: 0;
  margin: 0;
}

.finding .finding__heading {
  margin: 0 0 0.25rem;
  font-size: var(--font-size-medium);
  font-weight: var(--font-weight-bold);
}

.finding--line .finding__heading {
  font-weight: var(--font-weight-normal);
}

.finding .finding__remark {
  color: var(--color-subtle);
}

.finding__comment {
  margin: 0 0 0.5rem;
  padding-inline-start: 0.75rem;
  border-inline-start: 2px solid var(--border-color-subtle);
  white-space: pre-line;
}

.finding__also {
  margin: 0 0 0.25rem;
  padding-inline-start: 1.5rem;
}

.finding__links,
.finding__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 1rem;
}

.finding .finding__buttons {
  gap: 0.5rem;
  margin-top: 0.5rem;
}

.finding__form {
  margin-top: 0.5rem;
}

.finding__reason {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.25rem 0.5rem;
  margin-bottom: 0.25rem;
}

.finding__reason :deep(.cdx-label) {
  padding: 0;
}

.finding__reason :deep(.cdx-text-input) {
  flex: 1 1 16rem;
  min-width: 0;
}

.finding .finding__problem {
  color: var(--color-error);
}

.finding .finding__number {
  text-align: end;
}

/* Else a long name has a line for each of its words on a narrow screen. */
.finding__row {
  min-width: 10rem;
}
</style>
