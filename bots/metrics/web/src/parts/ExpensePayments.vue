<script setup lang="ts">
import { CdxField, CdxRadio } from '@wikimedia/codex'
import { useId } from 'vue'

import { type ExpenseColumns, type ExpenseHeadingView, paymentKinds } from '../api/types'
import { msg } from '../i18n/messages'
import ColumnSelect from './ColumnSelect.vue'

/** How a table tells what was paid from what was received. */
defineProps<{ columns: ExpenseHeadingView[]; disabled: boolean }>()
const said = defineModel<ExpenseColumns>({ required: true })

const id = useId()

function put(payments: ExpenseColumns['payments']): void {
  const received = payments === 'own-column' ? said.value.received : null
  said.value = { ...said.value, payments, received }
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
    @update:model-value="said = { ...said, received: $event }"
  />
</template>
