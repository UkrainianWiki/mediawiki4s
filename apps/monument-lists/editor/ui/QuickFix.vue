<script setup lang="ts">
/**
 * The fixes of a fault, as a code editor offers them: the one safe fix as a button that says what it
 * does, else a menu with what each would leave and lose, the fix by hand last. It only tells which
 * was chosen, and which is looked at, for the text to show what would come of it.
 */
import { CdxButton, CdxMenuButton, type MenuButtonItemData } from '@wikimedia/codex'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useTemplateRef } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import { menuTop } from './place.ts'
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
  if (value === null) return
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
  look(props.fixes[at])
}

// The menu is kept clear of the marked text, which shows what an entry would make of it. The library
// places it below the button, which would cover the text, so its top is set over that.
const open = ref(false)
function place(): void {
  const button = root.value?.querySelector('button')
  const menu = root.value?.querySelector<HTMLElement>('.cdx-menu')
  const text = root.value?.closest('.ml-broken__inner')?.querySelector('pre')
  if (!open.value || !button || !menu || !text || !menu.offsetParent) return
  const header = root.value!.closest('.ml-grid')?.querySelector('.ml-head')
  const top = menuTop({
    above: button.getBoundingClientRect().top,
    below: text.getBoundingClientRect().bottom,
    height: menu.offsetHeight,
    ceiling: Math.max(0, header?.getBoundingClientRect().bottom ?? 0)
  })
  root.value!.style.setProperty(
    '--ml-menu-top',
    `${top - menu.offsetParent.getBoundingClientRect().top}px`
  )
}

async function expanded(now: boolean): Promise<void> {
  open.value = now
  if (!now) return look(undefined)
  await nextTick()
  place()
}

let observer: MutationObserver | undefined
onMounted(() => {
  observer = new MutationObserver(read)
  observer.observe(root.value!, { subtree: true, attributeFilter: ['class'] })
  document.addEventListener('scroll', place, { capture: true, passive: true })
})
onBeforeUnmount(() => {
  observer?.disconnect()
  document.removeEventListener('scroll', place, { capture: true })
})
</script>

<template>
  <span ref="root" class="ml-quickfix">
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
      @update:expanded="expanded"
    >
      {{ msg('fix') }}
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

/* Wide enough for a value and what is lost, and no wider than a narrow screen. */
.ml-quickfix .cdx-menu {
  top: var(--ml-menu-top, auto) !important;
  min-width: min(18rem, calc(100vw - 6rem));
  max-width: calc(100vw - 6rem);
  text-align: start;
  white-space: normal;
}
</style>
