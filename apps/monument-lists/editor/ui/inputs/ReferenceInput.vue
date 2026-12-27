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
  /** The field's label, for the button to say which it is of. */
  label: string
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
  void nextTick(focusButton)
}

const focusButton = (): void => root.value?.querySelector('button')?.focus()

// Escape closes the search of orders first: heard before the search, whose menu would take it.
function keydown(event: KeyboardEvent): void {
  if (event.key !== 'Escape' || !open.value) return
  event.preventDefault()
  event.stopPropagation()
  open.value = false
  focusButton()
}
</script>

<template>
  <div ref="root" class="ml-reference" @keydown.capture="keydown">
    <CdxButton
      weight="quiet"
      :aria-label="msg('order-choose-for', label)"
      :aria-expanded="open ? 'true' : 'false'"
      :disabled="disabled"
      @click="toggle"
    >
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
/* Its parts are the field's own: the button stands in the line of the label, the rest below the
   input. */
.ml-reference {
  display: contents;
}

.ml-form .ml-field .ml-reference > .cdx-button {
  margin-inline-start: auto;
}

.ml-form .ml-field .ml-reference > .ml-reference__said,
.ml-form .ml-field .ml-reference > .ml-orders {
  flex: 1 1 100%;
  order: 1;
}

.ml-reference__said {
  margin: 0;
  color: var(--color-subtle, #54595d);
}

.ml-reference__said:empty {
  display: none;
}
</style>
