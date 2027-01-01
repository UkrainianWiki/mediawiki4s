// The editor's texts. The language is what the page that holds the editor gives it, so nothing
// here remembers a choice or touches the document.
import { inject, type InjectionKey } from 'vue'

import en from './en.json'
import uk from './uk.json'

export type MessageKey = Exclude<keyof typeof en, '@metadata'>

/**
 * The text `key` with `values` in the place of `$1`, `$2` and so on. It is plain text: a value is
 * put in as it is and never read as markup, and the text must not be shown as HTML.
 */
export type Msg = (key: MessageKey, ...values: (string | number)[]) => string

/** By language; one whose readers know another's better than English has that one's. */
const files = new Map<string, Record<MessageKey, string>>([
  ['en', en],
  ['uk', uk]
])
const nearest = new Map([['rue', 'uk']])

/** The language of the texts for a reader of `language`: `uk` for `uk-ua`, English for one without. */
function languageOf(language: string): string {
  const main = language.toLowerCase().split('-')[0]!
  const found = nearest.get(main) ?? main
  return files.has(found) ? found : 'en'
}

/** The order in which MediaWiki's texts give the forms of a plural, of those that a language has. */
const categories = ['zero', 'one', 'two', 'few', 'many', 'other'] as const

const rulesOf = new Map<string, Intl.PluralRules>()

/** The form for a number; `1=…` is for that number alone, before the language's own forms. */
function formOf(language: string, count: number, all: string[]): string {
  const alone = `${count}=`
  const exact = all.find(form => form.startsWith(alone))
  if (exact !== undefined) return exact.slice(alone.length)
  let rules = rulesOf.get(language)
  if (!rules) rulesOf.set(language, (rules = new Intl.PluralRules(language)))
  const { pluralCategories } = rules.resolvedOptions()
  const own = categories.filter(one => pluralCategories.includes(one))
  const forms = all.filter(form => !/^\d+=/.test(form))
  return forms[Math.min(own.indexOf(rules.select(count)), forms.length - 1)]!
}

const plural = /\{\{PLURAL:\$(\d)\|([^{}]*)\}\}/g

/** The texts in a language that is read anew each time, so that what shows them follows it. */
export function messagesIn(language: () => string): Msg {
  return (key, ...values) => {
    const own = languageOf(language())
    const value = (at: string): string | number | undefined => values[Number(at) - 1]
    // The forms first and the values at once: a value may look like either.
    return files
      .get(own)!
      [key].replace(plural, (_, at, forms) => formOf(own, Number(value(at)), forms.split('|')))
      .replace(/\$(\d)/g, (place, at) => String(value(at) ?? place))
  }
}

export const messagesKey: InjectionKey<Msg> = Symbol('messages')

export function useMessages(): Msg {
  return inject(messagesKey)!
}
