<script setup lang="ts">
/** Who saved the page meanwhile, and what they changed in it. */
import { computed } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { Meanwhile } from '../state/useList.ts'
import { useEditor } from './context.ts'
import { saversIn } from './savers.ts'

const props = defineProps<{ meanwhile: Meanwhile }>()

const msg = useMessages()
const { address } = useEditor()

const told = computed(() => saversIn(msg, props.meanwhile))
const difference = computed(() => {
  const { from, to } = props.meanwhile
  return from === undefined ? undefined : address(`Special:Diff/${from}/${to}`)
})
</script>

<template>
  <p class="ml-savers">
    {{ told.before
    }}<template v-for="(one, at) in told.people" :key="at"
      >{{ at ? ', ' : '' }}<bdi v-if="one.isName">{{ one.text }}</bdi
      ><template v-else>{{ one.text }}</template></template
    >{{ told.after }}
    <a v-if="difference" :href="difference" target="_blank" rel="noopener">{{
      msg('meanwhile-diff')
    }}</a>
  </p>
</template>

<style>
/* The browser's own blue cannot be read on a dark ground. */
.ml-savers a {
  color: var(--color-progressive, #36c);
}
</style>
