<script setup lang="ts">
import { computed, nextTick, useId, useTemplateRef } from 'vue'

import type { BudgetAnswer, BudgetFindingView, FundInYearView } from '../api/types'
import { numberText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { allLines, explainedId } from '../state/useBudget'
import type { Tree } from '../state/useTree'
import BudgetFinding from './BudgetFinding.vue'
import { lineText } from './budgetTexts'
import { notReadText } from './findingTexts'
import GroupToggle from './GroupToggle.vue'

/** What does not add up in a fund, or that all does, and what was not compared. */
const props = defineProps<{ view: BudgetAnswer; shown: FundInYearView; tree: Tree }>()

const id = useId()
const heading = useTemplateRef('heading')
const explainedKey = computed(() => explainedId(props.view.year, props.shown.fund))
const explainedOpen = computed(() => props.tree.isOpen(explainedKey.value))

const lines = computed(() => allLines(props.shown.lines))
const hasReported = computed(() =>
  [...lines.value, props.shown.total].some(({ reported }) => reported !== null)
)
const total = computed(() => props.view.page?.total ?? null)
const isCompared = computed(
  () => hasReported.value && total.value !== null && props.shown.notCompared === null
)
/** What is said when nothing is left to look at. */
const allWell = computed(() => {
  if (props.shown.explained.length) return msg('findings-all-explained')
  return msg(isCompared.value ? 'budget-adds-up-page' : 'budget-adds-up')
})
/** Why what was spent was not compared with the page; a plan that has none lacks nothing. */
const why = computed(() => {
  if (props.shown.notCompared !== null) return msg(`budget-page-${props.shown.notCompared}`)
  if (!hasReported.value) return undefined
  if (props.view.page === null) return msg('budget-page-unknown')
  const { total, notRead } = props.view.page
  return total === null && !notRead.length ? msg('budget-page-no-total') : undefined
})
const notRead = computed(() => (hasReported.value ? (props.view.page?.notRead ?? []) : []))

function lineOf({ line }: BudgetFindingView): string {
  const found = lines.value.find(({ key }) => key === line)
  return found ? lineText(found) : (line ?? '')
}

/** The card went to another place, and the focus with it, unless a person went elsewhere. */
async function moved(): Promise<void> {
  await nextTick()
  if (document.activeElement === document.body) heading.value?.focus()
}
</script>

<template>
  <div class="checks">
    <template v-if="shown.findings.length">
      <h4 :id="`${id}-open`" ref="heading" class="checks__heading" tabindex="-1">
        {{ msg('budget-checks', numberText(shown.findings.length)) }}
      </h4>
      <ul class="checks__list" :aria-labelledby="`${id}-open`">
        <budget-finding
          v-for="finding in shown.findings"
          :key="finding.key"
          :finding="finding"
          :year="view.year"
          :line="lineOf(finding)"
          :saved="moved"
        />
      </ul>
    </template>
    <p v-else ref="heading" tabindex="-1">{{ allWell }}</p>
    <p v-if="why !== undefined">{{ why }}</p>
    <template v-if="notRead.length">
      <p :id="`${id}-not-read`">{{ msg('budget-page-not-read') }}</p>
      <ul :aria-labelledby="`${id}-not-read`">
        <li v-for="(one, at) in notRead" :key="at">{{ notReadText(one) }}</li>
      </ul>
    </template>
    <template v-if="shown.explained.length">
      <h4 :id="`${id}-explained`" class="checks__heading">
        <group-toggle
          :name="msg('findings-explained', numberText(shown.explained.length))"
          :open="explainedOpen"
          @toggle="tree.toggle(explainedKey)"
        />
      </h4>
      <ul v-if="explainedOpen" class="checks__list" :aria-labelledby="`${id}-explained`">
        <budget-finding
          v-for="{ finding, reason } in shown.explained"
          :key="finding.key"
          :finding="finding"
          :year="view.year"
          :line="lineOf(finding)"
          :reason="reason"
          :saved="moved"
        />
      </ul>
    </template>
  </div>
</template>

<style scoped>
.checks {
  overflow-wrap: anywhere;
}

.checks p {
  margin: 0.5rem 0;
}

.checks__heading {
  margin: 0.75rem 0 0.5rem;
  font-size: var(--font-size-medium);
}

.checks .checks__list {
  display: grid;
  gap: 0.5rem;
  margin: 0;
  padding: 0;
  list-style: none;
}
</style>
