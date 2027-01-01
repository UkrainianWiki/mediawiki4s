<script setup lang="ts">
import {
  CdxButton,
  CdxField,
  CdxMessage,
  CdxRadio,
  CdxSelect,
  CdxTextInput
} from '@wikimedia/codex'
import { computed, nextTick, onMounted, ref, useId, useTemplateRef, watch } from 'vue'

import {
  type BudgetAnswer,
  dateOrders,
  decimals,
  type ExpenseColumn,
  type ExpenseColumns,
  type ExpenseQuestion,
  type ExpenseTableAsked,
  separators,
  trueDateKinds
} from '../api/types'
import { listText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { headingsOf, type TableForm, withColumn } from '../state/spending'
import { useBudget } from '../state/useBudget'
import ColumnSelect from './ColumnSelect.vue'
import ExpensePayments from './ExpensePayments.vue'
import { columnName, expenseProblemText, noteText } from './expenseTexts'
import GroupToggle from './GroupToggle.vue'
import NotSavedText from './NotSavedText.vue'
import WithReason from './WithReason.vue'

/**
 * Which file has the payments, and what is in its columns. What the bot proposes stands there with
 * what the column has, and only what cannot be told without a person is asked.
 */
const props = defineProps<{ view: BudgetAnswer; form: TableForm }>()
const emit = defineEmits<{ save: []; close: [] }>()

const { spending } = useBudget()
const id = useId()
const root = useTemplateRef('root')
const heading = useTemplateRef('heading')

const isMoreOpen = ref(false)
/** Once it is asked it stays in its place. */
const isRowAsked = ref(false)
const row = ref('')

const oneCurrency = ''
const others = ['inFund', 'year'] as const satisfies ExpenseColumn[]
const people = ['payee', 'purpose', 'taxNumber', 'document'] as const satisfies ExpenseColumn[]
const accounts = ['ownAccount', 'otherAccount'] as const satisfies ExpenseColumn[]
/** In the place of values that the bot does not show. */
const madeUp = {
  dates: ['03/04/2026'],
  trueDates: ['2026-04-03'],
  decimal: ['1.234']
}

const asked = computed(() => props.form.asked)
const said = computed({
  get: () => asked.value.columns,
  set: (columns: ExpenseColumns) => put({ columns })
})
const seen = computed(() => props.form.seen)
const problem = computed(() => seen.value?.problem ?? undefined)
const columns = computed(() => (problem.value ? [] : (seen.value?.columns ?? [])))
const isBusy = computed(() => props.form.isSaving)

const files = computed(() => props.view.tables.files.map((value) => ({ value, label: value })))
const sheets = computed(() => props.form.sheets.map((value) => ({ value, label: value })))

/** The questions of the columns that are chosen for what these decide, each once. */
const questions = computed(() => {
  const { date, amount, received, inFund } = said.value
  const money = [amount, received, inFund]
  const find = (of: ExpenseQuestion, names: (string | null)[]) =>
    columns.value
      .filter(({ name }) => names.includes(name))
      .flatMap((one) => one.questions)
      .find(({ question }) => question === of)
  return {
    dates: find('day-or-month', [date]),
    trueDates: find('turned-dates', [date]),
    decimal: find('thousands', money),
    payments: find('negative', money)
  }
})
/** It goes by what the bot saw, so that it stays in its place while a person answers. */
const isPaymentsAsked = computed(
  () =>
    questions.value.payments !== undefined ||
    columns.value.some(({ proposal }) => proposal === 'received') ||
    props.form.basis?.columns.payments != null
)

/** Those of the others that nobody would see behind “More columns”, though they count. */
const seenOthers = computed(() =>
  others.filter(
    (of) =>
      columns.value.some(({ proposal }) => proposal === of) ||
      props.form.basis?.columns[of] != null ||
      (!isMoreOpen.value && said.value[of] !== null)
  )
)
const hiddenOthers = computed(() => others.filter((of) => !seenOthers.value.includes(of)))

const funds = computed(() => {
  const known = props.view.funds.map(({ id, name, currency }) => ({
    value: `fund ${id!}`,
    label: msg('budget-fund-of', name, currency)
  }))
  // One that seems to tell the fund stands first.
  const own = columns.value.toSorted(
    (one, other) => Number(other.proposal === 'fund') - Number(one.proposal === 'fund')
  )
  return [
    { label: msg('budget-fund'), items: known },
    {
      label: msg('expense-columns'),
      items: own.map(({ name }) => ({
        value: `column ${name}`,
        label: msg('expense-fund-column', name)
      }))
    }
  ]
})
const fund = computed(() => {
  if (said.value.fund !== null) return `column ${said.value.fund}`
  return asked.value.fund === null ? null : `fund ${asked.value.fund}`
})
const currencies = computed(() => [
  { value: oneCurrency, label: msg('expense-one-currency') },
  ...columns.value.map(({ name }) => ({ value: name, label: name }))
])
const currencyExamples = computed(
  () => columns.value.find(({ name }) => name === said.value.currency)?.examples ?? []
)
/** That a table seems to have payments of several grants, while they all go to one fund. */
const warnings = computed(() =>
  said.value.fund === null
    ? (seen.value?.notes ?? []).filter(({ note }) => note === 'several-funds')
    : []
)

const isUnanswered = computed(() => {
  const { dates, trueDates, decimal, payments } = questions.value
  const now = said.value
  return (
    (dates !== undefined && now.dates === null) ||
    (trueDates !== undefined && now.trueDates === null) ||
    (decimal !== undefined && now.decimal === null) ||
    (payments !== undefined && now.payments === null)
  )
})
const missing = computed<ExpenseColumn[]>(() => {
  const { date, amount, currency, payments, received } = said.value
  const isCurrency = currency !== null || /^[A-Z]{3}$/.test(asked.value.currency ?? '')
  return [
    ...(date ? [] : ['date' as const]),
    ...(amount ? [] : ['amount' as const]),
    ...(payments === 'own-column' && received === null ? ['received' as const] : []),
    ...(fund.value === null ? ['fund' as const] : []),
    ...(isCurrency ? [] : ['currency' as const])
  ]
})
const isReady = computed(
  () => columns.value.length > 0 && !missing.value.length && !isUnanswered.value
)

/** What can be read in two ways, or something like it. */
function examplesOf(of: keyof typeof madeUp): string {
  const examples = questions.value[of]?.examples ?? []
  return examples.length ? listText(examples) : msg('expense-made-up', listText(madeUp[of]))
}

function put(change: Partial<ExpenseTableAsked>): void {
  if (spending.table.value) spending.table.value = { ...props.form, asked: { ...asked.value, ...change } }
}

function putColumn(of: ExpenseColumn, name: string | null): void {
  said.value = withColumn(said.value, of, name)
}

function putFund(chosen: string): void {
  const [kind] = chosen.split(' ', 1)
  const value = chosen.slice(kind!.length + 1)
  const isColumn = kind === 'column'
  put({ fund: isColumn ? null : value, columns: { ...said.value, fund: isColumn ? value : null } })
}

function look(change: Partial<ReturnType<typeof headingsOf>>): void {
  void spending.look({ ...headingsOf(asked.value), ...change })
}

function submit(): void {
  if (!isBusy.value && isReady.value) emit('save')
}

/** Escape closes the form, but first a list of choices that is open in it. */
function escape(event: KeyboardEvent): void {
  const isOpen = (event.target as HTMLElement).getAttribute('aria-expanded') === 'true'
  if (!isOpen && !isBusy.value) emit('close')
}

watch(
  seen,
  (now) => {
    if (!now) return
    const isProblem = ['which-row', 'no-row', 'payment-row'].includes(now.problem?.problem ?? '')
    if (isProblem || (!now.problem && now.head === null)) isRowAsked.value = true
    row.value = now.head === null ? row.value : String(now.head)
  },
  { immediate: true }
)

onMounted(async () => {
  await nextTick()
  if (props.form.isKnown) heading.value?.focus()
  else root.value?.querySelector<HTMLElement>('[role=combobox]:not([aria-disabled=true]), button')?.focus()
})
</script>

<template>
  <form
    ref="root"
    class="columns"
    :aria-label="msg('expense-form')"
    @submit.prevent="submit"
    @keydown.esc="escape"
  >
    <h4 ref="heading" class="columns__heading" tabindex="-1">
      {{ form.of === undefined ? msg('expense-add') : msg('finding-act', form.of, msg('expense-change')) }}
    </h4>
    <p>{{ msg('expense-once') }}</p>
    <p v-if="form.isKnown">{{ msg('expense-already') }}</p>
    <cdx-field v-if="form.of === undefined" :disabled="isBusy">
      <template #label>{{ msg('budget-file') }}</template>
      <cdx-select
        :selected="asked.file || null"
        :menu-items="files"
        :default-label="msg('expense-choose')"
        :menu-config="{ visibleItemLimit: 8 }"
        :aria-label="msg('budget-file')"
        @update:selected="look({ file: String($event), sheet: null, head: null, separator: null })"
      />
    </cdx-field>
    <p role="status" :class="{ page__unseen: !form.isLooking }">
      {{ form.isLooking ? msg('expense-reading') : '' }}
    </p>
    <template v-if="form.notSeen !== undefined">
      <cdx-message type="error" class="columns__notice">
        <template v-if="form.notSeen === 'no-answer'">{{ msg('budget-no-answer') }}</template>
        <with-reason v-else message="expense-not-read" :why="form.notSeen.why" />
        <p>
          <cdx-button type="button" @click="look({})">{{ msg('budget-read-again') }}</cdx-button>
        </p>
      </cdx-message>
    </template>
    <cdx-message
      v-if="problem"
      :type="problem.problem.startsWith('which') ? 'notice' : 'error'"
      class="columns__notice"
    >
      <template v-if="expenseProblemText(problem) !== undefined">
        {{ expenseProblemText(problem) }}
      </template>
      <with-reason v-else message="expense-not-read" :why="problem.text" />
    </cdx-message>
    <cdx-field v-if="sheets.length" :disabled="isBusy">
      <template #label>{{ msg('budget-sheet') }}</template>
      <cdx-select
        :selected="asked.sheet"
        :menu-items="sheets"
        :default-label="msg('expense-choose')"
        :aria-label="msg('budget-sheet')"
        @update:selected="look({ sheet: String($event), head: null, separator: null })"
      />
    </cdx-field>
    <cdx-field v-if="problem?.problem === 'which-separator'" is-fieldset :disabled="isBusy">
      <template #label>{{ msg('expense-separator') }}</template>
      <cdx-radio
        v-for="one in separators"
        :key="one"
        :model-value="said.separator ?? undefined"
        :name="`${id}-separator`"
        :input-value="one"
        @update:model-value="look({ separator: one })"
      >
        {{ msg(`expense-separator-${one}`) }}
      </cdx-radio>
    </cdx-field>
    <div v-if="isRowAsked && (seen || form.isLooking)" class="columns__row">
      <cdx-field :disabled="isBusy">
        <template #label>{{ msg('expense-head') }}</template>
        <cdx-text-input v-model="row" inputmode="numeric" autocomplete="off" :aria-label="msg('expense-head')" />
        <template #help-text>{{ msg('expense-head-means') }}</template>
      </cdx-field>
      <cdx-button
        type="button"
        :disabled="isBusy || !/^\d{1,6}$/.test(row.trim())"
        @click="look({ head: Number(row) })"
      >
        {{ msg('expense-head-look') }}
      </cdx-button>
    </div>

    <template v-if="columns.length">
      <column-select
        of="date"
        :columns="columns"
        :model-value="said.date"
        required
        :disabled="isBusy"
        @update:model-value="putColumn('date', $event)"
      />
      <cdx-field v-if="questions.dates" is-fieldset :disabled="isBusy" class="columns__question">
        <template #label>{{ msg('expense-dates', questions.dates.heading) }}</template>
        <template #description>{{ examplesOf('dates') }}</template>
        <cdx-radio
          v-for="one in dateOrders"
          :key="one"
          :model-value="said.dates ?? undefined"
          :name="`${id}-dates`"
          :input-value="one"
          @update:model-value="said = { ...said, dates: one }"
        >
          {{ msg(`expense-dates-${one}`) }}
        </cdx-radio>
      </cdx-field>
      <cdx-field v-if="questions.trueDates" is-fieldset :disabled="isBusy" class="columns__question">
        <template #label>{{ msg('expense-trueDates', questions.trueDates.heading) }}</template>
        <template #description>{{ examplesOf('trueDates') }}</template>
        <cdx-radio
          v-for="one in trueDateKinds"
          :key="one"
          :model-value="said.trueDates ?? undefined"
          :name="`${id}-true-dates`"
          :input-value="one"
          @update:model-value="said = { ...said, trueDates: one }"
        >
          {{ msg(`expense-trueDates-${one}`) }}
        </cdx-radio>
      </cdx-field>
      <column-select
        of="amount"
        :columns="columns"
        :model-value="said.amount"
        required
        money
        :disabled="isBusy"
        @update:model-value="putColumn('amount', $event)"
      />
      <cdx-field v-if="questions.decimal" is-fieldset :disabled="isBusy" class="columns__question">
        <template #label>{{ msg('expense-decimal', questions.decimal.heading) }}</template>
        <template #description>{{ examplesOf('decimal') }}</template>
        <cdx-radio
          v-for="one in decimals"
          :key="one"
          :model-value="said.decimal ?? undefined"
          :name="`${id}-decimal`"
          :input-value="one"
          @update:model-value="said = { ...said, decimal: one }"
        >
          {{ msg(`expense-decimal-${one}`) }}
        </cdx-radio>
      </cdx-field>
      <expense-payments v-if="isPaymentsAsked" v-model="said" :columns="columns" :disabled="isBusy" />
      <column-select
        of="line"
        :columns="columns"
        :model-value="said.line"
        :disabled="isBusy"
        @update:model-value="putColumn('line', $event)"
      >
        {{ msg('expense-line-means') }}
      </column-select>
      <cdx-field :disabled="isBusy">
        <template #label>{{ columnName('currency') }}</template>
        <cdx-select
          :selected="said.currency ?? oneCurrency"
          :menu-items="currencies"
          :menu-config="{ visibleItemLimit: 8 }"
          :aria-label="columnName('currency')"
          @update:selected="putColumn('currency', $event ? String($event) : null)"
        />
        <template v-if="currencyExamples.length" #help-text>
          {{ msg('expense-example', listText(currencyExamples)) }}
        </template>
      </cdx-field>
      <cdx-field v-if="said.currency === null" :disabled="isBusy">
        <template #label>{{ msg('expense-which-currency') }}</template>
        <cdx-text-input
          :model-value="asked.currency ?? ''"
          autocomplete="off"
          @update:model-value="put({ currency: String($event).trim().toUpperCase() || null })"
        />
        <template #help-text>{{ msg('budget-fund-currency-means') }}</template>
      </cdx-field>
      <cdx-field :disabled="isBusy">
        <template #label>{{ columnName('fund') }}</template>
        <cdx-select
          :selected="fund"
          :menu-items="funds"
          :default-label="msg('expense-choose')"
          :menu-config="{ visibleItemLimit: 8 }"
          :aria-label="columnName('fund')"
          @update:selected="putFund(String($event))"
        />
      </cdx-field>
      <cdx-message v-for="note in warnings" :key="note.heading ?? ''" type="warning" class="columns__notice">
        {{ noteText(note) }}
      </cdx-message>

      <column-select
        v-for="of in seenOthers"
        :key="of"
        :of="of"
        :columns="columns"
        :model-value="said[of]"
        :money="of === 'inFund'"
        :disabled="isBusy"
        @update:model-value="putColumn(of, $event)"
      />

      <div class="columns__more">
        <group-toggle
          :name="msg('expense-more')"
          :open="isMoreOpen"
          :controls="`${id}-more`"
          @toggle="isMoreOpen = !isMoreOpen"
        />
        <div v-if="isMoreOpen" :id="`${id}-more`">
          <expense-payments v-if="!isPaymentsAsked" v-model="said" :columns="columns" :disabled="isBusy" />
          <column-select
            v-for="of in hiddenOthers"
            :key="of"
            :of="of"
            :columns="columns"
            :model-value="said[of]"
            :money="of === 'inFund'"
            :disabled="isBusy"
            @update:model-value="putColumn(of, $event)"
          />
          <p>{{ msg('expense-private') }}</p>
          <column-select
            v-for="of in people"
            :key="of"
            :of="of"
            :columns="columns"
            :model-value="said[of]"
            :disabled="isBusy"
            @update:model-value="putColumn(of, $event)"
          />
          <p>{{ msg('expense-accounts') }}</p>
          <column-select
            v-for="of in accounts"
            :key="of"
            :of="of"
            :columns="columns"
            :model-value="said[of]"
            :disabled="isBusy"
            @update:model-value="putColumn(of, $event)"
          />
        </div>
      </div>
    </template>

    <template v-if="columns.length">
      <p v-if="missing.length">{{ msg('expense-missing', listText(missing.map(columnName))) }}</p>
      <p v-if="isUnanswered">{{ msg('expense-to-answer') }}</p>
    </template>
    <p class="columns__buttons">
      <cdx-button
        v-if="columns.length"
        type="submit"
        action="progressive"
        weight="primary"
        :disabled="isBusy || !isReady"
      >
        {{ msg('expense-save') }}
      </cdx-button>
      <cdx-button type="button" :disabled="isBusy" @click="emit('close')">{{ msg('cancel') }}</cdx-button>
    </p>
    <p v-if="isBusy" role="status">{{ msg('being-saved') }}</p>
    <p v-if="form.problem !== undefined" class="columns__problem" role="alert">
      <not-saved-text of="line" :problem="form.problem" />
    </p>
  </form>
</template>

<style scoped>
.columns {
  max-width: 36rem;
  margin: 0.75rem 0;
  padding: 0.75rem;
  border: 1px solid var(--border-color-subtle);
  overflow-wrap: anywhere;
}

.columns__heading {
  margin: 0 0 0.75rem;
  font-size: var(--font-size-medium);
}

.columns p {
  margin: 0.5rem 0;
}

.columns__notice {
  margin: 0.75rem 0;
}

.columns__question {
  margin-inline-start: 1rem;
}

.columns__row {
  display: grid;
  justify-items: start;
  gap: 0.5rem;
  margin-top: 1rem;
}

.columns__more {
  margin-top: 1rem;
}

.columns__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.columns__problem {
  color: var(--color-error);
}
</style>
