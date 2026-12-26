<script setup lang="ts">
import { computed } from 'vue'

import type { Failure } from '../api/types'
import { msg } from '../i18n/messages'
import NoteText from './NoteText.vue'
import { failureTexts } from './reportTexts'
import WithReason from './WithReason.vue'

/**
 * Why an activity was not counted, in the bot's words. The name of a failure stands after what it
 * means; without a failure `why` is a sentence.
 */
const props = defineProps<{ why: string; failure: Failure | null }>()

const message = computed(() => props.failure && failureTexts[props.failure])
/** Whether the words are the whole reason, as nothing went wrong. */
const isPlain = computed(() => props.failure === 'skipped' || props.failure === 'waiting')
</script>

<template>
  <template v-if="message && isPlain">{{ msg(message) }}</template>
  <with-reason v-else-if="message" :message="message" :why="why" />
  <span v-else lang="en"><note-text :note="why" /></span>
</template>
