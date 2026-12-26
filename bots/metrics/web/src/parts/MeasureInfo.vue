<script setup lang="ts">
import { CdxIcon, CdxPopover } from '@wikimedia/codex'
import { cdxIconInfo } from '@wikimedia/codex-icons'
import { computed, useId, useTemplateRef } from 'vue'

import { msg } from '../i18n/messages'
import ProjectLinks from './ProjectLinks.vue'
import { measureHint, metricText } from './reportTexts'
import { useMeaning } from './useMeaning'
import WithReason from './WithReason.vue'

/**
 * A button that opens what a measure is, by its id. There is none for a measure of the register's
 * own, of which only the affiliate knows.
 */
const props = defineProps<{ metric: string }>()

const id = useId()
const button = useTemplateRef('button')
const meaning = useTemplateRef('meaning')
const { open, setOpen } = useMeaning(button, meaning)

const name = computed(() => metricText(props.metric))
const hint = computed(() => measureHint(props.metric))
</script>

<template>
  <template v-if="hint">
    <button
      ref="button"
      type="button"
      class="cdx-button cdx-button--weight-quiet cdx-button--size-small cdx-button--icon-only"
      :aria-label="msg('measure-about', name)"
      aria-haspopup="dialog"
      :aria-expanded="open"
      @click="setOpen(!open)"
    ><cdx-icon :icon="cdxIconInfo" size="small" /></button>
    <cdx-popover
      class="measure-info"
      :open="open"
      :anchor="button"
      :title="name"
      use-close-button
      :close-button-label="msg('close')"
      role="dialog"
      :aria-label="name"
      :aria-describedby="`${id}-means`"
      @update:open="setOpen"
    >
      <div :id="`${id}-means`" ref="meaning" class="measure-info__means" tabindex="-1">
        <p>{{ hint.text }}</p>
        <p v-if="hint.grant"><with-reason message="hint-grant" :why="hint.grant" /></p>
      </div>
      <project-links />
    </cdx-popover>
  </template>
</template>

<style scoped>
/* It has the focus only for a screen reader to read it; the button to close comes next. */
.measure-info__means {
  outline: 0;
}

.measure-info__means p {
  margin: 0 0 0.5rem;
}
</style>
