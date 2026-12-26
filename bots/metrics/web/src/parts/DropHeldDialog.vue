<script setup lang="ts">
import { msg } from '../i18n/messages'
import ConfirmDialog from './ConfirmDialog.vue'

/** Asks before a new count, which drops the partial report of `year` that is not saved. */
defineProps<{ year: number | string }>()
const emit = defineEmits<{ confirm: []; close: [] }>()
</script>

<template>
  <confirm-dialog
    :title="msg('drop-title', year)"
    :action="msg('drop')"
    destructive
    @confirm="emit('confirm')"
    @close="emit('close')"
  >
    {{ msg('drop-means', year) }}
  </confirm-dialog>
</template>
