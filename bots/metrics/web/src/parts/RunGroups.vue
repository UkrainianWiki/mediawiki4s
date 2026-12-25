<script setup lang="ts">
import { computed, useId } from 'vue'

import type { ProgrammePlace, RunActivity } from '../api/types'
import { msg } from '../i18n/messages'
import { useClosed } from '../state/useClosed'
import { groupsOf } from './groups'
import GroupToggle from './GroupToggle.vue'
import RunActivities from './RunActivities.vue'

/**
 * Activities of a count under the directions and the parts of the affiliate's report, or in one
 * list without them.
 */
const props = defineProps<{
  activities: RunActivity[]
  places: ProgrammePlace[]
  /** Whether each group tells how many of its activities are counted, and not only how many it has. */
  going: boolean
  labelledby: string
}>()

const id = useId()
const { isOpen, toggle } = useClosed()

const groups = computed(() => groupsOf(props.activities, props.places))

function sizeText(items: RunActivity[]): string {
  if (!props.going) return msg('group-activities', items.length)
  const counted = items.filter((one) => one.state === 'counted').length
  return msg('group-counted', counted, items.length)
}
</script>

<template>
  <run-activities v-if="!places.length" :activities="activities" :labelledby="labelledby" />
  <template v-for="(group, at) in groups" v-else :key="group.key">
    <h4 v-if="group.name !== null" class="group">
      <group-toggle :name="group.name" :open="isOpen(group.key)" @toggle="toggle(group.key)">
        <span class="group__size">{{ sizeText(group.parts.flatMap((part) => part.items)) }}</span>
      </group-toggle>
    </h4>
    <div v-for="(part, of) in isOpen(group.key) ? group.parts : []" :key="part.key">
      <h5 :id="`${id}-${at}-${of}`" class="group group--part">
        <group-toggle
          :name="part.name ?? msg('no-programme')"
          :open="isOpen(part.key)"
          @toggle="toggle(part.key)"
        >
          <span class="group__size">{{ sizeText(part.items) }}</span>
        </group-toggle>
      </h5>
      <run-activities
        v-if="isOpen(part.key)"
        class="group__items"
        :activities="part.items"
        :labelledby="`${id}-${at}-${of}`"
      />
    </div>
  </template>
</template>

<style scoped>
.group {
  margin: 0.5rem 0 0.25rem;
  font-size: var(--font-size-medium, 1rem);
}

.group--part {
  margin-inline-start: 1.25rem;
}

.group__items {
  margin-inline-start: 2.5rem;
}

.group__size {
  flex: none;
  color: var(--color-subtle, #54595d);
  font-weight: var(--font-weight-normal, 400);
}
</style>
