<script setup lang="ts">
/**
 * The small picture of a file. Its room is there from the start and stays when there is none, so
 * that nothing moves when the picture comes; the file's name stands beside it.
 */
import { ref, watch } from 'vue'

import { useEditor } from './context.ts'

const props = defineProps<{ name: string }>()
const { files } = useEditor()

const failed = ref(false)
watch(
  () => files.picture(props.name),
  () => (failed.value = false)
)
</script>

<template>
  <span class="ml-thumb">
    <img
      v-if="files.picture(name) && !failed"
      :src="files.picture(name)"
      alt=""
      loading="lazy"
      @error="failed = true"
    />
  </span>
</template>

<style>
.ml-thumb {
  display: block;
  flex: none;
  width: 1.5rem;
  height: 1.5rem;
  background-color: var(--background-color-neutral-subtle, #f8f9fa);
}

.ml-thumb img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
}
</style>
