<script setup lang="ts">
import { CdxButton, CdxCheckbox, CdxField, CdxSelect, CdxTextInput } from '@wikimedia/codex'
import { computed, nextTick, onMounted, useTemplateRef, watch } from 'vue'

import type { BudgetAnswer } from '../api/types'
import { msg } from '../i18n/messages'
import {
  hasWords,
  knownCategories,
  lineAtId,
  lineAtOf,
  noCategory,
  nothingSaid,
  type PartSaid,
  type Payable,
  sameCategory
} from '../state/payments'
import { divided } from '../state/paymentSums'
import { type BudgetNotSaved, isSame } from '../state/useBudget'
import { moneyOf } from './expenseTexts'
import LineChoice from './LineChoice.vue'
import NotSavedText from './NotSavedText.vue'
import { categoryText, leftOnLine, lineAtText, linesToChoose } from './paymentTexts'

/**
 * On which line a payment is, and of which category, also in parts. Without a `payment` it is said
 * of many at once, which are not divided here.
 */
const props = defineProps<{
  view: BudgetAnswer
  label: string
  payment?: Payable
  isSaving: boolean
  /** Whether there is something to save. */
  canSave: boolean
  saveLabel: string
  problem?: BudgetNotSaved
}>()
const said = defineModel<PartSaid[]>({ required: true })
const emit = defineEmits<{ save: []; close: []; takeBack: [] }>()

const root = useTemplateRef<HTMLFormElement>('root')

/** What was given last: the form has it back only later, and one step may change it twice. */
let latest = said.value
watch(said, (now) => (latest = now), { flush: 'sync' })
/** What was there when the form was opened: what was typed since goes by a button alone. */
const first = said.value

const lines = computed(() => linesToChoose(props.view))
/** The likely lines first, as other payments to the same payee had them. */
const likely = computed(() => props.payment?.suggested.map(lineAtId) ?? [])
const categories = computed(() => {
  const known = knownCategories(props.view.categories)
  const lost = said.value
    .map(({ category }) => category)
    .filter((key) => key !== noCategory && key !== sameCategory)
    .filter((key, at, all) => all.indexOf(key) === at && !known.some((one) => one.key === key))
  return [
    ...(props.payment ? [] : [{ value: sameCategory, label: msg('payment-category-same') }]),
    { value: noCategory, label: msg('payment-category-none') },
    ...known.map(({ key, name }) => ({ value: key, label: name })),
    ...lost.map((key) => ({ value: key, label: categoryText(key, props.view) }))
  ]
})
const isDivided = computed(() => said.value.length > 1)
const currency = computed(() => props.payment?.currency ?? '')
const sums = computed(() =>
  divided(props.payment?.amount ?? '0', said.value.map(({ amount }) => amount))
)
/** What is suggested where there are several of it, each to be chosen by itself. */
const offers = computed(() => {
  const { suggested = [], suggestedCategories = [] } = props.payment ?? {}
  if (isDivided.value) return []
  const lines = suggested.map((line) => ({
    label: msg('expense-line'),
    text: lineAtText(line, props.view),
    change: { line: lineAtId(line), noGrant: false, words: '' }
  }))
  const keys = suggestedCategories.map((category) => ({
    label: msg('payment-category'),
    text: categoryText(category, props.view),
    change: { category }
  }))
  return [lines, keys].filter(({ length }) => length > 1)
})
/** What the parts come to, as it is typed. */
const told = computed(() => {
  const { rest, over, isWhole } = sums.value
  if (isWhole) return msg('payment-whole')
  if (over !== undefined) return msg('payment-over', moneyOf(over, currency.value))
  return msg('payment-rest', moneyOf(rest!, currency.value))
})
/** The one part that has no sum yet, to which the rest can go. */
const toFill = computed(() => {
  const { rest } = sums.value
  const empty = said.value.flatMap(({ amount }, at) => (amount.trim() ? [] : [at]))
  const isRest = rest !== undefined && /[1-9]/.test(rest)
  const isElseGiven = said.value.every((_, at) => empty.includes(at) || !isUnfit(at))
  return isRest && empty.length === 1 && isElseGiven ? { at: empty[0]!, rest } : undefined
})

