<script setup lang="ts">
/** Each value as it is and as it will be, by the row's number, id and name. */
import { computed } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import { useMessages } from '../i18n/messages.ts'
import type { Pair } from './bulk.ts'
import { labelIn } from '../fields.ts'

const props = defineProps<{
  pairs: Pair[]
  config: ListConfig
  language: string
  caption?: string
}>()

const msg = useMessages()

/** Where the values are of one field, its name need not stand beside each. */
const several = computed(() => new Set(props.pairs.map(pair => pair.field)).size > 1)
const labelOf = (name: string): string => {
  const field = props.config.fields.find(one => one.name === name)
  return field ? labelIn(field.label, props.language, name) : name
}
</script>

<template>
  <table class="ml-pairs">
    <caption v-if="caption">{{ caption }}</caption>
    <thead>
      <tr>
        <th scope="col">{{ msg('row-number') }}</th>
        <th scope="col">ID</th>
        <th scope="col">{{ msg('bulk-name') }}</th>
        <th scope="col">{{ msg('bulk-now') }}</th>
        <th scope="col">{{ msg('bulk-then') }}</th>
      </tr>
    </thead>
    <tbody>
      <tr v-for="pair in pairs" :key="`${pair.key} ${pair.field}`">
        <td>{{ pair.number }}</td>
        <td :lang="config.lang">{{ pair.id }}</td>
        <td>
          <div class="ml-pairs__name" :title="pair.name" :lang="config.lang">{{ pair.name }}</div>
        </td>
        <td class="ml-pairs__now" :data-label="msg('bulk-now')" :lang="config.lang">
          {{ pair.from }}
        </td>
        <td class="ml-pairs__then" :data-label="msg('bulk-then')">
          <span v-if="several" class="ml-pairs__field">{{ labelOf(pair.field) }}: </span>
          <span :lang="config.lang">{{ pair.to }}</span>
          <span v-if="pair.from !== ''" class="ml-pairs__replaces">{{ msg('bulk-replaces') }}</span>
        </td>
      </tr>
    </tbody>
  </table>
</template>

<style>
.ml-pairs {
  width: 100%;
  margin: 0;
  /* Widths that do not wait on hundreds of rows of text: laying them out is several times quicker. */
  table-layout: fixed;
  border-collapse: collapse;
  font-size: 0.875rem;
  line-height: 1.4;
}

/* A long name is told by its start: the whole of it is in the title. */
.ml-pairs__name {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.ml-pairs caption {
  padding: 0 0 0.25rem;
  font-weight: 700;
  text-align: start;
}

.ml-pairs th,
.ml-pairs td {
  padding: 0.25rem 0.375rem;
  border-bottom: 1px solid var(--border-color-muted, #dadde3);
  text-align: start;
  vertical-align: top;
  overflow-wrap: anywhere;
}

.ml-pairs th:first-child {
  width: 3rem;
}

.ml-pairs th:nth-child(2) {
  width: 7rem;
}

.ml-pairs th:nth-child(3) {
  width: 24%;
}

.ml-pairs__then {
  white-space: pre-wrap;
}

.ml-pairs__replaces {
  display: inline-block;
  margin-inline-start: 0.375rem;
  padding: 0 0.25rem;
  border: 1px solid var(--border-color-warning, #ab7f2a);
  border-radius: 2px;
  background-color: var(--background-color-warning-subtle, #fdf2d5);
  font-size: 0.75rem;
  white-space: nowrap;
}

/* A phone has no room for five columns: each row is a block. */
@media (max-width: 40rem) {
  .ml-pairs thead {
    position: absolute;
    overflow: hidden;
    width: 1px;
    height: 1px;
    clip-path: inset(50%);
  }

  .ml-pairs tr {
    display: flex;
    flex-wrap: wrap;
    column-gap: 0.5rem;
    padding: 0.25rem 0;
    border-bottom: 1px solid var(--border-color-muted, #dadde3);
  }

  .ml-pairs td {
    padding: 0;
    border: 0;
  }

  .ml-pairs__now,
  .ml-pairs__then {
    flex-basis: 100%;
  }

  .ml-pairs__now::before,
  .ml-pairs__then::before {
    content: attr(data-label) ': ';
    color: var(--color-subtle, #54595d);
  }
}
</style>
