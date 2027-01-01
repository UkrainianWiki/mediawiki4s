import { mwApi } from '../editor/wiki/api.ts'
import type { Apis } from '../editor/wiki/lookups.ts'
import { agent, type Mw } from './mw.ts'
import { placesOf } from './places.ts'

/**
 * The wikis as the editor reaches them: the page's own with the reader's session, the others
 * without any, since they are only read. Commons is there a second time with the reader's account,
 * for the edits of photos that a person asks for.
 */
export function apisOf(mw: Mw): Apis {
  const { commons, wikidata, borders } = placesOf(mw)
  const foreign = (url: string) => mwApi(new mw.ForeignApi(url, { ...agent, anonymous: true }))
  return {
    list: mwApi(new mw.Api(agent)),
    commons: foreign(commons),
    wikidata: foreign(wikidata),
    signed: mwApi(new mw.ForeignApi(commons, agent)),
    borders
  }
}
