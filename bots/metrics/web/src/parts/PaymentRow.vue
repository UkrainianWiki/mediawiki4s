<script setup lang="ts">
import { CdxButton, CdxCheckbox } from '@wikimedia/codex'
import { computed } from 'vue'

import type { BudgetAnswer, PaymentView, PlacedPartView } from '../api/types'
import { listText } from '../i18n/formats'
import { msg } from '../i18n/messages'
import { isPayable, lineOfPart, lineless, suggestionOf } from '../state/payments'
import { moneyOf } from './expenseTexts'
import { categoryText, lineAtText, paymentText, suggestedText } from './paymentTexts'

/** A payment: what it was, where it is now, and what is suggested for it. The form goes in the slot. */
const props = defineProps<{
  view: BudgetAnswer
  payment: PaymentView
  ticked: boolean
  isOpen: boolean
  disabled: boolean
  /** Whether only payments without a line are shown, so that it goes without saying. */
  isLineless: boolean
}>()
const emit = defineEmits<{ tick: [on: boolean]; open: []; take: [] }>()

const name = computed(() => paymentText(props.payment))
const files = computed(() => {
  const { table, others } = props.payment
  const names = [...new Set([table, ...others.map((one) => one.table)])]
  return names.length > 1 ? listText(names.map((one) => msg('quoted', one))) : undefined
})
const about = computed(() => {
  const { purpose, document } = props.payment
  return [purpose.trim(), document && msg('payment-number', document)].filter(Boolean)
})
/** How its tables name a line, where that is not the line that it is on. */
const written = computed(() => {
  const { written, others, parts } = props.payment
  if (parts.every(({ line }) => line !== null)) return []
  return [...new Set([written, ...others.map((one) => one.written)])].filter(Boolean)
})
const places = computed(() => props.payment.parts.map(placeOf))
const isSuggested = computed(
  () => props.payment.suggested.length + props.payment.suggestedCategories.length > 0
)
const canTake = computed(() => isPayable(props.payment) && suggestionOf(props.payment) !== undefined)

function placeOf(part: PlacedPartView, at: number): string {
  const { parts, currency } = props.payment
  const text = whereOf(part, at)
  if (parts.length < 2 || part.amount === null || currency === null) return text
  return msg('payment-part-of', moneyOf(part.amount, currency), text)
}

function whereOf({ line, noGrant, category, reason }: PlacedPartView, at: number): string {
  const { choice, parts } = props.payment
  // One that lacks something else, such as a rate, is on the line that was chosen all the same.
  const own = choice && choice.length === parts.length ? lineOfPart(choice[at]!) : undefined
  const isOn = line ?? (reason !== null && !lineless.includes(reason) ? own : undefined)
  const withCategory = (where: string): string =>
    msg('payment-with-category', where, categoryText(category, props.view))
  if (noGrant) return category === null ? msg('payment-no-grant') : withCategory(msg('payment-no-grant'))
  // What it lacks is told by itself, with the way on.
  const isTold = reason === null || reason === 'no-line' || props.payment.lacks.length > 0
  const why = isTold ? [] : [msg('payment-not-counted', msg(`payment-reason-${reason}`))]
  if (isOn) return [msg('payment-on-line', withCategory(lineAtText(isOn, props.view))), ...why].join('. ')
  if (props.payment.lacks.length) return ''
  if (props.isLineless && category === null && !why.length && parts.length === 1) return ''
  const waits = category === null ? msg('payment-waits') : withCategory(msg('payment-waits'))
  return why.length ? why.join(' ') : waits
}
</script>

<template>
  <li class="payment" data-payment :aria-label="name">
    <div class="payment__tick">
      <cdx-checkbox
        v-if="isPayable(payment)"
        :model-value="ticked"
        :disabled="disabled"
        hide-label
        @update:model-value="emit('tick', Boolean($event))"
      >
        {{ name }}
      </cdx-checkbox>
    </div>
    <div class="payment__what">
      <p class="payment__name">{{ name }}</p>
      <p v-if="about.length" class="payment__about">{{ about.join(' · ') }}</p>
      <p v-if="files !== undefined" class="payment__about">{{ msg('payment-in-files', files) }}</p>
      <p v-for="one in written" :key="one" class="payment__about">{{ msg('payment-written', one) }}</p>
      <ul v-if="places.length > 1" class="payment__places">
        <li v-for="(place, at) in places" :key="at">{{ place }}</li>
      </ul>
      <p v-else-if="places[0]" class="payment__place">{{ places[0] }}</p>
      <p v-for="lack in payment.lacks" :key="lack">
        {{ msg(`payment-lacks-${lack}`, payment.table, payment.row) }}
      </p>
      <p v-if="isSuggested && !isOpen" class="payment__suggested">
        {{ msg('payment-suggested', suggestedText(payment, view)) }}
        <cdx-button
          v-if="canTake"
          :disabled="disabled"
          :aria-label="msg('finding-act', name, msg('payment-take'))"
          @click="emit('take')"
        >
          {{ msg('payment-take') }}
        </cdx-button>
      </p>
      <slot />
    </div>
    <cdx-button
      v-if="isPayable(payment) && !isOpen"
      class="payment__act"
      data-choose
      :disabled="disabled"
      :aria-label="msg('finding-act', name, msg(payment.choice ? 'payment-change' : 'payment-choose'))"
      @click="emit('open')"
    >
      {{ msg(payment.choice ? 'payment-change' : 'payment-choose') }}
    </cdx-button>
  </li>
</template>

<style scoped>
.payment {
  display: grid;
  grid-template-columns: 2rem minmax(0, 1fr) auto;
  gap: 0 0.5rem;
  padding: 0.75rem 0;
  border-top: 1px solid var(--border-color-subtle);
  overflow-wrap: anywhere;
}

.payment p {
  margin: 0 0 0.25rem;
}

.payment__name {
  font-weight: var(--font-weight-bold);
}

.payment__about {
  color: var(--color-subtle);
}

.payment__places {
  margin: 0 0 0.25rem;
  padding-inline-start: 1.25rem;
}

.payment__act {
  align-self: start;
}

@media (max-width: 40rem) {
  .payment {
    grid-template-columns: 2rem minmax(0, 1fr);
  }

  .payment__act {
    grid-column: 2;
    justify-self: start;
  }
}
</style>
