<script setup lang="ts">
import { CdxButton, CdxCheckbox, CdxField, CdxRadio, CdxSelect, CdxTextInput } from '@wikimedia/codex'
import { computed, onMounted, useId, useTemplateRef } from 'vue'

import type { BudgetAnswer } from '../api/types'
import { msg } from '../i18n/messages'
import type { BudgetNotSaved, LineSaid } from '../state/useBudget'
import BudgetChanged from './BudgetChanged.vue'
import { alikeOf } from './budgetTexts'
import { programmeText } from './names'
import NotSavedText from './NotSavedText.vue'

/**
 * What a line of the budget pays for, as a person says it, and a note. What has the name of the line
 * is offered, and nothing is chosen but by a person. The total of a fund takes a note alone.
 */
const props = defineProps<{
  view: BudgetAnswer
  /** The line without its number; none for the total. */
  name?: string
  /** What the lines above pay for, which holds for this one when nothing is said of it. */
  above?: string
  isSaving: boolean
  problem?: BudgetNotSaved
  /** What the budget has now, in words, when that changed since the form was opened. */
  changed?: string
}>()
const said = defineModel<LineSaid>({ required: true })
const emit = defineEmits<{ save: []; close: []; take: []; leave: [] }>()

/** In the choice of an activity: none of them. */
const none = ''

const id = useId()
const root = useTemplateRef('root')

const groups = computed(() => {
  const { programmes, directions } = props.view.ours
  const isKnown = (direction: string): boolean => directions.some((one) => one.id === direction)
  return [
    ...directions.map(({ id, name }) => ({
      key: id,
      name,
      own: programmes.filter(({ direction }) => direction === id)
    })),
    {
      key: none,
      name: msg('names-others'),
      own: programmes.filter(({ direction }) => !isKnown(direction))
    }
  ].filter(({ own }) => own.length)
})
const activities = computed(() => [
  { value: none, label: msg('budget-pair-no-activity') },
  ...props.view.activities.map(({ id, name }) => ({ value: id, label: name }))
])
const isGiven = computed(() => {
  const { of, programmes, direction } = said.value
  if (of === 'programmes') return programmes.length > 0
  return of === 'nothing' || direction !== null
})

/** Those of the project's that are called as the line is, and are not chosen. */
const proposals = computed(() => {
  if (props.name === undefined) return []
  const { ours, activities } = props.view
  const { of, programmes, direction, activity } = said.value
  return [
    ...alikeOf(props.name, ours.programmes)
      .filter((one) => of !== 'programmes' || !programmes.includes(one.id))
      .map((one) => ({
        key: `programme ${one.id}`,
        text: msg('budget-alike-programme', programmeText(ours, one)),
        change: { of: 'programmes', programmes: [one.id] } as const
      })),
    ...alikeOf(props.name, ours.directions)
      .filter((one) => of !== 'direction' || direction !== one.id)
      .map((one) => ({
        key: `direction ${one.id}`,
        text: msg('budget-alike-direction', one.name),
        change: { of: 'direction', direction: one.id } as const
      })),
    ...alikeOf(props.name, activities)
      .filter((one) => activity !== one.id)
      .map((one) => ({
        key: `activity ${one.id}`,
        text: msg('budget-alike-activity', one.name),
        change: { activity: one.id }
      }))
  ]
})

function put(change: { [K in keyof LineSaid]?: LineSaid[K] | readonly string[] }): void {
  said.value = { ...said.value, ...change } as LineSaid
}

/** Takes a proposal; its button goes, so the focus stays in the form. */
function take(change: Parameters<typeof put>[0]): void {
  put(change)
  root.value?.querySelector<HTMLElement>('[data-note] input')?.focus()
}

function submit(): void {
  if (!props.isSaving && isGiven.value && props.changed === undefined) emit('save')
}

/** Escape closes the form, but first a list of choices that is open in it. */
function escape(event: KeyboardEvent): void {
  if ((event.target as HTMLElement).getAttribute('aria-expanded') !== 'true') emit('close')
}

onMounted(() => {
  root.value?.querySelector<HTMLElement>('input:checked, [data-note] input')?.focus()
})
</script>

