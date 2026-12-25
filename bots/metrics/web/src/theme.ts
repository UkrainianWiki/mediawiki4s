import { readonly, ref } from 'vue'

import { keepInCookie } from './state/cookies'

/** What the page can look like; `system` is as the browser or the system is, also when that changes. */
export const themes = ['system', 'light', 'dark'] as const
export type Theme = (typeof themes)[number]

/** The cookie that keeps the choice; `public/assets/theme.js` reads it. */
const cookie = 'metrics-theme'

/** The styles go by this attribute of the root; without it by the system (`bundle/darkMode.ts`). */
const { dataset } = document.documentElement

const current = ref<Theme>(themes.find((name) => name === dataset['theme']) ?? 'system')

/** The theme that is chosen now. */
export const theme = readonly(current)

/** Shows the page in the theme `name` from now on, and when it is opened again. */
export function setTheme(name: Theme): void {
  if (name === 'system') delete dataset['theme']
  else dataset['theme'] = name
  current.value = name
  keepInCookie(cookie, name)
}
