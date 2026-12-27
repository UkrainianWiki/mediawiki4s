import { mwApi } from '../editor/wiki/api.ts'
import type { Apis } from '../editor/wiki/lookups.ts'
import { agent, type Mw } from './mw.ts'
import { placesOf } from './places.ts'

/**
 * The wikis as the editor reaches them: the page's own with the reader's session, the others
 * without any, since they are only read.
 */
export function apisOf(mw: Mw): Apis {
  const { commons, wikidata } = placesOf(mw)
  const foreign = (url: string) => mwApi(new mw.ForeignApi(url, { ...agent, anonymous: true }))
  return { list: mwApi(new mw.Api(agent)), commons: foreign(commons), wikidata: foreign(wikidata) }
}
