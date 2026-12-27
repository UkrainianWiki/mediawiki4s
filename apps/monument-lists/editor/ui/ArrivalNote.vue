<script setup lang="ts">
/**
 * What is known of a save whose answer was lost, in the editor and in the window of changes alike.
 */
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { Item } from '../state/left.ts'
import type { Arrival } from '../state/useList.ts'
import { useEditor } from './context.ts'

const props = defineProps<{
  arrival: Arrival | undefined
  /** Of a save found late: what it held that the list had no more. */
  beyond?: Item[]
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
const items = {
  value: 'arrival-more-value',
  added: 'arrival-more-added',
  removed: 'arrival-more-removed',
  moved: 'arrival-more-moved'
} as const
const { address } = useEditor()
const history = computed(() => address(props.title, { action: 'history' }))
</script>

<template>
  <CdxMessage v-if="arrival" :type="arrival === 'arrived' ? 'success' : 'warning'" class="ml-arrival">
    <p>{{ msg(beyond ? 'arrival-beyond' : told[arrival]) }}</p>
    <ul v-if="beyond" class="ml-arrival__beyond">
      <li v-for="(one, at) in beyond" :key="at">
        {{ msg(items[one.kind], one.row, one.field ?? '', one.value ?? '') }}
      </li>
    </ul>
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
