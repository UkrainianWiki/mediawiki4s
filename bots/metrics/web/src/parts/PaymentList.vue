<script setup lang="ts">
import { CdxButton, CdxField, CdxMessage, CdxSearchInput, CdxSelect } from '@wikimedia/codex'
import { computed, nextTick, onMounted, reactive, ref, useId, useTemplateRef, watch } from 'vue'

import type { BudgetAnswer, PaymentName, PaymentView, UnusedView } from '../api/types'
import { msg, type MessageKey } from '../i18n/messages'
import {
  categoryRows,
  chosenParts,
  hasWords,
  isDivided,
  isOfWhich,
  isPayable,
  isSameChoice,
  isTypedIn,
  lineAtId,
  nothingSaidOfMany,
  type PartSaid,
  partsSaid,
  type Payable,
  paymentId,
  type PaymentsList,
  putOf,
  putOfSuggestion,
  putsOfMany,
  rowId,
  suggestionOf,
  type Which
} from '../state/payments'
import { afterRefusal, type BudgetNotSaved, isSame, useBudget } from '../state/useBudget'
import CategoriesForm from './CategoriesForm.vue'
import ConfirmDialog from './ConfirmDialog.vue'
import { moneyOf, periodText, tallyText } from './expenseTexts'
import NotSavedText from './NotSavedText.vue'
import PaymentForm from './PaymentForm.vue'
import PaymentRow from './PaymentRow.vue'
import {
  allSaidText,
  bareName,
  leftOnLine,
  lineAtText,
  numberedName,
  paymentText,
  suggestedText
} from './paymentTexts'
import SuggestedPayments from './SuggestedPayments.vue'
import TickedSums from './TickedSums.vue'
import WithReason from './WithReason.vue'

/**
 * The payments of the year, where a person puts each on a line of the budget and gives it a
 * category. Whom somebody paid is told here alone.
 */
const props = defineProps<{ view: BudgetAnswer; list: PaymentsList }>()
/** `columns` is the table whose columns a person wants to change instead. */
const emit = defineEmits<{ close: [columns?: string] }>()

const { payments: state } = useBudget()
const { filter, ticked, forms } = props.list
const { answer, refused, bulk, lost, categories, news, undo, isSaving, ticksLost, changed, gone: goneOnes } = props.list

/** How many are drawn at a time. */
const atOnce = 50

const id = useId()
const root = useTemplateRef('root')
const heading = useTemplateRef('heading')
const rows = useTemplateRef('rows')
const most = ref(atOnce)
const isLeaving = ref(false)
/** The table whose columns a person wants to change, for which the list is left. */
const toColumns = ref<string>()
/** Whether what the suggestions of the ticked come to is looked at. */
const isTaking = ref(false)
/** Why something without a form of its own was not saved, and at what it was asked for. */
const refusal = ref<{ at: string; problem: BudgetNotSaved }>()
const notUndone = ref<BudgetNotSaved>()
/** The choice without a payment that a person is asked about before it is taken back. */
const askedBack = ref<(typeof unusedChoices.value)[number]>()

/** At which of its rows each form stands, for a payment that two tables have. */
const openedAt = reactive(new Map<string, string>())

const all = computed(() => answer.value?.payments ?? [])
const payable = computed(
  () => new Map(all.value.filter(isPayable).map((payment) => [paymentId(payment), payment]))
)

/** What waits for a line, by fund and reason: sums of the bot, which are not added up here. */
const waiting = computed(() =>
  props.view.unused.filter(({ needsLine, paid }) => needsLine && paid.rows > 0)
)

/** What has a line, and counts nowhere until there is a rate, which the budget's page asks for. */
const withoutRate = computed(() =>
  props.view.unused.filter(({ reason, paid }) => reason === 'no-rate' && paid.rows > 0)
)

/**
 * The tables of which no column tells whom somebody paid, or what for. One that names the lines
 * itself, as books do, may have none, and needs none.
 */
