<script setup lang="ts">
/**
 * Rows side by side, field by field. Where the first is what the others are held against, what
 * differs from it is marked. Nothing is chosen until a button is pressed.
 */
import { CdxButton } from '@wikimedia/codex'
import { computed } from 'vue'

import { useMessages } from '../i18n/messages.ts'

export interface ComparedRow {
  title: string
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
const differs = (at: number, name: string): boolean =>
  props.marked && at > 0 && (props.rows[at]!.values.get(name) ?? '') !== (props.rows[0]!.values.get(name) ?? '')
</script>

<template>
  <div class="ml-compare" tabindex="-1">
    <table>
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

/* On a phone the row as read and one other stand in sight together. */
@media (max-width: 40rem) {
  .ml-compare table {
    font-size: 0.875rem;
  }

  .ml-compare th,
  .ml-compare td {
    padding: 0.25rem 0.375rem;
  }

  .ml-compare td,
  .ml-compare thead th {
    min-width: 5rem;
  }

  .ml-compare tbody th {
    max-width: 5.5rem;
  }
}
</style>
