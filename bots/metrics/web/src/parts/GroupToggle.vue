<script setup lang="ts">
import { CdxIcon } from '@wikimedia/codex'
import { cdxIconCollapse, cdxIconExpand } from '@wikimedia/codex-icons'

/** The name of something that opens and closes; what else is said of it goes in the slot. */
defineProps<{ name: string; open: boolean; controls?: string }>()
const emit = defineEmits<{ toggle: [] }>()
</script>

<template>
  <button
    type="button"
    class="toggle"
    :aria-expanded="open"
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
  color: var(--color-progressive, #36c);
  background: none;
  font: inherit;
  text-align: start;
  cursor: pointer;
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
