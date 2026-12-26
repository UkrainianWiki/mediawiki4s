<script setup lang="ts">
/**
 * «Choose an order»: the order's template is put after what the field holds, which stays, and is
 * not put twice. The orders are read from the wiki when first asked for.
 */
import { CdxButton, CdxLookup } from '@wikimedia/codex'
import { computed, nextTick, ref, useTemplateRef } from 'vue'

import { useMessages } from '../../i18n/messages.ts'
import { withOrder } from '../../references.ts'
import { orders, type Order } from '../../wiki/lookups.ts'
import { useEditor } from '../context.ts'

const props = defineProps<{
  value: string
  template: string
  titlesFrom: string
  lang: string
  disabled?: boolean
}>()
const emit = defineEmits<{ chosen: [value: string] }>()

const msg = useMessages()
const { apis, config } = useEditor()

/** The most orders listed at once. */
const most = 30

const open = ref(false)
const read = ref<Order[] | 'failed'>()
const sought = ref('')
const had = ref(false)
const root = useTemplateRef<HTMLElement>('root')

const items = computed(() => {
  if (!Array.isArray(read.value)) return []
  const wanted = sought.value.toLocaleLowerCase()
  return read.value
    .filter(({ key, title }) => `${key} ${title}`.toLocaleLowerCase().includes(wanted))
    .slice(0, most)
    .map(({ key, title }) => ({ value: key, label: key, description: title }))
})

async function toggle(): Promise<void> {
  open.value = !open.value
  had.value = false
  sought.value = ''
  if (!open.value) return
  try {
    read.value = await orders(apis, props.titlesFrom)
  } catch {
    read.value = 'failed'
  }
  await nextTick()
  root.value?.querySelector('input')?.focus()
}

function choose(key: string | number | null): void {
  if (key === null) return
  const made = withOrder(props.value, props.template, String(key), config.templates.prefixes)
  had.value = made === props.value
  open.value = false
  if (!had.value) emit('chosen', made)
  void nextTick(() => root.value?.querySelector('button')?.focus())
}
</script>

<template>
  <div ref="root" class="ml-reference">
    <CdxButton :aria-expanded="open ? 'true' : 'false'" :disabled="disabled" @click="toggle">
      {{ msg('order-choose') }}
    </CdxButton>
    <p class="ml-reference__said" role="status">
      {{ had ? msg('order-has') : open && read === 'failed' ? msg('orders-failed') : '' }}
    </p>
    <CdxLookup
      v-if="open && Array.isArray(read)"
      class="ml-orders"
      :selected="null"
      :menu-items="items"
      :menu-config="{ visibleItemLimit: 5 }"
      :aria-label="msg('order-search')"
      :placeholder="msg('order-search')"
      :lang="lang"
      @input="(value: string | number) => (sought = String(value))"
      @focus="sought = ''"
      @update:selected="choose"
    >
      <template #no-results>{{ msg('order-none') }}</template>
    </CdxLookup>
  </div>
</template>

<style>
.ml-reference {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 0.25rem;
}

.ml-reference__said {
  margin: 0;
  color: var(--color-subtle, #54595d);
}

.ml-reference__said:empty {
  display: none;
}

.ml-reference .ml-orders {
  align-self: stretch;
}
</style>
