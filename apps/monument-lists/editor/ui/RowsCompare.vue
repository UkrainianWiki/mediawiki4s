<script setup lang="ts">
/**
 * Rows held against each other, field by field: side by side, or on a phone one under another,
 * since columns are cut just where ids differ. Where the first is what the others are held
 * against, what differs from it is marked. Nothing is chosen until a button is pressed.
 */
import { CdxButton } from '@wikimedia/codex'
import { computed, onBeforeUnmount, shallowRef } from 'vue'

import { useMessages } from '../i18n/messages.ts'

export interface ComparedRow {
  title: string
  /** The id and name, for a row that stands by itself. */
  name?: string
  values: ReadonlyMap<string, string>
  /** For a row that does not read as fields. */
  wikitext?: string
  /** The words of the button that chooses it; none for one that cannot be chosen. */
  pick?: string
}

const props = defineProps<{
  fields: { name: string; label: string }[]
  rows: ComparedRow[]
  marked: boolean
  lang: string
}>()
defineEmits<{ pick: [index: number] }>()
const msg = useMessages()

/** Those with a value in any of the rows. */
const lines = computed(() =>
  props.fields.filter(({ name }) => props.rows.some(row => (row.values.get(name) ?? '') !== ''))
)
const valueOf = (at: number, name: string): string => props.rows[at]!.values.get(name) ?? ''
const differs = (at: number, name: string): boolean =>
  props.marked && at > 0 && valueOf(at, name) !== valueOf(0, name)

const phone = window.matchMedia?.('(max-width: 40rem)')
const narrow = shallowRef(phone?.matches ?? false)
const turned = (): void => void (narrow.value = phone!.matches)
phone?.addEventListener('change', turned)
onBeforeUnmount(() => phone?.removeEventListener('change', turned))

/** A row by itself: against the first, what differs and then what is the same. */
const blocks = computed(() => {
  const held = props.marked && props.rows.length > 1
  return props.rows.slice(held ? 1 : 0).map((row, index) => {
    const at = held ? index + 1 : index
    const shown = lines.value.filter(({ name }) => !held || differs(at, name))
    const same = held
      ? lines.value.filter(({ name }) => !differs(at, name) && valueOf(at, name) !== '')
      : []
    return {
      ...row,
      at,
      shown: held ? shown : shown.filter(({ name }) => valueOf(at, name) !== ''),
      same: same.map(field => field.label).join(', '),
      held
    }
  })
})
</script>

<template>
  <div class="ml-compare" tabindex="-1">
    <template v-if="narrow">
      <p v-if="blocks.some(block => block.held && block.shown.length)" class="ml-compare__legend">
        {{ msg('conflicts-compare-legend') }}
      </p>
      <section v-for="block in blocks" :key="block.at" class="ml-compare__row">
        <h4>{{ [block.title, block.name].filter(Boolean).join(' · ') }}</h4>
        <dl v-if="block.shown.length">
          <template v-for="field in block.shown" :key="field.name">
            <dt>
              {{ field.label }}
              <span v-if="block.held" class="ml-hidden">{{ msg('conflicts-differs') }}</span>
            </dt>
            <dd :lang="lang">
              <template v-if="block.held">
                {{ valueOf(0, field.name) || msg('review-empty') }} →
                <mark>{{ valueOf(block.at, field.name) || msg('review-empty') }}</mark>
              </template>
              <template v-else>{{ valueOf(block.at, field.name) }}</template>
            </dd>
          </template>
        </dl>
        <p v-if="block.same" class="ml-compare__same">
          {{ msg('conflicts-compare-same', block.same) }}
        </p>
        <pre v-if="block.wikitext !== undefined" :lang="lang">{{ block.wikitext }}</pre>
        <CdxButton
          v-if="block.pick"
          class="ml-compare__pick"
          action="progressive"
          :aria-label="`${block.pick}: ${block.title}`"
          @click="$emit('pick', block.at)"
        >
          {{ block.pick }}
        </CdxButton>
      </section>
    </template>
    <table v-else>
      <thead>
        <tr>
          <td />
          <th v-for="(row, at) in rows" :key="at" scope="col">
            <span>{{ row.title }}</span>
            <CdxButton
              v-if="row.pick"
              class="ml-compare__pick"
              action="progressive"
              :aria-label="`${row.pick}: ${row.title}`"
              @click="$emit('pick', at)"
            >
              {{ row.pick }}
            </CdxButton>
          </th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="field in lines" :key="field.name">
          <th scope="row">{{ field.label }}</th>
          <td v-for="(row, at) in rows" :key="at" :lang="lang">
            <template v-if="differs(at, field.name)">
              <span class="ml-hidden">{{ msg('conflicts-differs') }}</span>
              <mark>{{ row.values.get(field.name) || msg('review-empty') }}</mark>
            </template>
            <template v-else>{{ row.values.get(field.name) }}</template>
          </td>
        </tr>
        <tr v-if="rows.some(row => row.wikitext !== undefined)">
          <th scope="row">{{ msg('conflicts-wikitext') }}</th>
          <td v-for="(row, at) in rows" :key="at" :lang="lang">
            <pre v-if="row.wikitext !== undefined">{{ row.wikitext }}</pre>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>

<style>
.ml-compare {
  overflow-x: auto;
  margin: 0.5rem 0;
}

.ml-compare table {
  border-collapse: collapse;
}

.ml-compare th,
.ml-compare td {
  padding: 0.25rem 0.5rem;
  border: 1px solid var(--border-color-subtle, #c8ccd1);
  text-align: start;
  vertical-align: top;
  white-space: pre-wrap;
}

.ml-compare td,
.ml-compare thead th {
  min-width: 9rem;
  max-width: 18rem;
  overflow-wrap: anywhere;
}

.ml-compare thead th span {
  display: block;
  margin-bottom: 0.25rem;
}

/* The field's name stays in sight as the rows are scrolled through. */
.ml-compare tbody th {
  position: sticky;
  left: 0;
  max-width: 8rem;
  overflow-wrap: anywhere;
  color: var(--color-subtle, #54595d);
  background-color: var(--background-color-base, #fff);
  font-weight: 400;
}

.ml-compare mark {
  color: inherit;
  background-color: var(--background-color-progressive-subtle--hover, #d9e2ff);
  font-weight: 700;
}

.ml-compare pre {
  margin: 0;
  white-space: pre-wrap;
}

.ml-compare__row {
  margin-bottom: 0.75rem;
  padding: 0.5rem;
  border: 1px solid var(--border-color-subtle, #c8ccd1);
}

.ml-compare__row h4 {
  margin: 0 0 0.25rem;
  font-size: 1rem;
}

.ml-compare__row dl {
  margin: 0 0 0.5rem;
}

.ml-compare__row dt,
.ml-compare__same,
.ml-compare__legend {
  color: var(--color-subtle, #54595d);
  font-size: 0.875rem;
}

.ml-compare__row dd {
  margin: 0 0 0.25rem;
  white-space: pre-wrap;
}
</style>
