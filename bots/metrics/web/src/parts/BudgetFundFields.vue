<script setup lang="ts">
import { CdxCheckbox, CdxField, CdxTextInput } from '@wikimedia/codex'

import { msg } from '../i18n/messages'
import type { FundSaid } from '../state/useBudget'

/** What is to be known of a fund: its name, its currency, its days and whether it goes by year. */
defineProps<{
  disabled: boolean
  /** Whether its lines hold it to its currency and its years. */
  isHeld?: boolean
}>()
const said = defineModel<FundSaid>({ required: true })

function put(change: Partial<FundSaid>): void {
  said.value = { ...said.value, ...change }
}
</script>

<template>
  <div class="fund">
    <cdx-field :disabled="disabled">
      <template #label>{{ msg('budget-fund-name') }}</template>
      <cdx-text-input :model-value="said.name" @update:model-value="put({ name: String($event) })" />
    </cdx-field>
    <cdx-field v-if="!isHeld" :disabled="disabled">
      <template #label>{{ msg('budget-fund-currency') }}</template>
      <template #help-text>{{ msg('budget-fund-currency-means') }}</template>
      <cdx-text-input
        :model-value="said.currency"
        maxlength="3"
        @update:model-value="put({ currency: String($event).toUpperCase() })"
      />
    </cdx-field>
    <div class="fund__days">
      <cdx-field v-for="day in ['first', 'last'] as const" :key="day" :disabled="disabled">
        <template #label>{{ msg(`budget-fund-${day}`) }}</template>
        <cdx-text-input
          input-type="date"
          :name="day"
          :model-value="said[day]"
          @update:model-value="put({ [day]: String($event) })"
        />
      </cdx-field>
    </div>
    <cdx-checkbox
      v-if="!isHeld"
      class="fund__by-year"
      :disabled="disabled"
      :model-value="said.byYear"
      @update:model-value="put({ byYear: $event === true })"
    >
      {{ msg('budget-by-year') }}
      <template #description>{{ msg('budget-by-year-means') }}</template>
    </cdx-checkbox>
  </div>
</template>

<style scoped>
.fund {
  max-width: 40rem;
}

.fund__days {
  display: flex;
  flex-wrap: wrap;
  gap: 1rem;
  margin-top: 1rem;
}

.fund__days > * {
  margin-top: 0;
}

.fund__by-year {
  margin-top: 1rem;
}
</style>
