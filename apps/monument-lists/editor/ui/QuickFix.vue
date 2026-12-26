<script setup lang="ts">
/**
 * The fixes of a fault, as a code editor offers them: the one safe fix as a button that says what it
 * does, else a menu with what each would leave and lose, the fix by hand last. It only tells which
 * was chosen, and which is looked at, for the text to show what would come of it.
 */
import { CdxButton, CdxMenuButton, type MenuButtonItemData } from '@wikimedia/codex'
import { computed, onBeforeUnmount, onMounted, ref, useSlots, useTemplateRef } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { Fix } from './standin.ts'

const props = withDefaults(defineProps<{ fixes: Fix[]; tabbable?: boolean }>(), {
  tabbable: true
})
const emit = defineEmits<{
  /** The chosen fix; undefined to fix by hand. */
  fix: [fix?: Fix]
  preview: [fix?: Fix]
}>()

const msg = useMessages()

// The menu may lie over the text that it shows the fix in: the line is repeated at its top.
const slots = useSlots()
const line = 'line'

function label({ kind, values }: Fix): string {
  const value = values?.[0] ?? ''
  if (kind === 'remove') return msg('fix-remove', value)
  if (kind === 'keep') return msg('fix-keep', value)
  if (kind === 'add-equals') return msg('fix-add-equals', value)
  if (kind === 'remove-text') return msg('fix-remove-text')
  if (kind === 'close') return msg('fix-close', value)
  if (kind === 'rename') return msg('fix-rename', value)
  return msg('fix')
}

const alone = computed(() =>
  props.fixes.length === 1 && props.fixes[0]!.safe ? props.fixes[0] : undefined
)

const items = computed((): MenuButtonItemData[] => [
  ...(slots.line ? [{ value: line, label: '', disabled: true }] : []),
  ...props.fixes.map((fix, at) => ({
    value: at,
    label: label(fix),
    description: fix.loses === undefined ? undefined : msg('fix-loses', fix.loses)
  })),
  { value: 'manual', label: msg('fix-manual') }
])

const selected = ref<string | number | null>(null)
function choose(value: unknown): void {
  selected.value = null
  if (value === null || value === line) return
  emit('preview')
  emit('fix', typeof value === 'number' ? props.fixes[value] : undefined)
}

// The menu tells what is chosen but not what is looked at: its highlighted entry is read off it.
const root = useTemplateRef<HTMLElement>('root')
let looked: Fix | undefined
function look(fix: Fix | undefined): void {
  if (fix === looked) return
  looked = fix
  emit('preview', fix)
}
function read(): void {
  const entries = [...(root.value?.querySelectorAll('.cdx-menu-item') ?? [])]
  const at = entries.findIndex(one => one.classList.contains('cdx-menu-item--highlighted'))
  look(props.fixes[at - (slots.line ? 1 : 0)])
}

// Codex 2.9.0 puts the focus on the first fix of a menu that a click opened, without marking it,
// so that ArrowDown would mark the second.
function markFirst(event: KeyboardEvent): void {
  const entry = (event.target as HTMLElement).closest('.cdx-menu-item')
  if (!entry || root.value!.querySelector('.cdx-menu-item--highlighted')) return
  event.preventDefault()
  event.stopPropagation()
  entry.dispatchEvent(new MouseEvent('mousemove', { bubbles: true }))
}

let observer: MutationObserver | undefined
onMounted(() => {
  observer = new MutationObserver(read)
  observer.observe(root.value!, { subtree: true, attributeFilter: ['class'] })
})
onBeforeUnmount(() => observer?.disconnect())
</script>

<template>
  <span ref="root" class="ml-quickfix" @keydown.down.capture="markFirst">
    <CdxButton
      v-if="alone"
      :title="label(alone)"
      :tabindex="tabbable ? 0 : -1"
      @click="emit('fix', alone)"
      @mouseenter="look(alone)"
      @mouseleave="look(undefined)"
      @focus="look(alone)"
      @blur="look(undefined)"
    >
      <span>{{ label(alone) }}</span>
    </CdxButton>
    <CdxMenuButton
      v-else
      v-model:selected="selected"
      :menu-items="items"
      weight="normal"
      :aria-label="msg('fix')"
      :tabindex="tabbable ? 0 : -1"
      @update:selected="choose"
      @update:expanded="(open: boolean) => open || look(undefined)"
    >
      {{ msg('fix') }}
      <template #menu-item="{ menuItem }">
        <!-- Empty for the other entries, which the library then writes as it does. -->
        <slot v-if="menuItem.value === line" name="line" />
      </template>
    </CdxMenuButton>
  </span>
</template>

<style>
.ml-quickfix {
  flex: none;
  max-width: 100%;
}

.ml-quickfix > .cdx-button {
  max-width: 14rem;
}

.ml-quickfix > .cdx-button > span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* The marked line at the top of the menu, which stays there as the entries are scrolled. */
.ml-quickfix .cdx-menu-item[aria-disabled='true'] {
  position: sticky;
  top: 0;
  z-index: 1;
  color: var(--color-base, #202122);
  background-color: var(--background-color-neutral-subtle, #f8f9fa);
  cursor: auto;
}

/* Wide enough for a value and what is lost, and no wider than a narrow screen. */
.ml-quickfix .cdx-menu {
  min-width: min(18rem, calc(100vw - 6rem));
  max-width: calc(100vw - 6rem);
  text-align: start;
  white-space: normal;
}
</style>
