<script setup lang="ts">
import { CdxDialog, CdxField, CdxMessage, CdxSelect, CdxTextInput } from '@wikimedia/codex'
import { computed, ref, useId } from 'vue'

import type { ProjectView } from '../api/types'
import { language, msg } from '../i18n/messages'
import { botKey, provided } from '../state/bot'
import { useProject } from '../state/useProject'
import WithReason from './WithReason.vue'

/** The settings of the project. Make it to open the dialog and drop it to close the dialog. */
const props = defineProps<{ project: ProjectView }>()
const emit = defineEmits<{ close: []; saved: [] }>()

const { save } = useProject()
const { gone } = provided(botKey)
const zone = ref(props.project.settings.zone)
const reportLanguage = ref(props.project.settings.language)
const refused = ref<string>()
const zonesId = useId()
let saving = false

/** The time zones that the browser knows, to choose from; the bot says whether it takes one. */
const zones = Intl.supportedValuesOf('timeZone')

const languages = computed(() => {
  const names = new Intl.DisplayNames(language.value, { type: 'language' })
  return props.project.languages.map((value) => ({ value, label: names.of(value) ?? value }))
})

async function submit(): Promise<void> {
  if (saving) return
  saving = true
  refused.value = undefined
  const { answer, why } = await save({ zone: zone.value.trim(), language: reportLanguage.value })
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
    <form @submit.prevent="submit">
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
