<script setup lang="ts">
import { computed, nextTick, useId, useTemplateRef } from 'vue'

import type { BudgetAnswer, BudgetFindingView, FundInYearView } from '../api/types'
import { numberText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import {
  allLines,
  explainedId,
  findingsId,
  isOverBudget,
  reasonId,
  useBudget
} from '../state/useBudget'
import type { Tree } from '../state/useTree'
import BudgetFinding from './BudgetFinding.vue'
import { lineText } from './budgetTexts'
import { notReadText } from './findingTexts'
import GroupToggle from './GroupToggle.vue'

/**
 * What does not add up in a fund, or that all does, and what was not compared. Lines over their
 * budget are told at the lines.
 */
const props = defineProps<{ view: BudgetAnswer; shown: FundInYearView; tree: Tree }>()

const id = useId()
const heading = useTemplateRef('heading')
const { reasons } = useBudget()
const explainedKey = computed(() => explainedId(props.view.year, props.shown.fund))
const explainedOpen = computed(() => props.tree.isOpen(explainedKey.value))

/** More than so many are closed until a person opens them. */
const mostOpen = 3

const openKey = computed(() => findingsId(props.view.year, props.shown.fund))
const findings = computed(() => props.shown.findings.filter((one) => !isOverBudget(one)))
const explained = computed(() => props.shown.explained.filter(({ finding }) => !isOverBudget(finding)))
const isLong = computed(() => findings.value.length > mostOpen)
/** Of a closed list those that a person began to explain. */
const drawn = computed(() =>
  isLong.value && !props.tree.isOpen(openKey.value)
    ? findings.value.filter(({ key }) => reasons.has(reasonId(props.view.year, undefined, key)))
    : findings.value
)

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
  if (explained.value.length) return msg('findings-all-explained')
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
/** Why it was not compared with the single payments, where the project has tables of them. */
const whyNotSpent = computed(() => {
  const { spentNotCompared } = props.shown
  if (!hasReported.value || !props.view.tables.chosen.length) return undefined
  if (spentNotCompared === null || spentNotCompared === 'year-not-over') return undefined
  return msg(`spent-not-${spentNotCompared}`)
})
const notRead = computed(() => (hasReported.value ? (props.view.page?.notRead ?? []) : []))

function lineOf({ line }: BudgetFindingView): string {
  const found = lines.value.find(({ key }) => key === line)
  return found ? lineText(found) : (line ?? '')
}

/** The card went to another place, and the focus with it, unless a person went elsewhere. */
async function moved(): Promise<void> {
  await nextTick()
  if (document.activeElement !== document.body) return
  ;(heading.value?.querySelector('button') ?? heading.value)?.focus()
}
</script>

<template>
  <div class="checks">
    <template v-if="findings.length">
      <h4 :id="`${id}-open`" ref="heading" class="checks__heading" tabindex="-1">
        <group-toggle
          v-if="isLong"
          :name="msg('budget-checks', numberText(findings.length))"
          :open="tree.isOpen(openKey)"
          @toggle="tree.toggle(openKey)"
        />
        <template v-else>{{ msg('budget-checks', numberText(findings.length)) }}</template>
      </h4>
      <ul v-if="drawn.length" class="checks__list" :aria-labelledby="`${id}-open`">
        <budget-finding
          v-for="finding in drawn"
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
    <p v-if="whyNotSpent !== undefined">{{ whyNotSpent }}</p>
    <template v-if="notRead.length">
      <p :id="`${id}-not-read`">{{ msg('budget-page-not-read') }}</p>
      <ul :aria-labelledby="`${id}-not-read`">
        <li v-for="(one, at) in notRead" :key="at">{{ notReadText(one) }}</li>
      </ul>
    </template>
    <template v-if="explained.length">
      <h4 :id="`${id}-explained`" class="checks__heading">
        <group-toggle
          :name="msg('findings-explained', numberText(explained.length))"
          :open="explainedOpen"
          @toggle="tree.toggle(explainedKey)"
        />
      </h4>
      <ul v-if="explainedOpen" class="checks__list" :aria-labelledby="`${id}-explained`">
        <budget-finding
          v-for="{ finding, reason } in explained"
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
