<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed, nextTick, ref, useId, useTemplateRef } from 'vue'

import type { BudgetAnswer, BudgetFundView, BudgetLineView, FundInYearView, MoveView } from '../api/types'
import { dayText, moneyText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { noMove } from '../state/spending'
import { afterRefusal, allLines, type BudgetNotSaved, lineId, useBudget } from '../state/useBudget'
import { lineText } from './budgetTexts'
import CategoryTotals from './CategoryTotals.vue'
import ConfirmDialog from './ConfirmDialog.vue'
import { periodText } from './expenseTexts'
import MoveForm from './MoveForm.vue'
import NotSavedText from './NotSavedText.vue'
import TableBox from './TableBox.vue'

/** What was spent on a line by month, and what was moved from it and to it. */
const props = defineProps<{
  view: BudgetAnswer
  fund: BudgetFundView
  shown: FundInYearView
  line: BudgetLineView
  /** Whether what the payments make is shown; the moves are always. */
  showsPayments: boolean
}>()

const { spending } = useBudget()
const { moves } = spending
const id = useId()
const root = useTemplateRef('root')

const key = computed(() => lineId(props.view.year, props.shown.fund, props.line.key))
const change = computed(() => moves.get(key.value))
/** All but the line itself, those that it is a part of and its own parts. */
const targets = computed(() => {
  const near = new Set(allLines([props.line]).map((line) => line.key))
  const isAbove = (line: BudgetLineView): boolean =>
    allLines(line.under).some((one) => one.key === props.line.key)
  return allLines(props.shown.lines).filter((line) => !near.has(line.key) && !isAbove(line))
})

/** The move that a person is asked about before it is taken back. */
const asked = ref<MoveView>()
const isTaking = ref(false)
const problem = ref<BudgetNotSaved>()

function moveText({ from, to, date, amount, reason }: MoveView): string {
  const isFrom = from === props.line.key
  const other = isFrom ? to : from
  const line = allLines(props.shown.lines).find((one) => one.key === other)
  const name = line ? lineText(line) : other
  return msg(isFrom ? 'move-to' : 'move-from', dayText(date), moneyText(amount), name, reason)
}

function open(): void {
  const title = msg('finding-act', lineText(props.line), msg('move-open'))
  moves.set(key.value, { said: noMove, basis: noMove, title, isSaving: false })
}

async function close(): Promise<void> {
  if (change.value?.isSaving) return
  moves.delete(key.value)
  await focus('[data-move]')
}

async function save(): Promise<void> {
  const now = change.value
  if (!now || now.isSaving) return
  const { said, basis, title } = now
  const mine = key.value
  moves.set(mine, { said, basis, title, isSaving: true })
  const problem = await spending.addMove(props.shown.fund, props.line.key, said)
  if (problem === undefined) moves.delete(mine)
  else moves.set(mine, { said, basis, title, isSaving: false, problem })
  await focus(problem === undefined ? '[data-move]' : afterRefusal)
}

async function takeBack(): Promise<void> {
  const move = asked.value
  asked.value = undefined
  if (!move || isTaking.value) return
  isTaking.value = true
  problem.value = await spending.takeBack(props.shown.fund, move)
  isTaking.value = false
  await nextTick()
  await focus('[data-move], form input')
}

/** Unless a person went elsewhere. */
async function focus(what: string): Promise<void> {
  await nextTick()
  const now = document.activeElement
  if (now === document.body || !now?.isConnected) root.value?.querySelector<HTMLElement>(what)?.focus()
}
</script>

<template>
  <div ref="root" class="line">
    <template v-if="showsPayments && line.months.length">
      <p class="spending__heading">{{ msg('months-title') }}</p>
      <table-box low :label="msg('finding-act', lineText(line), msg('months-title'))" class="spending__months">
        <thead>
          <tr>
            <th scope="col">{{ msg('months-month') }}</th>
            <th scope="col" class="spending__sum">
              {{ msg('budget-in-currency', msg('spent-column'), fund.currency) }}
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="{ month, amount } in line.months" :key="month">
            <th scope="row">{{ periodText(month) }}</th>
            <td class="spending__sum">{{ moneyText(amount) }}</td>
          </tr>
        </tbody>
      </table-box>
    </template>
    <template v-if="showsPayments && line.categories.some(({ category }) => category !== null)">
      <p class="spending__heading">{{ msg('by-category') }}</p>
      <category-totals
        :view="view"
        :sums="line.categories"
        :currency="fund.currency"
        :label="msg('finding-act', lineText(line), msg('by-category'))"
      />
    </template>
    <template v-if="line.moves.length">
      <p :id="`${id}-moves`" class="spending__heading">{{ msg('moves-title') }}</p>
      <ul :aria-labelledby="`${id}-moves`">
        <li v-for="move in line.moves" :key="move.at">
          {{ moveText(move) }}
          <template v-if="move.outsideFund">{{ ' ' }}{{ msg('move-outside') }}</template>
          <cdx-button
            weight="quiet"
            :disabled="isTaking"
            :aria-label="msg('finding-act', moveText(move), msg('take-back'))"
            @click="asked = move"
          >
            {{ msg('take-back') }}
          </cdx-button>
        </li>
      </ul>
    </template>
    <p v-if="isTaking" role="status">{{ msg('being-saved') }}</p>
    <p v-if="problem !== undefined" class="spending__problem" role="alert">
      <not-saved-text of="line" :problem="problem" />
    </p>
    <move-form
      v-if="change"
      :model-value="change.said"
      :fund="fund"
      :from="line"
      :targets="targets"
      :is-saving="change.isSaving"
      :problem="change.problem"
      @update:model-value="change.said = $event"
      @save="save"
      @close="close"
    />
    <p v-else-if="targets.length">
      <cdx-button
        data-move
        :aria-label="msg('finding-act', line.name, msg('move-open'))"
        @click="open"
      >
        {{ msg('move-open') }}
      </cdx-button>
    </p>
    <confirm-dialog
      v-if="asked"
      :title="msg('move-back-title')"
      :action="msg('take-back')"
      destructive
      @confirm="takeBack"
      @close="asked = undefined"
    >
      {{ moveText(asked) }}
    </confirm-dialog>
  </div>
</template>

<style scoped>
.line p {
  margin: 0.25rem 0;
}

.line ul {
  margin: 0.25rem 0;
  padding-inline-start: 1.25rem;
}

.line .spending__heading {
  font-weight: var(--font-weight-bold);
}

.spending__months {
  max-width: 24rem;
}

.spending__months .spending__sum {
  text-align: end;
}

.spending__problem {
  color: var(--color-error);
}
</style>
