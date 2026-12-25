<script setup lang="ts">
import { CdxField, CdxSelect } from '@wikimedia/codex'
import { computed } from 'vue'

import { msg } from '../i18n/messages'
import { useProject } from '../state/useProject'

/** The year that all screens are about, chosen among those of the register, the newest first. */
const { project, year } = useProject()

const years = computed(() =>
  (project.value?.years ?? []).toReversed().map((value) => ({ value, label: String(value) }))
)
</script>

<template>
  <cdx-field>
    <template #label>{{ msg('year') }}</template>
    <cdx-select
      :selected="year ?? null"
      :menu-items="years"
      :aria-label="msg('year')"
      @update:selected="year = $event"
    />
  </cdx-field>
</template>