<template>
  <form ref="root" class="said" @submit.prevent="submit" @keydown.esc="escape">
    <template v-if="name !== undefined">
      <cdx-field is-fieldset :disabled="isSaving">
        <template #label>{{ msg('budget-pair-what', name) }}</template>
        <cdx-radio
          :model-value="said.of"
          :name="`${id}-of`"
          input-value="nothing"
          @update:model-value="put({ of: 'nothing' })"
        >
          {{ above === undefined ? msg('budget-pair-nothing') : msg('budget-pair-above', above) }}
        </cdx-radio>
        <cdx-radio
          v-if="view.ours.programmes.length"
          :model-value="said.of"
          :name="`${id}-of`"
          input-value="programmes"
          @update:model-value="put({ of: 'programmes' })"
        >
          {{ msg('budget-pair-programmes') }}
        </cdx-radio>
        <div v-if="said.of === 'programmes'" class="said__within">
          <div
            v-for="group in groups"
            :key="group.key"
            role="group"
            :aria-labelledby="`${id}-in-${group.key}`"
          >
            <p :id="`${id}-in-${group.key}`" class="said__group">{{ group.name }}</p>
            <cdx-checkbox
              v-for="one in group.own"
              :key="one.id"
              :model-value="said.programmes"
              :input-value="one.id"
              @update:model-value="put({ programmes: $event as string[] })"
            >
              {{ one.name }}
            </cdx-checkbox>
          </div>
        </div>
        <cdx-radio
          v-if="view.ours.directions.length"
          :model-value="said.of"
          :name="`${id}-of`"
          input-value="direction"
          @update:model-value="put({ of: 'direction' })"
        >
          {{ msg('budget-pair-direction') }}
        </cdx-radio>
        <div v-if="said.of === 'direction'" class="said__within">
          <cdx-radio
            v-for="one in view.ours.directions"
            :key="one.id"
            :model-value="said.direction ?? undefined"
            :name="`${id}-direction`"
            :input-value="one.id"
            @update:model-value="put({ direction: String($event) })"
          >
            {{ one.name }}
          </cdx-radio>
        </div>
      </cdx-field>
      <cdx-field v-if="view.activities.length" :disabled="isSaving">
        <template #label>{{ msg('budget-pair-activity') }}</template>
        <cdx-select
          :selected="said.activity ?? none"
          :menu-items="activities"
          :aria-label="msg('budget-pair-activity')"
          @update:selected="put({ activity: String($event) || null })"
        />
      </cdx-field>
      <p v-for="{ key, text, change } in proposals" :key="key" class="said__proposal">
        <cdx-button type="button" :disabled="isSaving" @click="take(change)">{{ text }}</cdx-button>
      </p>
    </template>
    <cdx-field data-note :disabled="isSaving">
      <template #label>{{ msg('budget-note') }}</template>
      <cdx-text-input
        :model-value="said.note"
        autocomplete="off"
        @update:model-value="put({ note: String($event) })"
      />
    </cdx-field>
    <budget-changed
      v-if="changed !== undefined"
      :now="changed"
      :taking="msg(name === undefined ? 'budget-changed-theirs' : 'budget-changed-take')"
      @take="emit('take')"
      @leave="emit('leave')"
    />
    <p class="said__buttons">
      <cdx-button
        type="submit"
        action="progressive"
        weight="primary"
        :disabled="isSaving || !isGiven || changed !== undefined"
      >
        {{ msg('save') }}
      </cdx-button>
      <cdx-button type="button" :disabled="isSaving" @click="emit('close')">
        {{ msg('cancel') }}
      </cdx-button>
    </p>
    <p v-if="isSaving" role="status">{{ msg('being-saved') }}</p>
    <p v-if="problem !== undefined && !(changed !== undefined && problem === 'changed')" class="said__problem" role="alert">
      <not-saved-text of="line" :problem="problem" />
    </p>
  </form>
</template>

<style scoped>
.said {
  max-width: 36rem;
  margin-top: 0.75rem;
}

.said p {
  margin: 0.5rem 0;
}

.said__within {
  margin: 0 0 0.75rem 1.75rem;
}

.said .said__group {
  margin: 0.25rem 0;
  color: var(--color-subtle);
}

.said__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

/* A name in it may be long, and Codex would cut it. */
.said__proposal > button {
  max-width: 100%;
  height: auto;
  white-space: normal;
  overflow-wrap: anywhere;
  text-align: start;
}

.said__problem {
  color: var(--color-error);
}
</style>