const nameless = computed(() =>
  props.view.tables.chosen
    .filter(({ problem, replaced }) => problem === null && !replaced)
    .filter(({ asked: { columns } }) =>
      [columns.payee, columns.purpose, columns.line].every((of) => of === null)
    )
    .map(({ name }) => name)
)

function waitingText({ fund, reason, paid }: UnusedView): string {
  const text = msg('payments-waiting', tallyText(paid))
  const name = props.view.funds.find((one) => one.id === fund)?.name
  const of = props.view.funds.length > 1 && name !== undefined ? msg('finding-act', name, text) : text
  return reason === 'no-line' ? of : `${of} ${msg('payment-not-counted', msg(`payment-reason-${reason}`))}`
}

const whichTexts = {
  'no-line': 'payments-show-no-line',
  'no-category': 'payments-show-no-category',
  suggested: 'payments-show-suggested',
  chosen: 'payments-show-chosen',
  received: 'payments-show-received',
  'line-gone': 'payments-show-line-gone',
  all: 'filter-all'
} as const satisfies Record<Which, MessageKey>

const whiches = computed(() =>
  (Object.keys(whichTexts) as Which[])
    .filter((which) => which !== 'line-gone' || which === filter.which || gone.value > 0)
    .map((value) => ({ value, label: msg(whichTexts[value]) }))
)
const months = computed(() => {
  const found = new Set(all.value.flatMap(({ day }) => (day ? [day.slice(0, '2026-01'.length)] : [])))
  return [
    { value: '', label: msg('payments-all-months') },
    ...[...found].toSorted().toReversed().map((value) => ({ value, label: periodText(value) }))
  ]
})
/** By what each is found, made once for all that a person types. */
const words = computed(
  () =>
    new Map(
      all.value.map((payment) => {
        const { payee, purpose, document, written, amount, currency } = payment
        const sum = amount && currency ? `${amount} ${moneyOf(amount, currency)}` : ''
        return [payment, [payee, purpose, document, written, sum].join(' ').toLocaleLowerCase()]
      })
    )
)
const found = computed(() => {
  const typed = filter.words.toLocaleLowerCase().split(/\s+/).filter(Boolean)
  return all.value.filter((payment) => {
    // One that is being changed stays in sight.
    if (formOf(payment)) return true
    return (
      isOfWhich(payment, filter.which) &&
      (payment.day ?? '').startsWith(filter.month) &&
      typed.every((word) => words.value.get(payment)!.includes(word))
    )
  })
})
/** The first of them, and each that is being changed. */
const shown = computed(() =>
  found.value.filter((payment, at) => at < most.value || formOf(payment) !== undefined)
)
const more = computed(() => Math.min(found.value.length - shown.value.length, atOnce))
const toTick = computed(() => [
  ...new Map(found.value.filter(isPayable).map((one) => [paymentId(one), one])).values()
])
const gone = computed(() => all.value.filter((payment) => isOfWhich(payment, 'line-gone')).length)

const tickedOnes = computed(() =>
  [...ticked.keys()].flatMap((one) => payable.value.get(one) ?? [])
)
const hidden = computed(() => {
  const inSight = new Set(toTick.value.map(paymentId))
  return [...ticked.keys()].filter((one) => !inSight.has(one))
})
const suggested = computed(() => tickedOnes.value.filter((one) => suggestionOf(one) !== undefined))

/** What the form for the ticked would save. */
const bulkSaid = computed(() => bulk.value?.said[0] ?? nothingSaidOfMany)
const bulkPuts = computed(() => putsOfMany(tickedOnes.value, bulkSaid.value))
const dividedOnes = computed(() => tickedOnes.value.filter(isDivided).length)
const isBulkSaid = computed(() => !isSame(bulkSaid.value, nothingSaidOfMany))
const replaced = computed(() => {
  const { line, noGrant } = bulkSaid.value
  if (line === null && !noGrant) return 0
  return tickedOnes.value.filter((payment) => {
    if (isDivided(payment)) return false
    const [now] = partsSaid(payment.choice) as [PartSaid]
    if (now.noGrant) return !noGrant
    // Where nobody chose, its table may have put it on a line.
    const [part] = payment.parts
    const own = part?.line ?? (part?.needsLine ? null : part?.named)
    const on = now.line ?? (own ? lineAtId(own) : null)
    return on !== null && on !== line
  }).length
})

