<script setup lang="ts">
/**
 * The ways to mend a fault, as a code editor offers them: the one safe fix as a button that says
 * what it does, else a menu with what each would leave and lose, the fix by hand last. They are
 * asked for when the menu opens, or, for a button that is to name its one fix, once there is time.
 */
import { CdxButton, CdxIcon, CdxMenuButton, type MenuButtonItemData } from '@wikimedia/codex'
import type { Icon } from '@wikimedia/codex-icons'
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, useSlots, useTemplateRef, watch } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import type { Fix } from '../signs.ts'
import type { Action } from './actions.ts'
import { whenIdle } from './idle.ts'
import { markFirst, useOpening, useOpenMark } from './menus.ts'

const props = withDefaults(
  defineProps<{
    ask: () => Action[]
    /** What is mended; another one is asked about anew. */
    of?: unknown
    /** Whether the fixes are asked for before the menu is opened. */
    eager?: boolean
    /** A button of this icon alone, as at a warning in a cell. */
    icon?: Icon
    manual?: () => void
    tabbable?: boolean
  }>(),
  { tabbable: true }
)
const emit = defineEmits<{ preview: [fix?: Fix] }>()

const msg = useMessages()

// The menu may lie over the text that it shows the fix in: the line is repeated at its top.
const slots = useSlots()
const line = 'line'

interface Offered {
  actions: Action[]
  manual?: () => void
}

const actions = shallowRef<Action[]>()
/**
 * What the menu was opened with, until it is closed: an entry may not move from under the finger,
 * nor do another thing than it says, when a lookup answers meanwhile.
 */
const held = shallowRef<Offered>()
/** Something else is to be mended since the menu was opened. */
let due = false

let cancel: (() => void) | undefined
function later(): void {
  due = held.value !== undefined
  if (due) return
  cancel?.()
  actions.value = undefined
  // Only a row in view has its button, so it is asked before what is out of view.
  if (props.eager) cancel = whenIdle(() => (actions.value = props.ask()), true)
}
watch(() => props.of, later)
onMounted(later)
onBeforeUnmount(() => cancel?.())

const alone = computed((): Action | undefined => {
  if (!props.eager || !actions.value || held.value) return undefined
  const [first, second] = actions.value
  if (!first && props.manual) return { label: msg('fix-manual'), safe: true, run: props.manual }
  return first && !second && first.safe ? first : undefined
})

const items = computed((): MenuButtonItemData[] => {
  const { actions: offered, manual } = held.value ?? { actions: actions.value, manual: props.manual }
  return [
    ...(slots.line ? [{ value: line, label: '', disabled: true }] : []),
    ...(offered ?? []).map(({ label, description }, at) => ({ value: at, label, description })),
    ...(manual ? [{ value: 'manual', label: msg('fix-manual') }] : []),
    // A menu that found nothing says so rather than opening empty.
    ...(offered?.length === 0 && !manual
      ? [{ value: 'none', label: msg('fix-none'), disabled: true }]
      : [])
  ]
})

const selected = ref<string | number | null>(null)
/** The library tells of a choice before it closes the menu. */
function choose(value: unknown): void {
  selected.value = null
  if (value === null || value === line || !held.value) return
  const { actions: offered, manual } = held.value
  emit('preview')
  if (value === 'manual') manual!()
  else offered[value as number]!.run()
}

const root = useTemplateRef<HTMLElement>('root')
const mark = useOpenMark(root, 'fix', '.ml-cell, .ml-below, .ml-short__entry')

const pressed = useOpening(root, open => {
  mark(open)
  if (open) {
    // At each opening: the page may be another than the last time.
    actions.value = props.ask()
    held.value = { actions: actions.value, manual: props.manual }
    return
  }
  look(undefined)
  held.value = undefined
  if (due) later()
})

// The menu tells what is chosen but not what is looked at: its highlighted entry is read off it.
let looked: Fix | undefined
function look(fix: Fix | undefined): void {
  if (fix === looked) return
  looked = fix
  emit('preview', fix)
}
function read(): void {
  const entries = [...(root.value?.querySelectorAll('.cdx-menu-item') ?? [])]
  const at = entries.findIndex(one => one.classList.contains('cdx-menu-item--highlighted'))
  look(held.value?.actions[at - (slots.line ? 1 : 0)]?.preview)
}

let observer: MutationObserver | undefined
onMounted(() => {
  observer = new MutationObserver(read)
  observer.observe(root.value!, { subtree: true, attributeFilter: ['class'] })
})
onBeforeUnmount(() => observer?.disconnect())
</script>

<template>
  <!-- A click here is not a click on the cell around it. -->
  <span
    ref="root"
    class="ml-quickfix"
    :class="{ 'ml-quickfix--icon': icon }"
    @click.stop
    @click.capture="pressed"
    @keydown.capture="pressed"
    @keydown.down.capture="markFirst"
  >
    <CdxButton
      v-if="alone"
      :title="alone.label"
      :tabindex="tabbable ? 0 : -1"
      @click="alone.run()"
      @mouseenter="look(alone.preview)"
      @mouseleave="look(undefined)"
      @focus="look(alone.preview)"
      @blur="look(undefined)"
    >
      <span>{{ alone.label }}</span>
    </CdxButton>
    <CdxMenuButton
      v-else
      v-model:selected="selected"
      :menu-items="items"
      :weight="icon ? 'quiet' : 'normal'"
      :aria-label="msg('fix')"
      :title="icon ? msg('fix') : undefined"
      :tabindex="tabbable ? 0 : -1"
      @update:selected="choose"
    >
      <CdxIcon v-if="icon" :icon="icon" size="x-small" />
      <template v-else>{{ msg('fix') }}</template>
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

/* The icon of a warning stays of its size, the button around it taking no line of its own, and has
   the edge of a button, by which it is told from a warning that only says. */
.ml-quickfix.ml-quickfix--icon .cdx-button.cdx-button.cdx-button {
  min-width: 0;
  min-height: 0;
  width: 1rem;
  height: 1rem;
  padding: 0;
  border: 1px solid var(--border-color-interactive, #72777d);
  border-radius: 2px;
  background-color: var(--background-color-interactive-subtle, #f8f9fa);
}

/* The button's wrappers take no more than the button. */
.ml-quickfix--icon,
.ml-quickfix--icon .cdx-menu-button {
  display: flex;
  height: 1rem;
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
  /* As wide as its text: the library writes a width of its own on the element. */
  width: max-content !important;
  min-width: min(18rem, calc(100vw - 6rem));
  max-width: min(32rem, calc(100vw - 6rem));
  text-align: start;
  white-space: normal;
}
</style>
