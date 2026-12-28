<script setup lang="ts">
import { CdxButton, CdxField, CdxTextInput } from '@wikimedia/codex'
import { computed, nextTick, onMounted, ref, useId, useTemplateRef } from 'vue'

import type { BudgetAnswer } from '../api/types'
import { msg } from '../i18n/messages'
import type { CategoryRow } from '../state/payments'
import type { Change } from '../state/useBudget'
import ConfirmDialog from './ConfirmDialog.vue'
import NotSavedText from './NotSavedText.vue'

/** The project's list of categories: names, their order, new ones and those that go. */
const props = defineProps<{ view: BudgetAnswer; form: Change<CategoryRow[]> }>()
const said = defineModel<CategoryRow[]>({ required: true })
const emit = defineEmits<{ save: []; close: [] }>()

const id = useId()
const root = useTemplateRef<HTMLFormElement>('root')
const heading = useTemplateRef('heading')

const isOffered = computed(() => props.view.categories.offered.length > 0)
const unknown = computed(() =>
  props.view.categories.unknown.filter(({ key }) => !said.value.some((one) => one.key === key))
)
const names = computed(() => said.value.map(({ name }) => bare(name)))
const canSave = computed(
  () => names.value.every(Boolean) && new Set(names.value).size === names.value.length
)
/** The place of one in use that a person is asked about before it goes. */
const asked = ref<number>()

function bare(name: string): string {
  return name.trim().replace(/\s+/g, ' ').toLocaleLowerCase()
}

function isTwice(at: number): boolean {
  return names.value[at] !== '' && names.value.indexOf(names.value[at]!) !== at
}

function nameOf(at: number): string {
  return said.value[at]!.name.trim() || msg('category-new')
}

function paymentsOf({ key }: CategoryRow): number {
  const { all, unknown } = props.view.categories
  return [...all, ...unknown].find((one) => one.key === key)?.payments ?? 0
}

function rename(at: number, name: string): void {
  said.value = said.value.map((row, place) => (place === at ? { ...row, name } : row))
}

async function move(at: number, by: 1 | -1): Promise<void> {
  const rows = [...said.value]
  const [row] = rows.splice(at, 1)
  rows.splice(at + by, 0, row!)
  said.value = rows
  const button = by < 0 ? '[data-up]' : '[data-down]'
  await focus(at + by, `${button}:not(:disabled), button:not(:disabled)`)
}

async function add(row: CategoryRow): Promise<void> {
  // The list has its new length only once the one around has given it back.
  const at = said.value.length
  said.value = [...said.value, row]
  await focus(at, 'input')
}

function askRemove(at: number): void {
  if (paymentsOf(said.value[at]!)) asked.value = at
  else void remove(at)
}

async function remove(at: number): Promise<void> {
  asked.value = undefined
  const last = said.value.length - 1
  said.value = said.value.filter((_, place) => place !== at)
  await focus(Math.min(at, last - 1), 'input')
}

async function focus(at: number, what: string): Promise<void> {
  await nextTick()
  const row = root.value?.querySelectorAll('[data-category]')[at]
  const there = row?.querySelector<HTMLElement>(what) ?? heading.value
  there?.focus()
}

function submit(): void {
  if (canSave.value && !props.form.isSaving) emit('save')
}

onMounted(() => heading.value?.focus())
</script>

<template>
  <form ref="root" class="categories-form" :aria-labelledby="id" @submit.prevent="submit">
    <h4 :id="id" ref="heading" class="categories-form__heading" tabindex="-1">
      {{ msg('categories-title') }}
    </h4>
    <p>{{ msg('categories-means') }}</p>
    <p v-if="isOffered">{{ msg('categories-offered') }}</p>
    <ol class="categories-form__rows">
      <li v-for="(row, at) in said" :key="row.key ?? `new ${at}`" data-category>
        <cdx-field
          hide-label
          class="categories-form__name"
          :disabled="form.isSaving"
          :status="isTwice(at) ? 'error' : 'default'"
          :messages="{ error: msg('category-twice') }"
        >
          <template #label>{{ msg('category-name', at + 1) }}</template>
          <cdx-text-input
            :model-value="row.name"
            autocomplete="off"
            :aria-label="msg('category-name', at + 1)"
            @update:model-value="rename(at, String($event))"
          />
        </cdx-field>
        <span class="categories-form__buttons">
          <cdx-button
            type="button"
            weight="quiet"
            data-up
            :disabled="form.isSaving || at === 0"
            :aria-label="msg('category-up', nameOf(at))"
            @click="move(at, -1)"
          >
            ↑
          </cdx-button>
          <cdx-button
            type="button"
            weight="quiet"
            data-down
            :disabled="form.isSaving || at === said.length - 1"
            :aria-label="msg('category-down', nameOf(at))"
            @click="move(at, 1)"
          >
            ↓
          </cdx-button>
          <cdx-button
            type="button"
            weight="quiet"
            :disabled="form.isSaving"
            :aria-label="msg('category-remove', nameOf(at))"
            @click="askRemove(at)"
          >
            {{ msg('category-remove-do') }}
          </cdx-button>
        </span>
        <span v-if="paymentsOf(row)" class="categories-form__payments">
          {{ msg('category-payments', paymentsOf(row)) }}
        </span>
      </li>
    </ol>
    <p v-for="{ key, payments } in unknown" :key="key">
      {{ msg('categories-unknown', payments, key) }}
      <cdx-button type="button" :disabled="form.isSaving" @click="add({ key, name: key })">
        {{ msg('category-put-back', key) }}
      </cdx-button>
    </p>
    <p role="status">{{ names.every(Boolean) ? '' : msg('category-nameless') }}</p>
    <p class="categories-form__buttons">
      <cdx-button type="button" :disabled="form.isSaving" @click="add({ key: null, name: '' })">
        {{ msg('category-add') }}
      </cdx-button>
      <cdx-button
        type="submit"
        action="progressive"
        weight="primary"
        :disabled="form.isSaving || !canSave"
      >
        {{ msg('categories-save') }}
      </cdx-button>
      <cdx-button type="button" :disabled="form.isSaving" @click="emit('close')">
        {{ msg('cancel') }}
      </cdx-button>
    </p>
    <p v-if="form.isSaving" role="status">{{ msg('being-saved') }}</p>
    <p v-if="form.problem !== undefined" class="categories-form__problem" role="alert">
      <not-saved-text of="line" :problem="form.problem" />
    </p>
    <confirm-dialog
      v-if="asked !== undefined"
      :title="msg('category-remove', nameOf(asked))"
      :action="msg('category-remove-do')"
      destructive
      @confirm="remove(asked)"
      @close="asked = undefined"
    >
      {{ msg('category-remove-means', paymentsOf(said[asked]!)) }}
    </confirm-dialog>
  </form>
</template>

<style scoped>
.categories-form {
  margin: 0.75rem 0;
  padding: 0.75rem;
  border: 1px solid var(--border-color-subtle);
}

.categories-form__heading {
  margin: 0;
  font-size: var(--font-size-medium);
}

.categories-form p {
  margin: 0.5rem 0;
}

.categories-form p:empty {
  margin: 0;
}

.categories-form__rows {
  display: grid;
  gap: 0.5rem;
  margin: 0.5rem 0;
  padding: 0;
  list-style: none;
}

.categories-form__rows li {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.25rem 0.75rem;
}

.categories-form__name {
  flex: 0 1 18rem;
  min-width: 0;
  margin: 0;
}

.categories-form__payments {
  color: var(--color-subtle);
}

.categories-form__buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 0.5rem;
}

.categories-form .categories-form__problem {
  color: var(--color-error);
}
</style>