/** What became of the last save. It names nobody. */
const told = computed(() => {
  if (!news.value) return ''
  const { of, count, line } = news.value
  if (of === 'categories') return msg('categories-saved')
  const saved = msg(of === 'undone' ? 'payments-undone' : 'payments-saved', count)
  const left = line && of === 'saved' ? leftOnLine(line, props.view) : undefined
  if (left === undefined) return saved
  const key = left.over ? (`payments-line-${left.over}` as const) : 'payments-line-left'
  return `${saved} ${msg(key, lineAtText(line!, props.view), left.text)}`
})

watch(filter, () => (most.value = atOnce))
watch(isSaving, (now) => {
  if (now) [refusal.value, notUndone.value] = [undefined, undefined]
})
watch(suggested, ({ length }) => {
  if (!length) isTaking.value = false
})

function tick(payment: PaymentView, on: boolean): void {
  if (!isPayable(payment)) return
  if (on) ticked.set(paymentId(payment), payment.choice)
  else void untick([paymentId(payment)])
}

function tickAll(): void {
  for (const payment of toTick.value) tick(payment, true)
}

async function untick(which: string[]): Promise<void> {
  for (const one of which) ticked.delete(one)
  if (!ticked.size) bulk.value = undefined
  await focusFree()
}

function openForm(payment: Payable): void {
  const key = paymentId(payment)
  openedAt.set(key, rowId(payment))
  // It may stand at the row of another table, with something typed.
  if (forms.has(key)) return
  const said = partsSaid(payment.choice)
  forms.set(key, { said, basis: said, title: numberedName(payment), isSaving: false })
}

async function closeForm(payment: Payable): Promise<void> {
  forms.delete(paymentId(payment))
  await focusRow(payment)
}

/** The form that stands at the row of `payment`. */
function formOf(payment: PaymentView) {
  if (!isPayable(payment)) return undefined
  const key = paymentId(payment)
  const form = forms.get(key)
  return form && rowOfForm(key) === rowId(payment) ? form : undefined
}

function rowOfForm(key: string): string | undefined {
  const own = all.value.filter((one) => isPayable(one) && paymentId(one) === key).map(rowId)
  const at = openedAt.get(key)
  return at !== undefined && own.includes(at) ? at : own[0]
}

function canSave(payment: Payable, said: PartSaid[]): boolean {
  const parts = chosenParts(payment, said)
  return parts !== undefined && !isSameChoice(parts, payment.choice)
}

async function save(payment: Payable, taken?: PartSaid[]): Promise<void> {
  const key = paymentId(payment)
  const form = forms.get(key)
  if (!form || isSaving.value) return
  // What the person saw when the form was opened, or after the last refusal.
  const basis = chosenParts(payment, form.basis) ?? payment.choice
  const put = putOf(payment, taken ?? form.said, basis)
  if (!put) return
  const at = shown.value.indexOf(payment)
  forms.set(key, { ...form, isSaving: true, problem: undefined })
  const problem = await state.put(props.list, [put])
  const now = payable.value.get(key)
  if (problem === undefined) {
    forms.delete(key)
    ticked.delete(key)
    await focusRow(payment, at)
  } else if (!now) {
    forms.delete(key)
    lost.value = [...lost.value, { title: form.title, said: form.said }]
    await focusFree()
  } else {
    const isChanged = problem === 'changed'
    const next = isChanged ? partsSaid(now.choice) : form.basis
    forms.set(key, { ...form, basis: next, isSaving: false, problem })
    await focusRefused(`[data-id="${CSS.escape(key)}"] ${afterRefusal}`)
  }
}

async function take(payment: Payable): Promise<void> {
  const put = putOfSuggestion(payment)
  if (!put || isSaving.value) return
  const at = shown.value.indexOf(payment)
  const problem = await state.put(props.list, [put])
  if (problem === undefined) ticked.delete(paymentId(payment))
  else refusal.value = { at: rowId(payment), problem }
  await focusRow(payment, at)
}