function isUnfit(at: number): boolean {
  return said.value[at]!.amount.trim() !== '' && sums.value.amounts[at] === undefined
}

/** The label of a field, with the part that it is of. */
function labelOf(at: number, label: string): string {
  return isDivided.value ? msg('payment-part-of', msg('payment-part', at + 1), label) : label
}

function leftOf({ line }: PartSaid): string | undefined {
  const left = line === null ? undefined : leftOnLine(lineAtOf(line), props.view)
  if (!left) return undefined
  return msg(left.over ? `payment-line-now-${left.over}` : 'payment-line-now-left', left.text)
}

function give(now: PartSaid[]): void {
  latest = now
  said.value = now
}

function set(at: number, change: Partial<PartSaid>): void {
  give(latest.map((part, place) => (place === at ? { ...part, ...change } : part)))
}

async function add(): Promise<void> {
  // The first of two parts is what was said of the whole.
  const at = latest.length > 1 ? latest.length : 0
  give([...latest, nothingSaid])
  await focus(at)
}

async function remove(at: number): Promise<void> {
  const left = latest.filter((_, place) => place !== at)
  // The only part is the whole payment.
  give(left.length === 1 ? [{ ...left[0]!, amount: '' }] : left)
  await focus(Math.min(at, left.length - 1))
}

async function fill(): Promise<void> {
  const { at, rest } = toFill.value!
  set(at, { amount: rest })
  await nextTick()
  const button = root.value?.querySelector<HTMLElement>('[type=submit]:not(:disabled)')
  if (button) button.focus()
  else await focus(at)
}

async function focus(at: number): Promise<void> {
  await nextTick()
  root.value?.querySelectorAll('[data-part]')[at]?.querySelector('input')?.focus()
}

async function submit(): Promise<void> {
  // A number typed in full is taken for its line as the field is left, a moment before.
  await nextTick()
  if (props.isSaving) return
  const at = said.value.findIndex(hasWords)
  if (at >= 0) await focus(at)
  else if (props.canSave) emit('save')
}

/** Escape closes the form, but not from an open list, where it closes that. */
function escape({ target }: KeyboardEvent): void {
  const isListOpen = (target as HTMLElement).getAttribute('aria-expanded') === 'true'
  if (!isListOpen && isSame(said.value, first)) emit('close')
}

onMounted(() => void focus(0))
</script>

