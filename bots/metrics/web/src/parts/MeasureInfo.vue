<script setup lang="ts">
import { CdxIcon, CdxPopover } from '@wikimedia/codex'
import { cdxIconInfo } from '@wikimedia/codex-icons'
import { computed, useId, useTemplateRef } from 'vue'

import { listText, numberText } from '../i18n/formats'
import { msg, type MessageKey } from '../i18n/messages'
import ProjectLinks from './ProjectLinks.vue'
import { figureWords, measureHint, metricText } from './reportTexts'
import { mayStillFall, type TargetCell } from './targetRows'
import { useMeaning } from './useMeaning'
import WithReason from './WithReason.vue'

/**
 * A button that opens what a measure is, by its id, and how the figure of a `cell` came to be. There
 * is none for a measure of the register's own, of which only the affiliate knows, without a cell.
 */
const props = defineProps<{
  metric: string
  /** The figure, `whose` it is, and `of` which other year its target is. */
  cell?: TargetCell & { whose: string; of?: number }
}>()

/** How the figure was counted, for one that can be counted in several ways. */
const bases: Record<string, MessageKey> = { method: 'basis-method', exact: 'basis-exact' }

const id = useId()
const button = useTemplateRef('button')
const meaning = useTemplateRef('meaning')
const { open, setOpen } = useMeaning(button, meaning)

const name = computed(() => metricText(props.metric))
const hint = computed(() => measureHint(props.metric))
const about = computed(() =>
  props.cell ? msg('measure-about-of', name.value, props.cell.whose) : msg('measure-about', name.value)
)

/** What there is to say of the figure of the cell. */
const ofCell = computed(() => {
  if (!props.cell) return []
  const { exact, basis, target, of, underOthers, beside } = props.cell
  return [
    ...(target !== null && of !== undefined ? [msg('target-of', of, numberText(target))] : []),
    ...(mayStillFall(props.cell) ? [msg('target-may-fall')] : []),
    ...(bases[basis] ? [msg(bases[basis])] : []),
    ...(exact && basis !== 'exact' ? [`${msg('exact-count')} ${figureWords(exact)}`] : []),
    ...(beside
      ? [msg(beside.isInAll ? 'figure-in-all' : 'figure-of-totals', figureWords(beside.figure))]
      : []),
    ...(underOthers
      ? [
          msg(
            underOthers.isRough ? 'under-others-about' : 'under-others',
            numberText(underOthers.n),
            listText(underOthers.programmes),
            underOthers.programmes.length
          )
        ]
      : [])
  ]
})
</script>

<template>
  <template v-if="hint || ofCell.length">
    <button
      ref="button"
      type="button"
      class="cdx-button cdx-button--weight-quiet cdx-button--size-small cdx-button--icon-only"
      :aria-label="about"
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
        <p v-for="(line, index) in ofCell" :key="index">{{ line }}</p>
        <p v-if="hint">{{ hint.text }}</p>
        <p v-if="hint?.grant"><with-reason message="hint-grant" :why="hint.grant" /></p>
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
