// The wikis of the editor. This is the one place that names them, so that a trial's wiki can stand
// in for them all: it sets `monumentListsPlaces` in `mw.config` before the script.
import type { Mw } from './mw.ts'

export interface Places {
  /** The host by which the lists' configurations name the wiki. */
  wiki: string
  commons: string
  wikidata: string
  /** The map server that knows the borders of Wikidata's items. */
  borders: string
}

export function placesOf(mw: Mw): Places {
  return {
    wiki: String(mw.config.get('wgServerName')),
    commons: 'https://commons.wikimedia.org/w/api.php',
    wikidata: 'https://www.wikidata.org/w/api.php',
    borders: 'https://maps.wikimedia.org/geoshape',
    ...(mw.config.get('monumentListsPlaces') as Partial<Places> | null)
  }
}
