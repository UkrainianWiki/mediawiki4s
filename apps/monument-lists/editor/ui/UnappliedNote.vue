<script setup lang="ts">
/** Earlier unsaved changes that could not be put on the page: in words, to be copied and dropped. */
import { CdxButton, CdxMessage } from '@wikimedia/codex'
import { computed } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import type { Unapplied } from '../state/useList.ts'
import type { Change } from '../wikitext/change.ts'
import { labelIn } from './columns.ts'

const props = defineProps<{
  unapplied: Unapplied
  config: ListConfig
  language: string
  /** While the page is read or saved nothing can be dropped. */
  disabled: boolean
}>()
defineEmits<{ drop: [] }>()

const msg = useMessages()

function label(name: string): string {
  const field = props.config.fields.find(one => one.name === name)
  return field ? labelIn(field.label, props.language, name) : name
}

function placeOf({ after, table }: Extract<Change, { kind: 'add' | 'move' }>): string {
  if (typeof after === 'number') return msg('stored-after', after + 1)
  return msg(after === 'start' ? 'stored-start' : 'stored-end', table + 1)
}

function told(change: Change): string {
  if (change.kind === 'add') {
    const filled = change.values.filter(([, value]) => value !== '')
    const values = filled.map(([name, value]) => `${label(name)}: ${value}`).join('; ')
    return msg('stored-add', placeOf(change), values)
  }
  const number = change.row + 1
  if (change.kind === 'delete') return msg('stored-delete', number)
  if (change.kind === 'move') return msg('stored-move', number, placeOf(change))
  return msg('stored-set', number, label(change.field), change.from, change.to)
}

const lines = computed(() =>
  props.unapplied.what.groups.flatMap(({ changes, mends = [] }) => [
    ...changes.map(told),
    ...mends.map(({ from, to }) => msg('stored-mend', from, to))
  ])
)
const why = computed(() => {
  if (props.unapplied.newer) return 'stored-newer'
  return props.unapplied.what.other ? 'stored-other-tab' : 'stored-unapplied'
})
const rest = computed(() => props.unapplied.what.rest.join('\n'))

// A browser may refuse the clipboard; the text stands there to be selected.
function copy(): void {
  const text = [...lines.value, ...props.unapplied.what.rest].join('\n')
  void navigator.clipboard?.writeText(text).catch(() => {})
}
</script>

<template>
  <CdxMessage type="error" class="ml-lost ml-unapplied">
    <p>{{ msg(why) }}</p>
    <ul v-if="lines.length" class="ml-unapplied__list">
      <li v-for="(line, at) in lines" :key="at">{{ line }}</li>
    </ul>
    <template v-if="rest">
      <p>{{ msg('stored-rest') }}</p>
      <textarea
        readonly
        :lang="config.lang"
        :value="rest"
        rows="4"
        :aria-label="msg('stored-rest')"
      />
    </template>
    <CdxButton @click="copy">{{ msg('copy') }}</CdxButton>
    <CdxButton
      action="destructive"
      class="ml-unapplied__drop"
      :disabled="disabled"
      @click="$emit('drop')"
    >
      {{ msg('stored-drop') }}
    </CdxButton>
  </CdxMessage>
</template>

<style>
/* Hundreds of changes must not push the table out of the window. */
.ml-unapplied__list {
  max-height: 12rem;
  margin: 0.25rem 0 0.5rem;
  padding-left: 1.25rem;
  overflow: auto;
  overflow-wrap: anywhere;
  white-space: pre-line;
}

.ml-unapplied .cdx-button {
  margin: 0.25rem 0.5rem 0 0;
}
</style>
