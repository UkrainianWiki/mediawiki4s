<script setup lang="ts">
import { CdxIcon, CdxMenuButton, CdxToggleButtonGroup } from '@wikimedia/codex'
import {
  cdxIconBright,
  cdxIconHalfBright,
  cdxIconLanguage,
  cdxIconMoon,
  type Icon
} from '@wikimedia/codex-icons'
import { computed } from 'vue'

import { language, languages, msg, setLanguage } from '../i18n/messages'
import { setTheme, theme, themes, type Theme } from '../theme'

/** The choices of the page itself, as icons: its language and its theme. */

const icons: Record<Theme, Icon> = {
  light: cdxIconBright,
  dark: cdxIconMoon,
  system: cdxIconHalfBright
}

// Each name is marked as in its own language, for a screen reader to read it so.
const languageItems = languages.map((item) => ({ ...item, language: { label: item.value } }))

const languageName = computed(() =>
  msg('page-language', languages.find(({ value }) => value === language.value)!.label)
)

// Without a label Codex would show the value beside the icon.
const themeButtons = computed(() =>
  themes.map((value) => ({
    value,
    label: null,
    icon: icons[value],
    ariaLabel: msg(`theme-${value}`)
  }))
)
</script>

<template>
  <div class="page-choices">
    <cdx-menu-button
      :selected="language"
      :menu-items="languageItems"
      :aria-label="languageName"
      :title="languageName"
      @update:selected="setLanguage"
    >
      <cdx-icon :icon="cdxIconLanguage" />
    </cdx-menu-button>
    <cdx-toggle-button-group
      :model-value="theme"
      :buttons="themeButtons"
      role="group"
      :aria-label="msg('page-theme')"
      @update:model-value="setTheme"
    >
      <template #default="{ button }">
        <cdx-icon :icon="button.icon!" :title="button.ariaLabel" class="page-choices__theme" />
      </template>
    </cdx-toggle-button-group>
  </div>
</template>

<style scoped>
.page-choices {
  display: flex;
  flex: none;
  align-items: flex-start;
  gap: 0.5rem;
}

/* With these it fills its button of 32 pixels, so that the tooltip comes up all over it. */
.page-choices__theme {
  padding: 4px 5px;
}
</style>
