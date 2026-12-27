<script setup lang="ts">
/** What the saved list leaves to do with the photos of the ids that it changed. */
import { CdxButton, CdxIcon, CdxMessage } from '@wikimedia/codex'
import { cdxIconClose } from '@wikimedia/codex-icons'

import { useMessages } from '../i18n/messages.ts'
import type { IdChange } from '../state/useIdChange.ts'

defineProps<{ changes: readonly IdChange[]; left: number; unkept: boolean }>()
const emit = defineEmits<{ open: [change?: IdChange]; dismiss: [change: IdChange] }>()
const msg = useMessages()
</script>

<template>
  <CdxMessage v-if="left" class="ml-photos-left" type="warning">
    <p>{{ msg('photos-left', left) }}</p>
    <CdxButton @click="emit('open')">{{ msg('photos-left-open') }}</CdxButton>
  </CdxMessage>
  <CdxMessage v-if="changes.length" class="ml-photo-offers">
    <ul>
      <li v-for="change in changes" :key="`${change.from} ${change.to}`">
        <span>{{
          change.to === undefined
            ? msg('photos-offer-gone', change.from)
            : msg('photos-offer', change.from, change.to)
        }}</span>
        <CdxButton @click="emit('open', change)">{{ msg('photos-open', change.from) }}</CdxButton>
        <CdxButton
          class="ml-photo-offers__dismiss"
          weight="quiet"
          :aria-label="`${msg('dismiss')}: ${change.from}`"
          @click="emit('dismiss', change)"
        >
          <CdxIcon :icon="cdxIconClose" size="small" />
        </CdxButton>
      </li>
    </ul>
    <p v-if="unkept">{{ msg('photos-offer-unkept') }}</p>
  </CdxMessage>
</template>

<style>
.ml-photo-offers ul {
  overflow: auto;
  max-height: 12rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.ml-photo-offers li {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 0.5rem;
  align-items: center;
  padding: 0.125rem;
}
</style>