function openBulk(): void {
  isTaking.value = false
  const said = [nothingSaidOfMany]
  bulk.value = { said, basis: said, title: '', isSaving: false }
}

async function closeBulk(): Promise<void> {
  bulk.value = undefined
  isTaking.value = false
  await focusFree()
}

/** Has the ticks stand for what the payments have now, which a person sees after a refusal. */
function tickAnew(): void {
  for (const one of tickedOnes.value) ticked.set(paymentId(one), one.choice)
}

async function saveBulk(): Promise<void> {
  const form = bulk.value
  const puts = seen(bulkPuts.value)
  if (!form || isSaving.value || !puts.length) return
  bulk.value = { ...form, isSaving: true, problem: undefined }
  const problem = await state.put(props.list, puts)
  if (problem === undefined) {
    bulk.value = undefined
    ticked.clear()
    await focusFree()
  } else {
    if (problem === 'changed') tickAnew()
    if (ticked.size) bulk.value = { ...form, isSaving: false, problem }
    else refusal.value = { at: 'ticked', problem }
    await focusRefused(`[data-bulk] ${afterRefusal}`)
  }
}

async function takeAll(): Promise<void> {
  const taken = suggested.value
  const puts = seen(taken.flatMap((one) => putOfSuggestion(one) ?? []))
  if (isSaving.value || !puts.length) return
  const problem = await state.put(props.list, puts)
  if (problem === undefined) {
    isTaking.value = false
    for (const one of taken) ticked.delete(paymentId(one))
    await focusFree()
  } else {
    if (problem === 'changed') tickAnew()
    refusal.value = { at: 'ticked', problem }
    await focusRefused('[data-bulk] button:not(:disabled)')
  }
}

/** With what each had when it was ticked: one that was changed since is not saved over unseen. */
function seen<Of extends { payment: PaymentName }>(puts: Of[]) {
  return puts.map((put) => ({ ...put, basis: ticked.get(paymentId(put.payment)) ?? null }))
}

async function takeBack(choice: (typeof unusedChoices.value)[number]): Promise<void> {
  askedBack.value = undefined
  if (isSaving.value) return
  const { choice: basis, ...payment } = choice
  const problem = await state.put(props.list, [{ payment, parts: [], basis }])
  if (problem !== undefined) refusal.value = { at: 'unused', problem }
  await focusFree()
}

/** What the payments have now that others changed before a save of many. */
const changedOnes = computed(() => {
  const isOfMany = bulk.value?.problem === 'changed' || refusal.value?.at === 'ticked'
  return isOfMany
    ? changed.value
        .flatMap((one) => payable.value.get(one) ?? [])
        .map((payment) =>
          msg(
            'payment-changed-one',
            bareName(payment),
            allSaidText(partsSaid(payment.choice), payment.currency, props.view)
          )
        )
    : []
})

/** Of which payments of many something is not there any more. */
const goneOfMany = computed(() => {
  const problem = bulk.value?.problem ?? (refusal.value?.at === 'ticked' && refusal.value.problem)
  return problem === 'gone' ? goneOnes.value.map(numberedName) : []
})

const unusedChoices = computed(() => answer.value?.unused ?? [])
/** Of those that count nowhere, how many are of other years. */
const otherYears = computed(() => {
  const { withoutPayment, otherNumber } = props.view.payments
  return Math.max(0, withoutPayment + otherNumber - unusedChoices.value.length)
})

function choiceText(of: (typeof unusedChoices.value)[number]) {
  return { name: numberedName(of), said: allSaidText(partsSaid(of.choice), of.currency, props.view) }
}

function lostText({ title, said }: (typeof lost.value)[number]): string {
  // The sums in it have the currency that the name of the payment tells.
  return msg('payment-lost', title, allSaidText(said, '', props.view))
}

async function takeUndo(): Promise<void> {
  notUndone.value = await state.undo(props.list)
  await focusFree()
}

