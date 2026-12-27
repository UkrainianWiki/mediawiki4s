<script setup lang="ts">
/**
 * Latitude and longitude in one place. A pair pasted or typed into either field fills both; the
 * point is shown on the wiki's map; and the two are offered to be swapped when only the swapped
 * pair is in the country.
 */
import { CdxButton, CdxIcon, CdxTextInput } from '@wikimedia/codex'
import { cdxIconLinkExternal } from '@wikimedia/codex-icons'
import { computed, onBeforeUnmount, ref, useTemplateRef } from 'vue'

import { useMessages } from '../../i18n/messages.ts'
import { parseCoordinates, type Coordinates } from '../../coordinates.ts'
import { useEditor } from '../context.ts'
import { useDraft, useLeaving } from '../drafting.ts'
import type { Note } from '../notes.ts'
import type { Action } from '../actions.ts'
import FieldNotes from '../FieldNotes.vue'

export interface Axis {
  name: string
  label: string
  value: string
  changed: boolean
  notes?: Note[]
}

const props = defineProps<{
  lat: Axis
  lon: Axis
  disabled?: boolean
  /** The ways to mend what is told at one of the two fields. */
  ask?: (field: string) => Action[]
}>()
const emit = defineEmits<{
  /** The fields to set, at once. */
  commit: [values: [string, string][]]
  go: [key: number]
}>()

const msg = useMessages()
const { config } = useEditor()

const drafts = {
  lat: useDraft(() => props.lat.value),
  lon: useDraft(() => props.lon.value)
}
const sides = ['lat', 'lon'] as const
type Side = (typeof sides)[number]

function set(values: Partial<Record<Side, string>>): void {
  if (props.disabled) return
  const changed = sides.filter(side => values[side] !== undefined && values[side] !== props[side].value)
  for (const side of sides) {
    const value = values[side]
    if (value !== undefined) drafts[side].restore(value)
  }
  if (changed.length) emit('commit', changed.map(side => [props[side].name, values[side]!]))
}

/** The point that was taken from the middle of a map, for as long as it stands. */
const fromMiddle = ref('')
const middle = computed(() => fromMiddle.value === `${props.lat.value},${props.lon.value}`)

function read(pair: Coordinates): void {
  if (props.disabled) return
  fromMiddle.value = pair.centre ? `${pair.lat},${pair.lon}` : ''
  set(pair)
}

function commit(side: Side): void {
  const { draft, initial } = drafts[side]
  if (draft.value === initial.value) return
  const pair = parseCoordinates(draft.value)
  if (pair) read(pair)
  else set({ [side]: draft.value })
}
const commitBoth = (): void => sides.forEach(commit)
onBeforeUnmount(commitBoth)
useLeaving(commitBoth)

function paste(event: ClipboardEvent): void {
  const pair = parseCoordinates(event.clipboardData?.getData('text/plain') ?? '')
  if (!pair) return
  event.preventDefault()
  read(pair)
}

function keydown(event: KeyboardEvent, side: Side): void {
  if (event.isComposing) return
  const { draft, initial, restore } = drafts[side]
  if (event.key === 'Enter') {
    event.preventDefault()
    commit(side)
  } else if (event.key === 'Escape' && draft.value !== initial.value) {
    event.preventDefault()
    event.stopPropagation()
    restore()
  }
}

const root = useTemplateRef<HTMLElement>('root')
const focus = (side: Side): void =>
  root.value?.querySelectorAll('input')[sides.indexOf(side)]?.focus()

const decimal = /^\s*-?\d+(?:\.\d+)?\s*$/

/** The point of the two values, when both are numbers. */
const point = computed(() => {
  const { lat, lon } = props
  if (!decimal.test(lat.value) || !decimal.test(lon.value)) return undefined
  return { lat: Number(lat.value), lon: Number(lon.value) }
})

const map = computed(() => {
  const at = point.value
  if (!at || Math.abs(at.lat) > 90 || Math.abs(at.lon) > 180) return undefined
  return `https://${config.wiki}/wiki/Special:Map/16/${props.lat.value.trim()}/${props.lon.value.trim()}`
})

const swapped = computed(() => {
  const at = point.value
  if (!at || !config.bounds) return false
  const [south, west, north, east] = config.bounds
  const inside = (lat: number, lon: number): boolean =>
    lat >= south && lat <= north && lon >= west && lon <= east
  return !inside(at.lat, at.lon) && inside(at.lon, at.lat)
})
</script>

<template>
  <div ref="root" class="ml-point">
    <div
      v-for="side in sides"
      :key="side"
      class="ml-field"
      :class="{ 'ml-field--changed': props[side].changed }"
    >
      <span class="ml-field__label">{{ props[side].label }}</span>
      <span v-if="props[side].changed" class="ml-field__changed">{{ msg('changed') }}</span>
      <CdxTextInput
        class="ml-field__input"
        :model-value="drafts[side].draft.value"
        :aria-label="props[side].label"
        :disabled="disabled"
        inputmode="decimal"
        @update:model-value="(value: string | number) => (drafts[side].draft.value = String(value))"
        @paste="paste"
        @keydown="keydown($event, side)"
        @blur="commit(side)"
      />
      <FieldNotes
        :notes="props[side].notes"
        :ask="ask && (() => ask!(props[side].name))"
        :manual="() => focus(side)"
        @go="emit('go', $event)"
      />
    </div>
    <p v-if="middle" class="ml-point__middle" role="status">{{ msg('coordinates-centre') }}</p>
    <div v-if="map || swapped" class="ml-point__actions">
      <CdxButton
        v-if="swapped"
        :disabled="disabled"
        @click="set({ lat: lon.value, lon: lat.value })"
      >
        {{ msg('swap') }}
      </CdxButton>
      <a v-if="map" class="ml-map" :href="map" target="_blank" rel="noopener noreferrer">
        {{ msg('map-link') }}
        <CdxIcon :icon="cdxIconLinkExternal" size="x-small" />
      </a>
    </div>
  </div>
</template>

<style>
.ml-point {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0.25rem 0.5rem;
  align-items: start;
}

.ml-point .cdx-text-input {
  min-width: 0;
}

.ml-point__actions {
  display: flex;
  flex-wrap: wrap;
  grid-column: 1 / -1;
  align-items: center;
  gap: 0.75rem;
}

.ml-point__middle {
  grid-column: 1 / -1;
  margin: 0;
  color: var(--color-subtle, #54595d);
}

.ml-map {
  color: var(--color-progressive, #36c);
}
</style>
