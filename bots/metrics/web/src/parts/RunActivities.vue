<script setup lang="ts">
import type { RunActivity } from '../api/types'
import RunActivityRow from './RunActivityRow.vue'

/** Activities of a count, each with how far it is. */
defineProps<{
  activities: RunActivity[]
  labelledby: string
  /** The names of all by their ids, while the count goes on: a row then keeps its height. */
  names?: ReadonlyMap<string, string>
}>()
</script>

<template>
  <ul class="activities" :aria-labelledby="labelledby">
    <run-activity-row
      v-for="activity in activities"
      :key="activity.id"
      :activity="activity"
      :names="names"
    />
  </ul>
</template>

<style scoped>
.activities {
  margin: 0;
  padding: 0;
  list-style: none;
}
</style>
