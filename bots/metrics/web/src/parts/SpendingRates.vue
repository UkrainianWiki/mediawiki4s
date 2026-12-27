<script setup lang="ts">
import { CdxButton } from '@wikimedia/codex'
import { computed, nextTick, ref, useId, useTemplateRef } from 'vue'

import type { BudgetAnswer } from '../api/types'
import { msg } from '../i18n/messages'
import { type RatePair, ratesId } from '../state/spending'
import { useBudget } from '../state/useBudget'
import { pairText, rateIsText } from './expenseTexts'
import RateForm from './RateForm.vue'

/** The rates that payments of the year lack, asked for only then, and those that the project has. */
const props = defineProps<{ view: BudgetAnswer }>()
const emit = defineEmits<{ done: [] }>()

const id = useId()
const root = useTemplateRef('root')
const { rates } = useBudget().spending
const changing = ref(new Set<string>())

const known = computed(() =>
  props.view.rates.filter(({ period }) => period.startsWith(String(props.view.year)))
)
/** The currencies that have a rate and need no other. */
const pairs = computed(() => {
  const needed = props.view.ratesNeeded.map(idOf)
  const all = new Map(known.value.map((rate) => [idOf(rate), rate]))
  return [...all].flatMap(([key, { currency, local }]) =>
    needed.includes(key) ? [] : [{ key, currency, local }]
  )
})

function idOf(of: RatePair): string {
  return ratesId(props.view.year, of)
}

async function open(key: string): Promise<void> {
  changing.value.add(key)
  await nextTick()
  root.value?.querySelector<HTMLElement>('form input')?.focus()
}

async function close(key: string): Promise<void> {
  changing.value.delete(key)
  await saved()
}

async function saved(): Promise<void> {
  await nextTick()
  if (document.activeElement !== document.body) return
  const next = root.value?.querySelector<HTMLElement>('[data-rate-change], form input')
  if (next) next.focus()
  else emit('done')
}
</script>

<template>
  <div v-if="view.ratesNeeded.length || known.length" ref="root" class="rates">
    <template v-if="view.ratesNeeded.length">
      <h4 class="rates__heading">{{ msg('rates-needed') }}</h4>
      <rate-form
        v-for="one in view.ratesNeeded"
        :key="idOf(one)"
        :view="view"
        :of="one"
        :needed="one"
        :saved="saved"
      />
    </template>
    <template v-if="known.length">
      <h4 :id="`${id}-known`" class="rates__heading">{{ msg('rates-known', view.year) }}</h4>
      <ul :aria-labelledby="`${id}-known`">
        <li v-for="rate in known" :key="JSON.stringify(rate)">{{ rateIsText(rate) }}</li>
      </ul>
      <template v-for="{ key, currency, local } in pairs" :key="key">
        <rate-form
          v-if="changing.has(key) || rates.has(key)"
          :view="view"
          :of="{ currency, local }"
          closes
          :saved="() => close(key)"
          @close="close(key)"
        />
        <cdx-button
          v-else
          weight="quiet"
          data-rate-change
          :aria-label="msg('finding-act', pairText({ currency, local }), msg('rate-change'))"
          @click="open(key)"
        >
          {{ msg('rate-change') }}
        </cdx-button>
      </template>
    </template>
  </div>
</template>

<style scoped>
.rates__heading {
  margin: 0.75rem 0 0.25rem;
  font-size: var(--font-size-medium);
}

.rates ul {
  margin: 0.25rem 0;
  padding-inline-start: 1.25rem;
}
</style>
