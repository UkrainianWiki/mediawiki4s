<script setup lang="ts">
/**
 * What is known of a save whose answer was lost, in the editor and in the window of changes alike.
 */
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { Arrival } from '../state/useList.ts'

const props = defineProps<{
  arrival: Arrival | undefined
  wiki: string
  title: string
}>()
defineEmits<{ read: [] }>()

const msg = useMessages()

const told = {
  unread: 'outcome-unknown',
  arrived: 'arrival-found',
  'not-arrived': 'review-not-arrived',
  unknown: 'arrival-unknown',
  late: 'arrival-late'
} as const
const history = computed(
  () =>
    `https://${props.wiki}/w/index.php?title=${encodeURIComponent(props.title)}&action=history`
)
</script>

<template>
  <CdxMessage v-if="arrival" :type="arrival === 'arrived' ? 'success' : 'warning'" class="ml-arrival">
    <p>{{ msg(told[arrival]) }}</p>
    <p v-if="arrival !== 'arrived' && arrival !== 'not-arrived'">
      <a :href="history" target="_blank" rel="noopener">{{ msg('review-history') }}</a>
    </p>
    <CdxButton v-if="arrival === 'unread'" @click="$emit('read')">{{ msg('read-again') }}</CdxButton>
  </CdxMessage>
</template>

<style>
/* The browser's own blue cannot be read on a dark ground. */
.ml-arrival a {
  color: var(--color-progressive, #36c);
}
</style>
