<script setup lang="ts">
/**
 * One value for all ticked rows. What it will do is told as the value is chosen, and that is what
 * is done: where the rows change meanwhile, it is told anew first.
 */
import { CdxCheckbox, CdxDialog, CdxSelect } from '@wikimedia/codex'
import { computed, ref, watch } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { Applied, RowView, Write } from '../state/useList.ts'
import { planSet, type Given } from './bulk.ts'
import { bulkColumns } from './bulkFields.ts'
import BulkOut from './BulkOut.vue'
import BulkPairs from './BulkPairs.vue'
import FieldInput from './FieldInput.vue'

const props = defineProps<{
  open: boolean
  given: Given
  /** The ticked rows, in their order. */
  targets: RowView[]
  /** The keys of the rows that the search shows. */
  shown: ReadonlySet<number>
  language: string
  readonly: boolean
  apply: (writes: Write[]) => Applied
}>()
const emit = defineEmits<{ close: [] }>()

const msg = useMessages()

const field = ref('')
const value = ref('')
const onlyEmpty = ref(true)
const pasted = ref('')
/** Whether what is shown is not what the person saw first: the rows have changed. */
const anew = ref(false)

watch(
  () => props.open,
  open => {
    if (!open) return
    field.value = value.value = pasted.value = ''
    onlyEmpty.value = true
    anew.value = false
  }
)
watch(field, () => (value.value = pasted.value = ''))
watch([field, value, onlyEmpty], () => (anew.value = false))
watch([() => props.given.rows, () => props.given.asText], () => (anew.value = props.open))

const columns = computed(() => bulkColumns(props.given.config, props.language))
const items = computed(() =>
  columns.value.map(column => ({ value: column.field.name, label: column.label }))
)
const column = computed(() => columns.value.find(one => one.field.name === field.value))

const plan = computed(() =>
  props.open && column.value
    ? planSet(props.given, {
        targets: props.targets,
        field: field.value,
        value: value.value,
        onlyEmpty: onlyEmpty.value
      })
    : undefined
)
const unseen = computed(
  () => new Set(plan.value?.writes.filter(one => !props.shown.has(one.key)).map(one => one.key)).size
)

const primary = computed(() => ({
  label: msg('bulk-apply', plan.value?.rows ?? 0),
  actionType: 'progressive' as const,
  disabled: props.readonly || !plan.value?.rows
}))

function agree(): void {
  const made = props.apply(plan.value!.writes)
  if (made === 'done') emit('close')
  else anew.value = true
}
</script>

<template>
  <CdxDialog
    class="ml-bulk"
    :open="open"
    :title="msg('set-title', targets.length)"
    :use-close-button="true"
    :close-button-label="msg('cancel')"
    :primary-action="primary"
    :default-action="{ label: msg('cancel') }"
    :lang="language"
    @primary="agree"
    @default="emit('close')"
    @update:open="emit('close')"
  >
    <div class="ml-bulk__field">
      <span class="ml-bulk__label">{{ msg('bulk-field') }}</span>
      <CdxSelect
        v-model:selected="field"
        :menu-items="items"
        :default-label="msg('bulk-field')"
        :aria-label="msg('bulk-field')"
      />
    </div>
    <template v-if="column">
      <div class="ml-bulk__value">
        <span class="ml-bulk__label">{{ msg('bulk-value') }}</span>
        <FieldInput
          :key="field"
          :model-value="value"
          initial=""
          :field="column.field"
          :language="language"
          :lang="given.config.lang"
          :label="column.label"
          unfocused
          @update:model-value="value = $event"
          @told="pasted = $event"
        />
      </div>
      <CdxCheckbox v-model="onlyEmpty" class="ml-bulk__only">
        {{ msg('bulk-only-empty') }}
      </CdxCheckbox>
    </template>
    <div v-if="plan" class="ml-bulk__plan">
      <p v-if="anew" class="ml-bulk__anew" role="alert">{{ msg('bulk-anew') }}</p>
      <p v-if="pasted">{{ pasted }}</p>
      <p v-if="plan.told">{{ plan.told }}</p>
      <p v-if="plan.problem" class="ml-bulk__problem" role="alert">{{ plan.problem }}</p>
      <template v-else>
        <p class="ml-bulk__count" role="status">
          {{ plan.rows ? msg('bulk-changes', plan.rows) : msg('bulk-nothing') }}
        </p>
        <p v-if="plan.filled">{{ msg('bulk-filled', plan.filled) }}</p>
        <p v-if="plan.same">{{ msg('bulk-same', plan.same) }}</p>
        <p v-if="unseen">{{ msg('bulk-unseen', unseen) }}</p>
      </template>
      <BulkOut :out="plan.out" />
      <BulkPairs
        v-if="plan.replaced.length"
        :pairs="plan.replaced"
        :config="given.config"
        :language="language"
        :caption="msg('bulk-replaced')"
      />
    </div>
  </CdxDialog>
</template>

<style>
/* The dialogs stand outside the editor, so their rules are under a class of their own. */
.cdx-dialog.ml-bulk {
  max-width: 48rem;
}

.ml-bulk .ml-bulk__field,
.ml-bulk .ml-bulk__value {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 0.25rem;
  margin-bottom: 0.75rem;
}

.ml-bulk__label {
  font-weight: 700;
}

.ml-bulk p {
  margin: 0 0 0.5rem;
}

.ml-bulk__anew,
.ml-bulk__problem {
  padding: 0.5rem;
  background-color: var(--background-color-warning-subtle, #fdf2d5);
}

.ml-bulk__count {
  font-weight: 700;
}
</style>
