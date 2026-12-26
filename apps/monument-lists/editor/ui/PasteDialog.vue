<script setup lang="ts">
/**
 * A pasted column, shown as pairs before anything is written: which row each line goes to, what it
 * has and what it would get. Where the lines and rows do not agree, nothing is guessed.
 */
import { CdxCheckbox, CdxDialog, CdxSelect, CdxTextArea } from '@wikimedia/codex'
import { computed, ref, shallowRef, watch } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import { pastedLines } from '../paste.ts'
import type { Applied, RowView, Write } from '../state/useList.ts'
import { planCell, planPaste, type Given } from './bulk.ts'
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
/** Whether the whole text is the value of the one cell it was pasted into. */
const whole = ref(false)
/**
 * The rows the lines are for, by their keys and fixed as the paste is made: those shown from its
 * row down, or the ticked ones. What the search shows changes under an open dialog, as when a
 * file's lookup is answered, and the lines must not move to other monuments for that.
 */
const held = shallowRef<readonly number[]>([])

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
    whole.value = false
    if (!pasted.down) held.value = props.ticked.map(row => row.key)
    else {
      const at = props.shown.findIndex(row => row.key === pasted.key)
      held.value = at < 0 ? [] : props.shown.slice(at).map(row => row.key)
    }
  },
  { immediate: true }
)

const lines = computed(() => pastedLines(text.value))

/** A row that the paste was made for is no more: what was meant for it may not go to another. */
const gone = computed(() => {
  const keys = new Set(props.given.rows.map(row => row.key))
  const from = props.pasted?.key
  const lost = from !== undefined && !keys.has(from)
  return open.value && (lost || held.value.some(key => !keys.has(key)))
})

const targets = computed((): RowView[] => {
  const byKey = new Map(props.given.rows.map(row => [row.key, row]))
  const keys = props.pasted?.down ? held.value.slice(0, lines.value.length) : held.value
  return keys.flatMap(key => byKey.get(key) ?? [])
})

/** The one cell it was pasted into, where that is of the field chosen. */
const cellRow = computed(() => {
  const { pasted } = props
  if (!pasted || !field.value || pasted.field !== field.value) return undefined
  return props.given.rows.find(row => row.key === pasted.key)
})

const cell = computed(() => {
  if (!open.value || gone.value || !whole.value || !cellRow.value) return undefined
  const value = `${props.pasted!.before ?? ''}${text.value}${props.pasted!.after ?? ''}`
  return planCell(props.given, { row: cellRow.value, field: field.value, value })
})

const plan = computed(() =>
  open.value && !gone.value && !whole.value && field.value
    ? planPaste(props.given, { targets: targets.value, field: field.value, lines: lines.value })
    : undefined
)
const made = computed(() => cell.value ?? plan.value)

// Told where the preview is another than the person last saw, unless their own typing or choice
// made it so.
watch(
  [
    () => JSON.stringify([field.value, text.value, whole.value]),
    () => JSON.stringify(made.value ?? null)
  ],
  ([typed, shown], [typedBefore, shownBefore]) => {
    if (typed !== typedBefore) anew.value = false
    else if (shownBefore !== 'null' && shown !== shownBefore) anew.value = true
  }
)

const primary = computed(() => ({
  label: msg('bulk-apply', made.value?.rows ?? 0),
  actionType: 'progressive' as const,
  disabled: props.readonly || !made.value?.rows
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
    @primary="write(made!.writes)"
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
    <p v-if="gone" class="ml-bulk__problem" role="alert">{{ msg('paste-gone') }}</p>
    <p v-else-if="!field">{{ msg('paste-no-field') }}</p>
    <p v-else-if="whole && !cellRow" class="ml-bulk__problem">{{ msg('paste-other-cell') }}</p>
    <CdxCheckbox v-if="cellRow || whole" v-model="whole" class="ml-bulk__whole">
      {{ msg('paste-cell') }}
    </CdxCheckbox>
    <div v-if="cell" class="ml-bulk__plan">
      <p v-if="anew" class="ml-bulk__anew" role="alert">{{ msg('bulk-anew') }}</p>
      <p v-if="cell.told">{{ cell.told }}</p>
      <p v-if="cell.problem" class="ml-bulk__problem" role="alert">{{ cell.problem }}</p>
      <p v-else class="ml-bulk__count" role="status">
        {{ cell.rows ? msg('bulk-changes', cell.rows) : msg('bulk-nothing') }}
      </p>
      <p v-if="cell.same">{{ msg('bulk-same', cell.same) }}</p>
      <BulkOut :out="cell.out" />
      <BulkPairs
        v-if="cell.replaced.length"
        :pairs="cell.replaced"
        :config="given.config"
        :language="language"
      />
    </div>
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