async function openCategories(): Promise<void> {
  const said = categoryRows(props.view.categories)
  categories.value = { said, basis: said, title: '', isSaving: false }
}

async function closeCategories(): Promise<void> {
  categories.value = undefined
  await nextTick()
  root.value?.querySelector<HTMLElement>('[data-categories]')?.focus()
}

async function saveCategories(): Promise<void> {
  await state.setCategories(props.list)
  if (categories.value) await focusRefused(`.categories-form ${afterRefusal}`)
  else {
    await nextTick()
    if (isFree()) root.value?.querySelector<HTMLElement>('[data-categories]')?.focus()
  }
}

function showGone(): void {
  Object.assign(filter, { which: 'line-gone', month: '', words: '' })
}

function leave(): void {
  if (isTypedIn(props.list)) isLeaving.value = true
  else emit('close', toColumns.value)
}

function changeColumns(name: string): void {
  toColumns.value = name
  leave()
}

function stay(): void {
  isLeaving.value = false
  toColumns.value = undefined
}

async function dismiss(): Promise<void> {
  lost.value = []
  ticksLost.value = 0
  await focusFree()
}

async function showMore(): Promise<void> {
  const before = new Set(shown.value)
  most.value += atOnce
  await nextTick()
  const first = shown.value.findIndex((payment) => !before.has(payment))
  focusIn(rows.value?.children[first])
}

function isFree(): boolean {
  const now = document.activeElement
  return now === null || now === document.body
}

function focusIn(row: Element | undefined): boolean {
  const there = 
    row?.querySelector<HTMLElement>('[data-choose]:not(:disabled)') ??
    row?.querySelector<HTMLElement>('input:not(:disabled)')
  there?.focus()
  return there !== undefined && there !== null
}

/** To the row of `payment`, or to that which has its place `at` now. */
async function focusRow(payment: Payable, at = -1): Promise<void> {
  await nextTick()
  if (!isFree()) return
  const now = shown.value.findIndex((one) => rowId(one) === rowId(payment))
  const place = now < 0 ? Math.min(at, shown.value.length - 1) : now
  if (!focusIn(rows.value?.children[place])) heading.value?.focus()
}

async function focusRefused(what: string): Promise<void> {
  await nextTick()
  if (isFree()) (root.value?.querySelector<HTMLElement>(what) ?? heading.value)?.focus()
}

async function focusFree(): Promise<void> {
  await nextTick()
  if (isFree()) heading.value?.focus()
}

onMounted(() => heading.value?.focus())
</script>

