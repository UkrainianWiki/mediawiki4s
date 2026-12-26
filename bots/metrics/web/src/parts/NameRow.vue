<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed, nextTick, ref, useTemplateRef } from 'vue'

import type { PublishedView } from '../api/types'
import { listText, numberText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import type { PublishedName } from '../state/publishedName'
import { usePublished, type NotSaved } from '../state/usePublished'
import ConfirmDialog from './ConfirmDialog.vue'
import { isByOrder, placeLink, publishedDirection, type PublishedWords } from './findingTexts'
import NameChoice from './NameChoice.vue'
import { figuresOf, namePlaces, noneOfOurs, rowKey, rowsUnder } from './names'
import NotSavedText from './NotSavedText.vue'

/**
 * A name of the published report with what it is matched with, or with the choice of that. `save`
 * gives the ids to the bot, or `null` to take the match back.
 */
const props = defineProps<{
  name: PublishedName
  view: PublishedView
  words: PublishedWords
  /** The ids of what it is matched with; not there for a name without a match. */
  matched?: string[]
  /** There for a match that a person made: the other years whose report has it too. */
  otherYears?: number[]
  save(ids: string[] | null): Promise<NotSaved | undefined>
}>()

const { choices } = usePublished()

const root = useTemplateRef('root')
const problem = ref<NotSaved>()
const isSaving = ref(false)
/** What is saved once a person agrees that it holds for other years too; `null` to take back. */
const asked = ref<{ ids: string[] | null }>()

const isMade = computed(() => props.otherYears !== undefined)
const key = computed(() => rowKey(props.view.year, props.name, isMade.value))
const choice = computed(() => choices.get(key.value))
const canChoose = computed(
  () => props.view.names.canSave && (isMade.value || props.matched === undefined)
)
const title = computed(() =>
  props.name.kind === 'direction' ? publishedDirection(props.name.name) : props.name.name
)

/** What the name is, by what tells it from others. */
const what = computed(() => {
  const { kind, name, direction } = props.name
  if (kind === 'programme') {
    return direction === null
      ? msg('names-programme')
      : msg('names-programme-in', props.words.direction(direction))
  }
  const rows = isByOrder(name) ? rowsUnder(props.view, name) : []
  return rows.length
    ? msg('names-direction-rows', listText(rows.map((row) => msg('quoted', row))))
    : msg('names-direction')
})
const count = computed(() => figuresOf(props.view, props.name).length)
const places = computed(() =>
  namePlaces(props.view, props.name).map((place) =>
    placeLink(place, props.view.reading?.sources ?? [])
  )
)
const matchedText = computed(() => {
  if (!props.matched) return undefined
  if (!props.matched.length) return msg('names-matched-none')
  const { programmes, directions } = props.view.names.ours
  const own = props.name.kind === 'programme' ? programmes : directions
  const known = props.matched.map((id) => own.find((one) => one.id === id)?.name)
  const gone = props.matched.filter((_, at) => known[at] === undefined)
  const names = known.filter((name) => name !== undefined)
  return [
    ...(names.length ? [msg('names-matched', listText(names))] : []),
    ...(gone.length
      ? [msg('names-matched-gone', listText(gone.map((id) => msg('quoted', id))))]
      : [])
  ].join(' ')
})
/** A match of a direction called by its order is changed for its own year alone. */
const isOfOneYear = computed(() => {
  const { kind, name, direction } = props.name
  return isByOrder(kind === 'direction' ? name : (direction ?? ''))
})

function nameOf(text: string): string {
  return msg('finding-act', title.value, text)
}

async function open(): Promise<void> {
  const { programmes, directions } = props.view.names.ours
  const own = [...programmes, ...directions].map(({ id }) => id)
  const now = props.matched?.length === 0 ? [noneOfOurs] : (props.matched ?? [])
  choices.set(
    key.value,
    now.filter((id) => id === noneOfOurs || own.includes(id))
  )
  await nextTick()
  root.value?.querySelector<HTMLElement>('input:checked, input')?.focus()
}

async function close(): Promise<void> {
  if (isSaving.value) return
  choices.delete(key.value)
  problem.value = undefined
  await nextTick()
  root.value?.querySelector<HTMLElement>('[data-choose]')?.focus()
}

/** Saves, or asks first when other years lose what is there. */
function ask(ids: string[] | null): void {
  const isWide = Boolean(props.otherYears?.length) && (ids === null || !isOfOneYear.value)
  if (isWide) asked.value = { ids }
  else void give(ids)
}

async function agree(): Promise<void> {
  const ids = asked.value!.ids
  asked.value = undefined
  // The page can have the focus again only once the dialog is gone.
  await nextTick()
  await give(ids)
}

async function leave(): Promise<void> {
  const isBack = asked.value?.ids === null
  asked.value = undefined
  await nextTick()
  root.value
    ?.querySelector<HTMLElement>(isBack ? '[data-back]' : 'button[type=submit]')
    ?.focus()
}

async function give(ids: string[] | null): Promise<void> {
  if (isSaving.value) return
  isSaving.value = true
  problem.value = undefined
  const found = await props.save(ids)
  problem.value = found
  isSaving.value = false
  await nextTick()
  // The focus is lost with what could not be used, unless a person went elsewhere.
  if (document.activeElement === document.body) {
    root.value?.querySelector<HTMLElement>('button[type=submit], [data-choose]')?.focus()
  }
}
</script>

<template>
  <li ref="root" class="name" :data-name="key">
    <h4 class="name__heading">{{ title }}</h4>
    <p class="name__about">
      {{ what }}
      <template v-if="matched === undefined && count">
        {{ msg('names-figures', count, numberText(count)) }}
      </template>
      <template v-if="!count">{{ msg('names-not-here', view.year) }}</template>
    </p>
    <p v-if="places.length" class="name__places">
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
    </p>
    <p v-if="matchedText !== undefined">{{ matchedText }}</p>

    <template v-if="canChoose">
      <name-choice
        v-if="choice"
        :model-value="choice"
        :name="name"
        :title="title"
        :ours="view.names.ours"
        :is-saving="isSaving"
        @update:model-value="choices.set(key, $event)"
        @save="ask"
        @close="close"
      />
      <p v-else class="name__buttons">
        <cdx-button
          data-choose
          :aria-label="isMade ? nameOf(msg('names-change')) : msg('names-choose-one', title)"
          :disabled="isSaving"
          @click="open"
        >
          {{ msg(isMade ? 'names-change' : 'names-choose') }}
        </cdx-button>
        <cdx-button
          v-if="isMade"
          data-back
          weight="quiet"
          :aria-label="nameOf(msg('names-back'))"
          :disabled="isSaving"
          @click="ask(null)"
        >
          {{ msg('names-back') }}
        </cdx-button>
      </p>
    </template>
    <p v-if="isSaving" class="name__about" role="status">{{ msg('being-saved') }}</p>
    <p v-if="problem !== undefined" class="name__problem" role="alert">
      <not-saved-text of="match" :problem="problem" />
    </p>

    <confirm-dialog
      v-if="asked"
      :title="msg(asked.ids ? 'names-change-title' : 'names-back-title', title)"
      :action="msg(asked.ids ? 'names-change' : 'names-back')"
      @confirm="agree"
      @close="leave"
    >
      {{
        msg(
          asked.ids ? 'names-change-years' : 'names-back-years',
          otherYears!.length,
          listText(otherYears!.map(String))
        )
      }}
    </confirm-dialog>
  </li>
</template>

<style scoped>
.name {
  padding: 0.75rem;
  border: 1px solid var(--border-color-subtle);
  border-radius: var(--border-radius-base);
  overflow-wrap: anywhere;
}

.name p {
  margin: 0 0 0.25rem;
}

.name .name__heading {
  margin: 0 0 0.25rem;
  font-size: var(--font-size-medium);
  font-weight: var(--font-weight-bold);
}

.name .name__about {
  color: var(--color-subtle);
}

.name__places,
.name__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 1rem;
}

.name .name__buttons {
  gap: 0.5rem;
  margin: 0.5rem 0 0;
}

.name .name__problem {
  margin: 0.5rem 0 0;
  color: var(--color-error);
}
</style>
