<script setup lang="ts">
/**
 * A pasted column, shown as pairs before anything is written: which row each line goes to, what it
 * has and what it would get. Where the lines and rows do not agree, nothing is guessed.
 */
import { CdxButton, CdxDialog, CdxSelect, CdxTextArea } from '@wikimedia/codex'
import { computed, ref, watch } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import { pastedLines } from '../paste.ts'
import type { Applied, RowView, Write } from '../state/useList.ts'
import { planPaste, planSet, type Given } from './bulk.ts'
import { bulkColumns } from './bulkFields.ts'
import BulkOut from './BulkOut.vue'
import BulkPairs from './BulkPairs.vue'

/** What was pasted, and where. */
export interface Pasted {
  text: string
  field?: string
  /** The row whose cell it was pasted into. */
  key?: number
  /** Whether the lines go to the rows from that one down, and not to the ticked ones. */
  down?: boolean
  /** What stood before and after the pasted text in the cell's input. */
  before?: string
  after?: string
}

const props = defineProps<{
  pasted?: Pasted
  given: Given
  /** The ticked rows, in their order. */
  ticked: RowView[]
  /** The rows that the search shows, in their order. */
  shown: RowView[]
  language: string
  readonly: boolean
  apply: (writes: Write[]) => Applied
}>()
const emit = defineEmits<{ close: [] }>()

const msg = useMessages()

const field = ref('')
const text = ref('')
const anew = ref(false)

const columns = computed(() => bulkColumns(props.given.config, props.language))
const items = computed(() =>
  columns.value.map(column => ({ value: column.field.name, label: column.label }))
)
const open = computed(() => props.pasted !== undefined)
/** Whether it was pasted into a cell whose field takes no column. */
const intoId = computed(
  () =>
    props.pasted?.field !== undefined &&
    !columns.value.some(column => column.field.name === props.pasted!.field)
)

watch(
  () => props.pasted,
  pasted => {
    if (!pasted) return
    field.value = intoId.value ? '' : (pasted.field ?? '')
    text.value = pasted.text
    anew.value = false
  },
  { immediate: true }
)
watch([field, text], () => (anew.value = false))
watch([() => props.given.rows, () => props.given.asText], () => (anew.value = open.value))

const lines = computed(() => pastedLines(text.value))

const targets = computed((): RowView[] => {
  const { pasted } = props
  if (!pasted?.down) return props.ticked
  const at = props.shown.findIndex(row => row.key === pasted.key)
  return at < 0 ? [] : props.shown.slice(at, at + lines.value.length)
})

const plan = computed(() =>
  open.value && field.value
    ? planPaste(props.given, { targets: targets.value, field: field.value, lines: lines.value })
    : undefined
)

/** The whole of the text as the value of the one cell it was pasted into. */
const one = computed(() => {
  const { pasted } = props
  if (!pasted || !field.value || pasted.field !== field.value) return undefined
  const row = props.given.rows.find(row => row.key === pasted.key)
  if (!row) return undefined
  const value = `${pasted.before ?? ''}${text.value}${pasted.after ?? ''}`
  const made = planSet(props.given, {
    targets: [row],
    field: field.value,
    value,
    onlyEmpty: false
  })
  return made.writes.length ? made.writes : undefined
})

const primary = computed(() => ({
  label: msg('bulk-apply', plan.value?.rows ?? 0),
  actionType: 'progressive' as const,
  disabled: props.readonly || !plan.value?.rows
}))

function write(writes: Write[]): void {
  if (props.apply(writes) === 'done') emit('close')
  else anew.value = true
}
</script>

<template>
  <CdxDialog
    class="ml-bulk"
    :open="open"
    :title="msg('paste-title')"
    :use-close-button="true"
    :close-button-label="msg('cancel')"
    :primary-action="primary"
    :default-action="{ label: msg('cancel') }"
    :lang="language"
    @primary="write(plan!.writes)"
    @default="emit('close')"
    @update:open="emit('close')"
  >
    <p v-if="intoId">{{ msg('paste-no-id') }}</p>
    <div class="ml-bulk__field">
      <span class="ml-bulk__label">{{ msg('bulk-field') }}</span>
      <CdxSelect
        v-model:selected="field"
        :menu-items="items"
        :default-label="msg('bulk-field')"
        :aria-label="msg('bulk-field')"
      />
    </div>
    <div class="ml-bulk__value">
      <span class="ml-bulk__label">{{ msg('paste-text') }}</span>
      <CdxTextArea
        v-model="text"
        :aria-label="msg('paste-text')"
        :lang="given.config.lang"
        rows="5"
      />
    </div>
    <p v-if="!field">{{ msg('paste-no-field') }}</p>
    <template v-if="one">
      <p>
        <CdxButton :disabled="readonly" @click="write(one)">{{ msg('paste-cell') }}</CdxButton>
      </p>
    </template>
    <div v-if="plan" class="ml-bulk__plan">
      <p v-if="anew" class="ml-bulk__anew" role="alert">{{ msg('bulk-anew') }}</p>
      <p v-if="plan.error" class="ml-bulk__problem" role="alert">
        {{
          plan.error.kind === 'columns'
            ? msg('paste-columns', plan.error.count)
            : msg('paste-not-ids', plan.error.text)
        }}
      </p>
      <template v-else>
        <p v-if="plan.byId">{{ msg('paste-by-id') }}</p>
        <p v-else>{{ msg('paste-counts', plan.lines, plan.targets) }}</p>
        <p v-if="plan.mismatch" class="ml-bulk__problem" role="alert">
          {{ msg('paste-mismatch') }}
        </p>
        <p v-else class="ml-bulk__count" role="status">
          {{ plan.rows ? msg('bulk-changes', plan.rows) : msg('bulk-nothing') }}
        </p>
        <p v-if="plan.same">{{ msg('bulk-same', plan.same) }}</p>
        <p v-if="plan.empty">{{ msg('paste-empty', plan.empty) }}</p>
        <p v-if="plan.unknown.length">{{ msg('paste-unknown', plan.unknown.join(', ')) }}</p>
        <p v-if="plan.twicePage.length">
          {{ msg('paste-twice-page', plan.twicePage.join(', ')) }}
        </p>
        <p v-if="plan.twiceText.length">
          {{ msg('paste-twice-text', plan.twiceText.join(', ')) }}
        </p>
        <BulkOut :out="plan.out" />
        <p v-for="refused in plan.refused" :key="refused.number" class="ml-bulk__problem">
          {{ msg('paste-refused', refused.number, refused.text) }}
        </p>
        <p v-for="told in plan.told" :key="told.number">
          {{ msg('fix-safe-row', told.number, told.text) }}
        </p>
        <BulkPairs
          v-if="plan.pairs.length"
          :pairs="plan.pairs"
          :config="given.config"
          :language="language"
        />
      </template>
    </div>
  </CdxDialog>
</template>