<template>
  <section ref="root" class="payments" :aria-labelledby="id">
    <h3 :id="id" ref="heading" class="payments__heading" tabindex="-1">
      {{ msg('payments-title', view.year) }}
    </h3>
    <p class="payments__buttons">
      <cdx-button @click="leave">{{ msg('payments-back') }}</cdx-button>
      <cdx-button v-if="answer && !categories" data-categories @click="openCategories">
        {{ msg('categories-open') }}
      </cdx-button>
    </p>
    <cdx-message v-if="refused" type="error">
      <with-reason v-if="refused.why !== undefined" message="payments-not-loaded" :why="refused.why" />
      <template v-else>{{ msg('budget-no-answer') }}</template>
      <p>
        <cdx-button @click="state.reload(list)">{{ msg('payments-try-again') }}</cdx-button>
      </p>
    </cdx-message>
    <p v-else-if="!answer" role="status">{{ msg('payments-loading') }}</p>
    <template v-if="answer">
      <p v-for="one in waiting" :key="JSON.stringify([one.fund, one.year, one.reason])" class="payments__waiting">
        {{ waitingText(one) }}
      </p>
      <p v-if="!waiting.length" class="payments__waiting">{{ msg('payments-none-waiting') }}</p>
      <p v-for="one in withoutRate" :key="JSON.stringify([one.fund, one.year])">
        {{ msg('payments-no-rate', tallyText(one.paid)) }}
      </p>
      <p>{{ msg('payments-next') }}</p>
      <p class="payments__aside">{{ msg('payments-private') }}</p>
      <p v-for="{ name } in answer.tables.filter(({ problem }) => problem)" :key="name">
        {{ msg('payments-table-problem', name) }}
      </p>
      <p v-for="name in nameless" :key="name">
        {{ msg('payments-nameless', name) }}{{ ' ' }}
        <cdx-button class="payments__columns" :disabled="isSaving" @click="changeColumns(name)">
          {{ msg('payments-change-columns', name) }}
        </cdx-button>
      </p>

      <categories-form
        v-if="categories"
        :model-value="categories.said"
        :view="view"
        :form="categories"
        @update:model-value="categories.said = $event"
        @save="saveCategories"
        @close="closeCategories"
      />

      <cdx-message v-if="lost.length || ticksLost" type="warning" role="alert" class="payments__lost">
        <p v-for="(one, at) in lost" :key="at">{{ lostText(one) }}</p>
        <p v-if="ticksLost">{{ msg('payments-ticks-lost', ticksLost) }}</p>
        <cdx-button @click="dismiss">{{ msg('dismiss') }}</cdx-button>
      </cdx-message>

      <div class="payments__filters">
        <cdx-field class="payments__filter">
          <template #label>{{ msg('filter-show') }}</template>
          <cdx-select
            v-model:selected="filter.which"
            :menu-items="whiches"
            :aria-label="msg('filter-show')"
          />
        </cdx-field>
        <cdx-field class="payments__filter">
          <template #label>{{ msg('payments-month') }}</template>
          <cdx-select
            v-model:selected="filter.month"
            :menu-items="months"
            :menu-config="{ visibleItemLimit: 10 }"
            :aria-label="msg('payments-month')"
          />
        </cdx-field>
        <cdx-field class="payments__filter">
          <template #label>{{ msg('payments-words') }}</template>
          <cdx-search-input
            v-model="filter.words"
            autocomplete="off"
            :placeholder="msg('payments-words-hint')"
            :aria-label="msg('payments-words')"
          />
        </cdx-field>
      </div>

      <div class="payments__bar" :class="{ 'payments__bar--ticked': ticked.size }">
        <p role="status">
          {{ msg('payments-found', found.length) }}
          <template v-if="ticked.size">
            {{ ' ' }}{{ msg('payments-ticked', ticked.size) }}
          </template>
          <template v-if="hidden.length">
            {{ ' ' }}{{
              hidden.length === 1 && ticked.size > 1
                ? msg('payments-ticked-one-hidden')
                : msg('payments-ticked-hidden', hidden.length)
            }}
          </template>
        </p>
        <div class="payments__buttons">
          <cdx-button v-if="toTick.length" :disabled="isSaving" @click="tickAll">
            {{ msg('payments-tick-all', toTick.length) }}
          </cdx-button>
          <template v-if="ticked.size">
            <cdx-button
              v-if="!bulk"
              action="progressive"
              weight="primary"
              :disabled="isSaving"
              @click="openBulk"
            >
              {{ msg('payments-choose-ticked', ticked.size) }}
            </cdx-button>
            <cdx-button
              v-if="suggested.length && !isTaking && !bulk"
              :disabled="isSaving"
              @click="isTaking = true"
            >
              {{ msg('payments-take-ticked', suggested.length) }}
            </cdx-button>
            <cdx-button v-if="hidden.length" :disabled="isSaving" @click="untick(hidden)">
              {{ msg('payments-untick-hidden', hidden.length) }}
            </cdx-button>
            <cdx-button
              v-if="hidden.length < ticked.size"
              :disabled="isSaving"
              @click="untick([...ticked.keys()])"
            >
              {{ msg('payments-untick') }}
            </cdx-button>
          </template>
        </div>
      </div>
      <div class="payments__news">
        <p role="status">{{ isSaving ? msg('being-saved') : told }}</p>
        <cdx-button v-if="undo && !isSaving" @click="takeUndo">
          {{ msg(told ? 'payments-undo' : 'payments-undo-last') }}
        </cdx-button>
        <p v-if="notUndone !== undefined" class="payments__problem" role="alert">
          <template v-if="notUndone === 'changed' || notUndone === 'gone'">
            {{ msg('payments-not-undone') }}
          </template>
          <not-saved-text v-else of="payment" :problem="notUndone" />
        </p>
      </div>
      <p v-if="refusal?.at === 'ticked' && !isTaking" class="payments__problem" role="alert">
        <not-saved-text of="payment" :problem="refusal.problem" />
      </p>

      <ul v-if="changedOnes.length">
        <li v-for="(one, at) in changedOnes" :key="at">{{ one }}</li>
      </ul>
      <div v-if="goneOfMany.length" role="alert">
        <p>{{ msg('payments-gone-of') }}</p>
        <ul>
          <li v-for="(one, at) in goneOfMany" :key="at">{{ one }}</li>
        </ul>
      </div>
      <div v-if="bulk || isTaking" data-bulk class="payments__bulk">
        <suggested-payments
          v-if="isTaking"
          :view="view"
          :payments="suggested"
          :without="ticked.size - suggested.length"
          :is-saving="isSaving"
          :problem="refusal?.at === 'ticked' ? refusal.problem : undefined"
          @save="takeAll"
          @close="closeBulk"
        />
        <template v-else-if="bulk">
          <h4 class="payments__form-heading">{{ msg('payments-form') }}</h4>
          <payment-form
            :model-value="bulk.said"
            :view="view"
            :label="msg('payments-form')"
            :is-saving="bulk.isSaving"
            :can-save="bulkPuts.length > 0"
            :save-label="bulkPuts.length ? msg('payments-save', bulkPuts.length) : msg('save')"
            :problem="bulk.problem"
            @update:model-value="bulk.said = $event"
            @save="saveBulk"
            @close="closeBulk"
          >
            <template #line><ticked-sums :payments="tickedOnes" /></template>
            <template v-if="isBulkSaid && !hasWords(bulkSaid)">
              <p v-if="dividedOnes">{{ msg('payments-divided-stay', dividedOnes) }}</p>
              <p v-if="replaced">{{ msg('payments-line-replaced', replaced) }}</p>
              <p v-if="!bulkPuts.length && !dividedOnes">{{ msg('payments-nothing-changes') }}</p>
            </template>
          </payment-form>
        </template>
      </div>

      <p v-if="!found.length">{{ msg('payments-none-found') }}</p>
      <ul ref="rows" class="payments__rows" :aria-label="msg('payments-list')">
        <payment-row
          v-for="payment in shown"
          :key="rowId(payment)"
          :data-id="isPayable(payment) ? paymentId(payment) : undefined"
          :view="view"
          :payment="payment"
          :ticked="isPayable(payment) && ticked.has(paymentId(payment))"
          :is-open="formOf(payment) !== undefined"
          :disabled="isSaving"
          :is-lineless="filter.which === 'no-line'"
          @tick="tick(payment, $event)"
          @open="openForm(payment as Payable)"
          @take="take(payment as Payable)"
        >
          <payment-form
            v-if="formOf(payment)"
            :model-value="formOf(payment)!.said"
            :view="view"
            :label="msg('payment-form', paymentText(payment))"
            :payment="payment as Payable"
            :is-saving="formOf(payment)!.isSaving"
            :can-save="canSave(payment as Payable, formOf(payment)!.said)"
            :save-label="msg('save')"
            :problem="formOf(payment)!.problem"
            @update:model-value="formOf(payment)!.said = $event"
            @save="save(payment as Payable)"
            @take-back="save(payment as Payable, partsSaid(null))"
            @close="closeForm(payment as Payable)"
          >
            <p v-if="payment.suggested.length + payment.suggestedCategories.length">
              {{ msg('payment-suggested', suggestedText(payment, view)) }}
            </p>
          </payment-form>
          <p
            v-if="isPayable(payment) && refusal?.at === rowId(payment)"
            class="payments__problem"
            role="alert"
          >
            <not-saved-text of="payment" :problem="refusal.problem" />
          </p>
        </payment-row>
      </ul>
      <cdx-button v-if="more > 0" @click="showMore">{{ msg('show-more', more) }}</cdx-button>

      <div v-if="unusedChoices.length || otherYears || gone" class="payments__unused">
        <h4 class="payments__form-heading">{{ msg('choices-title') }}</h4>
        <p v-if="gone && filter.which !== 'line-gone'">
          <cdx-button @click="showGone">{{ msg('choices-line-gone', gone) }}</cdx-button>
        </p>
        <template v-if="unusedChoices.length">
          <p>{{ msg('choices-means') }}</p>
          <ul>
            <li v-for="one in unusedChoices" :key="paymentId(one)">
              {{ msg('finding-act', choiceText(one).name, choiceText(one).said) }}
              <cdx-button
                :disabled="isSaving"
                :aria-label="msg('finding-act', choiceText(one).name, msg('choices-take-back'))"
                @click="askedBack = one"
              >
                {{ msg('choices-take-back') }}
              </cdx-button>
            </li>
          </ul>
          <p v-if="refusal?.at === 'unused'" class="payments__problem" role="alert">
            <not-saved-text of="payment" :problem="refusal.problem" />
          </p>
        </template>
        <p v-if="otherYears">{{ msg('choices-other-years', otherYears) }}</p>
      </div>
    </template>

    <confirm-dialog
      v-if="askedBack"
      :title="msg('choices-ask')"
      :action="msg('choices-take-back')"
      :cancel="msg('choices-keep')"
      destructive
      @confirm="takeBack(askedBack)"
      @close="askedBack = undefined"
    >
      {{ msg('choices-ask-means', choiceText(askedBack).name, choiceText(askedBack).said) }}
    </confirm-dialog>
    <confirm-dialog
      v-if="isLeaving"
      :title="msg('payments-close-title')"
      :action="msg('payments-close')"
      :cancel="msg('payments-stay')"
      destructive
      @confirm="emit('close', toColumns)"
      @close="stay"
    >
      {{ msg('payments-close-means') }}
    </confirm-dialog>
  </section>
