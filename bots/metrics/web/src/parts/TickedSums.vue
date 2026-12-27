<script setup lang="ts">
import { onUnmounted, shallowRef, watch } from 'vue'

import type { PaidSumsView } from '../api/types'
import { msg } from '../i18n/messages'
import { type Payable, paymentId } from '../state/payments'
import { whenLetGo } from '../state/pressing'
import { useBudget } from '../state/useBudget'
import { tallyText } from './expenseTexts'

/** What the ticked payments come to, which the bot adds up, to be held against what a line has. */
const props = defineProps<{ payments: Payable[] }>()

const { payments: state } = useBudget()

/** How long the ticks have stayed the same before the bot is asked, in milliseconds. */
const pause = 250
/** `null` when the bot did not tell. */
const sums = shallowRef<PaidSumsView | null>()
let timer: ReturnType<typeof setTimeout> | undefined
let latest = 0

async function look(): Promise<void> {
  const mine = ++latest
  const { answer } = await state.sumsOf(props.payments)
  whenLetGo(() => {
    if (mine === latest) sums.value = answer ?? null
  })
}

function stop(): void {
  clearTimeout(timer)
  latest += 1
}

watch(
  () => props.payments.map(paymentId).join(),
  () => {
    stop()
    sums.value = undefined
    if (props.payments.length) timer = setTimeout(() => void look(), pause)
  },
  { immediate: true }
)
onUnmounted(stop)
</script>

<template>
  <p v-if="sums === null">{{ msg('payments-ticked-sum', msg('mark-not-known')) }}</p>
  <p v-else-if="sums">
    <template v-if="sums.paid.rows">{{ msg('payments-ticked-sum', tallyText(sums.paid)) }}</template>
    <template v-if="sums.received.rows">
      {{ ' ' }}{{ msg('payments-ticked-received', tallyText(sums.received)) }}
    </template>
  </p>
</template>
