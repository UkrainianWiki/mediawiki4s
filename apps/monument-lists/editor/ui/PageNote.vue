<script setup lang="ts">
/** What became of the page while it was edited: moved, deleted, a redirect, or protected. */
import { CdxMessage } from '@wikimedia/codex'
import { computed } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { useList } from '../state/useList.ts'
import { useEditor } from './context.ts'
import { pageNote } from './pageNote.ts'

const props = defineProps<{ list: ReturnType<typeof useList> }>()

const msg = useMessages()
const { address } = useEditor()

const told = computed(() => pageNote(msg, props.list))
const moved = computed(() => {
  const away = props.list.away.value
  if (away?.kind !== 'moved') return undefined
  const { title, outside } = away
  // Where no editor opens, the address is not to ask for it.
  return { title, href: `${address(title)}${outside ? '' : '#monument-lists'}` }
})
</script>

<template>
  <CdxMessage v-if="told.length" type="warning" class="ml-page-note">
    <p>{{ told.join(' ') }}</p>
    <!-- In this tab: the changes are to be worked on in one place. -->
    <a
      v-if="moved !== undefined"
      class="cdx-button cdx-button--fake-button cdx-button--fake-button--enabled cdx-button--action-progressive"
      :href="moved.href"
      >{{ msg('moved-open', moved.title) }}</a
    >
  </CdxMessage>
</template>

<style>
.ml-page-note .cdx-button {
  max-width: 100%;
  height: auto;
  white-space: normal;
}
</style>
