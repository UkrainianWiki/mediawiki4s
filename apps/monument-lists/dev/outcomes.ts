// How the wiki in memory answers a save, so that every outcome can be seen in the browser.
import type { MemoryWiki } from '../editor/testing/memory.ts'
import { WikiError, type Params, type WikiApi } from '../editor/wiki/api.ts'
import { applyChanges } from '../editor/wikitext/change.ts'

export const outcomes = [
  'saved',
  'slow',
  'nothing',
  'edited meanwhile',
  'refused',
  'blocked',
  'logged out',
  'no answer, saved',
  'no answer, not saved',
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
    if (outcome === 'no answer, not saved') throw new Error('timeout')
    const answer = await wiki.edit(params)
    if (outcome === 'no answer, saved') throw new Error('timeout')
    return answer
  }
  return {
    async get(params) {
      // Somebody else saves between the reading and the save.
      if (outcome === 'edited meanwhile' && params.rvprop === 'ids' && !edited) {
        edited = true
        wiki.change(title, text => text.replace('Соборна площа, 3', 'Соборна площа, 5'))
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