<template>
  <form ref="root" class="payment-form" :aria-label="label" @submit.prevent="submit" @keydown.esc="escape">
    <component
      :is="isDivided ? 'fieldset' : 'div'"
      v-for="(part, at) in said"
      :key="at"
      data-part
      class="payment-form__part"
    >
      <legend v-if="isDivided" class="payment-form__legend">{{ msg('payment-part', at + 1) }}</legend>
      <div class="payment-form__fields">
        <div class="payment-form__field">
          <line-choice
            :label="msg('expense-line')"
            :name="labelOf(at, msg('expense-line'))"
            :lines="lines"
            :likely="likely"
            :model-value="part.line"
            :disabled="isSaving || part.noGrant"
            :loose="part.words"
            @update:model-value="set(at, { line: $event })"
            @update:loose="set(at, { words: $event })"
          />
          <p v-if="part.noGrant" />
          <p v-else-if="leftOf(part) !== undefined">{{ leftOf(part) }}</p>
          <p v-else-if="!payment">{{ msg('payment-line-as-it-is') }}</p>
          <p v-else-if="payment.written && !isDivided">
            {{ msg('payment-line-as-written', payment.written) }}
          </p>
          <slot name="line" />
          <cdx-checkbox
            :model-value="part.noGrant"
            class="payment-form__grant"
            :disabled="isSaving"
            @update:model-value="set(at, { noGrant: Boolean($event), line: null, words: '' })"
          >
            <span v-if="isDivided" class="page__unseen">{{ msg('payment-part', at + 1) }}:{{ ' ' }}</span>
            {{ msg('payment-no-grant') }}
          </cdx-checkbox>
        </div>
        <cdx-field class="payment-form__field" :disabled="isSaving">
          <template #label>{{ msg('payment-category') }}</template>
          <cdx-select
            :selected="part.category"
            :menu-items="categories"
            :menu-config="{ visibleItemLimit: 10 }"
            :aria-label="labelOf(at, msg('payment-category'))"
            @update:selected="set(at, { category: String($event) })"
          />
        </cdx-field>
        <cdx-field
          v-if="isDivided"
          class="payment-form__field"
          :disabled="isSaving"
          :status="isUnfit(at) ? 'error' : 'default'"
          :messages="{ error: msg('payment-part-unfit') }"
        >
          <template #label>{{ msg('payment-part-sum', currency) }}</template>
          <cdx-text-input
            :model-value="part.amount"
            inputmode="decimal"
            autocomplete="off"
            :aria-label="labelOf(at, msg('payment-part-sum', currency))"
            @update:model-value="set(at, { amount: String($event) })"
          />
        </cdx-field>
      </div>
      <cdx-button
        v-if="isDivided"
        type="button"
        weight="quiet"
        :disabled="isSaving"
        @click="remove(at)"
      >
        {{ msg('payment-remove-part', at + 1) }}
      </cdx-button>
    </component>
    <p v-if="payment" role="status" :class="{ page__unseen: !isDivided }">{{ isDivided ? told : '' }}</p>
    <p v-if="isDivided && toFill">
      <cdx-button type="button" :disabled="isSaving" @click="fill">
        {{ msg('payment-put-rest', moneyOf(toFill.rest, currency), toFill.at + 1) }}
      </cdx-button>
    </p>
    <slot />
    <p v-for="(some, of) in offers" :key="of" class="payment-form__offers">
      {{ some[0]!.label }}:
      <cdx-button
        v-for="{ label, text, change } in some"
        :key="text"
        type="button"
        :disabled="isSaving"
        :aria-label="msg('finding-act', label, text)"
        @click="set(0, change)"
      >
        {{ text }}
      </cdx-button>
    </p>
    <p class="payment-form__buttons">
      <cdx-button
        type="submit"
        action="progressive"
        weight="primary"
        :disabled="isSaving || !(canSave || said.some(hasWords))"
      >
        {{ saveLabel }}
      </cdx-button>
      <cdx-button v-if="payment" type="button" :disabled="isSaving" @click="add">
        {{ msg(isDivided ? 'payment-add-part' : 'payment-divide') }}
      </cdx-button>
      <cdx-button v-if="payment?.choice" type="button" :disabled="isSaving" @click="emit('takeBack')">
        {{ msg('payment-take-back') }}
      </cdx-button>
      <cdx-button type="button" :disabled="isSaving" @click="emit('close')">{{ msg('cancel') }}</cdx-button>
    </p>
    <p v-if="isSaving" role="status">{{ msg('being-saved') }}</p>
    <p v-if="problem !== undefined" class="payment-form__problem" role="alert">
      <not-saved-text of="payment" :problem="problem" />
    </p>
  </form>
</template>

<style scoped>
.payment-form p {
  margin: 0.25rem 0 0.5rem;
}

.payment-form p:empty {
  display: none;
}

.payment-form__part {
  margin: 0 0 0.75rem;
  padding: 0;
  border: 0;
}

.payment-form__legend {
  padding: 0;
  font-weight: var(--font-weight-bold);
}

.payment-form__fields {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem 1rem;
}

.payment-form__field {
  flex: 1 1 16rem;
  min-width: 0;
  max-width: 30rem;
  margin: 0;
}

.payment-form__field :deep(.cdx-select-vue),
.payment-form__field :deep(.cdx-select-vue__handle),
.payment-form__field :deep(.cdx-text-input__input) {
  width: 100%;
  min-width: 0;
}

.payment-form__grant {
  margin-top: 0.5rem;
}

.payment-form .payment-form__offers {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.25rem 0.5rem;
}

.payment-form__offers :deep(.cdx-button) {
  max-width: 100%;
  white-space: normal;
  text-align: start;
}

.payment-form .payment-form__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin: 0.75rem 0 0;
}

.payment-form .payment-form__problem {
  margin-top: 0.75rem;
  color: var(--color-error);
}
</style>
