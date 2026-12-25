<script setup lang="ts">
import { computed } from 'vue'

import NoteText from './NoteText.vue'
import { failureText } from './reportTexts'
import WithReason from './WithReason.vue'

/** Why an activity was not counted, in the bot's words; the name of a failure after what it means. */
const props = defineProps<{ why: string }>()

const message = computed(() => failureText(props.why))
</script>

<template>
  <with-reason v-if="message" :message="message" :why="why" />
  <span v-else lang="en"><note-text :note="why" /></span>
</template>
