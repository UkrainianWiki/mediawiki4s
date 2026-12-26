<script setup lang="ts">
/**
 * A table that scrolls sideways by itself where it is wider than the page, also by keyboard. The
 * rows go in the slot.
 */
defineProps<{
  /** Whether it scrolls down by itself too, for a table that may be long. */
  low?: boolean
  /** The id of the element that names it. */
  labelledby?: string
  label?: string
}>()
</script>

<template>
  <div
    class="cdx-table table-box"
    :class="{ 'table-box--low': low }"
    role="region"
    tabindex="0"
    :aria-labelledby="labelledby"
    :aria-label="label"
  >
    <!-- The roles are written out for rows that a narrow window shows as blocks, see ResultsTree. -->
    <table class="cdx-table__table" role="table"><slot /></table>
  </div>
</template>

<style scoped>
.table-box {
  margin: 0.5rem 0;
  overflow-x: auto;
  /* So that something in a row can be as wide as what is seen of the table. */
  container-type: inline-size;
}

.table-box :deep(th),
.table-box :deep(td) {
  min-width: 5rem;
  max-width: 20rem;
  overflow-wrap: break-word;
  vertical-align: top;
}

.table-box--low {
  max-height: 24rem;
  overflow-y: auto;
}

/* Not those of a table in a table. */
.table-box > table :deep(> tbody > tr > th) {
  min-width: 10rem;
  font-weight: var(--font-weight-normal);
}
</style>
