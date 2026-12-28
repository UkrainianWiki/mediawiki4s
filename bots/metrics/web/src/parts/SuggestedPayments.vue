<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed, onMounted, useId, useTemplateRef } from 'vue'

import type { BudgetAnswer } from '../api/types'
import { msg } from '../i18n/messages'
import { type Payable, suggestionOf } from '../state/payments'
import type { BudgetNotSaved } from '../state/useBudget'
import NotSavedText from './NotSavedText.vue'
import { paymentText, saidText } from './paymentTexts'

/** What the suggestions of many payments come to, before a person takes them. */
const props = defineProps<{
  view: BudgetAnswer
  /** Those with a suggestion. */
  payments: Payable[]
  /** How many are ticked and have none. */
  without: number
  isSaving: boolean
  problem?: BudgetNotSaved
}>()
const emit = defineEmits<{ save: []; close: [] }>()

const id = useId()
const heading = useTemplateRef('heading')

/** By what they get, that of the most payments first. */
const groups = computed(() => {
  const all = new Map<string, Payable[]>()
  for (const payment of props.payments) {
    const text = saidText(suggestionOf(payment)!, props.view)!
    all.set(text, [...(all.get(text) ?? []), payment])
  }
  return [...all].toSorted(([, one], [, other]) => other.length - one.length)
})

onMounted(() => heading.value?.focus())
</script>

<template>
  <div role="group" :aria-labelledby="id" class="suggested" @keydown.esc="emit('close')">
    <h4 :id="id" ref="heading" class="suggested__heading" tabindex="-1">
      {{ msg('payments-will-save') }}
    </h4>
    <ul class="suggested__groups">
      <li v-for="[text, of] in groups" :key="text">
        <details>
          <summary>{{ msg('payments-group', text, of.length) }}</summary>
          <ul>
            <li v-for="(payment, at) in of" :key="at">{{ paymentText(payment) }}</li>
          </ul>
        </details>
      </li>
    </ul>
    <p v-if="without">{{ msg('payments-no-suggestion', without) }}</p>
    <p class="suggested__buttons">
      <cdx-button
        action="progressive"
        weight="primary"
        :disabled="isSaving || !payments.length"
        @click="emit('save')"
      >
        {{ msg('payments-save', payments.length) }}
      </cdx-button>
      <cdx-button :disabled="isSaving" @click="emit('close')">{{ msg('cancel') }}</cdx-button>
    </p>
    <p v-if="isSaving" role="status">{{ msg('being-saved') }}</p>
    <p v-if="problem !== undefined" class="suggested__problem" role="alert">
      <not-saved-text of="payment" :problem="problem" />
    </p>
  </div>
</template>

<style scoped>
.suggested__heading {
  margin: 0 0 0.25rem;
  font-size: var(--font-size-medium);
}

.suggested p {
  margin: 0.5rem 0 0;
}

.suggested__groups {
  margin: 0;
  padding: 0;
  list-style: none;
}

.suggested__groups summary {
  cursor: pointer;
}

.suggested .suggested__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.suggested__problem {
  color: var(--color-error);
}
</style>
