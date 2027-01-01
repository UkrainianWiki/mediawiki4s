<script setup lang="ts">
import { CdxButton, CdxCheckbox, CdxField, CdxRadio } from '@wikimedia/codex'
import { computed, useId } from 'vue'

import type { OursView } from '../api/types'
import { msg } from '../i18n/messages'
import type { PublishedName } from '../state/publishedName'
import { likelyOf, noneOfOurs, programmeText } from './names'

/**
 * Which of the project's programmes, one or several, or which direction a published name is: with
 * the likely ones first. Nothing is chosen but by a person; that it is none of them is a choice too.
 */
const props = defineProps<{
  name: PublishedName
  /** What the name is called on the page. */
  title: string
  ours: OursView
  isSaving: boolean
}>()
/** The ids of what is chosen, or `noneOfOurs`. */
const chosen = defineModel<string[]>({ required: true })
const emit = defineEmits<{ save: [ids: string[]]; close: [] }>()

const id = useId()

const isProgramme = computed(() => props.name.kind === 'programme')

const groups = computed(() => {
  const { directions } = props.ours
  if (!isProgramme.value) {
    const likely = likelyOf(props.name.name, directions)
    const others = directions.filter((one) => !likely.includes(one))
    const name = likely.length ? msg('names-others') : undefined
    return [{ name: msg('names-likely'), own: likely }, { name, own: others }].filter(hasSome)
  }
  const likely = likelyOf(props.name.name, props.ours.programmes)
  const others = props.ours.programmes
    .filter((one) => !likely.includes(one))
    .map((one) => ({ ...one, name: programmeText(props.ours, one) }))
  const isKnown = (direction: string) => directions.some(({ id }) => id === direction)
  return [
    {
      name: msg('names-likely'),
      // No heading tells their directions.
      own: likely.map((one) => ({ ...one, name: programmeText(props.ours, one, true) }))
    },
    ...directions.map(({ id, name }) => ({
      name,
      own: others.filter(({ direction }) => direction === id)
    })),
    { name: msg('names-others'), own: others.filter(({ direction }) => !isKnown(direction)) }
  ].filter(hasSome)
})

/** Several programmes, or none of them. */
const several = computed({
  get: () => chosen.value,
  set: (now) => {
    const isNone = now.includes(noneOfOurs) && !chosen.value.includes(noneOfOurs)
    chosen.value = isNone ? [noneOfOurs] : now.filter((one) => one !== noneOfOurs)
  }
})
const single = computed({
  get: () => chosen.value[0],
  set: (now) => {
    chosen.value = now === undefined ? [] : [now]
  }
})

function hasSome({ own }: { own: unknown[] }): boolean {
  return own.length > 0
}

/** Gives the ids in the project's order. */
function submit(): void {
  if (props.isSaving || !chosen.value.length) return
  const all = isProgramme.value ? props.ours.programmes : props.ours.directions
  emit(
    'save',
    all.map(({ id }) => id).filter((one) => chosen.value.includes(one))
  )
}
</script>

<template>
  <form class="choice" @submit.prevent="submit" @keydown.esc="emit('close')">
    <cdx-field is-fieldset :disabled="isSaving">
      <template #label>
        {{ msg(isProgramme ? 'names-which-programmes' : 'names-which-direction', title) }}
      </template>
      <div
        v-for="({ name: group, own }, at) in groups"
        :key="at"
        :role="group === undefined ? undefined : 'group'"
        :aria-labelledby="group === undefined ? undefined : `${id}-${at}`"
        class="choice__group"
      >
        <p v-if="group !== undefined" :id="`${id}-${at}`" class="choice__name">{{ group }}</p>
        <template v-for="one in own" :key="one.id">
          <cdx-checkbox v-if="isProgramme" v-model="several" :input-value="one.id">
            {{ one.name }}
          </cdx-checkbox>
          <cdx-radio v-else v-model="single" :name="id" :input-value="one.id">
            {{ one.name }}
          </cdx-radio>
        </template>
      </div>
      <div class="choice__group choice__group--none">
        <cdx-checkbox v-if="isProgramme" v-model="several" :input-value="noneOfOurs">
          {{ msg('names-none-programme') }}
        </cdx-checkbox>
        <cdx-radio v-else v-model="single" :name="id" :input-value="noneOfOurs">
          {{ msg('names-none-direction') }}
        </cdx-radio>
      </div>
    </cdx-field>
    <p class="choice__buttons">
      <cdx-button
        type="submit"
        action="progressive"
        weight="primary"
        :disabled="isSaving || !chosen.length"
      >
        {{ msg('save') }}
      </cdx-button>
      <cdx-button type="button" :disabled="isSaving" @click="emit('close')">
        {{ msg('cancel') }}
      </cdx-button>
    </p>
  </form>
</template>

<style scoped>
.choice {
  margin-top: 0.5rem;
}

.choice__group {
  margin-top: 0.75rem;
}

.choice__group--none {
  padding-top: 0.75rem;
  border-top: 1px solid var(--border-color-subtle);
}

.choice .choice__name {
  margin: 0 0 0.375rem;
  color: var(--color-subtle);
  font-weight: var(--font-weight-bold);
}

.choice__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin: 0.75rem 0 0;
}
</style>
