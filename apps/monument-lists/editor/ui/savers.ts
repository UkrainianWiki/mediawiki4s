// Who saved the page meanwhile, in words. The names are text from outside: they are shown apart
// from the words around them, and are never kept.
import type { Msg } from '../i18n/messages.ts'
import type { Meanwhile } from '../state/useList.ts'

export interface Told {
  before: string
  /** Names as the wiki has them, and words for those that are not named. */
  people: { text: string; isName: boolean }[]
  after: string
}

/** So many are told, and of more only how many they are. */
const most = 3
/** Stands for the people in a text, to be cut at. */
const here = '\u0001'

export function saversIn(msg: Msg, { names, own, hidden, all, remade }: Meanwhile): Told {
  const everybody = [
    ...(own ? [{ text: msg('meanwhile-you'), isName: false }] : []),
    ...names.map(text => ({ text, isName: true })),
    ...(hidden ? [{ text: msg('meanwhile-hidden'), isName: false }] : [])
  ]
  const people = everybody.slice(0, most)
  if (people.length === 0) {
    return { before: msg(remade ? 'meanwhile-remade' : 'meanwhile-changed'), people, after: '' }
  }
  const others = everybody.length - people.length
  const list = !all
    ? msg('meanwhile-many', here)
    : others > 0
      ? msg('meanwhile-more', here, others)
      : here
  const [before, after] = msg(remade ? 'meanwhile-remade-by' : 'meanwhile-by', list).split(here)
  return { before: before!, people, after: after! }
}

export function saversText(msg: Msg, meanwhile: Meanwhile): string {
  const { before, people, after } = saversIn(msg, meanwhile)
  return before + people.map(one => one.text).join(', ') + after
}
