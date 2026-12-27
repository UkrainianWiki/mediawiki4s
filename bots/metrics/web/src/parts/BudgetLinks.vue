<script setup lang="ts">
import { computed, inject } from 'vue'

import { msg } from '../i18n/messages'
import { allLines, budgetKey, type WantedLine } from '../state/useBudget'

/**
 * Links from a programme or an activity to its lines of the budget. The results are shown to
 * others, so nothing of the budget stands here but the numbers of its lines, and none of it in the
 * address, which the browser keeps in its history.
 */
const props = defineProps<{
  programme?: string
  activity?: string
  /** What the programme or the activity is called. */
  whose: string
  /** The year of the results, when they are of one. */
  year?: number
}>()

const budget = inject(budgetKey, undefined)

const lines = computed(() => {
  const view = budget?.view.value
  if (!view || (props.year !== undefined && view.year !== props.year)) return []
  return view.shown.flatMap(({ fund, lines }) =>
    allLines(lines)
      .filter(({ pays, activity }) =>
        props.programme === undefined
          ? activity !== null && activity === props.activity
          : pays !== null && !pays.inherited && pays.programmes.includes(props.programme)
      )
      .map(({ key, number }) => ({ fund, key, number }))
  )
})

function nameOf(number: string | null): string {
  return number === null
    ? msg('budget-link-bare', props.whose)
    : msg('budget-link-line', props.whose, number)
}

/** The line is told to the tab "Budget" of this page; the link opened in another shows them all. */
function follow(event: MouseEvent, line: WantedLine): void {
  if (!event.ctrlKey && !event.metaKey && !event.shiftKey) budget!.wanted.value = line
}
</script>

<template>
  <span v-if="lines.length" class="budget-links">
    <template v-if="lines.length > 1">{{ msg('budget-links') }}{{ ' ' }}</template>
    <template v-for="({ fund, key, number }, at) in lines" :key="`${fund} ${key}`">
      <a
        class="page__link"
        href="#budget"
        :aria-label="nameOf(number)"
        @click="follow($event, { fund, key })"
        >{{ lines.length > 1 ? (number ?? at + 1) : msg('budget-link') }}</a
      >{{ ' ' }}
    </template>
  </span>
</template>

<style scoped>
.budget-links {
  display: block;
  padding-inline-start: 1.125rem;
  font-size: var(--font-size-small);
  font-weight: var(--font-weight-normal);
}
</style>
