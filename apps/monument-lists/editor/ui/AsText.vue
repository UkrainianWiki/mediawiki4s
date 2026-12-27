<script setup lang="ts">
/** The person's changes as plain text, to be copied where they cannot be saved. */
import { CdxButton } from '@wikimedia/codex'

import { useMessages } from '../i18n/messages.ts'

const props = defineProps<{ text: string; lang: string }>()

const msg = useMessages()

// A browser may refuse the clipboard; the text stands there to be selected.
const copy = (): void => void navigator.clipboard?.writeText(props.text).catch(() => {})
</script>

<template>
  <div class="ml-as-text">
    <p>{{ msg('as-text') }}</p>
    <textarea readonly :lang="lang" :value="text" rows="5" :aria-label="msg('as-text')" />
    <CdxButton @click="copy">{{ msg('copy') }}</CdxButton>
  </div>
</template>

<style>
.ml-as-text {
  margin-bottom: 0.75rem;
}

.ml-as-text p {
  margin: 0 0 0.25rem;
}

.ml-as-text textarea {
  display: block;
  box-sizing: border-box;
  width: 100%;
  margin-bottom: 0.25rem;
  color: inherit;
  background-color: var(--background-color-base, #fff);
}
</style>
