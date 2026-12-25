<script setup lang="ts">
import { useId } from 'vue'

import { msg } from '../i18n/messages'

/** What the bot said in a count, in its own words. */
defineProps<{ messages: readonly string[] }>()

const id = useId()
</script>

<template>
  <div>
    <h3 :id="id" class="bot-messages__heading">{{ msg('bot-messages') }}</h3>
    <ul class="bot-messages" lang="en" :aria-labelledby="id">
      <li v-for="(message, index) in messages" :key="index">{{ message }}</li>
    </ul>
  </div>
</template>

<style scoped>
/* As the other headings of the results; a count's progress has its own. */
.bot-messages__heading {
  margin: 1.5rem 0 0.5rem;
  font-size: var(--font-size-large, 1.125rem);
}

.bot-messages {
  margin: 0;
  padding-inline-start: 1.25rem;
  overflow-wrap: anywhere;
}
</style>
