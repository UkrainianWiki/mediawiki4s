<script setup lang="ts">
/** The rows that a change of many leaves out, by number and with the reason. */
import { useMessages } from '../i18n/messages.ts'
import type { Out } from './bulk.ts'

defineProps<{ out: Record<Out, number[]> }>()

const msg = useMessages()
const reasons = ['locked', 'broken', 'text'] as const
</script>

<template>
  <template v-for="reason in reasons" :key="reason">
    <p v-if="out[reason].length">
      {{ msg(`bulk-out-${reason}`, out[reason].length, out[reason].join(', ')) }}
    </p>
  </template>
</template>
