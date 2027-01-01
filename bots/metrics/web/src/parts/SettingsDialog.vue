<script setup lang="ts">
import { CdxDialog, CdxField, CdxMessage, CdxSelect, CdxTextInput } from '@wikimedia/codex'
import { computed, nextTick, reactive, ref, useId, useTemplateRef } from 'vue'

import type { Links, ProjectView } from '../api/types'
import { language, msg } from '../i18n/messages'
import { botKey, provided } from '../state/bot'
import { useProject } from '../state/useProject'
import { isAddress } from './links'
import WithReason from './WithReason.vue'

/** The settings of the project. Make it to open the dialog and drop it to close the dialog. */
const props = defineProps<{ project: ProjectView }>()
const emit = defineEmits<{ close: []; saved: [] }>()

const { save } = useProject()
const { gone } = provided(botKey)
const zone = ref(props.project.settings.zone)
const reportLanguage = ref(props.project.settings.language)
const refused = ref<string>()
const form = useTemplateRef('form')

/** The addresses to link to, as typed: that of the grant request, then the reports', new to old. */
const addresses = reactive(addressesOf(props.project))
/** Whether to tell of a wrong one: not while a person types it for the first time. */
const toldWrong = ref(addresses.some(isWrong))
const zonesId = useId()
let saving = false

/** The time zones that the browser knows, to choose from; the bot says whether it takes one. */
const zones = Intl.supportedValuesOf('timeZone')

const languages = computed(() => {
  const names = new Intl.DisplayNames(language.value, { type: 'language' })
  return props.project.languages.map((value) => ({ value, label: names.of(value) ?? value }))
})

interface Address {
  /** The year of the report; none for the grant request. */
  year?: number
  text: string
}

function addressesOf({ settings, years, reports }: ProjectView): Address[] {
  const { links } = settings
  const all = new Set([...years, ...reports, ...Object.keys(links.reports).map(Number)])
  const newestFirst = [...all].sort((one, other) => other - one)
  return [
    { text: links.grant ?? '' },
    ...newestFirst.map((year) => ({ year, text: links.reports[year] ?? '' }))
  ]
}

function isWrong({ text }: Address): boolean {
  const typed = text.trim()
  return typed !== '' && !isAddress(typed)
}

function linksTyped(): Links {
  const links: Links = { grant: null, reports: {} }
  for (const { year, text } of addresses) {
    const typed = text.trim()
    if (!typed) continue
    if (year === undefined) links.grant = typed
    else links.reports[year] = typed
  }
  return links
}

async function submit(): Promise<void> {
  if (saving) return
  toldWrong.value = true
  if (addresses.some(isWrong)) {
    await nextTick()
    form.value?.querySelector<HTMLElement>('[aria-invalid=true]')?.focus()
    return
  }
  saving = true
  refused.value = undefined
  const { answer, why } = await save({
    zone: zone.value.trim(),
    language: reportLanguage.value,
    links: linksTyped()
  })
  saving = false
  if (answer) emit('saved')
  else refused.value = why
}
</script>

<template>
  <cdx-dialog
    open
    :title="msg('settings-title')"
    use-close-button
    :close-button-label="msg('close')"
    :primary-action="{ label: msg('save'), actionType: 'progressive' }"
    :default-action="{ label: msg('cancel') }"
    @primary="submit"
    @default="emit('close')"
    @update:open="emit('close')"
  >
    <form ref="form" @submit.prevent="submit">
      <cdx-field>
        <template #label>{{ msg('settings-zone') }}</template>
        <cdx-text-input v-model="zone" :list="zonesId" autocomplete="off" />
        <template #help-text>{{ msg('settings-zone-help') }}</template>
      </cdx-field>
      <datalist :id="zonesId">
        <option v-for="name in zones" :key="name" :value="name" />
      </datalist>
      <cdx-field>
        <template #label>{{ msg('settings-language') }}</template>
        <cdx-select
          v-model:selected="reportLanguage"
          :menu-items="languages"
          :default-label="reportLanguage"
          :aria-label="msg('settings-language')"
        />
        <template #help-text>{{ msg('settings-language-help') }}</template>
      </cdx-field>
      <cdx-field
        v-for="address in addresses"
        :key="address.year ?? 'grant'"
        :status="toldWrong && isWrong(address) ? 'error' : 'default'"
        :messages="{ error: msg('settings-address-wrong') }"
      >
        <template #label>
          {{
            address.year === undefined
              ? msg('settings-grant')
              : msg('settings-report', address.year)
          }}
        </template>
        <cdx-text-input
          v-model="address.text"
          inputmode="url"
          autocomplete="off"
          :aria-invalid="toldWrong && isWrong(address)"
        />
        <template v-if="address.year === undefined" #help-text>
          {{ msg('settings-links-help') }}
        </template>
      </cdx-field>
    </form>
    <cdx-message v-if="gone" type="error" class="settings__problem">
      {{ msg('bot-gone') }}
    </cdx-message>
    <cdx-message v-else-if="refused !== undefined" type="error" class="settings__problem">
      <with-reason message="settings-not-saved" :why="refused" />
    </cdx-message>
  </cdx-dialog>
</template>

<style scoped>
.settings__problem {
  margin-top: 1rem;
}
</style>
