<script setup lang="ts">
import { msg } from '../i18n/messages'
import type { NotExplained } from '../state/usePublished'
import WithReason from './WithReason.vue'

/** Why an explanation was not saved. */
defineProps<{ problem: NotExplained }>()
</script>

<template>
  <with-reason v-if="typeof problem === 'object'" message="not-saved-why" :why="problem.why" />
  <template v-else-if="problem === 'no-answer'">{{ msg('not-saved-no-answer') }}</template>
  <template v-else>{{ msg(`explain-${problem}`) }}</template>
</template>
