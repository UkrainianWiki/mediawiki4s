// The editor's texts. The language is what the page that holds the editor gives it, so nothing
// here remembers a choice or touches the document.
import Banana from 'banana-i18n'
import { inject, type InjectionKey } from 'vue'

import en from './en.json'
import uk from './uk.json'

export type MessageKey = Exclude<keyof typeof en, '@metadata'>

/**
 * The text `key` with `values` in the place of `$1`, `$2` and so on. It is plain text: a value is
 * put in as it is and never read as markup, and the text must not be shown as HTML.
 */
export type Msg = (key: MessageKey, ...values: (string | number)[]) => string

const made = new Map<string, Banana>()

function bananaOf(language: string): Banana {
  let banana = made.get(language)
  if (!banana) {
    // A language without texts gets the English ones.
    banana = new Banana(language, { messages: { en, uk } })
    made.set(language, banana)
  }
  return banana
}

/** The texts in a language that is read anew each time, so that what shows them follows it. */
export function messagesIn(language: () => string): Msg {
  return (key, ...values) => bananaOf(language()).i18n(key, ...values)
}

export const messagesKey: InjectionKey<Msg> = Symbol('messages')

export function useMessages(): Msg {
  return inject(messagesKey)!
}
