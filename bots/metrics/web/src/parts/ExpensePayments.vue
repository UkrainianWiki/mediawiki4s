<script setup lang="ts">
import { CdxField, CdxRadio } from '@wikimedia/codex'
import { useId } from 'vue'

import { type ExpenseColumns, type ExpenseHeadingView, paymentKinds } from '../api/types'
import { msg } from '../i18n/messages'
import { withColumn } from '../state/spending'
import ColumnSelect from './ColumnSelect.vue'

/** How a table tells what was paid from what was received. */
defineProps<{ columns: ExpenseHeadingView[]; disabled: boolean }>()
const said = defineModel<ExpenseColumns>({ required: true })

const id = useId()

function put(payments: ExpenseColumns['payments']): void {
  const received = payments === 'own-column' ? said.value.received : null
  said.value = { ...withColumn(said.value, 'received', received), payments }
}
</script>

<template>
  <cdx-field is-fieldset :disabled="disabled">
    <template #label>{{ msg('expense-payments') }}</template>
    <cdx-radio
      v-for="kind in paymentKinds"
      :key="kind"
      :model-value="said.payments ?? undefined"
      :name="`${id}-payments`"
      :input-value="kind"
      @update:model-value="put(kind)"
    >
      {{ msg(`expense-payments-${kind}`) }}
    </cdx-radio>
  </cdx-field>
  <column-select
    v-if="said.payments === 'own-column'"
    of="received"
    :columns="columns"
    :model-value="said.received"
    required
    money
    :disabled="disabled"
    @update:model-value="said = withColumn(said, 'received', $event)"
  />
</template>
