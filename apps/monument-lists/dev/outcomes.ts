// How the wiki in memory answers a save, so that every outcome can be seen in the browser.
import type { MemoryWiki } from '../editor/testing/memory.ts'
import { WikiError, type Params, type WikiApi } from '../editor/wiki/api.ts'
import { applyChanges } from '../editor/wikitext/change.ts'

export const outcomes = [
  'saved',
  'slow',
  'nothing',
  'edited meanwhile',
  'moved',
  'deleted',
  'protected',
  'saved too often',
  'refused',
  'blocked',
  'logged out',
  'no answer, saved',
  'no answer, not saved',
  'no answer, in doubt',
  'no answer, saved late',
  'no answer, page unreadable',
  'edited meanwhile, unreadable',
  'captcha',
  'too busy',
  'account never told',
  'tag refused',
  'guard refuses',
  'not logged in',
  'difference slow',
  'difference fails'
] as const

export type Outcome = (typeof outcomes)[number]

const later = (ms: number): Promise<void> => new Promise(resolve => setTimeout(resolve, ms))

/** The wiki as it behaves for the outcome chosen. */
export function answering(wiki: MemoryWiki, outcome: Outcome, title: string): WikiApi {
  let late: (() => Promise<unknown>) | undefined
  let unreadable = false

  async function edit(params: Params): Promise<unknown> {
    await later(outcome === 'slow' ? 8000 : 600)
    if (outcome === 'nothing') return { edit: { result: 'Success', nochange: true } }
    if (outcome === 'refused') {
      throw new WikiError(
        'abusefilter-disallowed',
        'Фільтр редагувань зупинив цю дію: <b>приклад</b>.'
      )
    }
    if (outcome === 'blocked') throw new WikiError('blocked', 'Приклад причини блокування.')
    if (outcome === 'logged out') {
      throw new WikiError('assertnameduserfailed', 'Ви вже не увійшли.')
    }
    if (outcome === 'tag refused' && params.tags !== undefined) {
      throw new WikiError('badtags', 'The tag cannot be applied.')
    }
    if (outcome === 'saved too often') {
      throw new WikiError('ratelimited', 'Ви перевищили обмеження на кількість дій.')
    }
    if (outcome === 'too busy') throw new WikiError('ratelimited', '')
    if (outcome === 'captcha') return { edit: { result: 'Failure', captcha: { type: 'simple' } } }
    if (outcome === 'no answer, not saved') throw new Error('timeout')
    if (outcome === 'no answer, in doubt') {
      // The account saved something else meanwhile, in another tab.
      wiki.change(title, text => `${text}<!-- x -->`, { user: 'ExampleUser', comment: 'x' })
      throw new Error('timeout')
    }
    if (outcome === 'no answer, saved late' && !late) {
      late = () => wiki.edit(params)
      throw new Error('timeout')
    }
    const answer = await wiki.edit(params)
    if (outcome === 'no answer, page unreadable') unreadable = true
    if (outcome === 'no answer, saved' || unreadable) throw new Error('timeout')
    return answer
  }
  return {
    async get(params) {
      if (unreadable && String(params.prop).includes('revisions')) throw new Error('offline')
      if (outcome === 'account never told' && params.meta === 'userinfo') {
        return new Promise(() => {})
      }
      // What was not there at the first reading after the lost answer is there at the next save.
      if (late && params.prop === 'info') {
        const arrive = late
        late = undefined
        await arrive()
      }
      if (params.prop === 'info' && !edited && ['moved', 'deleted', 'protected'].includes(outcome)) {
        edited = true
        if (outcome === 'moved') wiki.move(title, `${title} (нова назва)`)
        else if (outcome === 'deleted') wiki.remove(title)
        else wiki.allow(title, false)
      }
      // Somebody else saves between the reading and the save.
      if (outcome.startsWith('edited meanwhile') && params.prop === 'info' && !edited) {
        edited = true
        wiki.change(title, text => text.replace('Соборна площа, 3', 'Соборна площа, 5'))
        const found = await wiki.get(params)
        if (outcome === 'edited meanwhile, unreadable') unreadable = true
        return found
      }
      if (outcome === 'not logged in' && params.meta === 'userinfo') {
        return { query: { userinfo: { id: 0, name: '192.0.2.1', anon: true } } }
      }
      return wiki.get(params)
    },
    async post(params) {
      await later(outcome === 'difference slow' ? 8000 : 300)
      if (outcome === 'difference fails') throw new Error('timeout')
      return wiki.post(params)
    },
    edit
  }
}

let edited = false

/** A mistake in what makes the text, for the guard to refuse. */
export const mistaken: typeof applyChanges = (page, changes, layout) =>
  applyChanges(page, changes, layout).replace(/(\| *[^|=\n]+ *= *)[^\n|]+/, '$1—')
