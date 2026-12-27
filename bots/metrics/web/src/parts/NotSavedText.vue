<script setup lang="ts">
import { msg } from '../i18n/messages'
import type { NotSaved } from '../state/usePublished'
import WithReason from './WithReason.vue'

/** Why what a person said was not saved: an explanation, or what a name is matched with. */
defineProps<{ of: 'explain' | 'match'; problem: NotSaved }>()
</script>

<template>
  <with-reason v-if="typeof problem === 'object'" message="not-saved-why" :why="problem.why" />
  <template v-else-if="problem === 'no-answer'">{{ msg('not-saved-no-answer') }}</template>
  <template v-else-if="problem === 'other-year'">{{ msg('not-saved-other-year') }}</template>
  <template v-else>{{ msg(`${of}-${problem}`) }}</template>
</template>
