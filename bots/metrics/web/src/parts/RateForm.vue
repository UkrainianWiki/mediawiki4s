<script setup lang="ts">
import { CdxButton, CdxCheckbox, CdxField, CdxTextInput } from '@wikimedia/codex'
import { computed, nextTick, ref, useTemplateRef } from 'vue'

import type { BudgetAnswer, ProposedRateView, RateNeededView } from '../api/types'
import { rateText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { type RatePair, rateSaid, type RateSaid, ratesId } from '../state/spending'
import { afterRefusal, isSame, useBudget } from '../state/useBudget'
import { pairText, periodText } from './expenseTexts'
import NotSavedText from './NotSavedText.vue'

/**
 * The rates of one currency in the local one, for the year or for each month. One that a budget has
 * is offered with where it was found, and is taken by a person alone.
 */
const props = defineProps<{
  view: BudgetAnswer
  of: RatePair
  /** The payments that need it. */
  needed?: RateNeededView
  /** Whether it can be closed. */
  closes?: boolean
  /** Called once it is saved; by then the form may be gone, which would emit nothing. */
  saved: () => void
}>()
const emit = defineEmits<{ close: [] }>()

const { spending } = useBudget()
const { rates } = spending
const root = useTemplateRef('root')

const monthsOfYear = 12
const key = computed(() => ratesId(props.view.year, props.of))
const change = computed(() => rates.get(key.value))
const kept = computed(() => rateSaid(props.view, props.of))
const said = computed(() => change.value?.said ?? kept.value)
const year = computed(() => String(props.view.year))
const months = computed(() =>
  Array.from(
    { length: monthsOfYear },
    (_, at) => `${year.value}-${String(at + 1).padStart(2, '0')}`
  )
)
const isMonthsAsked = ref(false)
const isByMonth = computed({
  get: () => isMonthsAsked.value || months.value.some((month) => said.value[month] !== undefined),
  set: (now) => {
    isMonthsAsked.value = now
    // Without the fields a rate would be saved that nobody sees.
    if (!now) put(Object.fromEntries(Object.entries(said.value).filter(([period]) => period === year.value)))
  }
})
const isGiven = computed(() => Object.values(said.value).some((rate) => rate.trim()))
const proposals = computed(() =>
  props.view.proposedRates.filter(
    ({ rate }) =>
      rate.currency === props.of.currency &&
      rate.local === props.of.local &&
      rate.period.startsWith(year.value) &&
      said.value[rate.period] !== rate.rate
  )
)

function put(now: RateSaid): void {
  const title = msg('rate-asks', props.of.currency, props.of.local)
  const basis = change.value?.basis ?? kept.value
  rates.set(key.value, { said: now, basis, title, isSaving: false })
}

function putOne(period: string, rate: string | number): void {
  put({ ...said.value, [period]: String(rate) })
}

/** The button goes, so the focus stays in the form. */
function take({ rate }: ProposedRateView): void {
  putOne(rate.period, rate.rate)
  root.value?.querySelector<HTMLElement>('input')?.focus()
}

function close(): void {
  if (change.value?.isSaving) return
  rates.delete(key.value)
  isMonthsAsked.value = false
  emit('close')
}

async function save(): Promise<void> {
  if (!isGiven.value || change.value?.isSaving) return
  const { currency, local } = props.of
  const own = change.value ?? {
    said: said.value,
    basis: kept.value,
    title: msg('rate-asks', currency, local)
  }
  const mine = key.value
  rates.set(mine, { ...own, isSaving: true, problem: undefined })
  const problem = await spending.setRates({ currency, local }, own.said, own.basis)
  if (problem === undefined) {
    rates.delete(mine)
    props.saved()
    return
  }
  // Another save goes on from the rates that are there now, which the person was told of.
  const basis = problem === 'changed' ? kept.value : own.basis
  rates.set(mine, { ...own, basis, isSaving: false, problem })
  await nextTick()
  if (document.activeElement === document.body) root.value?.querySelector<HTMLElement>(afterRefusal)?.focus()
}

const isChanged = computed(() => change.value !== undefined && !isSame(change.value.said, kept.value))
</script>

<template>
  <form
    ref="root"
    class="rate"
    :aria-label="msg('rate-asks', of.currency, of.local)"
    @submit.prevent="save" @keydown.esc="closes && close()">
    <p v-if="needed">{{ msg('rate-means', needed.rows, of.currency, of.local) }}</p>
    <p v-else>{{ msg('rate-asks', of.currency, of.local) }}</p>
    <p v-for="one in proposals" :key="JSON.stringify([one.where, one.sheet, one.rate])">
      {{ msg('rate-proposed', one.where, one.sheet, rateText(one.rate.rate)) }}
      <cdx-button type="button" weight="quiet" :disabled="change?.isSaving" @click="take(one)">
        {{ msg('rate-take') }}
      </cdx-button>
    </p>
    <cdx-field :disabled="change?.isSaving" class="rate__field">
      <template #label>{{ msg('rate-of-year', year) }}</template>
      <cdx-text-input
        :model-value="said[year] ?? ''"
        inputmode="decimal"
        autocomplete="off"
        @update:model-value="putOne(year, $event)"
      />
    </cdx-field>
    <cdx-checkbox v-model="isByMonth" :disabled="change?.isSaving">{{ msg('rate-by-month') }}</cdx-checkbox>
    <div v-if="isByMonth" class="rate__months">
      <cdx-field v-for="month in months" :key="month" :disabled="change?.isSaving" class="rate__field">
        <template #label>{{ periodText(month) }}</template>
        <cdx-text-input
          :model-value="said[month] ?? ''"
          inputmode="decimal"
          autocomplete="off"
          @update:model-value="putOne(month, $event)"
        />
      </cdx-field>
    </div>
    <p class="rate__buttons">
      <cdx-button
        type="submit"
        :aria-label="msg('finding-act', pairText(of), msg('save'))"
        :disabled="change?.isSaving || !isGiven || !isChanged"
      >
        {{ msg('save') }}
      </cdx-button>
      <cdx-button v-if="closes" type="button" :disabled="change?.isSaving" @click="close">
        {{ msg('cancel') }}
      </cdx-button>
    </p>
    <p v-if="change?.isSaving" role="status">{{ msg('being-saved') }}</p>
    <p v-if="change?.problem !== undefined" class="rate__problem" role="alert">
      <not-saved-text of="line" :problem="change.problem" />
    </p>
  </form>
</template>

<style scoped>
.rate {
  max-width: 36rem;
  margin: 0.5rem 0 1rem;
  overflow-wrap: anywhere;
}

.rate p {
  margin: 0.5rem 0;
}

.rate__field {
  max-width: 12rem;
  margin: 0.5rem 0;
}

.rate__months {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(9rem, 1fr));
  gap: 0 1rem;
}

.rate__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.rate__problem {
  color: var(--color-error);
}
</style>
