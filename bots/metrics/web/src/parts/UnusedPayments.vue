<script setup lang="ts">
import { computed, useId, useTemplateRef } from 'vue'

import type { BudgetAnswer, UnusedView } from '../api/types'
import { msg } from '../i18n/messages'
import { tallyText } from './expenseTexts'

/** Why payments are not counted, by reason. What is no mistake is told as such, after the others. */
const props = defineProps<{ view: BudgetAnswer }>()

const id = useId()
const heading = useTemplateRef('heading')

const unused = computed(() => {
  const paid = props.view.unused.filter((one) => one.paid.rows > 0)
  const isUsual = ({ reason }: UnusedView): boolean => reason === 'no-line'
  return [...paid.filter((one) => !isUsual(one)), ...paid.filter(isUsual)]
})
const received = computed(() => props.view.uncounted.received)
const noGrant = computed(() => {
  const { paid, received } = props.view.payments.noGrant ?? {}
  return [paid, received].flatMap((one) => (one?.rows ? [one] : []))
})
const isThere = computed(
  () => unused.value.length > 0 || received.value.rows > 0 || noGrant.value.length > 0
)

/** Of which fund they are, where that is not plain. */
function fundOf({ fund }: UnusedView): string | undefined {
  if (props.view.funds.length < 2) return undefined
  return props.view.funds.find(({ id }) => id === fund)?.name
}

function textOf(one: UnusedView): string {
  const text = msg('unused-of', tallyText(one.paid), msg(`unused-${one.reason}`))
  const fund = fundOf(one)
  return fund === undefined ? text : msg('finding-act', fund, text)
}

defineExpose({
  focus: () => heading.value?.focus(),
  /** Whether there is a reason to be shown. */
  isThere
})
</script>

<template>
  <div v-if="isThere" class="unused">
    <template v-if="unused.length">
      <h4 :id="`${id}-why`" ref="heading" class="unused__heading" tabindex="-1">
        {{ msg('unused-title') }}
      </h4>
      <ul class="unused__list" :aria-labelledby="`${id}-why`">
        <li v-for="one in unused" :key="JSON.stringify([one.fund, one.year, one.reason])">
          {{ textOf(one) }}
        </li>
      </ul>
    </template>
    <p v-if="received.rows">{{ msg('unused-received', tallyText(received)) }}</p>
    <p v-for="(one, at) in noGrant" :key="at">{{ msg('unused-no-grant', tallyText(one)) }}</p>
  </div>
</template>

<style scoped>
.unused {
  overflow-wrap: anywhere;
}

.unused__heading {
  margin: 0.75rem 0 0.25rem;
  font-size: var(--font-size-medium);
}

.unused__list {
  margin: 0.25rem 0;
  padding-inline-start: 1.25rem;
}

.unused p {
  margin: 0.5rem 0;
}
</style>