</template>

<style scoped>
.payments {
  margin-top: 1rem;
  overflow-wrap: anywhere;
}

.payments__heading {
  margin: 0;
  font-size: var(--font-size-large);
}

.payments p {
  margin: 0.5rem 0;
}

.payments .payments__waiting {
  font-weight: var(--font-weight-bold);
}

.payments__aside {
  color: var(--color-subtle);
}

.payments__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.payments__filters {
  display: flex;
  flex-wrap: wrap;
  gap: 0.75rem 1rem;
  margin: 1rem 0 0.5rem;
}

.payments__filter {
  flex: 0 1 18rem;
  min-width: 0;
  margin: 0;
}

.payments__filter :deep(.cdx-select-vue),
.payments__filter :deep(.cdx-select-vue__handle) {
  width: 100%;
  min-width: 0;
}

.payments__bar {
  padding: 0.25rem 0 0.5rem;
  background-color: var(--background-color-base);
}

/* What is ticked is done something with from wherever a person is in the list. */
.payments__bar--ticked {
  position: sticky;
  z-index: 1;
  top: 0;
  border-bottom: 1px solid var(--border-color-subtle);
}

.payments__news {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0 0.75rem;
}

.payments__news p:empty {
  margin: 0;
}

.payments__bulk {
  margin: 0.5rem 0 1rem;
  padding: 0.75rem;
  border: 1px solid var(--border-color-subtle);
}

.payments__form-heading {
  margin: 0 0 0.5rem;
  font-size: var(--font-size-medium);
}

.payments__rows {
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}

.payments__unused {
  margin-top: 1.5rem;
}

.payments__unused ul {
  padding-inline-start: 1.25rem;
}

.payments .payments__problem {
  color: var(--color-error);
}

.payments__columns {
  max-width: 100%;
  height: auto;
  white-space: normal;
  overflow-wrap: anywhere;
}
</style>
