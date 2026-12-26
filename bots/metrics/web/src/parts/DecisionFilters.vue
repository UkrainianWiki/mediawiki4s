<script setup lang="ts">
import { CdxField, CdxSelect } from '@wikimedia/codex'
import { computed } from 'vue'

import type { CardView } from '../api/types'
import { msg } from '../i18n/messages'
import { activityText } from './decisionTexts'
import { ruleText } from './reportTexts'

/** Which of the `cards` are shown: those of an activity, of a rule, and those that wait. */
const props = defineProps<{ cards: CardView[] }>()

/** The id of the activity, the rule, and whether only what waits for a decision is shown. */
const activity = defineModel<string | null>('activity', { required: true })
const rule = defineModel<string | null>('rule', { required: true })
const onlyUndecided = defineModel<boolean>('onlyUndecided', { required: true })

/** Stands for all in a list, whose values cannot be `null`. */
const all = ''

const activities = computed(() => {
  const names = new Map(props.cards.map((card) => [card.activity, activityText(card)]))
  return [
    { value: all, label: msg('filter-all-activities') },
    ...[...names].map(([value, label]) => ({ value, label }))
  ]
})
const rules = computed(() => [
  { value: all, label: msg('filter-all-rules') },
  ...[...new Set(props.cards.map((card) => card.rule))].map((value) => ({
    value,
    label: ruleText(value)
  }))
])
const shown = computed(() => [
  { value: 'undecided', label: msg('filter-undecided') },
  { value: 'all', label: msg('filter-all') }
])
</script>

<template>
  <div class="filters">
    <cdx-field v-if="activities.length > 2" class="filters__one">
      <template #label>{{ msg('filter-activity') }}</template>
      <cdx-select
        :selected="activity ?? all"
        :menu-items="activities"
        :menu-config="{ visibleItemLimit: 10 }"
        :aria-label="msg('filter-activity')"
        @update:selected="activity = $event || null"
      />
    </cdx-field>
    <cdx-field v-if="rules.length > 2" class="filters__one">
      <template #label>{{ msg('filter-rule') }}</template>
      <cdx-select
        :selected="rule ?? all"
        :menu-items="rules"
        :aria-label="msg('filter-rule')"
        @update:selected="rule = $event || null"
      />
    </cdx-field>
    <cdx-field class="filters__one">
      <template #label>{{ msg('filter-show') }}</template>
      <cdx-select
        :selected="onlyUndecided ? 'undecided' : 'all'"
        :menu-items="shown"
        :aria-label="msg('filter-show')"
        @update:selected="onlyUndecided = $event === 'undecided'"
      />
    </cdx-field>
  </div>
</template>

<style scoped>
.filters {
  display: flex;
  flex-wrap: wrap;
  gap: 0.75rem 1rem;
  margin: 1rem 0;
}

.filters__one {
  flex: 0 1 18rem;
  min-width: 0;
  margin: 0;
}

.filters__one :deep(.cdx-select-vue),
.filters__one :deep(.cdx-select-vue__handle) {
  width: 100%;
  min-width: 0;
}
</style>
