<script setup lang="ts">
import { computed } from 'vue'

import { msg, type MessageKey } from '../i18n/messages'

/** A text of the page whose `$1` is a reason in the bot's words, which are English. */
const props = defineProps<{ message: MessageKey; why: string }>()

/** Stands for the reason while the text is made; no text has it. */
const place = '\uFFFC'

const around = computed(() => msg(props.message, place).split(place))
</script>

<template>
  <span>{{ around[0] }}<span lang="en">{{ why }}</span>{{ around[1] }}</span>
</template>
