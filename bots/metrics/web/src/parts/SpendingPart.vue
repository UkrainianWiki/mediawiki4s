<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed, nextTick, ref, useId, useTemplateRef } from 'vue'

import type { BudgetAnswer } from '../api/types'
import { listText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { nameOf } from '../state/spending'
import { afterRefusal, type BudgetNotSaved, useBudget } from '../state/useBudget'
import type { Tree } from '../state/useTree'
import ConfirmDialog from './ConfirmDialog.vue'
import ExpenseColumns from './ExpenseColumns.vue'
import { tallyText } from './expenseTexts'
import NotSavedText from './NotSavedText.vue'
import SpendingRates from './SpendingRates.vue'
import SpendingTable from './SpendingTable.vue'
import UnusedPayments from './UnusedPayments.vue'
import WithReason from './WithReason.vue'
import WrittenWays from './WrittenWays.vue'

/**
 * From which tables it is known what was spent, and what of them is not on a line of the budget. The
 * tables are of all funds, so this stands once, before them.
 */
const props = defineProps<{ view: BudgetAnswer; tree: Tree }>()
/** To the list of single payments, or to the money received in it. */
const emit = defineEmits<{ put: []; received: [] }>()

const { spending } = useBudget()
const { table: form, news } = spending
const id = useId()
const root = useTemplateRef('root')
const heading = useTemplateRef('heading')
const unused = useTemplateRef('unused')

const tables = computed(() => props.view.tables)
/** The table that a person is asked about before it is taken away. */
const removed = ref<string>()
/** Those in whose place that table alone stands. */
const countedAgain = computed(
  () => tables.value.chosen.find(({ name }) => name === removed.value)?.countAgain ?? []
)
/** How many payments wait for nothing but a line. */
const waiting = computed(() =>
  props.view.unused
    .filter(({ needsLine }) => needsLine)
    .reduce((rows, { paid }) => rows + paid.rows, 0)
)
const isSaving = ref(false)
const problem = ref<BudgetNotSaved>()

const told = computed(() => {
  const { of, name } = news.value ?? {}
  if (name === undefined) return ''
  if (of === 'removed') return msg('expense-removed', name)
  const now = tables.value.chosen.find((one) => one.name === name)
  if (!now) return ''
  if (now.problem) return msg('expense-saved-unread', name)
  return msg('expense-saved', name, now.onLines, now.notOnLines)
})

async function open(name?: string): Promise<void> {
  problem.value = undefined
  await spending.openTable(name)
}

/** Opens the form for a table of a `fund`, unless one is open: what is typed there is not lost. */
async function addTable(fund: string): Promise<void> {
  if (!form.value && !isSaving.value && tables.value.files.length) {
    await open()
    const now = spending.table.value
    if (now) form.value = { ...now, asked: { ...now.asked, fund } }
  } else {
    // Either the form is there, or it is told where to put a file.
    const there = root.value?.querySelector<HTMLElement>('form h4')
    ;(there ?? heading.value)?.focus()
  }
}

/** Opens the form for the columns of the table `name`, unless another is open. */
async function changeColumns(name: string): Promise<void> {
  if (!form.value && !isSaving.value) await open(name)
  else root.value?.querySelector<HTMLElement>('form h4')?.focus()
}

async function close(): Promise<void> {
  const of = form.value?.of
  form.value = undefined
  await focus(of)
}

async function save(): Promise<void> {
  if (!form.value) return
  const name = nameOf(form.value.asked)
  const why = await spending.saveTable()
  if (why === undefined) await focus(name)
  else {
    await nextTick()
    if (isFree()) root.value?.querySelector<HTMLElement>(afterRefusal)?.focus()
  }
}

async function change(what: () => Promise<BudgetNotSaved | undefined>): Promise<void> {
  if (isSaving.value) return
  isSaving.value = true
  problem.value = undefined
  problem.value = await what()
  isSaving.value = false
  await nextTick()
  if (isFree()) heading.value?.focus()
}

async function remove(): Promise<void> {
  const name = removed.value!
  removed.value = undefined
  await change(() => spending.removeTable(name))
}

async function replace(name: string, other: string, isIn: boolean): Promise<void> {
  await change(() => spending.replace(name, other, isIn))
}

/** To the button of the table `name`, else to that which adds one. */
async function focus(name?: string): Promise<void> {
  await nextTick()
  if (!isFree()) return
  const buttons = [...(root.value?.querySelectorAll<HTMLElement>('[data-table]') ?? [])]
  const own = buttons.find((one) => one.dataset.table === name)
  const other = root.value?.querySelector<HTMLElement>('[data-add]')
  ;(own ?? other ?? heading.value)?.focus()
}

/** Whether the focus was lost with what had it, and no person went elsewhere. */
function isFree(): boolean {
  const now = document.activeElement
  return now === null || now === document.body
}

defineExpose({
  addTable,
  changeColumns,
  /** Shows why payments are not counted. */
  showWhy: () => (unused.value?.isThere ? unused.value.focus() : heading.value?.focus())
})
</script>

<template>
  <section ref="root" class="spending" :aria-labelledby="id">
    <h3 :id="id" ref="heading" class="spending__heading" tabindex="-1">
      {{ msg('spending-title', view.year) }}
    </h3>
    <p v-if="!tables.chosen.length">{{ msg('spending-none') }}</p>
    <p v-if="tables.problem !== null">
      <with-reason message="spending-settings" :why="tables.problem" />
    </p>
    <ul v-if="tables.chosen.length" class="spending__tables" :aria-label="msg('spending-tables')">
      <spending-table
        v-for="table in tables.chosen"
        :key="table.name"
        :view="view"
        :table="table"
        :disabled="isSaving || form?.isSaving === true || form !== undefined"
        @change="open(table.name)"
        @remove="removed = table.name"
        @replace="(other, isIn) => replace(table.name, other, isIn)"
      />
    </ul>
    <p v-if="tables.filesProblem !== null">{{ msg('spending-files-problem') }}</p>
    <p v-else-if="!tables.files.length">{{ msg('spending-where') }}</p>
    <p v-if="tables.toSaveAgain.length">
      {{ msg('spending-save-again', listText(tables.toSaveAgain), tables.toSaveAgain.length) }}
    </p>
    <expense-columns
      v-if="form"
      :key="form.of ?? ''"
      :view="view"
      :form="form"
      @save="save"
      @close="close"
    />
    <p v-else-if="tables.files.length">
      <cdx-button data-add :disabled="isSaving" @click="open()">{{ msg('expense-add') }}</cdx-button>
    </p>
    <p role="status" :class="{ page__unseen: !told && !isSaving }">
      {{ isSaving ? msg('being-saved') : told }}
    </p>
    <p v-if="problem !== undefined" class="spending__problem" role="alert">
      <not-saved-text of="line" :problem="problem" />
    </p>
    <p v-if="view.uncounted.paid.rows">
      {{ msg('spending-uncounted', tallyText(view.uncounted.paid)) }}
    </p>
    <spending-rates :view="view" @done="heading?.focus()" />
    <written-ways :view="view" :tree="tree" @done="heading?.focus()" />
    <unused-payments ref="unused" :view="view" @received="emit('received')" />
    <p v-if="tables.chosen.length">
      <cdx-button data-payments @click="emit('put')">
        {{ waiting ? msg('payments-open-waiting', waiting) : msg('payments-open') }}
      </cdx-button>
    </p>
    <confirm-dialog
      v-if="removed !== undefined"
      :title="msg('expense-remove-title', removed)"
      :action="msg('expense-remove')"
      destructive
      @confirm="remove"
      @close="removed = undefined"
    >
      {{ msg('expense-remove-means') }}
      <template v-if="countedAgain.length">
        {{ msg('expense-remove-again', listText(countedAgain.map((name) => msg('quoted', name))), countedAgain.length) }}
      </template>
    </confirm-dialog>
  </section>
</template>

<style scoped>
.spending {
  margin-top: 1.5rem;
  overflow-wrap: anywhere;
}

.spending__heading {
  margin: 0;
  font-size: var(--font-size-large);
}

.spending > p {
  margin: 0.5rem 0;
}

.spending__tables {
  display: grid;
  gap: 0.75rem;
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}

.spending__problem {
  color: var(--color-error);
}
</style>
