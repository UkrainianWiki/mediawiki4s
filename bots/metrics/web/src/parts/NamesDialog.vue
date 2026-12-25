<script setup lang="ts">
import { CdxDialog, CdxMessage } from '@wikimedia/codex'
import { onMounted, ref } from 'vue'

import { getNames } from '../api/client'
import { msg } from '../i18n/messages'
import { botKey, provided } from '../state/bot'

/**
 * A list of accounts that the register names. It is asked for when this is made, and only this holds
 * it: make it to open the list and drop it to close the list.
 */
const props = defineProps<{ file: string }>()
const emit = defineEmits<{ close: [] }>()

const { ask } = provided(botKey)
const names = ref<string>()
const problem = ref<string>()

onMounted(async () => {
  const { answer, why } = await ask(() => getNames(props.file))
  names.value = answer?.text
  if (!answer) problem.value = why === undefined ? msg('bot-gone') : msg('names-not-opened', why)
})
</script>

<template>
  <cdx-dialog
    open
    :title="msg('names-title', file)"
    use-close-button
    :close-button-label="msg('close')"
    @update:open="emit('close')"
  >
    <cdx-message v-if="problem" type="error">{{ problem }}</cdx-message>
    <template v-else-if="names !== undefined">
      <p class="names__about">{{ msg('names-about') }}</p>
      <pre class="names__text" role="region" tabindex="0" :aria-label="msg('names-title', file)">{{
        names
      }}</pre>
    </template>
    <p v-else>{{ msg('names-loading') }}</p>
  </cdx-dialog>
</template>

<style scoped>
.names__about {
  margin-top: 0;
}

.names__text {
  margin: 0;
  font-family: inherit;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
