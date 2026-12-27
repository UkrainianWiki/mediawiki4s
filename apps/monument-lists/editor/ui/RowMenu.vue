<script setup lang="ts">
/**
 * What can be done with a row: a menu of its actions, or of a removed row the one that brings it
 * back. What cannot be done says why.
 */
import { CdxButton, CdxIcon, CdxMenuButton, type MenuButtonItemData } from '@wikimedia/codex'
import { cdxIconEllipsis, cdxIconUndo } from '@wikimedia/codex-icons'
import { inject, ref, shallowRef, useTemplateRef } from 'vue'

import { useMessages } from '../i18n/messages.ts'
import { markFirst, useOpening, useOpenMark } from './menus.ts'
import { rowsKey, type RowAction } from './rowMenu.ts'

const props = defineProps<{
  row: number
  /** Its place among the rows, which its button's name tells. */
  number: number
  removed?: boolean
  /** No Tab stop: the menu key opens it from the row. */
  skipped?: boolean
}>()

const msg = useMessages()
const rows = inject(rowsKey)

// Asked for as the menu opens: each action is tried on the page.
const items = shallowRef<MenuButtonItemData[]>([])
const root = useTemplateRef<HTMLElement>('root')
const mark = useOpenMark(
  root,
  'row',
  '.ml-rowmenu, .ml-cell--number, .ml-body, .ml-short__entry'
)
const pressed = useOpening(root, open => {
  mark(open)
  if (open) items.value = rows!.items(props.row)
})

const selected = ref<string | null>(null)
function choose(value: unknown): void {
  selected.value = null
  if (typeof value === 'string') rows!.run(props.row, value as RowAction)
}
</script>

<template>
  <!-- A click here is not a click on the cell around it. -->
  <span
    ref="root"
    class="ml-rowmenu"
    @click.stop
    @click.capture="pressed"
    @keydown.capture="pressed"
    @keydown.down.capture="markFirst"
  >
    <CdxButton
      v-if="removed"
      weight="quiet"
      :aria-label="msg('row-restore')"
      :title="rows!.closed() ?? msg('row-restore')"
      :disabled="!!rows!.closed()"
      :tabindex="skipped ? -1 : 0"
      @click="rows!.run(row, 'restore')"
    >
      <CdxIcon :icon="cdxIconUndo" size="small" />
    </CdxButton>
    <CdxMenuButton
      v-else
      v-model:selected="selected"
      :menu-items="items"
      weight="quiet"
      :aria-label="msg('row-menu', number)"
      :title="msg('row-menu', number)"
      :tabindex="skipped ? -1 : 0"
      @update:selected="choose"
    >
      <CdxIcon :icon="cdxIconEllipsis" size="small" />
    </CdxMenuButton>
  </span>
</template>

<style>
.ml-rowmenu {
  display: inline-flex;
  flex: none;
  text-align: start;
}

.ml-rowmenu .cdx-button.cdx-button.cdx-button {
  min-width: 0;
  min-height: 0;
  width: 1.25rem;
  height: 1.25rem;
  padding: 0;
}

.ml-rowmenu .cdx-menu {
  width: max-content !important;
  min-width: min(14rem, calc(100vw - 6rem));
  max-width: min(22rem, calc(100vw - 6rem));
  white-space: normal;
}
</style>
