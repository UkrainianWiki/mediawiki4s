<script setup lang="ts">
import { CdxIcon } from '@wikimedia/codex'
import { cdxIconCollapse, cdxIconExpand } from '@wikimedia/codex-icons'

/** The name of something that opens and closes; what else is said of it goes in the slot. */
defineProps<{
  name: string
  open: boolean
  controls?: string
  /** What it is, where things of several levels open, for a screen reader. */
  level?: string
  /** Whether what else is said stands under the name, where there is little room beside it. */
  stacked?: boolean
}>()
const emit = defineEmits<{ toggle: [] }>()
</script>

<template>
  <button
    type="button"
    class="toggle"
    :class="{ 'toggle--stacked': stacked }"
    :aria-expanded="open"
    :aria-description="level"
    :aria-controls="open ? controls : undefined"
    @click="emit('toggle')"
  >
    <cdx-icon :icon="open ? cdxIconCollapse : cdxIconExpand" size="x-small" class="toggle__icon" />
    <span class="toggle__name">{{ name }}</span>{{ ' ' }}<slot />
  </button>
</template>

<style scoped>
.toggle {
  display: flex;
  gap: 0.375rem;
  max-width: 100%;
  padding: 0;
  border: 0;
  color: var(--color-progressive);
  background: none;
  font: inherit;
  text-align: start;
  cursor: pointer;
}

.toggle--stacked {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 0 0.375rem;
}

.toggle--stacked :slotted(*) {
  grid-column: 2;
}

@container (max-width: 32rem) {
  .toggle--stacked {
    grid-template-columns: auto auto minmax(max-content, 1fr);
  }

  .toggle--stacked :slotted(*) {
    grid-column: 3;
  }
}

.toggle__name {
  min-width: 0;
  overflow-wrap: anywhere;
}

.toggle__icon {
  flex: none;
  /* The height of a line, so that it stands at the first one. */
  height: 1lh;
}
</style>
