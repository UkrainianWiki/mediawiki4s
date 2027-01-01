<script setup lang="ts">
import { CdxDialog } from '@wikimedia/codex'

import { msg } from '../i18n/messages'

/** A question before something is lost. Make it to ask and drop it once it is answered. */
defineProps<{
  title: string
  /** What the button does, in a word or a few. */
  action: string
  /** Whether it does away with something for good. */
  destructive?: boolean
  /** What the other button does, where that is more than to cancel. */
  cancel?: string
}>()
const emit = defineEmits<{ confirm: []; close: [] }>()
</script>

<template>
  <cdx-dialog
    open
    :title="title"
    :primary-action="{ label: action, actionType: destructive ? 'destructive' : 'progressive' }"
    :default-action="{ label: cancel ?? msg('cancel') }"
    @primary="emit('confirm')"
    @default="emit('close')"
    @update:open="emit('close')"
  >
    <slot />
  </cdx-dialog>
</template>
