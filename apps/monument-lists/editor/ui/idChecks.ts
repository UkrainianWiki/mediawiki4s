// The id proposed to a new row is first the next free on the page. Where the wiki can be asked,
// Commons, Wikidata and other pages are searched too, and what they leave takes its place.
import { computed, shallowRef, watch } from 'vue'

import type { ListConfig } from '../../config/lists.ts'
import type { ListFinding } from '../state/useList.ts'
import { nextId, type Apis } from '../wiki/lookups.ts'

export function useIdChecks(
  apis: Apis,
  config: ListConfig,
  findings: () => readonly ListFinding[],
  /** The ids of the page, as written. */
  onPage: () => string[]
) {
  const { idPrefixLength, idSeries, commonsTrackerCategory } = config
  const can = idPrefixLength !== undefined && idSeries && commonsTrackerCategory !== undefined
  /** By the page's proposal, what the search gave for it. */
  const checked = shallowRef<ReadonlyMap<string, string>>(new Map())
  const asked = new Set<string>()

  watch(
    findings,
    all => {
      for (const { proposal } of all) {
        if (!can || proposal === undefined || asked.has(proposal)) continue
        asked.add(proposal)
        // Where it fails the page's proposal stays, which says that no other was checked.
        void nextId(apis, config, proposal.slice(0, idPrefixLength), onPage()).then(
          found => (checked.value = new Map(checked.value).set(proposal, found)),
          () => {}
        )
      }
    },
    { immediate: true }
  )

  return computed((): ListFinding[] =>
    findings().map(finding => {
      const found = finding.proposal === undefined ? undefined : checked.value.get(finding.proposal)
      return found === undefined ? finding : { ...finding, proposal: found, checked: true }
    })
  )
}
