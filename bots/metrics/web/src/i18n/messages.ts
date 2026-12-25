import Banana from 'banana-i18n'
import { readonly, ref } from 'vue'

import en from './en.json'
import uk from './uk.json'

export type MessageKey = Exclude<keyof typeof en, '@metadata'>

/** The languages of the page, each by its own name. */
export const languages = [
  { value: 'en', label: 'English' },
  { value: 'uk', label: 'Українська' }
] as const
export type Language = (typeof languages)[number]['value']

/**
 * The cookie that keeps the choice. The bot takes another port at each start, and the browser's
 * storage is kept for each port, while a cookie is shared by all ports of a host.
 */
const cookie = 'metrics-language'
const aYear = 365 * 24 * 60 * 60

const banana = new Banana('en', { messages: { en, uk } })

const current = ref<Language>(firstLanguage())
use(current.value)

/** The language of the page now. */
export const language = readonly(current)

/** Shows the page in `code` from now on, and when it is opened again. */
export function setLanguage(code: Language): void {
  use(code)
  current.value = code
  try {
    document.cookie = `${cookie}=${code}; path=/; max-age=${aYear}; SameSite=Strict`
  } catch {
    // A browser that refuses cookies shows the page in its own language the next time.
  }
}

/**
 * The text `key` in the language of the page, with `values` in the place of `$1`, `$2` and so on. It
 * is plain text: a value is put in as it is and never read as markup, and the text must not be shown
 * as HTML. A template that shows it is drawn again when the language changes.
 */
export function msg(key: MessageKey, ...values: (string | number)[]): string {
  // Read here, so that what shows the text depends on the language.
  void current.value
  return banana.i18n(key, ...values)
}

function use(code: Language): void {
  banana.setLocale(code)
  document.documentElement.lang = code
}

/** The one chosen before, else Ukrainian for a browser in Ukrainian and English for any other. */
function firstLanguage(): Language {
  const chosen = keptLanguage()
  const found = languages.find(({ value }) => value === chosen)
  return found?.value ?? (navigator.language.split('-')[0] === 'uk' ? 'uk' : 'en')
}

function keptLanguage(): string | undefined {
  const start = `${cookie}=`
  try {
    const found = document.cookie.split('; ').find((one) => one.startsWith(start))
    return found?.slice(start.length)
  } catch {
    return undefined
  }
}
